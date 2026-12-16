package com.shettydev.cardfolio.finance

import com.shettydev.cardfolio.Platform
import com.shettydev.cardfolio.TextRef
import kotlinx.datetime.Instant

/** Which ledger records the balance-management page is currently editing or showing. */
enum class BalanceManagementMode { SNAPSHOT, TRANSACTION }

/**
 * One account rendered on the balance-management page.
 *
 * [source] is the account's real ledger source, not the profile type. Remote accounts have no
 * local ledger source and therefore use `null`; they are always read-only.
 */
data class BalanceManagedAccount(
    val key: String,
    val identity: AccountIdentity,
    val name: String,
    val currencyCode: String,
    val archived: Boolean,
    val source: ProfileSource?,
    val writable: Boolean,
    val balance: Money?,
    val balanceError: TextRef? = null,
    val label: TextRef? = null,
    val note: List<TextRef> = emptyList(),
    val dataTime: String? = null,
    val cachedAt: Long? = null,
    val stale: Boolean = false,
) {
    val accountId get() = identity.accountId
}

/** Connection metadata shown above read-only remote accounts. */
data class BalanceRemoteSource(
    val url: String,
    val syncedAt: Long?,
    val lastFailure: String?,
    val truncated: Boolean,
)

/** The local ledger records for one selected account. */
data class BalanceLedger(
    val snapshots: List<BalanceSnapshot> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
) {
    /** Active records for [mode], newest first. Switching modes never filters the other list. */
    fun visible(mode: BalanceManagementMode): List<BalanceEvent> = when (mode) {
        BalanceManagementMode.SNAPSHOT -> snapshots
            .filter { it.deletedAt == null }
            .sortedWith(
                compareByDescending<BalanceSnapshot> { it.occurredAt }
                    .thenByDescending { it.updatedAt }
                    .thenByDescending { it.recordedAt }
                    .thenByDescending { it.id }
            )
        BalanceManagementMode.TRANSACTION -> transactions
            .filter { it.deletedAt == null }
            .sortedWith(
                compareByDescending<Transaction> { it.occurredAt }
                    .thenByDescending { it.recordedAt }
                    .thenByDescending { it.updatedAt }
                    .thenByDescending { it.id }
            )
    }
}

/**
 * Rules shared by the balance-management page and its write path.
 *
 * A local manual account is writable in a manual profile, or in a Wealthfolio profile while the
 * card has no remote binding ([cardRemoteBound]). Once a card is bound to Wealthfolio the local
 * records stay visible as read-only history. The check is repeated at the business entry, so
 * hiding UI controls is not the only protection.
 */
object BalanceManagementPolicy {
    class AmountRequiredException : IllegalArgumentException("Amount required")
    class UnsupportedTransactionKindException : IllegalArgumentException("Unsupported transaction kind")
    class NonPositiveAmountException : IllegalArgumentException("Amount must be greater than zero")

    fun canWrite(
        profileSource: ProfileSource?,
        accountSource: ProfileSource?,
        archived: Boolean,
        cardRemoteBound: Boolean = false,
    ): Boolean = accountSource == ProfileSource.MANUAL &&
        !archived &&
        (
            profileSource == ProfileSource.MANUAL ||
                (profileSource == ProfileSource.WEALTHFOLIO && !cardRemoteBound)
            )

    fun requireWritable(
        profileSource: ProfileSource?,
        accountSource: ProfileSource?,
        archived: Boolean,
        accountName: String,
        cardRemoteBound: Boolean = false,
    ) {
        if (!canWrite(profileSource, accountSource, archived, cardRemoteBound)) {
            throw ReadOnlyBalanceAccountException(accountName)
        }
    }

    /** Snapshot amounts are absolute and may be negative (for example a credit-card balance). */
    fun snapshotAmount(text: String, currencyCode: String, locale: String = Platform.currentLocale()): Money {
        if (text.isBlank()) throw AmountRequiredException()
        return Money.parseLocalized(text.trim(), currencyCode, locale)
    }

    /** Income is stored positive, expense negative; both must be greater than zero. */
    fun transactionAmount(
        text: String,
        currencyCode: String,
        kind: TransactionKind,
        locale: String = Platform.currentLocale(),
    ): Money {
        if (kind != TransactionKind.INCOME && kind != TransactionKind.EXPENSE) {
            throw UnsupportedTransactionKindException()
        }
        if (text.isBlank()) throw AmountRequiredException()
        val amount = Money.parseLocalized(text.trim(), currencyCode, locale)
        if (amount.minorUnits <= 0) throw NonPositiveAmountException()
        return if (kind == TransactionKind.EXPENSE) amount.negate() else amount
    }

    /**
     * Whether a transaction at [occurredAt] contributes to the balance at [at].
     *
     * The rule mirrors [BalanceCalculator]: a transaction strictly after the latest snapshot and
     * at or before the query time counts. Without a snapshot every transaction up to the query
     * time counts. A transaction at the snapshot instant is therefore never counted twice.
     */
    fun transactionCountsAt(
        occurredAt: Instant,
        snapshots: List<BalanceSnapshot>,
        at: Instant,
    ): Boolean {
        if (occurredAt > at) return false
        val baseline = BalanceCalculator.latestSnapshot(snapshots, at) ?: return true
        return occurredAt > baseline.occurredAt
    }
}
