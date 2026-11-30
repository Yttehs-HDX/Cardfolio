package com.shettydev.cardfolio.finance

import kotlinx.datetime.Instant

enum class ProfileSource { MANUAL, WEALTHFOLIO }

enum class AccountKind { ASSET, LIABILITY }

enum class AccountCategory { CASH, BANK, CREDIT_CARD, INVESTMENT, OTHER }

enum class TransactionKind { INCOME, EXPENSE, TRANSFER, ADJUSTMENT, OPENING }

data class FinancialAccount(
    val id: String,
    val profileId: String,
    val name: String,
    val category: AccountCategory,
    val kind: AccountKind,
    val currencyCode: String,
    val sourceType: ProfileSource,
    val archived: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val note: String = ""
)

data class AccountBinding(
    val profileId: String,
    val entryId: String,
    val accountId: String,
    val createdAt: Instant
)

sealed interface BalanceEvent {
    val id: String
    val accountId: String
    val occurredAt: Instant
    val recordedAt: Instant
    val amount: Money
    val deletedAt: Instant?
}

data class BalanceSnapshot(
    override val id: String,
    override val accountId: String,
    override val occurredAt: Instant,
    override val recordedAt: Instant,
    override val amount: Money,
    val description: String,
    val note: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    override val deletedAt: Instant?
) : BalanceEvent

data class Transaction(
    override val id: String,
    override val accountId: String,
    override val occurredAt: Instant,
    override val recordedAt: Instant,
    override val amount: Money,
    val kind: TransactionKind,
    val category: String,
    val description: String,
    val externalId: String?,
    val transferGroupId: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    override val deletedAt: Instant?
) : BalanceEvent
