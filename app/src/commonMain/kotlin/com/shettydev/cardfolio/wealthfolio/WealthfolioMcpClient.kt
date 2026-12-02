package com.shettydev.cardfolio.wealthfolio

import io.ktor.client.plugins.timeout
import kotlinx.coroutines.cancel
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class McpAccounts(
    val accounts: List<RemoteAccount>,
    val truncated: Boolean,
    val serverVersion: String,
    val originalCount: Int? = null,
)

fun McpAccounts.asAccountPage(): AccountPage<RemoteAccount> = AccountPage(accounts, null, !truncated, originalCount)

/** One client per refresh and per remote profile. Only read-only tools are invoked. */
class WealthfolioMcpClient(
    url: String,
    private val profileId: String,
    private val token: String,
    skipCertificateVerification: Boolean = false,
    allowHttpForTests: Boolean = false,
    readTimeoutMillis: Long = 30_000,
) {
    private val endpoint = validatedRemoteUrl(url, allowHttpForTests).mcpEndpointUrl().build()
    private val http = configuredRemoteHttpClient(skipCertificateVerification, allowHttpForTests, readTimeoutMillis)
    private var session: String? = null
    private var id = 0

    private suspend fun rpc(method: String, params: JsonObject): JsonObject = try {
        val body = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", ++id)
            put("method", method)
            put("params", params)
        }
        val response = http.post(endpoint) {
            header("Authorization", "Bearer $token")
            header("X-WF-Profile-Id", profileId)
            header("Accept", "application/json, text/event-stream")
            session?.let { header("Mcp-Session-Id", it) }
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        try {
            if (response.status.value !in 200..299) throw httpFailure(response.status, mapLockedProfile = false)
            if (method == "initialize") {
                session = response.headers["mcp-session-id"]
                    ?: throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
            }
            val text = response.limitedText()
            val json = if (response.headers["content-type"]?.startsWith("text/event-stream") == true) {
                text.lineSequence().filter { line -> line.startsWith("data:") }
                    .joinToString("\n") { line -> line.removePrefix("data:").trim() }
            } else text
            val obj = RemoteJson.parse(json) as? JsonObject
                ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
            if ("error" in obj) throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
            obj["result"] as? JsonObject ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
        } finally {
            response.call.cancel()
        }
    } catch (error: Exception) {
        throw mapRemoteError(error)
    }

    private suspend fun tool(name: String): JsonObject {
        require(name == "get_accounts" || name == "get_cash_balances")
        val result = rpc(
            "tools/call",
            buildJsonObject {
                put("name", name)
                put("arguments", JsonObject(emptyMap()))
            },
        )
        if (result.optionalBoolean("isError") == true) {
            val detail = (result["content"] as? JsonArray)?.firstOrNull()
                ?.let { it as? JsonObject }?.optionalString("text").orEmpty()
            val denied = detail.contains("scope", ignoreCase = true) || detail.contains("permission", ignoreCase = true)
            throw WealthfolioException(
                if (denied) WealthfolioException.Reason.AUTH else WealthfolioException.Reason.REMOTE,
            )
        }
        return result["structuredContent"] as? JsonObject
            ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
    }

    suspend fun accounts(): McpAccounts = withContext(Dispatchers.Default) {
        try {
            val init = rpc(
                "initialize",
                buildJsonObject {
                    put("protocolVersion", "2025-03-26")
                    put("capabilities", JsonObject(emptyMap()))
                    put("clientInfo", buildJsonObject {
                        put("name", "Cardfolio")
                        put("version", "0.1")
                    })
                },
            )
            val version = (init["serverInfo"] as? JsonObject)?.requiredString("version")
                ?: throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
            val accounts = tool("get_accounts")
            val accountRows = accounts["accounts"] as? JsonArray
                ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
            val truncated = accounts.optionalBoolean("truncated") ?: false
            val count = accounts.optionalDecimal("originalCount")?.intValue(true)
            if (count != null && (
                count < accountRows.size ||
                    (count > accountRows.size && !truncated) ||
                    (truncated && count == accountRows.size)
                )
            ) throw WealthfolioException(WealthfolioException.Reason.PARSE)
            val cash = (tool("get_cash_balances")["accounts"] as? JsonArray
                ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)).associate { value ->
                val entry = value as? JsonObject ?: throw IllegalArgumentException("Invalid cash account")
                entry.requiredString("accountId") to (entry["balances"] as? JsonArray
                    ?: throw IllegalArgumentException("Missing balances"))
            }
            val result = accountRows.map { value ->
                val account = value as? JsonObject ?: throw IllegalArgumentException("Invalid account")
                val id = account.requiredString("id")
                val currency = account.requiredString("currency")
                val type = account.requiredString("accountType")
                val entries = if (type in setOf("CASH", "SECURITIES", "CRYPTOCURRENCY")) {
                    cash[id]?.mapNotNull { it as? JsonObject }
                        ?.filter { it.requiredString("currency") == currency }.orEmpty()
                } else emptyList()
                val amount = entries.takeIf { it.isNotEmpty() }?.fold(BigDecimal.ZERO) { sum, item ->
                    sum + item.decimal("amount")
                }
                val label = when {
                    amount != null || type == "CASH" -> "原币现金余额"
                    type in setOf("SECURITIES", "CRYPTOCURRENCY") -> "资产市值"
                    type == "CREDIT_CARD" -> "当前欠款"
                    else -> null
                }
                RemoteAccount(id, account.requiredString("name"), currency, type, amount, label, null, null)
            }
            McpAccounts(result, truncated, version, count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: WealthfolioException) {
            throw e
        } catch (e: Exception) {
            throw WealthfolioException(WealthfolioException.Reason.PARSE, e)
        } finally {
            session?.let { current ->
                try {
                    withContext(NonCancellable) {
                        val response = http.delete(endpoint) {
                            header("Authorization", "Bearer $token")
                            header("X-WF-Profile-Id", profileId)
                            header("Mcp-Session-Id", current)
                            timeout {
                                requestTimeoutMillis = 3_000
                                socketTimeoutMillis = 3_000
                            }
                        }
                        response.call.cancel()
                    }
                } catch (_: Exception) {
                    // Session cleanup is best effort and must not replace the refresh result.
                }
            }
            session = null
            http.close()
        }
    }
}

private fun JsonObject.decimal(key: String): BigDecimal {
    val element = this[key] as? JsonPrimitive ?: throw IllegalArgumentException("Missing $key")
    return element.content.toBigDecimal()
}

private fun JsonObject.optionalDecimal(key: String): BigDecimal? =
    (this[key] as? JsonPrimitive)?.content?.toBigDecimal()
