package com.shettydev.cardfolio.finance

import java.time.Instant

/**
 * Pure balance engine.
 *
 * Balance at time t is the latest active snapshot at or before t, plus every active transaction
 * strictly after that snapshot and at or before t. Without a snapshot, it is the sum of active
 * transactions at or before t. The snapshot instant belongs to the snapshot, so a transaction at
 * the same instant is not counted twice.
 */
object BalanceCalculator {
    private val SNAPSHOT_ORDER = compareByDescending<BalanceSnapshot> { it.occurredAt }
        .thenByDescending { it.updatedAt }
        .thenByDescending { it.recordedAt }
        .thenByDescending { it.id }

    /** Latest active snapshot at or before [at], using the same deterministic order as [calculate]. */
    fun latestSnapshot(snapshots: List<BalanceSnapshot>, at: Instant): BalanceSnapshot? =
        snapshots
            .filter { it.deletedAt == null && !it.occurredAt.isAfter(at) }
            .sortedWith(SNAPSHOT_ORDER)
            .firstOrNull()

    fun calculate(
        account: FinancialAccount,
        snapshots: List<BalanceSnapshot>,
        transactions: List<Transaction>,
        at: Instant
    ): Money {
        validateCurrency(account.currencyCode, snapshots, transactions)
        val snapshot = latestSnapshot(snapshots, at)

        var balance = snapshot?.amount ?: Money.zero(account.currencyCode)
        for (transaction in transactions.sortedWith(compareBy<Transaction> { it.occurredAt }.thenBy { it.recordedAt }.thenBy { it.id })) {
            if (transaction.deletedAt != null) continue
            if (transaction.occurredAt.isAfter(at)) continue
            if (snapshot != null && !transaction.occurredAt.isAfter(snapshot.occurredAt)) continue
            balance = balance.plus(transaction.amount)
        }
        return balance
    }

    private fun validateCurrency(
        accountCurrency: String,
        snapshots: List<BalanceSnapshot>,
        transactions: List<Transaction>
    ) {
        snapshots.forEach {
            if (it.amount.currencyCode != accountCurrency) {
                throw CurrencyMismatchException(accountCurrency, it.amount.currencyCode)
            }
        }
        transactions.forEach {
            if (it.amount.currencyCode != accountCurrency) {
                throw CurrencyMismatchException(accountCurrency, it.amount.currencyCode)
            }
        }
    }
}
