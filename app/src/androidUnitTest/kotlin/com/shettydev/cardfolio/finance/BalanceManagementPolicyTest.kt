package com.shettydev.cardfolio.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.plus

class BalanceManagementPolicyTest {
    private val start = Instant.parse("2026-01-01T00:00:00Z")

    private fun at(seconds: Long): Instant = start.plus(seconds, DateTimeUnit.SECOND)

    private fun snapshot(
        id: String,
        occurredAt: Instant,
        minorUnits: Long,
        currency: String = "USD",
        deletedAt: Instant? = null,
    ) = BalanceSnapshot(
        id = id,
        accountId = "account",
        occurredAt = occurredAt,
        recordedAt = occurredAt,
        amount = Money.fromMinorUnits(minorUnits, currency),
        description = "",
        note = "",
        createdAt = occurredAt,
        updatedAt = occurredAt,
        deletedAt = deletedAt,
    )

    private fun transaction(
        id: String,
        occurredAt: Instant,
        minorUnits: Long,
        kind: TransactionKind = TransactionKind.INCOME,
        currency: String = "USD",
        deletedAt: Instant? = null,
    ) = Transaction(
        id = id,
        accountId = "account",
        occurredAt = occurredAt,
        recordedAt = occurredAt,
        amount = Money.fromMinorUnits(minorUnits, currency),
        kind = kind,
        category = "",
        description = "",
        externalId = null,
        transferGroupId = null,
        createdAt = occurredAt,
        updatedAt = occurredAt,
        deletedAt = deletedAt,
    )

    @Test fun writabilityFollowsProfileAccountSourceAndRemoteBinding() {
        assertTrue(BalanceManagementPolicy.canWrite(ProfileSource.MANUAL, ProfileSource.MANUAL, false))
        assertTrue(BalanceManagementPolicy.canWrite(ProfileSource.WEALTHFOLIO, ProfileSource.MANUAL, false))
        assertFalse(BalanceManagementPolicy.canWrite(ProfileSource.WEALTHFOLIO, ProfileSource.MANUAL, false, cardRemoteBound = true))
        assertFalse(BalanceManagementPolicy.canWrite(ProfileSource.MANUAL, ProfileSource.WEALTHFOLIO, false))
        assertFalse(BalanceManagementPolicy.canWrite(ProfileSource.MANUAL, null, false))
        assertFalse(BalanceManagementPolicy.canWrite(null, ProfileSource.MANUAL, false))
        assertFalse(BalanceManagementPolicy.canWrite(ProfileSource.MANUAL, ProfileSource.MANUAL, true))
        assertFalse(BalanceManagementPolicy.canWrite(ProfileSource.WEALTHFOLIO, ProfileSource.MANUAL, true))
    }

    @Test fun amountsUseTheAccountsFractionDigits() {
        assertEquals(Money.parse("12.30", "USD"), BalanceManagementPolicy.snapshotAmount("12.30", "USD"))
        assertEquals(Money.parse("-50", "JPY"), BalanceManagementPolicy.snapshotAmount("-50", "JPY"))
        assertEquals(Money.parse("1.234", "KWD"), BalanceManagementPolicy.snapshotAmount("1.234", "KWD"))
        assertThrows<MoneyParseException> { BalanceManagementPolicy.snapshotAmount("12.345", "USD") }
        assertThrows<MoneyParseException> { BalanceManagementPolicy.snapshotAmount("12.5", "JPY") }
        assertThrows<IllegalArgumentException> { BalanceManagementPolicy.snapshotAmount(" ", "USD") }
    }

    @Test fun incomeAndExpenseAreSignedAndMustBePositive() {
        assertEquals(
            Money.parse("12.30", "USD"),
            BalanceManagementPolicy.transactionAmount("12.30", "USD", TransactionKind.INCOME),
        )
        assertEquals(
            Money.parse("-12.30", "USD"),
            BalanceManagementPolicy.transactionAmount("12.30", "USD", TransactionKind.EXPENSE),
        )
        assertThrows<IllegalArgumentException> {
            BalanceManagementPolicy.transactionAmount("0", "USD", TransactionKind.INCOME)
        }
        assertThrows<IllegalArgumentException> {
            BalanceManagementPolicy.transactionAmount("-1.00", "USD", TransactionKind.INCOME)
        }
        assertThrows<IllegalArgumentException> {
            BalanceManagementPolicy.transactionAmount("1.00", "USD", TransactionKind.ADJUSTMENT)
        }
    }

    @Test fun transactionTimeBoundaryUsesTheLatestSnapshotAndNeverDoubleCounts() {
        val snapshots = listOf(snapshot("snapshot", at(10), 100_000))
        assertFalse(BalanceManagementPolicy.transactionCountsAt(at(5), snapshots, at(20)))
        assertFalse(BalanceManagementPolicy.transactionCountsAt(at(10), snapshots, at(20)))
        assertTrue(BalanceManagementPolicy.transactionCountsAt(at(11), snapshots, at(20)))
        assertFalse(BalanceManagementPolicy.transactionCountsAt(at(21), snapshots, at(20)))

        assertTrue(BalanceManagementPolicy.transactionCountsAt(at(5), emptyList(), at(20)))
        assertFalse(BalanceManagementPolicy.transactionCountsAt(at(25), emptyList(), at(20)))

        // The same boundary is what BalanceCalculator uses for the displayed balance.
        val account = FinancialAccount(
            id = "account",
            profileId = "profile",
            name = "Account",
            category = AccountCategory.CASH,
            kind = AccountKind.ASSET,
            currencyCode = "USD",
            sourceType = ProfileSource.MANUAL,
            archived = false,
            createdAt = start,
            updatedAt = start,
        )
        val transactions = listOf(
            transaction("before", at(5), 10_000),
            transaction("same", at(10), 5_000),
            transaction("after", at(15), -20_000, TransactionKind.EXPENSE),
        )
        assertEquals(
            Money.fromMinorUnits(80_000, "USD"),
            BalanceCalculator.calculate(account, snapshots, transactions, at(20)),
        )
    }

    @Test fun switchingModesDoesNotDiscardTheOtherLedger() {
        val snapshot = snapshot("snapshot", at(10), 100_000)
        val transaction = transaction("transaction", at(15), 5_000)
        val deleted = snapshot("deleted", at(30), 1, deletedAt = at(31))
        val ledger = BalanceLedger(listOf(snapshot, deleted), listOf(transaction))

        assertEquals(listOf<BalanceEvent>(snapshot), ledger.visible(BalanceManagementMode.SNAPSHOT))
        assertEquals(listOf<BalanceEvent>(transaction), ledger.visible(BalanceManagementMode.TRANSACTION))
        // Switching back still sees the snapshot; neither branch mutates the stored lists.
        assertEquals(listOf<BalanceEvent>(snapshot), ledger.visible(BalanceManagementMode.SNAPSHOT))
        assertEquals(2, ledger.snapshots.size)
        assertEquals(1, ledger.transactions.size)
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName}, got ${e::class.simpleName}", e)
        }
        throw AssertionError("Expected ${T::class.simpleName}, nothing was thrown")
    }
}
