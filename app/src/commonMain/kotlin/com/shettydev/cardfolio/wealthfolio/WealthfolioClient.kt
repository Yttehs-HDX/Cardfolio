package com.shettydev.cardfolio.wealthfolio

import io.ktor.client.plugins.timeout
import io.ktor.http.contentType
import kotlinx.coroutines.cancel
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.CardfolioResources
import com.shettydev.cardfolio.ResourceId
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.head
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class WealthfolioException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason(val messageRes: ResourceId) {
        AUTH(CardfolioResources.string.remote_reason_auth),
        NETWORK(CardfolioResources.string.remote_reason_network),
        TIMEOUT(CardfolioResources.string.remote_reason_timeout),
        TLS(CardfolioResources.string.remote_reason_tls),
        INCOMPATIBLE(CardfolioResources.string.remote_reason_incompatible),
        PROFILE_MISMATCH(CardfolioResources.string.remote_reason_profile_mismatch),
        PASSWORD_AUTH_UNAVAILABLE(CardfolioResources.string.remote_reason_password_auth_unavailable),
        PARSE(CardfolioResources.string.remote_reason_parse),
        PROFILE_LOCKED(CardfolioResources.string.remote_reason_profile_locked),
        REMOTE(CardfolioResources.string.remote_reason_remote),
    }
}

data class RemoteProfile(val id: String, val name: String, val locked: Boolean)
data class RemoteAccount(
    val id: String,
    val name: String,
    val currency: String,
    val type: String,
    val value: BigDecimal?,
    val valueType: String?,
    val updatedAt: String?,
    val status: String?,
)

