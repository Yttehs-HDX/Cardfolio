package com.cardfolio.app.wealthfolio

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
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

class WealthfolioException(val reason: Reason, cause: Throwable? = null) : Exception(reason.message, cause) {
    enum class Reason(val message: String) {
        AUTH("认证失败或会话已过期"), NETWORK("无法连接服务器"), TIMEOUT("连接超时"), TLS("TLS 证书验证失败"),
        INCOMPATIBLE("服务器版本或接口不兼容"), PARSE("服务器返回的数据格式不受支持"), PROFILE_LOCKED("远程 Profile 解锁失败"), REMOTE("服务器无法读取账户数据")
    }
}

data class RemoteProfile(val id: String, val name: String, val locked: Boolean)
data class RemoteAccount(val id: String, val name: String, val currency: String, val type: String,
                         val value: BigDecimal?, val valueType: String?, val updatedAt: String?, val status: String?)

/** A single refresh owns its cookies and scope; they are never shared between profiles. */
class WealthfolioClient private constructor(private val base: HttpUrl, private val http: OkHttpClient) {
    companion object {
        fun create(url: String, skipCertificateVerification: Boolean = false, allowHttpForTests: Boolean = false): WealthfolioClient {
            val base = url.trim().toHttpUrlOrNull() ?: throw IllegalArgumentException("服务器地址无效")
            require((base.isHttps || (allowHttpForTests && base.host in setOf("127.0.0.1", "localhost"))) && base.username.isEmpty() && base.password.isEmpty() && base.query == null && base.fragment == null) { "请输入不含凭据的 HTTPS 服务器地址" }
            val cookies = object : CookieJar {
                private val values = mutableListOf<Cookie>()
                @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    cookies.forEach { item -> values.removeAll { it.name == item.name && it.domain == item.domain && it.path == item.path }; if (item.expiresAt > System.currentTimeMillis()) values.add(item) }
                }
                @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> = values.filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() }
            }
            val builder = OkHttpClient.Builder().cookieJar(cookies).followRedirects(false).followSslRedirects(false)
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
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

    private fun endpoint(path: String): HttpUrl {
        val b = base.newBuilder()
        path.split('/').filter { it.isNotEmpty() }.forEach(b::addPathSegment)
        return b.build()
    }
    private fun execute(path: String, body: JsonObject? = null, scope: String? = null): String {
        val builder = Request.Builder().url(endpoint(path)).header("Accept", "application/json")
        if (scope != null) builder.header("x-wf-profile-scope", scope)
        if (body == null) builder.get() else builder.post(body.toString().toRequestBody("application/json".toMediaType()))
        try {
            http.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) throw WealthfolioException(when (response.code) {
                    401, 403 -> WealthfolioException.Reason.AUTH
                    423 -> WealthfolioException.Reason.PROFILE_LOCKED
                    404, 405 -> WealthfolioException.Reason.INCOMPATIBLE
                    else -> WealthfolioException.Reason.NETWORK
                })
                val source = response.body?.source() ?: throw WealthfolioException(WealthfolioException.Reason.PARSE)
                val buffer = Buffer()
                while (buffer.size <= 2_000_000 && source.read(buffer, 2_000_001 - buffer.size) != -1L) Unit
                val bytes = buffer.readByteArray()
                if (bytes.size > 2_000_000) throw WealthfolioException(WealthfolioException.Reason.PARSE)
                return bytes.toString(Charsets.UTF_8)
            }
        } catch (e: WealthfolioException) { throw e }
        catch (e: SSLException) { throw WealthfolioException(WealthfolioException.Reason.TLS, e) }
        catch (e: SocketTimeoutException) { throw WealthfolioException(WealthfolioException.Reason.TIMEOUT, e) }
        catch (e: IOException) { throw WealthfolioException(WealthfolioException.Reason.NETWORK, e) }
    }
    private fun objectResponse(path: String, body: JsonObject? = null, scope: String? = null): JsonObject = parse { JsonParser.parseString(execute(path, body, scope)).asJsonObject }
    private fun arrayResponse(path: String, scope: String): JsonArray = parse { JsonParser.parseString(execute(path, scope = scope)).asJsonArray }
    private inline fun <T> parse(block: () -> T): T = try { block() } catch (e: WealthfolioException) { throw e } catch (e: Exception) { throw WealthfolioException(WealthfolioException.Reason.PARSE, e) }
    private fun JsonObject.required(key: String): String = get(key)?.takeUnless { it.isJsonNull }?.asString ?: throw IllegalArgumentException("Missing $key")

    suspend fun profiles(password: String): List<RemoteProfile> = withContext(Dispatchers.IO) {
        login(password)
        parse { objectResponse("api/v1/profiles/get_profile_state", JsonObject()).getAsJsonArray("profiles").map { p -> p.asJsonObject.let { RemoteProfile(it.required("id"), it.required("name"), it.get("lockEnabled")?.asBoolean ?: false) } } }
    }
    suspend fun accounts(password: String, profileId: String, profilePassword: String?): List<RemoteAccount> = withContext(Dispatchers.IO) {
        login(password)
        val body = JsonObject().apply { addProperty("profileId", profileId); if (!profilePassword.isNullOrEmpty()) addProperty("proof", profilePassword) }
        val scope = parse { objectResponse("api/v1/profiles/unlock_profile", body).required("scopeId") }
        val accounts = arrayResponse("api/v1/accounts", scope)
        val valuations = arrayResponse("api/v1/valuations/latest", scope)
        parse {
            val values = valuations.associate { it.asJsonObject.required("accountId") to it.asJsonObject }
            accounts.map { element ->
                val a = element.asJsonObject
                val id = a.required("id"); val currency = a.required("currency"); val type = a.required("accountType")
                val v = values[id]
                val usable = v != null && v.required("accountCurrency") == currency && v.required("valueStatus") == "COMPLETE"
                val field = if (type == "CASH") "cashBalance" else "totalValue"
                val amount = if (usable && type != "CREDIT_CARD") BigDecimal(v!!.required(field)) else null
                RemoteAccount(id, a.required("name"), currency, type, amount,
                    if (amount == null) null else if (type == "CASH") "现金余额" else "账户总值",
                    if (usable) v!!.required("calculatedAt") else null, v?.get("valueStatus")?.takeUnless { it.isJsonNull }?.asString)
            }
        }
    }
    private fun login(password: String) {
        val status = objectResponse("api/v1/auth/status")
        if (!parse { status.get("requiresPassword").asBoolean }) throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
        val response = objectResponse("api/v1/auth/login", JsonObject().apply { addProperty("password", password) })
        if (!parse { response.get("authenticated").asBoolean }) throw WealthfolioException(WealthfolioException.Reason.AUTH)
    }
}
