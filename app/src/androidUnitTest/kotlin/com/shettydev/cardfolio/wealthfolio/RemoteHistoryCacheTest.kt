package com.shettydev.cardfolio.wealthfolio

import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import kotlinx.datetime.LocalDate
import okio.Path.Companion.toPath
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteHistoryCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun refreshReplacesTheTailAndRepairsGapsAcrossAccounts() {
        fun day(n: Int) = LocalDate(2026, 1, n)
        val points = (1..15).map { RemoteValuationPoint(day(it), "5".toBigDecimal(), RemoteValueStatus.COMPLETE, null) }
        val a = RemoteAccountHistory("a", "USD", points)
        val b = a.copy(accountId = "b", points = points.filterNot { it.date == day(4) })
        val cache = RemoteHistoryRead(listOf(a), 42L)
        assertEquals(day(9), cache.refreshStart(day(1), day(15)))
        assertEquals(day(4), cache.copy(accounts = listOf(a, b)).refreshStart(day(1), day(15)))
        assertEquals(day(1), cache.copy(accounts = listOf(a.copy(points = points.drop(1)))).refreshStart(day(1), day(15)))
        val corrected = points.last().copy(totalValue = "20".toBigDecimal())
        val merged = cache.mergeTail(listOf(a.copy(points = listOf(corrected))), day(9))
        assertEquals(points.take(8) + corrected, merged.single().points)
    }

    @Test fun restartReusesDatesAndKeepsAccountsIsolated() {
        val root = folder.root.absolutePath.toPath()
        val connection = RemoteConnectionEntity("c", "p", "https://one", "user", false, null, false)
        val first = LocalDate.parse("2026-01-01")
        val last = LocalDate.parse("2026-01-02")
        fun point(date: LocalDate, value: String) = RemoteValuationPoint(date, value.toBigDecimal(), RemoteValueStatus.COMPLETE, null)
        val initial = RemoteAccountHistory("a", "USD", listOf(point(first, "100.23"), point(last, "5")))
        RemoteHistoryCache(root).save(connection, listOf(initial), first, last, 42L)
        val updated = initial.copy(points = listOf(point(last, "1234567890123456.78")))
        RemoteHistoryCache(root).save(connection, listOf(updated), last, last, 55L)
        val offline = RemoteHistoryCache(root)
        val accounts = mapOf("a" to "USD")
        assertEquals(RemoteHistoryRead(listOf(updated), 55L), offline.load(connection, accounts, last, last))
        val merged = initial.copy(points = listOf(initial.points.first(), updated.points.single()))
        assertEquals(RemoteHistoryRead(listOf(merged), 55L), offline.load(connection, accounts, first, last))
        assertNull(offline.load(connection.copy(url = "https://two"), accounts, first, last))
        assertNull(offline.load(connection.copy(id = "other"), accounts, first, last))
        assertNull(offline.load(connection, accounts + ("b" to "USD"), first, last))
    }
}
