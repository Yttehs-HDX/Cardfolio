package com.shettydev.cardfolio.finance

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.plus
import kotlin.random.Random

class BalanceCalculatorTest {
    private val start = Instant.parse("2026-01-01T00:00:00Z")

    private fun at(seconds: Long): Instant = start.plus(seconds, DateTimeUnit.SECOND)

    private fun account(
        kind: AccountKind = AccountKind.ASSET,
        currency: String = "USD"
    ) = FinancialAccount(
        id = "account",
        profileId = "profile",
        name = "Account",
        category = AccountCategory.CASH,
        kind = kind,
        currencyCode = currency,
        sourceType = ProfileSource.MANUAL,
        archived = false,
        createdAt = start,
        updatedAt = start
    )

    private fun snapshot(
        id: String,
        occurredAt: Instant,
        minorUnits: Long,
        updatedAt: Instant = occurredAt,
        recordedAt: Instant = occurredAt,
        currency: String = "USD",
        deletedAt: Instant? = null
    ) = BalanceSnapshot(
        id = id,
        accountId = "account",
        occurredAt = occurredAt,
        recordedAt = recordedAt,
        amount = Money.fromMinorUnits(minorUnits, currency),
        description = "",
        note = "",
        createdAt = occurredAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt
    )

    private fun transaction(
        id: String,
        occurredAt: Instant,
        minorUnits: Long,
        updatedAt: Instant = occurredAt,
        recordedAt: Instant = occurredAt,
        currency: String = "USD",
        deletedAt: Instant? = null
    ) = Transaction(
        id = id,
        accountId = "account",
        occurredAt = occurredAt,
        recordedAt = recordedAt,
        amount = Money.fromMinorUnits(minorUnits, currency),
        kind = TransactionKind.ADJUSTMENT,
        category = "",
        description = "",
        externalId = null,
        transferGroupId = null,
        createdAt = occurredAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt
    )

    @Test fun noSnapshotSumsActiveTransactionsUpToQuery() {
        val transactions = listOf(
            transaction("a", at(10), 10_000),
            transaction("b", at(20), -3_000),
            transaction("c", at(40), 500)
        )
        assertEquals(money(7_000), BalanceCalculator.calculate(account(), emptyList(), transactions, at(30)))
        assertEquals(money(7_500), BalanceCalculator.calculate(account(), emptyList(), transactions, at(40)))
        assertEquals(money(0), BalanceCalculator.calculate(account(), emptyList(), transactions, at(5)))
    }

    @Test fun latestSnapshotCoversEventsAtItsInstantAndOnlyLaterTransactionsCount() {
        val snapshots = listOf(snapshot("s", at(10), 100_000))
        val transactions = listOf(
            transaction("before", at(5), 10_000),
            transaction("same", at(10), 5_000),
            transaction("after", at(20), -20_000)
        )
        assertEquals(money(100_000), BalanceCalculator.calculate(account(), snapshots, transactions, at(10)))
        assertEquals(money(80_000), BalanceCalculator.calculate(account(), snapshots, transactions, at(25)))
        assertEquals(money(10_000), BalanceCalculator.calculate(account(), snapshots, transactions, at(5)))
        assertEquals(money(10_000), BalanceCalculator.calculate(account(), snapshots, transactions, at(9)))
    }

    @Test fun snapshotAfterQueryIsIgnored() {
        val snapshots = listOf(snapshot("s", at(20), 100_000))
        val transactions = listOf(transaction("t", at(10), 5_000))
        assertEquals(money(5_000), BalanceCalculator.calculate(account(), snapshots, transactions, at(15)))
    }

    @Test fun multipleSnapshotsChooseLatestAtOrBeforeQuery() {
        val snapshots = listOf(
            snapshot("one", at(5), 10_000),
            snapshot("two", at(10), 20_000),
            snapshot("three", at(30), 30_000)
        )
        assertEquals(money(20_000), BalanceCalculator.calculate(account(), snapshots, emptyList(), at(20)))
        assertEquals(money(30_000), BalanceCalculator.calculate(account(), snapshots, emptyList(), at(40)))
    }

    @Test fun sameInstantSnapshotsUseDeterministicOrder() {
        val snapshots = listOf(
            snapshot("a", at(10), 100, updatedAt = at(10), recordedAt = at(10)),
            snapshot("b", at(10), 200, updatedAt = at(20), recordedAt = at(5)),
            snapshot("c", at(10), 300, updatedAt = at(20), recordedAt = at(10)),
            snapshot("d", at(10), 400, updatedAt = at(20), recordedAt = at(10))
        )
        val expected = money(400)
        assertEquals(expected, BalanceCalculator.calculate(account(), snapshots, emptyList(), at(20)))
        assertEquals(expected, BalanceCalculator.calculate(account(), snapshots.reversed(), emptyList(), at(20)))
        assertEquals(expected, BalanceCalculator.calculate(account(), snapshots.shuffled(Random(7)), emptyList(), at(20)))
    }

