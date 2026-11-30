package com.shettydev.cardfolio.wealthfolio

import io.ktor.client.plugins.cookies.CookiesStorage
import io.ktor.client.plugins.cookies.matches
import io.ktor.http.Cookie
import io.ktor.http.Url
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Per-client cookie storage with the same name, domain, and path replacement key as OkHttp. */
internal class RemoteCookieStorage : CookiesStorage {
    private data class Stored(val cookie: Cookie, val expiresAt: Long?, val hostOnly: Boolean)

    private val mutex = Mutex()
    private val values = mutableListOf<Stored>()

    override suspend fun get(requestUrl: Url): List<Cookie> = mutex.withLock {
        val now = getTimeMillis()
        values.removeAll { it.expiresAt?.let { expiry -> expiry <= now } == true }
        values.filter { it.cookie.matches(requestUrl) && (!it.hostOnly || it.cookie.domain.equals(requestUrl.host, ignoreCase = true)) }.map { it.cookie }
    }

    override suspend fun addCookie(requestUrl: Url, cookie: Cookie) {
        val hostOnly = cookie.domain.isNullOrBlank()
        val filled = cookie.copy(
            domain = cookie.domain?.trimStart('.')?.lowercase() ?: requestUrl.host.lowercase(),
            path = cookie.path?.takeIf { it.startsWith("/") } ?: defaultPath(requestUrl.encodedPath),
        )
        val now = getTimeMillis()
        val expiresAt = filled.maxAge?.let { now + it * 1000L } ?: filled.expires?.timestamp
        mutex.withLock {
            values.removeAll { it.cookie.name == filled.name && it.cookie.domain == filled.domain && it.cookie.path == filled.path }
            if (expiresAt == null || expiresAt > now) values.add(Stored(filled, expiresAt, hostOnly))
        }
    }

    override fun close() = Unit
}

private fun defaultPath(requestPath: String): String {
    if (requestPath.isEmpty() || !requestPath.startsWith('/') || requestPath.lastIndexOf('/') <= 0) return "/"
    return requestPath.substring(0, requestPath.lastIndexOf('/'))
}
