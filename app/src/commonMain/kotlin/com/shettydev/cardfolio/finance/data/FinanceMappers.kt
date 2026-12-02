package com.shettydev.cardfolio.finance.data

import com.shettydev.cardfolio.finance.AccountBinding
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.BalanceSnapshot
import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.Transaction
import com.shettydev.cardfolio.finance.TransactionKind
import kotlinx.datetime.Instant

internal fun FinancialAccountEntity.toModel() = FinancialAccount(
    id = id,
    profileId = profileId,
    name = name,
    category = AccountCategory.valueOf(category),
    kind = AccountKind.valueOf(kind),
    currencyCode = currencyCode,
    sourceType = ProfileSource.valueOf(sourceType),
    archived = archived,
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    updatedAt = Instant.fromEpochMilliseconds(updatedAt),
    note = note
)

internal fun FinancialAccount.toEntity() = FinancialAccountEntity(
    id = id,
    profileId = profileId,
    name = name,
    category = category.name,
    kind = kind.name,
    currencyCode = currencyCode,
    sourceType = sourceType.name,
    archived = archived,
    createdAt = createdAt.toEpochMilliseconds(),
    updatedAt = updatedAt.toEpochMilliseconds(),
    note = note
)

internal fun AccountBindingEntity.toModel() = AccountBinding(
    profileId = profileId,
    entryId = entryId,
    accountId = accountId,
    createdAt = Instant.fromEpochMilliseconds(createdAt)
)

internal fun AccountBinding.toEntity() = AccountBindingEntity(
    profileId = profileId,
    entryId = entryId,
    accountId = accountId,
    createdAt = createdAt.toEpochMilliseconds()
)

internal fun BalanceSnapshotEntity.toModel() = BalanceSnapshot(
    id = id,
    accountId = accountId,
    occurredAt = Instant.fromEpochMilliseconds(occurredAt),
    recordedAt = Instant.fromEpochMilliseconds(recordedAt),
    amount = Money.fromMinorUnits(signedAmountMinor, currencyCode),
    description = description,
    note = note,
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    updatedAt = Instant.fromEpochMilliseconds(updatedAt),
    deletedAt = deletedAt?.let(Instant::fromEpochMilliseconds)
)

internal fun BalanceSnapshot.toEntity() = BalanceSnapshotEntity(
    id = id,
    accountId = accountId,
    occurredAt = occurredAt.toEpochMilliseconds(),
    recordedAt = recordedAt.toEpochMilliseconds(),
    signedAmountMinor = amount.minorUnits,
    currencyCode = amount.currencyCode,
    description = description,
    note = note,
    createdAt = createdAt.toEpochMilliseconds(),
    updatedAt = updatedAt.toEpochMilliseconds(),
    deletedAt = deletedAt?.toEpochMilliseconds()
)

internal fun TransactionEntity.toModel() = Transaction(
    id = id,
    accountId = accountId,
    occurredAt = Instant.fromEpochMilliseconds(occurredAt),
    recordedAt = Instant.fromEpochMilliseconds(recordedAt),
    amount = Money.fromMinorUnits(signedAmountMinor, currencyCode),
    kind = TransactionKind.valueOf(kind),
    category = category,
    description = description,
    externalId = externalId,
    transferGroupId = transferGroupId,
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    updatedAt = Instant.fromEpochMilliseconds(updatedAt),
    deletedAt = deletedAt?.let(Instant::fromEpochMilliseconds)
)

internal fun Transaction.toEntity() = TransactionEntity(
    id = id,
    accountId = accountId,
    occurredAt = occurredAt.toEpochMilliseconds(),
    recordedAt = recordedAt.toEpochMilliseconds(),
    signedAmountMinor = amount.minorUnits,
    currencyCode = amount.currencyCode,
    kind = kind.name,
    category = category,
    description = description,
    externalId = externalId,
    transferGroupId = transferGroupId,
    createdAt = createdAt.toEpochMilliseconds(),
    updatedAt = updatedAt.toEpochMilliseconds(),
    deletedAt = deletedAt?.toEpochMilliseconds()
)
