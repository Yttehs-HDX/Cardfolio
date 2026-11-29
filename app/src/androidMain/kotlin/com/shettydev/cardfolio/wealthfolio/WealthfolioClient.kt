package com.shettydev.cardfolio.wealthfolio

import androidx.annotation.StringRes
import com.shettydev.cardfolio.R
import com.shettydev.cardfolio.wealthfolio.RemoteInputException
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.IOException
import java.math.BigDecimal
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.X509TrustManager

class WealthfolioException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason(@StringRes val messageRes: Int) {
        AUTH(R.string.remote_reason_auth),
        NETWORK(R.string.remote_reason_network),
        TIMEOUT(R.string.remote_reason_timeout),
        TLS(R.string.remote_reason_tls),
        INCOMPATIBLE(R.string.remote_reason_incompatible),
        PROFILE_MISMATCH(R.string.remote_reason_profile_mismatch),
        PASSWORD_AUTH_UNAVAILABLE(R.string.remote_reason_password_auth_unavailable),
        PARSE(R.string.remote_reason_parse),
        PROFILE_LOCKED(R.string.remote_reason_profile_locked),
        REMOTE(R.string.remote_reason_remote)
    }
}

data class RemoteProfile(val id: String, val name: String, val locked: Boolean)
data class RemoteAccount(val id: String, val name: String, val currency: String, val type: String,
                         val value: BigDecimal?, val valueType: String?, val updatedAt: String?, val status: String?)