/** A single refresh owns its cookies and scope; they are never shared between profiles. */
class WealthfolioClient private constructor(
    private val base: URLBuilder,
    private val http: io.ktor.client.HttpClient,
) {
    companion object {
        fun create(
            url: String,
            skipCertificateVerification: Boolean = false,
            allowHttpForTests: Boolean = false,
            readTimeoutMillis: Long = 20_000,
        ): WealthfolioClient = WealthfolioClient(
            validatedRemoteUrl(url, allowHttpForTests).restBaseUrl(),
            configuredRemoteHttpClient(skipCertificateVerification, allowHttpForTests, readTimeoutMillis),
        )
    }

    /** Cheap launch-time probe: any HTTP response means the server is reachable. */
    suspend fun reachable(timeoutMillis: Long = 4_000): Boolean = withContext(Dispatchers.Default) {
        val response = try {
            http.head(base.buildString()) {
                header(HttpHeaders.Accept, "application/json")
                timeout { requestTimeoutMillis = timeoutMillis }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withContext false
        }
        response.call.cancel()
        true
    }

    private fun endpoint(path: String): URLBuilder = URLBuilder(base).apply {
        appendPathSegments(path.split('/').filter { it.isNotEmpty() })
    }

    private suspend fun execute(
        path: String,
        body: JsonObject? = null,
        scope: String? = null,
        query: List<Pair<String, String>>? = null,
    ): String = try {
        val url = endpoint(path).apply {
            query?.forEach { (name, value) -> parameters.append(name, value) }
        }.build()
        val response = if (body == null) {
            http.get(url) {
                header(HttpHeaders.Accept, "application/json")
                scope?.let { header("x-wf-profile-scope", it) }
            }
        } else {
            http.post(url) {
                header(HttpHeaders.Accept, "application/json")
                scope?.let { header("x-wf-profile-scope", it) }
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        }
        try {
            if (response.status.value !in 200..299) throw httpFailure(response.status)
            response.limitedText()
        } finally {
            response.call.cancel()
        }
    } catch (error: Exception) {
        throw mapRemoteError(error)
    }

    private suspend fun objectResponse(path: String, body: JsonObject? = null, scope: String? = null): JsonObject = parse {
        RemoteJson.parse(execute(path, body, scope)) as? JsonObject
            ?: throw IllegalArgumentException("Expected object")
    }

    private suspend fun arrayResponse(
        path: String,
        scope: String,
        query: List<Pair<String, String>>? = null,
    ): JsonArray = parse {
        RemoteJson.parse(execute(path, scope = scope, query = query)) as? JsonArray
            ?: throw IllegalArgumentException("Expected array")
    }

    private inline fun <T> parse(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: WealthfolioException) {
        throw e
    } catch (e: Exception) {
        throw WealthfolioException(WealthfolioException.Reason.PARSE, e)
    }

    suspend fun profiles(password: String): List<RemoteProfile> = withContext(Dispatchers.Default) {
        login(password)
        val response = objectResponse("api/v1/profiles/get_profile_state", JsonObject(emptyMap()))
        parse {
            val profiles = (response["profiles"] as? JsonArray
                ?: throw IllegalArgumentException("Missing profiles")).map { element ->
                val profile = element as? JsonObject ?: throw IllegalArgumentException("Invalid profile")
                RemoteProfile(
                    profile.requiredString("id"),
                    profile.requiredString("name"),
                    profile.requiredBoolean("lockEnabled"),
                )
            }
            require(profiles.map { it.id }.distinct().size == profiles.size)
            profiles
        }
    }

    suspend fun accounts(
        password: String,
        profileId: String,
        profilePassword: String?,
    ): List<RemoteAccount> = withContext(Dispatchers.Default) {
        val scope = unlockScope(password, profileId, profilePassword)
        val accounts = arrayResponse("api/v1/accounts", scope)
        val valuations = arrayResponse("api/v1/valuations/latest", scope)
        parseAccounts(accounts, valuations)
    }

    private fun parseAccounts(accounts: JsonArray, valuations: JsonArray): List<RemoteAccount> = parse {
        val accountIds = accounts.map { (it as? JsonObject)?.requiredString("id") ?: throw IllegalArgumentException("Invalid account") }
        val valuationIds = valuations.map { (it as? JsonObject)?.requiredString("accountId") ?: throw IllegalArgumentException("Invalid valuation") }
        require(accountIds.distinct().size == accountIds.size && valuationIds.distinct().size == valuationIds.size)
        val values = valuations.associate { element ->
            val valuation = element as JsonObject
            valuation.requiredString("accountId") to valuation
        }
        accounts.map { element ->
            val account = element as JsonObject
            val id = account.requiredString("id")
            val currency = account.requiredString("currency")
            val type = account.requiredString("accountType")
            val valuation = values[id]
            val status = valuation?.optionalString("valueStatus")
            val usable = valuation != null && valuation.requiredString("accountCurrency") == currency &&
                status in setOf("complete", "COMPLETE")
            // A securities account's money can sit in cash as well as in holdings. Read the same
            // totalValue field as the history curve so the card cannot disagree with itself.
            val field = when (type) {
                "CASH" -> "cashBalance"
                "SECURITIES", "CRYPTOCURRENCY" -> "totalValue"
                else -> null
            }
            // No row means an empty securities account. An incomplete row stays unknown.
            val amount = when {
                usable && field != null -> valuation!!.decimal(field)
                valuation == null && type in setOf("SECURITIES", "CRYPTOCURRENCY") -> BigDecimal.ZERO
                else -> null
            }
            val label = when (type) {
                "CASH" -> "现金余额"
                "SECURITIES", "CRYPTOCURRENCY" -> "资产总值（含现金）"
                "CREDIT_CARD" -> "当前欠款"
                else -> null
            }
            RemoteAccount(
                id,
                account.requiredString("name"),
                currency,
                type,
                amount,
                label,
                if (usable && amount != null) valuation!!.requiredString("calculatedAt") else null,
                status,
            )
        }
    }

    /** Authenticates once and unlocks [profileId]; reuse the session for many reads. */
    suspend fun openSession(
        password: String,
        profileId: String,
        profilePassword: String?,
    ): WealthfolioSession = withContext(Dispatchers.Default) {
        ScopeSession(unlockScope(password, profileId, profilePassword))
    }

    private inner class ScopeSession(private val scope: String) : WealthfolioSession {
        override suspend fun accounts(): List<RemoteAccount> = withContext(Dispatchers.Default) {
            val accounts = arrayResponse("api/v1/accounts", scope)
            val valuations = arrayResponse("api/v1/valuations/latest", scope)
            parseAccounts(accounts, valuations)
        }

        override suspend fun history(
            accountCurrencies: Map<String, String>,
            startDate: LocalDate,
            endDate: LocalDate,
        ): List<RemoteAccountHistory> = withContext(Dispatchers.Default) {
            require(endDate >= startDate) { "Invalid valuation date range" }
            require(accountCurrencies.isNotEmpty() && accountCurrencies.keys.all { it.isNotBlank() }) { "Missing account ids" }
            val ids = accountCurrencies.keys.sorted()
            coroutineScope {
                ids.map { accountId ->
                    async {
                        val rows = arrayResponse(
                            "api/v1/valuations/history",
                            scope,
                            listOf(
                                "accountId" to accountId,
                                "startDate" to startDate.toString(),
                                "endDate" to endDate.toString(),
                            ),
                        )
                        parse { RemoteHistoryParser.parse(accountId, accountCurrencies.getValue(accountId), rows) }
                    }
                }.awaitAll()
            }
        }
    }

    private suspend fun unlockScope(
        password: String,
        profileId: String,
        profilePassword: String?,
    ): String {
        login(password)
        val body = buildJsonObject {
            put("profileId", profileId)
            if (!profilePassword.isNullOrEmpty()) put("proof", profilePassword)
        }
        val session = objectResponse("api/v1/profiles/unlock_profile", body)
        return parse {
            if (session.requiredString("profileId") != profileId) {
                throw WealthfolioException(WealthfolioException.Reason.PROFILE_MISMATCH)
            }
            session.requiredString("scopeId").also { require(it.isNotBlank()) }
        }
    }

    private suspend fun login(password: String) {
        val status = objectResponse("api/v1/auth/status")
        val requiresPassword = parse { status.requiredBoolean("requiresPassword") }
        if (!requiresPassword) throw WealthfolioException(WealthfolioException.Reason.PASSWORD_AUTH_UNAVAILABLE)
        val response = objectResponse(
            "api/v1/auth/login",
            buildJsonObject { put("password", password) },
        )
        if (!parse { response.requiredBoolean("authenticated") }) {
            throw WealthfolioException(WealthfolioException.Reason.AUTH)
        }
    }
}

private fun JsonObject.decimal(key: String): BigDecimal {
    val element = this[key] as? JsonPrimitive ?: throw IllegalArgumentException("Missing $key")
    return try {
        element.content.toBigDecimal()
    } catch (e: NumberFormatException) {
        throw IllegalArgumentException("Invalid $key", e)
    }
}
