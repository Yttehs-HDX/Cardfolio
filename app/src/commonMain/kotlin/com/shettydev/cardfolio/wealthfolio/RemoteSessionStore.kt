package com.shettydev.cardfolio.wealthfolio

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate

/** One authenticated, unlocked profile scope. Reads never cross profiles. */
interface WealthfolioSession {
    /** Reads the account list and latest valuations with this session's unlocked scope. */
    suspend fun accounts(): List<RemoteAccount>

    /** Reads inclusive daily valuations once per account, concurrently, in each account currency. */
    suspend fun history(
        accountCurrencies: Map<String, String>,
        startDate: LocalDate,
        endDate: LocalDate,
    ): List<RemoteAccountHistory>
}

/**
 * Process-wide cache of [WealthfolioSession]s keyed by connection.
 *
 * Reads retry once after [WealthfolioException.Reason.AUTH] because a cached cookie or scope can
 * expire server side. No other failure is retried.
 */
internal class RemoteSessionStore(
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val opener: suspend (
        url: String,
        skipTls: Boolean,
        password: String,
        profileId: String,
        profilePassword: String?,
    ) -> WealthfolioSession = { url, skipTls, password, profileId, profilePassword ->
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
