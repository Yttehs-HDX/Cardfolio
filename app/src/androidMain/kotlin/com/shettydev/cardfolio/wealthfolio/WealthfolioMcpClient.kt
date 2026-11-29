package com.shettydev.cardfolio.wealthfolio

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.shettydev.cardfolio.R
import com.shettydev.cardfolio.wealthfolio.RemoteInputException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.IOException
import java.math.BigDecimal
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.X509TrustManager

data class McpAccounts(val accounts: List<RemoteAccount>, val truncated: Boolean, val serverVersion: String, val originalCount: Int? = null)
fun McpAccounts.asAccountPage(): AccountPage<RemoteAccount> = AccountPage(accounts, null, !truncated, originalCount)

/** One client per refresh and per remote profile. Only read-only tools are invoked. */
class WealthfolioMcpClient(url: String, private val profileId: String, private val token: String,
                          skipCertificateVerification: Boolean = false, allowHttpForTests: Boolean = false,
                          readTimeoutMillis: Long = 30_000) {
    private val endpoint = (url.trim().toHttpUrlOrNull() ?: throw RemoteInputException(R.string.remote_error_server_url)).let {
        if (!((it.isHttps || (allowHttpForTests && it.host in setOf("127.0.0.1", "localhost"))) && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null)) {
            throw RemoteInputException(R.string.remote_error_https)
        }
        if (it.pathSegments.lastOrNull { s -> s.isNotEmpty() } == "mcp") it else it.newBuilder().addPathSegment("mcp").build()
    }
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).connectTimeout(10, TimeUnit.SECONDS).readTimeout(readTimeoutMillis, TimeUnit.MILLISECONDS).apply {
        if (skipCertificateVerification) {
            val trust = object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            }
            val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
            sslSocketFactory(context.socketFactory, trust).hostnameVerifier { host, _ -> host == endpoint.host }
        }
    }.build()
    @Volatile private var session: String? = null
    private var id = 0

    private suspend fun rpc(method: String, params: JsonObject): JsonObject {
        val body = JsonObject().apply { addProperty("jsonrpc", "2.0"); addProperty("id", ++id); addProperty("method", method); add("params", params) }
        val request = Request.Builder().url(endpoint).header("Authorization", "Bearer $token")
            .header("X-WF-Profile-Id", profileId).header("Accept", "application/json, text/event-stream")
            .apply { session?.let { header("Mcp-Session-Id", it) } }
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    val mapped = when (e) {
                        is SSLException -> WealthfolioException(WealthfolioException.Reason.TLS, e)
                        is SocketTimeoutException -> WealthfolioException(WealthfolioException.Reason.TIMEOUT, e)
                        else -> WealthfolioException(WealthfolioException.Reason.NETWORK, e)
                    }
                    continuation.resumeWith(Result.failure(mapped))
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use {
                if (!response.isSuccessful) throw WealthfolioException(when (response.code) {
                    401, 403 -> WealthfolioException.Reason.AUTH
                    404, 405 -> WealthfolioException.Reason.INCOMPATIBLE
                    else -> WealthfolioException.Reason.NETWORK
                })
                if (method == "initialize") session = response.header("mcp-session-id") ?: throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
                val source = response.body?.source() ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
                val buffer = Buffer()
                while (buffer.size <= 2_000_000 && source.read(buffer, 2_000_001 - buffer.size) != -1L) Unit
                if (buffer.size > 2_000_000) throw WealthfolioException(WealthfolioException.Reason.PARSE)
                val text = buffer.readUtf8()
                val json = if (response.header("content-type")?.startsWith("text/event-stream") == true) text.lineSequence().filter { it.startsWith("data:") }.joinToString("\n") { it.removePrefix("data:").trim() } else text
                val obj = try { JsonParser.parseString(json).asJsonObject } catch (e: Exception) { throw WealthfolioException(WealthfolioException.Reason.PARSE, e) }
                if (obj.has("error")) throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
                obj.getAsJsonObject("result") ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
                    } }.recoverCatching { e -> throw when (e) {
                        is WealthfolioException -> e
                        is SSLException -> WealthfolioException(WealthfolioException.Reason.TLS, e)
                        is SocketTimeoutException -> WealthfolioException(WealthfolioException.Reason.TIMEOUT, e)
                        is IOException -> WealthfolioException(WealthfolioException.Reason.NETWORK, e)
                        else -> WealthfolioException(WealthfolioException.Reason.PARSE, e)
                    } }
                    continuation.resumeWith(result)
                }
            })
        }
    }
    private suspend fun tool(name: String): JsonObject {
        require(name == "get_accounts" || name == "get_cash_balances")
        val result = rpc("tools/call", JsonObject().apply { addProperty("name", name); add("arguments", JsonObject()) })
        if (result.get("isError")?.asBoolean == true) {
            val detail = result.getAsJsonArray("content")?.firstOrNull()?.asJsonObject?.get("text")?.asString.orEmpty()
            val denied = detail.contains("scope", ignoreCase = true) || detail.contains("permission", ignoreCase = true)
            throw WealthfolioException(if (denied) WealthfolioException.Reason.AUTH else WealthfolioException.Reason.REMOTE)
        }
        return result.getAsJsonObject("structuredContent") ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
    }
    suspend fun accounts(): McpAccounts = withContext(Dispatchers.IO) {
        try {
            val init = rpc("initialize", JsonObject().apply {
                addProperty("protocolVersion", "2025-03-26"); add("capabilities", JsonObject()); add("clientInfo", JsonObject().apply { addProperty("name", "Cardfolio"); addProperty("version", "0.1") })
            })
            val version = init.getAsJsonObject("serverInfo")?.get("version")?.asString ?: throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
            val accounts = tool("get_accounts")
            val accountRows = accounts.getAsJsonArray("accounts")
            val truncatedField = accounts.get("truncated")?.takeUnless { it.isJsonNull }
            if (truncatedField != null && (!truncatedField.isJsonPrimitive || !truncatedField.asJsonPrimitive.isBoolean)) throw WealthfolioException(WealthfolioException.Reason.PARSE)
            val truncated = truncatedField?.asBoolean ?: false
            val count = accounts.get("originalCount")?.takeUnless { it.isJsonNull }?.let { BigDecimal(it.asString).intValueExact() }
            if (count != null && (count < accountRows.size() || (count > accountRows.size() && !truncated) || (truncated && count == accountRows.size()))) throw WealthfolioException(WealthfolioException.Reason.PARSE)
            val cash = tool("get_cash_balances").getAsJsonArray("accounts").associate { value ->
                val entry = value.asJsonObject
                entry.get("accountId").asString to entry.getAsJsonArray("balances")
            }
            val result = accountRows.map { value ->
                val a = value.asJsonObject
                val id = a.get("id").asString; val currency = a.get("currency").asString
                val type = a.get("accountType").asString
                val entries = if (type in setOf("CASH", "SECURITIES", "CRYPTOCURRENCY")) cash[id]?.map { it.asJsonObject }?.filter { it.get("currency").asString == currency }.orEmpty() else emptyList()
                val amount = entries.takeIf { it.isNotEmpty() }?.fold(BigDecimal.ZERO) { sum, item -> sum + BigDecimal(item.get("amount").asString) }
                val label = when { amount != null || type == "CASH" -> "原币现金余额"; type in setOf("SECURITIES", "CRYPTOCURRENCY") -> "资产市值"; type == "CREDIT_CARD" -> "当前欠款"; else -> null }
                RemoteAccount(id, a.get("name").asString, currency, type, amount, label, null, null)
            }
            McpAccounts(result, truncated, version, count)
        } catch (e: CancellationException) { throw e } catch (e: WealthfolioException) { throw e } catch (e: Exception) { throw WealthfolioException(WealthfolioException.Reason.PARSE, e) }
        finally {
            session?.let { current ->
                val request = Request.Builder().url(endpoint).header("Authorization", "Bearer $token").header("X-WF-Profile-Id", profileId).header("Mcp-Session-Id", current).delete().build()
                try { http.newCall(request).apply { timeout().timeout(3, TimeUnit.SECONDS) }.execute().close() } catch (_: IOException) { }
            }
            session = null
        }
    }
}
