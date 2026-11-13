package com.shettydev.cardfolio.wealthfolio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class AccountPagingTest {
    @Test fun pageCountsFromEmptyThroughThreePages() = runBlocking {
        for (size in listOf(0, 1, 50, 51, 120)) {
            val pager = AccountPager<Int, Int>({ it }, { cursor ->
                val start = cursor?.toInt() ?: 0
                val end = (start + 50).coerceAtMost(size)
                AccountPage((start until end).toList(), if (end < size) end.toString() else null, end == size, size)
            })
            while (pager.state.value.canLoadMore) pager.loadNext()
            assertEquals((0 until size).toList(), pager.state.value.accounts)
            assertTrue(pager.state.value.isComplete)
            assertFalse(pager.state.value.isIncomplete)
            assertEquals(size, pager.state.value.originalCount)
        }
    }

    @Test fun legacyTruncationRetainsCachedAccountsWithoutInventingAnotherPage() = runBlocking {
        var requests = 0
        val pager = AccountPager<Int, Int>({ it }, {
            requests++
            AccountPage((0 until 50).toList(), null, false, 120)
        }, listOf(110))
        val fresh = pager.loadNext()
        assertEquals((0 until 50).toList(), fresh!!.accounts)
        assertNull(pager.loadNext())
        assertEquals(1, requests)
        assertEquals(51, pager.state.value.accounts.size)
        assertTrue(110 in pager.state.value.accounts)
        assertEquals(120, pager.state.value.originalCount)
        assertTrue(pager.state.value.isIncomplete)
        assertFalse(pager.state.value.canLoadMore)
    }

    @Test fun deduplicatesPagesAndFinalCompleteResultReplacesOldCache() = runBlocking {
        data class Item(val id: Int, val name: String)
        val pager = AccountPager<Item, Int>({ it.id }, { cursor ->
            when (cursor) {
                null -> AccountPage(listOf(Item(1, "old"), Item(2, "two")), "next", false)
                else -> AccountPage(listOf(Item(1, "new"), Item(3, "three")), null, true)
            }
        }, listOf(Item(99, "cached")))
        pager.loadNext()
        assertEquals(setOf(1, 2, 99), pager.state.value.accounts.map { it.id }.toSet())
        pager.loadNext()
        assertEquals(listOf(Item(1, "new"), Item(2, "two"), Item(3, "three")), pager.state.value.accounts)
        assertTrue(pager.state.value.isComplete)
    }

    @Test fun repeatedCursorStopsWithoutDroppingReceivedAccounts() = runBlocking {
        var calls = 0
        val pager = AccountPager<Int, Int>({ it }, { cursor ->
            calls++
            if (cursor == null) AccountPage(listOf(1), "a", false)
            else AccountPage(listOf(2), "a", false)
        })
        pager.loadNext(); pager.loadNext(); pager.loadNext()
        assertEquals(listOf(1, 2), pager.state.value.accounts)
        assertEquals(AccountPageError.REPEATED_CURSOR, pager.state.value.error)
        assertTrue(pager.state.value.isIncomplete)
        assertFalse(pager.state.value.canLoadMore)
        assertEquals(2, calls)
    }

    @Test fun cursorCycleAcrossDifferentPagesAlsoStops() = runBlocking {
        val pager = AccountPager<Int, Int>({ it }, { cursor ->
            when (cursor) {
                null -> AccountPage(listOf(1), "a", false)
                "a" -> AccountPage(listOf(2), "b", false)
                else -> AccountPage(listOf(3), "a", false)
            }
        })
        pager.loadNext(); pager.loadNext(); pager.loadNext()
        assertEquals(listOf(1, 2, 3), pager.state.value.accounts)
        assertEquals(AccountPageError.REPEATED_CURSOR, pager.state.value.error)
        assertFalse(pager.state.value.canLoadMore)
    }

    @Test fun networkFailureKeepsPartialResultAndRetryUsesSameCursor() = runBlocking {
        var attempts = 0
        val requested = mutableListOf<String?>()
        val pager = AccountPager<Int, Int>({ it }, { cursor ->
            requested += cursor
            if (cursor == null) AccountPage(listOf(1), "next", false)
            else if (++attempts == 1) throw IOException("offline")
            else AccountPage(listOf(2), null, true)
        })
        pager.loadNext(); assertNull(pager.loadNext())
        assertEquals(listOf(1), pager.state.value.accounts)
        assertEquals(AccountPageError.REQUEST_FAILED, pager.state.value.error)
        assertTrue(pager.state.value.canLoadMore)
        pager.loadNext()
        assertEquals(listOf(null, "next", "next"), requested)
        assertEquals(listOf(1, 2), pager.state.value.accounts)
        assertTrue(pager.state.value.isComplete)
    }

    @Test fun resetRejectsLateResultFromPreviousProfile() = runBlocking {
        val pending = CompletableDeferred<AccountPage<Int>>()
        val pager = AccountPager<Int, Int>({ it }, { pending.await() }, listOf(1))
        val old = launch(start = CoroutineStart.UNDISPATCHED) { pager.loadNext() }
        pager.reset(listOf(42))
        pending.complete(AccountPage(listOf(2), null, true))
        old.join()
        assertEquals(listOf(42), pager.state.value.accounts)
        assertFalse(pager.state.value.started)
    }

    @Test fun cancellationDoesNotBecomeARequestError() = runBlocking {
        val pending = CompletableDeferred<AccountPage<Int>>()
        val pager = AccountPager<Int, Int>({ it }, { pending.await() }, listOf(5))
        val job = launch(start = CoroutineStart.UNDISPATCHED) { pager.loadNext() }
        job.cancelAndJoin()
        assertEquals(listOf(5), pager.state.value.accounts)
        assertNull(pager.state.value.error)
        assertFalse(pager.state.value.loading)
        assertTrue(pager.state.value.canLoadMore)
    }

    @Test fun invalidPageCannotClaimCompletionWithAContinuation() = runBlocking {
        val pager = AccountPager<Int, Int>({ it }, { AccountPage(listOf(1), "next", true) }, listOf(9))
        pager.loadNext()
        assertEquals(listOf(9), pager.state.value.accounts)
        assertEquals(AccountPageError.INVALID_PAGE, pager.state.value.error)
        assertFalse(pager.state.value.isComplete)
        assertFalse(pager.state.value.canLoadMore)
    }

    @Test fun incompleteCountCannotClearCachedAccountsAsComplete() = runBlocking {
        val pager = AccountPager<Int, Int>({ it }, { AccountPage(listOf(1), null, true, 2) }, listOf(9))
        pager.loadNext()
        assertEquals(listOf(9), pager.state.value.accounts)
        assertEquals(AccountPageError.INVALID_PAGE, pager.state.value.error)
        assertFalse(pager.state.value.isComplete)
    }

    @Test fun changingSnapshotCountDoesNotDiscardOldCache() = runBlocking {
        val pager = AccountPager<Int, Int>({ it }, { cursor ->
            if (cursor == null) AccountPage(listOf(1), "next", false, 2)
            else AccountPage(listOf(2, 3), null, true, 3)
        }, listOf(9))
        pager.loadNext(); assertNull(pager.loadNext())
        assertEquals(listOf(9, 1), pager.state.value.accounts)
        assertEquals(AccountPageError.INVALID_PAGE, pager.state.value.error)
        assertFalse(pager.state.value.isComplete)
    }
}
