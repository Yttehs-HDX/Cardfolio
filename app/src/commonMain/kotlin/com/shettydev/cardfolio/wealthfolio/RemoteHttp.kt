package com.shettydev.cardfolio.wealthfolio

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.InternalAPI
import io.ktor.utils.io.errors.IOException
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val REMOTE_RESPONSE_LIMIT = 2_000_000

internal fun configuredRemoteHttpClient(
    skipCertificateVerification: Boolean,
    allowHttpForTests: Boolean,
    readTimeoutMillis: Long,
    callTimeoutMillis: Long? = null,
): HttpClient = platformHttpClient(skipCertificateVerification, allowHttpForTests).config {
    followRedirects = false
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = callTimeoutMillis
        socketTimeoutMillis = readTimeoutMillis
    }
    install(HttpCookies) { storage = RemoteCookieStorage() }
}

@OptIn(InternalAPI::class)
internal suspend fun io.ktor.client.statement.HttpResponse.limitedText(maxBytes: Int = REMOTE_RESPONSE_LIMIT): String {
    val declaredLength = headers[HttpHeaders.ContentLength]?.toLongOrNull()
    if (declaredLength != null && declaredLength > maxBytes) {
        throw IllegalArgumentException("Remote response too large")
    }
    val channel = bodyAsChannel()
    val bytes = channel.readBuffer(maxBytes + 1).readByteArray()
    if (bytes.size > maxBytes) throw IllegalArgumentException("Remote response too large")
    channel.closedCause?.let { throw it }
    return bytes.decodeToString()
}

internal fun Throwable.isTimeout(): Boolean = generateSequence(this as Throwable?) { it.cause }.any {
    val name = it::class.simpleName.orEmpty()
    name == "HttpRequestTimeoutException" || name == "ConnectTimeoutException" || name == "SocketTimeoutException" ||
        (name.contains("NSError", ignoreCase = true) && it.message.orEmpty().contains("timed out", ignoreCase = true))
}

internal fun mapRemoteError(error: Throwable): Throwable {
    if (error is CancellationException) throw error
    if (error is WealthfolioException) return error
    if (error.isTimeout()) return WealthfolioException(WealthfolioException.Reason.TIMEOUT, error)
    val tls = generateSequence(error as Throwable?) { it.cause }.any {
        val name = it::class.simpleName.orEmpty()
        val detail = "${it::class.simpleName} ${it.message}"
        val transportError = it is IOException || name.contains("NSError", ignoreCase = true)
        transportError && (
            name.contains("SSL", ignoreCase = true) || name.contains("Certificate", ignoreCase = true) ||
                name.contains("TLS", ignoreCase = true) || detail.contains("certificate", ignoreCase = true) ||
                detail.contains("secure connection", ignoreCase = true) || detail.contains("SSL error", ignoreCase = true)
            )
    }
    if (tls) return WealthfolioException(WealthfolioException.Reason.TLS, error)
    if (error is IOException || generateSequence(error as Throwable?) { it.cause }.any { it::class.simpleName.orEmpty().contains("NSError", ignoreCase = true) }) {
        return WealthfolioException(WealthfolioException.Reason.NETWORK, error)
    }
    return WealthfolioException(WealthfolioException.Reason.PARSE, error)
}

internal fun httpFailure(status: io.ktor.http.HttpStatusCode, mapLockedProfile: Boolean = true): WealthfolioException =
    WealthfolioException(
        when (status.value) {
            401, 403 -> WealthfolioException.Reason.AUTH
            423 -> if (mapLockedProfile) WealthfolioException.Reason.PROFILE_LOCKED else WealthfolioException.Reason.NETWORK
            404, 405 -> WealthfolioException.Reason.INCOMPATIBLE
            else -> WealthfolioException.Reason.NETWORK
        },
    )

internal fun JsonObject.requiredString(key: String): String =
    (this[key] as? JsonPrimitive)?.content ?: throw IllegalArgumentException("Missing $key")

internal fun JsonObject.optionalString(key: String): String? =
    (this[key] as? JsonPrimitive)?.content

internal fun JsonObject.requiredBoolean(key: String): Boolean =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString && it.content in setOf("true", "false") }?.content?.toBooleanStrict()
        ?: throw IllegalArgumentException("Missing $key")

internal fun JsonObject.optionalBoolean(key: String): Boolean? {
    val element = this[key] ?: return null
    if (element === kotlinx.serialization.json.JsonNull) return null
    return requiredBoolean(key)
}
