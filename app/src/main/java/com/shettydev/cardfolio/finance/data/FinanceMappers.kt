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
import java.time.Instant

internal fun FinancialAccountEntity.toModel() = FinancialAccount(
    id = id,
    profileId = profileId,
    name = name,
    category = AccountCategory.valueOf(category),
    kind = AccountKind.valueOf(kind),
    currencyCode = currencyCode,
    sourceType = ProfileSource.valueOf(sourceType),
    archived = archived,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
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
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
    note = note
)

internal fun AccountBindingEntity.toModel() = AccountBinding(
    profileId = profileId,
    entryId = entryId,
    accountId = accountId,
    createdAt = Instant.ofEpochMilli(createdAt)
)

internal fun AccountBinding.toEntity() = AccountBindingEntity(
    profileId = profileId,
    entryId = entryId,
    accountId = accountId,
    createdAt = createdAt.toEpochMilli()
)

internal fun BalanceSnapshotEntity.toModel() = BalanceSnapshot(
    id = id,
    accountId = accountId,
    occurredAt = Instant.ofEpochMilli(occurredAt),
    recordedAt = Instant.ofEpochMilli(recordedAt),
    amount = Money.fromMinorUnits(signedAmountMinor, currencyCode),
    description = description,
    note = note,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    deletedAt = deletedAt?.let(Instant::ofEpochMilli)
)

internal fun BalanceSnapshot.toEntity() = BalanceSnapshotEntity(
    id = id,
    accountId = accountId,
    occurredAt = occurredAt.toEpochMilli(),
    recordedAt = recordedAt.toEpochMilli(),
    signedAmountMinor = amount.minorUnits,
    currencyCode = amount.currencyCode,
    description = description,
    note = note,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
    deletedAt = deletedAt?.toEpochMilli()
)

internal fun TransactionEntity.toModel() = Transaction(
    id = id,
    accountId = accountId,
    occurredAt = Instant.ofEpochMilli(occurredAt),
    recordedAt = Instant.ofEpochMilli(recordedAt),
    amount = Money.fromMinorUnits(signedAmountMinor, currencyCode),
    kind = TransactionKind.valueOf(kind),
    category = category,
    description = description,
    externalId = externalId,
    transferGroupId = transferGroupId,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    deletedAt = deletedAt?.let(Instant::ofEpochMilli)
)

internal fun Transaction.toEntity() = TransactionEntity(
    id = id,
    accountId = accountId,
    occurredAt = occurredAt.toEpochMilli(),
    recordedAt = recordedAt.toEpochMilli(),
    signedAmountMinor = amount.minorUnits,
    currencyCode = amount.currencyCode,
    kind = kind.name,
    category = category,
    description = description,
    externalId = externalId,
    transferGroupId = transferGroupId,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
    deletedAt = deletedAt?.toEpochMilli()
)
