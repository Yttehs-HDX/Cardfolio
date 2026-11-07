package com.cardfolio.app.finance.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
abstract class FinanceDao {
    @Query("SELECT sourceType FROM profiles WHERE id = :profileId")
    abstract suspend fun profileSourceType(profileId: String): String?

    @Query("SELECT COUNT(*) FROM profile_entries WHERE profileId = :profileId AND entryId = :entryId")
    abstract suspend fun entryMembership(profileId: String, entryId: String): Int

    @Query("SELECT * FROM financial_accounts WHERE profileId = :profileId ORDER BY createdAt, id")
    abstract fun observeAccounts(profileId: String): Flow<List<FinancialAccountEntity>>

    @Query("SELECT * FROM financial_accounts WHERE profileId = :profileId ORDER BY createdAt, id")
    abstract suspend fun accounts(profileId: String): List<FinancialAccountEntity>

    @Query("SELECT * FROM financial_accounts WHERE profileId = :profileId AND id = :accountId")
    abstract suspend fun account(profileId: String, accountId: String): FinancialAccountEntity?

    @Insert
    abstract suspend fun insertAccount(account: FinancialAccountEntity)

    @Query("UPDATE financial_accounts SET archived = 1, updatedAt = :updatedAt WHERE profileId = :profileId AND id = :accountId")
    abstract suspend fun archiveAccount(profileId: String, accountId: String, updatedAt: Long): Int

    @Query("DELETE FROM financial_accounts WHERE profileId = :profileId AND id = :accountId")
    abstract suspend fun deleteAccountRow(profileId: String, accountId: String): Int

    @Query("DELETE FROM account_bindings WHERE profileId = :profileId AND accountId = :accountId")
    abstract suspend fun deleteBindingsForAccount(profileId: String, accountId: String)

    @Query("DELETE FROM balance_snapshots WHERE accountId = :accountId")
    abstract suspend fun deleteSnapshotsForAccount(accountId: String)

    @Query("DELETE FROM transactions WHERE accountId = :accountId")
    abstract suspend fun deleteTransactionsForAccount(accountId: String)

    @Query("SELECT * FROM account_bindings WHERE profileId = :profileId AND entryId = :entryId")
    abstract fun observeBinding(profileId: String, entryId: String): Flow<AccountBindingEntity?>

    @Query("SELECT * FROM account_bindings WHERE profileId = :profileId AND entryId = :entryId")
    abstract suspend fun binding(profileId: String, entryId: String): AccountBindingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putBinding(binding: AccountBindingEntity)

    @Query("DELETE FROM account_bindings WHERE profileId = :profileId AND entryId = :entryId")
    abstract suspend fun deleteBinding(profileId: String, entryId: String)

    @Query(
        "SELECT a.* FROM financial_accounts a " +
            "INNER JOIN account_bindings b ON b.profileId = a.profileId AND b.accountId = a.id " +
            "WHERE b.profileId = :profileId ORDER BY a.createdAt, a.id"
    )
    abstract suspend fun boundAccounts(profileId: String): List<FinancialAccountEntity>

    @Query("SELECT * FROM balance_snapshots WHERE accountId = :accountId ORDER BY occurredAt, recordedAt, id")
    abstract fun observeSnapshots(accountId: String): Flow<List<BalanceSnapshotEntity>>

    @Query("SELECT * FROM balance_snapshots WHERE accountId = :accountId ORDER BY occurredAt, recordedAt, id")
    abstract suspend fun snapshots(accountId: String): List<BalanceSnapshotEntity>

    @Insert
    abstract suspend fun insertSnapshot(snapshot: BalanceSnapshotEntity)

    @Query("SELECT * FROM transactions WHERE accountId = :accountId ORDER BY occurredAt, recordedAt, id")
    abstract fun observeTransactions(accountId: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE accountId = :accountId ORDER BY occurredAt, recordedAt, id")
    abstract suspend fun transactions(accountId: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE accountId = :accountId AND id = :transactionId")
    abstract suspend fun transaction(accountId: String, transactionId: String): TransactionEntity?

    @Insert
    abstract suspend fun insertTransaction(transaction: TransactionEntity)

    @Update
    abstract suspend fun updateTransaction(transaction: TransactionEntity)

    @Query("UPDATE transactions SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE accountId = :accountId AND id = :transactionId")
    abstract suspend fun softDeleteTransaction(accountId: String, transactionId: String, deletedAt: Long, updatedAt: Long)
}
