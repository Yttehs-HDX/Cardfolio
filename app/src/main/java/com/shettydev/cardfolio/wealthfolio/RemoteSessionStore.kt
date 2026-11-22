package com.shettydev.cardfolio.wealthfolio

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * One authenticated, unlocked profile scope. Reads that share a profile reuse one instance instead
 * of logging in and unlocking again; a session never crosses profiles.
 */
interface WealthfolioSession {
    /** Reads the account list and latest valuations with this session's unlocked scope. */
    suspend fun accounts(): List<RemoteAccount>

    /**
     * Reads `GET /api/v1/valuations/history` once per account, concurrently. `startDate` and
     * `endDate` are inclusive; each row is that account's stored daily valuation in its own
     * currency. [accountCurrencies] supplies the cached currency for an account with no rows.
     */
    suspend fun history(
        accountCurrencies: Map<String, String>,
        startDate: LocalDate,
        endDate: LocalDate,
    ): List<RemoteAccountHistory>
}

/**
 * Process-wide cache of [WealthfolioSession]s keyed by connection.
 *
 * [accounts] and [history] retry once after an [WealthfolioException.Reason.AUTH] failure because
 * a cached cookie or scope can expire server side. No other failure is retried.
 */
internal class RemoteSessionStore(
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
    private val now: () -> Long = System::currentTimeMillis,
    private val opener: suspend (url: String, skipTls: Boolean, password: String, profileId: String, profilePassword: String?) -> WealthfolioSession =
        { url, skipTls, password, profileId, profilePassword ->
            WealthfolioClient.create(url, skipTls).openSession(password, profileId, profilePassword)
        },
) {
    private class Entry(val session: WealthfolioSession, val openedAt: Long)

    private val mutex = Mutex()
    private val sessions = HashMap<String, Entry>()

    /** Returns the live session for [connectionId], opening one when absent or expired. */
    suspend fun session(
        connectionId: String,
        url: String,
        skipTls: Boolean,
        password: String,
        profileId: String,
        profilePassword: String?,
    ): WealthfolioSession = mutex.withLock {
        val cached = sessions[connectionId]
        if (cached != null && now() - cached.openedAt < ttlMillis) return@withLock cached.session
        val opened = opener(url, skipTls, password, profileId, profilePassword)
        sessions[connectionId] = Entry(opened, now())
        return@withLock opened
    }

    suspend fun accounts(
        connectionId: String,
        url: String,
        skipTls: Boolean,
        password: String,
        profileId: String,
        profilePassword: String?,
    ): List<RemoteAccount> {
        val current = session(connectionId, url, skipTls, password, profileId, profilePassword)
        try {
            return current.accounts()
        } catch (e: WealthfolioException) {
            if (e.reason != WealthfolioException.Reason.AUTH) throw e
        }
        invalidate(connectionId)
        return session(connectionId, url, skipTls, password, profileId, profilePassword).accounts()
    }

    suspend fun history(
        connectionId: String,
        url: String,
        skipTls: Boolean,
        password: String,
        profileId: String,
        profilePassword: String?,
        accountCurrencies: Map<String, String>,
        startDate: LocalDate,
        endDate: LocalDate,
    ): List<RemoteAccountHistory> {
        val current = session(connectionId, url, skipTls, password, profileId, profilePassword)
        try {
            return current.history(accountCurrencies, startDate, endDate)
        } catch (e: WealthfolioException) {
            if (e.reason != WealthfolioException.Reason.AUTH) throw e
        }
        invalidate(connectionId)
        return session(connectionId, url, skipTls, password, profileId, profilePassword)
            .history(accountCurrencies, startDate, endDate)
    }

    suspend fun invalidate(connectionId: String) {
        mutex.withLock { sessions.remove(connectionId) }
    }

    suspend fun invalidateAll() {
        mutex.withLock { sessions.clear() }
    }

    companion object {
        const val DEFAULT_TTL_MILLIS = 10 * 60_000L

        val shared = RemoteSessionStore()
    }
}
