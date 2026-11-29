package com.shettydev.cardfolio.finance.data

import androidx.room.withTransaction
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.finance.BalanceCalculator
import com.shettydev.cardfolio.finance.BalanceEventRepository
import com.shettydev.cardfolio.finance.BalanceSnapshot
import com.shettydev.cardfolio.finance.CurrencyMismatchException
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.Transaction
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.finance.TransactionNotFoundException
import com.shettydev.cardfolio.finance.SnapshotNotFoundException
import com.shettydev.cardfolio.finance.DuplicateExternalIdException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class RoomBalanceEventRepository(
    private val db: WalletDatabase,
    private val dao: FinanceDao,
    private val clock: Clock = Clock.systemUTC()
) : BalanceEventRepository {
    override fun observeSnapshots(profileId: String, accountId: String): Flow<List<BalanceSnapshot>> = flow {
        dao.requireLocalLedgerAccount(profileId, accountId, write = false)
        emitAll(dao.observeSnapshots(accountId).map { rows -> rows.map { it.toModel() } })
    }

    override fun observeTransactions(profileId: String, accountId: String): Flow<List<Transaction>> = flow {
        dao.requireLocalLedgerAccount(profileId, accountId, write = false)
        emitAll(dao.observeTransactions(accountId).map { rows -> rows.map { it.toModel() } })
    }

    override suspend fun balance(profileId: String, accountId: String, at: Instant): Money = db.withTransaction {
        val account = dao.requireLocalLedgerAccount(profileId, accountId, write = false).toModel()
        val snapshots = dao.snapshots(accountId).map { it.toModel() }
        val transactions = dao.transactions(accountId).map { it.toModel() }
        BalanceCalculator.calculate(account, snapshots, transactions, at)
    }

    override suspend fun addSnapshot(
        profileId: String,
        accountId: String,
        occurredAt: Instant,
        amount: Money,
        description: String,
        note: String
    ): BalanceSnapshot = db.withTransaction {
        val account = dao.requireLocalLedgerAccount(profileId, accountId, write = true)
        account.requireActive()
        requireAccountCurrency(account.currencyCode, amount)
        val now = now()
        val occurred = occurredAt.toStorage()
        val snapshot = BalanceSnapshot(
            id = UUID.randomUUID().toString(),
            accountId = account.id,
            occurredAt = occurred,
            recordedAt = now,
            amount = amount,
            description = description,
            note = note,
            createdAt = now,
            updatedAt = now,
            deletedAt = null
        )
        dao.insertSnapshot(snapshot.toEntity())
        snapshot
    }

    override suspend fun updateSnapshot(profileId: String, accountId: String, snapshotId: String, occurredAt: Instant, amount: Money, description: String, note: String): BalanceSnapshot = db.withTransaction {
        val account = dao.requireLocalLedgerAccount(profileId, accountId, write = true)
        account.requireActive()
        requireAccountCurrency(account.currencyCode, amount)
        val existing = dao.snapshot(accountId, snapshotId) ?: throw SnapshotNotFoundException(accountId, snapshotId)
        if (existing.deletedAt != null) throw SnapshotNotFoundException(accountId, snapshotId)
        val updated = existing.copy(occurredAt = occurredAt.toStorage().toEpochMilli(), signedAmountMinor = amount.minorUnits,
            currencyCode = amount.currencyCode, description = description, note = note, updatedAt = now().toEpochMilli())
        dao.updateSnapshot(updated)
        updated.toModel()
    }

    override suspend fun deleteSnapshot(profileId: String, accountId: String, snapshotId: String) {
        db.withTransaction {
            dao.requireLocalLedgerAccount(profileId, accountId, write = true).requireActive()
            val existing = dao.snapshot(accountId, snapshotId) ?: throw SnapshotNotFoundException(accountId, snapshotId)
            if (existing.deletedAt == null) {
                val now = now().toEpochMilli()
                dao.updateSnapshot(existing.copy(deletedAt = now, updatedAt = now))
            }
        }
    }

    override suspend fun addTransaction(
        profileId: String,
        accountId: String,
        occurredAt: Instant,
        amount: Money,
        kind: TransactionKind,
        category: String,
        description: String,
        externalId: String?,
        transferGroupId: String?
    ): Transaction = db.withTransaction {
        val account = dao.requireLocalLedgerAccount(profileId, accountId, write = true)
        account.requireActive()
        requireAccountCurrency(account.currencyCode, amount)
        val now = now()
        val occurred = occurredAt.toStorage()
        requireUniqueExternalId(accountId, externalId, "")
        val transaction = Transaction(
            id = UUID.randomUUID().toString(),
            accountId = account.id,
            occurredAt = occurred,
            recordedAt = now,
            amount = amount,
            kind = kind,
            category = category,
            description = description,
            externalId = externalId,
            transferGroupId = transferGroupId,
            createdAt = now,
            updatedAt = now,
            deletedAt = null
        )
        dao.insertTransaction(transaction.toEntity())
        transaction
    }

    override suspend fun updateTransaction(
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
    ): Transaction = db.withTransaction {
        val account = dao.requireLocalLedgerAccount(profileId, accountId, write = true)
        account.requireActive()
        requireAccountCurrency(account.currencyCode, amount)
        val existing = dao.transaction(accountId, transactionId)
            ?: throw TransactionNotFoundException(accountId, transactionId)
        if (existing.deletedAt != null) throw TransactionNotFoundException(accountId, transactionId)
        val now = now()
        requireUniqueExternalId(accountId, externalId, transactionId)
        val updated = existing.copy(
            occurredAt = occurredAt.toStorage().toEpochMilli(),
            recordedAt = now.toEpochMilli(),
            signedAmountMinor = amount.minorUnits,
            currencyCode = amount.currencyCode,
            kind = kind.name,
            category = category,
            description = description,
            externalId = externalId,
            transferGroupId = transferGroupId,
            updatedAt = now.toEpochMilli()
        )
        dao.updateTransaction(updated)
        updated.toModel()
    }

    override suspend fun deleteTransaction(profileId: String, accountId: String, transactionId: String) {
        db.withTransaction {
            dao.requireLocalLedgerAccount(profileId, accountId, write = true).requireActive()
            val existing = dao.transaction(accountId, transactionId)
                ?: throw TransactionNotFoundException(accountId, transactionId)
            if (existing.deletedAt != null) return@withTransaction
            val now = now()
            dao.softDeleteTransaction(
                accountId = accountId,
                transactionId = transactionId,
                deletedAt = now.toEpochMilli(),
                updatedAt = now.toEpochMilli()
            )
        }
    }

    private suspend fun requireUniqueExternalId(accountId: String, externalId: String?, excludedId: String) {
        if (externalId != null && dao.externalIdCount(accountId, externalId, excludedId) > 0) throw DuplicateExternalIdException(accountId, externalId)
    }

    private fun requireAccountCurrency(accountCurrency: String, amount: Money) {
        if (amount.currencyCode != accountCurrency) {
            throw CurrencyMismatchException(accountCurrency, amount.currencyCode)
        }
    }

    private fun Instant.toStorage(): Instant = truncatedTo(ChronoUnit.MILLIS)

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)
}