/** A single refresh owns its cookies and scope; they are never shared between profiles. */
class WealthfolioClient private constructor(private val base: HttpUrl, private val http: OkHttpClient) {
    companion object {
        fun create(url: String, skipCertificateVerification: Boolean = false, allowHttpForTests: Boolean = false, readTimeoutMillis: Long = 20_000): WealthfolioClient {
            val input = url.trim().toHttpUrlOrNull() ?: throw RemoteInputException(R.string.remote_error_server_url)
            if (!((input.isHttps || (allowHttpForTests && input.host in setOf("127.0.0.1", "localhost"))) && input.username.isEmpty() && input.password.isEmpty() && input.query == null && input.fragment == null)) {
                throw RemoteInputException(R.string.remote_error_https)
            }
            val lastPath = input.encodedPathSegments.indexOfLast { it.isNotEmpty() }
            val base = if (lastPath >= 0 && input.pathSegments[lastPath] == "mcp") {
                input.newBuilder().encodedPath("/").apply { input.encodedPathSegments.take(lastPath).forEach(::addEncodedPathSegment) }.build()
            } else input
            val cookies = object : CookieJar {
                private val values = mutableListOf<Cookie>()
                @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    cookies.forEach { item -> values.removeAll { it.name == item.name && it.domain == item.domain && it.path == item.path }; if (item.expiresAt > System.currentTimeMillis()) values.add(item) }
                }
                @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> = values.filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() }
            }
            val builder = OkHttpClient.Builder().cookieJar(cookies).followRedirects(false).followSslRedirects(false)
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(readTimeoutMillis, TimeUnit.MILLISECONDS)
            if (skipCertificateVerification) {
                val trust = object : X509TrustManager {
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                }
                val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
                builder.sslSocketFactory(context.socketFactory, trust).hostnameVerifier { hostname, _ -> hostname == base.host }
            }
            return WealthfolioClient(base, builder.build())
        }
    }

    /** Cheap launch-time probe: any HTTP response means the server is reachable. */
    suspend fun reachable(timeoutMillis: Long = 4_000): Boolean = withContext(Dispatchers.IO) {
        val client = http.newBuilder().callTimeout(timeoutMillis, TimeUnit.MILLISECONDS).build()
        runCatching {
            client.newCall(Request.Builder().url(base).head().build()).execute().use { true }
        }.getOrDefault(false)
    }

    private fun endpoint(path: String): HttpUrl {
        val b = base.newBuilder()
        path.split('/').filter { it.isNotEmpty() }.forEach(b::addPathSegment)
        return b.build()
    }
    private suspend fun execute(
        path: String,
        body: JsonObject? = null,
        scope: String? = null,
        query: List<Pair<String, String>>? = null,
    ): String {
        val url = endpoint(path).newBuilder().apply {
            query?.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        if (scope != null) builder.header("x-wf-profile-scope", scope)
        if (body == null) builder.get() else builder.post(body.toString().toRequestBody("application/json".toMediaType()))
        return suspendCancellableCoroutine { continuation ->
            val call = http.newCall(builder.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWith(Result.failure(mapError(e)))
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        Result.success(response.use {
                            if (!it.isSuccessful) throw WealthfolioException(when (it.code) {
                                401, 403 -> WealthfolioException.Reason.AUTH
                                423 -> WealthfolioException.Reason.PROFILE_LOCKED
                                404, 405 -> WealthfolioException.Reason.INCOMPATIBLE
                                else -> WealthfolioException.Reason.NETWORK
                            })
                            val source = it.body?.source() ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
                            val buffer = Buffer()
                            while (buffer.size <= 2_000_000 && source.read(buffer, 2_000_001 - buffer.size) != -1L) Unit
                            if (buffer.size > 2_000_000) throw WealthfolioException(WealthfolioException.Reason.PARSE)
                            buffer.readUtf8()
                        })
                    } catch (e: Exception) { Result.failure(mapError(e)) }
                    continuation.resumeWith(result)
                }
            })
        }
    }
    private fun mapError(e: Exception): Exception = when (e) {
        is WealthfolioException -> e
        is SSLException -> WealthfolioException(WealthfolioException.Reason.TLS, e)
        is SocketTimeoutException -> WealthfolioException(WealthfolioException.Reason.TIMEOUT, e)
        is IOException -> WealthfolioException(WealthfolioException.Reason.NETWORK, e)
        else -> WealthfolioException(WealthfolioException.Reason.PARSE, e)
    }
    private suspend fun objectResponse(path: String, body: JsonObject? = null, scope: String? = null): JsonObject {
        val text = execute(path, body, scope)
        return parse { JsonParser.parseString(text).asJsonObject }
    }
    private suspend fun arrayResponse(
        path: String,
        scope: String,
        query: List<Pair<String, String>>? = null,
    ): JsonArray {
        val text = execute(path, scope = scope, query = query)
        return parse { JsonParser.parseString(text).asJsonArray }
    }
    private inline fun <T> parse(block: () -> T): T = try { block() } catch (e: CancellationException) { throw e } catch (e: WealthfolioException) { throw e } catch (e: Exception) { throw WealthfolioException(WealthfolioException.Reason.PARSE, e) }
    private fun JsonObject.required(key: String): String = get(key)?.takeUnless { it.isJsonNull }?.asString ?: throw IllegalArgumentException("Missing $key")

    suspend fun profiles(password: String): List<RemoteProfile> = withContext(Dispatchers.IO) {
        login(password)
        val response = objectResponse("api/v1/profiles/get_profile_state", JsonObject())
        parse {
            val profiles = response.getAsJsonArray("profiles").map { p ->
                p.asJsonObject.let {
                    val locked = it.get("lockEnabled") ?: throw IllegalArgumentException("Missing lockEnabled")
                    require(locked.isJsonPrimitive && locked.asJsonPrimitive.isBoolean)
                    RemoteProfile(it.required("id"), it.required("name"), locked.asBoolean)
                }
            }
            require(profiles.map { it.id }.distinct().size == profiles.size)
            profiles
        }
    }
    suspend fun accounts(password: String, profileId: String, profilePassword: String?): List<RemoteAccount> = withContext(Dispatchers.IO) {
        val scope = unlockScope(password, profileId, profilePassword)
        val accounts = arrayResponse("api/v1/accounts", scope)
        val valuations = arrayResponse("api/v1/valuations/latest", scope)
        parseAccounts(accounts, valuations)
    }
    private fun parseAccounts(accounts: JsonArray, valuations: JsonArray): List<RemoteAccount> = parse {
        val accountIds = accounts.map { it.asJsonObject.required("id") }
        val valuationIds = valuations.map { it.asJsonObject.required("accountId") }
        require(accountIds.distinct().size == accountIds.size && valuationIds.distinct().size == valuationIds.size)
        val values = valuations.associate { it.asJsonObject.required("accountId") to it.asJsonObject }
        accounts.map { element ->
            val a = element.asJsonObject
            val id = a.required("id"); val currency = a.required("currency"); val type = a.required("accountType")
            val v = values[id]
            val status = v?.get("valueStatus")?.takeUnless { it.isJsonNull }?.asString
            val usable = v != null && v.required("accountCurrency") == currency && status in setOf("complete", "COMPLETE")
            // A securities account's money can sit in cash as well as in holdings: 腾达's HKD
            // account reports investmentMarketValue 0.0 while totalValue carries the real balance.
            // Read the same field the history curve uses (totalValue) so the face and the back of
            // the card can never disagree about one account.
            val field = when (type) { "CASH" -> "cashBalance"; "SECURITIES", "CRYPTOCURRENCY" -> "totalValue"; else -> null }
            // /valuations/latest omits an account that holds nothing, so no row means zero for a
            // securities account: there is no position to price. A row that exists but is not
            // complete stays unknown instead, because upstream knows about holdings it could not
            // price and a zero would hide that.
            val amount = when {
                usable && field != null -> BigDecimal(v!!.required(field))
                v == null && type in setOf("SECURITIES", "CRYPTOCURRENCY") -> BigDecimal.ZERO
                else -> null
            }
            val label = when (type) { "CASH" -> "现金余额"; "SECURITIES", "CRYPTOCURRENCY" -> "资产总值（含现金）"; "CREDIT_CARD" -> "当前欠款"; else -> null }
            RemoteAccount(id, a.required("name"), currency, type, amount,
                label, if (usable && amount != null) v!!.required("calculatedAt") else null, status)
        }
    }
    /** Authenticates once and unlocks [profileId]; reuse the session for many reads. */
    suspend fun openSession(password: String, profileId: String, profilePassword: String?): WealthfolioSession = withContext(Dispatchers.IO) {
        ScopeSession(unlockScope(password, profileId, profilePassword))
    }

    private inner class ScopeSession(private val scope: String) : WealthfolioSession {
        override suspend fun accounts(): List<RemoteAccount> = withContext(Dispatchers.IO) {
            val accounts = arrayResponse("api/v1/accounts", scope)
            val valuations = arrayResponse("api/v1/valuations/latest", scope)
            parseAccounts(accounts, valuations)
        }

        override suspend fun history(
            accountCurrencies: Map<String, String>,
            startDate: LocalDate,
            endDate: LocalDate,
        ): List<RemoteAccountHistory> = withContext(Dispatchers.IO) {
            require(!endDate.isBefore(startDate)) { "Invalid valuation date range" }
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

    private suspend fun unlockScope(password: String, profileId: String, profilePassword: String?): String {
        login(password)
        val body = JsonObject().apply { addProperty("profileId", profileId); if (!profilePassword.isNullOrEmpty()) addProperty("proof", profilePassword) }
        val session = objectResponse("api/v1/profiles/unlock_profile", body)
        return parse {
            if (session.required("profileId") != profileId) throw WealthfolioException(WealthfolioException.Reason.PROFILE_MISMATCH)
            session.required("scopeId").also { require(it.isNotBlank()) }
        }
    }
    private suspend fun login(password: String) {
        val status = objectResponse("api/v1/auth/status")
        val requiresPassword = parse { status.get("requiresPassword").also { require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean) }.asBoolean }
        if (!requiresPassword) throw WealthfolioException(WealthfolioException.Reason.PASSWORD_AUTH_UNAVAILABLE)
        val response = objectResponse("api/v1/auth/login", JsonObject().apply { addProperty("password", password) })
        if (!parse { response.get("authenticated").asBoolean }) throw WealthfolioException(WealthfolioException.Reason.AUTH)
    }
}