    @Test fun snapshotAtSameInstantAsTransactionAvoidsDoubleCounting() {
        val snapshots = listOf(snapshot("s", at(10), 50_000))
        val transactions = listOf(transaction("t", at(10), 5_000))
        assertEquals(money(50_000), BalanceCalculator.calculate(account(), snapshots, transactions, at(10)))
        assertEquals(money(50_000), BalanceCalculator.calculate(account(), snapshots, transactions, at(20)))
    }

    @Test fun backfilledTransactionAfterSnapshotIsIncluded() {
        val snapshots = listOf(snapshot("s", at(10), 100_000))
        val backfilled = transaction("backfill", at(15), -10_000, recordedAt = at(50), updatedAt = at(50))
        assertEquals(
            money(90_000),
            BalanceCalculator.calculate(account(), snapshots, listOf(backfilled), at(30))
        )
    }

    @Test fun editingTransactionRecomputesCurrentAndHistoricalBalances() {
        val snapshots = listOf(snapshot("s", at(10), 100_000))
        val original = transaction("t", at(15), -10_000)
        val edited = original.copy(
            amount = Money.fromMinorUnits(-25_000, "USD"),
            recordedAt = at(60),
            updatedAt = at(60)
        )
        assertEquals(money(90_000), BalanceCalculator.calculate(account(), snapshots, listOf(original), at(30)))
        assertEquals(money(75_000), BalanceCalculator.calculate(account(), snapshots, listOf(edited), at(30)))
        assertEquals(money(100_000), BalanceCalculator.calculate(account(), snapshots, listOf(edited), at(12)))
    }

    @Test fun softDeletedEventsAreIgnored() {
        val snapshots = listOf(snapshot("s", at(10), 100_000, deletedAt = at(20)))
        val transactions = listOf(
            transaction("active", at(5), 30_000),
            transaction("deleted", at(15), -10_000, deletedAt = at(20))
        )
        assertEquals(money(30_000), BalanceCalculator.calculate(account(), snapshots, transactions, at(25)))
    }

    @Test fun shuffledInputsProduceTheSameBalance() {
        val snapshots = listOf(
            snapshot("s1", at(10), 100_000),
            snapshot("s2", at(20), 150_000)
        )
        val transactions = listOf(
            transaction("t1", at(5), 1_000),
            transaction("t2", at(15), -2_000),
            transaction("t3", at(25), 3_000),
            transaction("t4", at(21), -4_000)
        )
        val expected = money(149_000)
        assertEquals(expected, BalanceCalculator.calculate(account(), snapshots, transactions, at(30)))
        assertEquals(expected, BalanceCalculator.calculate(account(), snapshots.reversed(), transactions.reversed(), at(30)))
        repeat(10) { seed ->
            val shuffledSnapshots = snapshots.shuffled(Random(seed))
            val shuffledTransactions = transactions.shuffled(Random(seed + 100))
            assertEquals(expected, BalanceCalculator.calculate(account(), shuffledSnapshots, shuffledTransactions, at(30)))
        }
    }

    @Test fun currencyMismatchIsRejected() {
        val snapshots = listOf(snapshot("s", at(10), 100, currency = "JPY"))
        val transactions = listOf(transaction("t", at(15), 100, currency = "JPY"))
        assertThrows<CurrencyMismatchException> {
            BalanceCalculator.calculate(account(), snapshots, emptyList(), at(20))
        }
        assertThrows<CurrencyMismatchException> {
            BalanceCalculator.calculate(account(), emptyList(), transactions, at(20))
        }
    }

    @Test fun assetAndLiabilityKindsDoNotFlipTheSign() {
        val transactions = listOf(
            transaction("income", at(10), 10_000),
            transaction("expense", at(20), -4_000)
        )
        val assetBalance = BalanceCalculator.calculate(account(AccountKind.ASSET), emptyList(), transactions, at(30))
        val liabilityBalance = BalanceCalculator.calculate(account(AccountKind.LIABILITY), emptyList(), transactions, at(30))
        assertEquals(money(6_000), assetBalance)
        assertEquals(assetBalance, liabilityBalance)
    }

    @Test fun liabilitySnapshotKeepsItsStoredNegativeValue() {
        val snapshots = listOf(snapshot("s", at(10), -50_000))
        val liability = account(kind = AccountKind.LIABILITY)
        assertEquals(money(-50_000), BalanceCalculator.calculate(liability, snapshots, emptyList(), at(20)))
    }

    private fun money(minorUnits: Long) = Money.fromMinorUnits(minorUnits, "USD")

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return
            throw AssertionError("Expected ${T::class.simpleName}, got ${e::class.simpleName}", e)
        }
        throw AssertionError("Expected ${T::class.simpleName}, nothing was thrown")
    }
}
