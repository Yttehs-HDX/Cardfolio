package com.shettydev.cardfolio.wealthfolio

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import kotlinx.coroutines.CompletableDeferred
import org.junit.Test

class RemoteSessionStoreTest {
    private val startDate = LocalDate(2026, 1, 1)
    private val endDate = LocalDate(2026, 1, 2)
    private val currencies = mapOf("a" to "USD")

    private class FakeSession(
        private val accountsAnswer: () -> List<RemoteAccount> = { emptyList() },
        private val answer: (Int) -> List<RemoteAccountHistory>,
    ) : WealthfolioSession {
        var calls = 0
            private set

        override suspend fun history(
            accountCurrencies: Map<String, String>,
            startDate: LocalDate,
            endDate: LocalDate,
        ): List<RemoteAccountHistory> {
            calls++
            return answer(calls)
        }

        override suspend fun accounts(): List<RemoteAccount> = accountsAnswer()
    }

    private fun history(accountId: String) = RemoteAccountHistory(accountId, "USD", emptyList())

    private suspend fun RemoteSessionStore.openFor(connectionId: String) =
        session(connectionId, "https://example.invalid", false, "password", "profile", null)

    private suspend fun RemoteSessionStore.historyFor(connectionId: String) =
        history(connectionId, "https://example.invalid", false, "password", "profile", null, currencies, startDate, endDate)

    private suspend fun RemoteSessionStore.accountsFor(connectionId: String) =
        accounts(connectionId, "https://example.invalid", false, "password", "profile", null)

    @Test fun concurrentCallersOpenExactlyOneSession() = runBlocking {
        var opens = 0
        val entering = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val store = RemoteSessionStore(opener = { _, _, _, _, _ ->
            opens++
            entering.complete(Unit)
            gate.await()
            FakeSession { emptyList() }
        })

        val callers = (1..8).map { async(Dispatchers.Default) { store.openFor("c") } }
        entering.await()
        gate.complete(Unit)

        val opened = callers.awaitAll()
        assertEquals(1, opens)
        opened.forEach { assertSame(opened.first(), it) }
    }

    @Test fun cachedSessionExpiresAfterTtl() = runBlocking {
        var clock = 0L
        var opens = 0
        val store = RemoteSessionStore(ttlMillis = 100, now = { clock }, opener = { _, _, _, _, _ ->
            opens++
            FakeSession { emptyList() }
        })

        val first = store.openFor("c")
        clock = 99
        assertSame(first, store.openFor("c"))
        clock = 100
        assertNotSame(first, store.openFor("c"))
        assertEquals(2, opens)
    }

    @Test fun invalidationDropsTheNamedConnectionOnly() = runBlocking {
        var opens = 0
        val store = RemoteSessionStore(opener = { _, _, _, _, _ ->
            opens++
            FakeSession { emptyList() }
        })

        val first = store.openFor("a")
        val other = store.openFor("b")
        assertSame(first, store.openFor("a"))

        store.invalidate("a")
        assertNotSame(first, store.openFor("a"))
        assertSame(other, store.openFor("b"))

        store.invalidateAll()
        assertNotSame(other, store.openFor("b"))
        assertEquals(4, opens)
    }

    @Test fun authFailureReopensTheSessionAndRetriesOnce() = runBlocking {
        var opens = 0
        var historyCalls = 0
        val store = RemoteSessionStore(opener = { _, _, _, _, _ ->
            opens++
            FakeSession {
                historyCalls++
                if (historyCalls == 1) throw WealthfolioException(WealthfolioException.Reason.AUTH)
                listOf(history("a"))
            }
        })

        assertEquals(listOf("a"), store.historyFor("c").map { it.accountId })
        assertEquals(2, opens)
        assertEquals(2, historyCalls)

        store.historyFor("c")
        assertEquals(2, opens)
        assertEquals(3, historyCalls)
    }

    @Test fun accountsAuthFailureReopensTheSessionAndRetriesOnce() = runBlocking {
        var opens = 0
        var accountCalls = 0
        val store = RemoteSessionStore(opener = { _, _, _, _, _ ->
            opens++
            FakeSession(accountsAnswer = {
                accountCalls++
                if (accountCalls == 1) throw WealthfolioException(WealthfolioException.Reason.AUTH)
                listOf(RemoteAccount("a", "A", "USD", "CASH", BigDecimal.ONE, "现金余额", null, "complete"))
            }) { emptyList() }
        })

        assertEquals(listOf("a"), store.accountsFor("c").map { it.id })
        assertEquals(2, opens)
        assertEquals(2, accountCalls)

        store.accountsFor("c")
        assertEquals(2, opens)
        assertEquals(3, accountCalls)
    }

    @Test fun networkFailureIsNotRetried() = runBlocking {
        var opens = 0
        var historyCalls = 0
        val store = RemoteSessionStore(opener = { _, _, _, _, _ ->
            opens++
            FakeSession {
                historyCalls++
                throw WealthfolioException(WealthfolioException.Reason.NETWORK)
            }
        })

        repeat(2) {
            try {
                store.historyFor("c")
                fail("expected failure")
            } catch (e: WealthfolioException) {
                assertEquals(WealthfolioException.Reason.NETWORK, e.reason)
            }
        }
        assertEquals(1, opens)
        assertEquals(2, historyCalls)
    }
}
