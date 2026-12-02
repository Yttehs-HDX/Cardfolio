package com.shettydev.cardfolio.finance

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.Instant

interface BalanceEventRepository {
    fun observeSnapshots(profileId: String, accountId: String): Flow<List<BalanceSnapshot>>
    fun observeTransactions(profileId: String, accountId: String): Flow<List<Transaction>>
    suspend fun balance(profileId: String, accountId: String, at: Instant): Money

    suspend fun addSnapshot(
        profileId: String,
        accountId: String,
        occurredAt: Instant,
        amount: Money,
        description: String = "",
        note: String = ""
    ): BalanceSnapshot

    suspend fun updateSnapshot(profileId: String, accountId: String, snapshotId: String, occurredAt: Instant, amount: Money, description: String, note: String): BalanceSnapshot
    suspend fun deleteSnapshot(profileId: String, accountId: String, snapshotId: String)

    suspend fun addTransaction(
        profileId: String,
        accountId: String,
        occurredAt: Instant,
        amount: Money,
        kind: TransactionKind,
        category: String = "",
        description: String = "",
        externalId: String? = null,
        transferGroupId: String? = null
    ): Transaction

    suspend fun updateTransaction(
        profileId: String,
        accountId: String,
        transactionId: String,
        occurredAt: Instant,
        amount: Money,
        kind: TransactionKind,
        category: String,
        description: String,
        externalId: String?,
        transferGroupId: String?
    ): Transaction

    suspend fun deleteTransaction(profileId: String, accountId: String, transactionId: String)
}
