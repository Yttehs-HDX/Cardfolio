package com.shettydev.cardfolio.finance.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class BoundCardName(val accountId: String, val name: String)

data class BoundCardWarning(
    val accountId: String,
    val accountName: String?,
    val entryId: String,
    val cardName: String,
)

@Dao
abstract class FinanceDao {
    @Query("SELECT * FROM account_bindings WHERE profileId = :profileId")
    abstract fun observeProfileBindings(profileId: String): Flow<List<AccountBindingEntity>>

    @Query("SELECT s.* FROM balance_snapshots s JOIN financial_accounts a ON a.id = s.accountId WHERE a.profileId = :profileId")
    abstract fun observeProfileSnapshots(profileId: String): Flow<List<BalanceSnapshotEntity>>

    @Query("SELECT t.* FROM transactions t JOIN financial_accounts a ON a.id = t.accountId WHERE a.profileId = :profileId")
    abstract fun observeProfileTransactions(profileId: String): Flow<List<TransactionEntity>>

    @Query("SELECT sourceType FROM profiles WHERE id = :profileId")
    abstract suspend fun profileSourceType(profileId: String): String?

    @Query(
        "SELECT COUNT(*) FROM remote_bindings r " +
            "INNER JOIN remote_selection s ON s.profileId = r.profileId AND s.connectionId = r.connectionId " +
            "WHERE r.profileId = :profileId AND r.entryId = :entryId"
    )
    abstract suspend fun remoteBindingCount(profileId: String, entryId: String): Int

    @Query(
        "SELECT COUNT(*) FROM remote_bindings r " +
            "INNER JOIN remote_selection s ON s.profileId = r.profileId AND s.connectionId = r.connectionId " +
            "INNER JOIN account_bindings b ON b.profileId = r.profileId AND b.entryId = r.entryId " +
            "WHERE b.profileId = :profileId AND b.accountId = :accountId"
    )
    abstract suspend fun remoteBindingsForLocalAccount(profileId: String, accountId: String): Int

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

    @Update
    abstract suspend fun updateAccount(account: FinancialAccountEntity)

    @Query("SELECT (SELECT COUNT(*) FROM balance_snapshots WHERE accountId = :accountId) + (SELECT COUNT(*) FROM transactions WHERE accountId = :accountId)")
    abstract suspend fun eventCount(accountId: String): Int

    @Query("UPDATE financial_accounts SET archived = 0, updatedAt = :updatedAt WHERE profileId = :profileId AND id = :accountId")
    abstract suspend fun restoreAccount(profileId: String, accountId: String, updatedAt: Long): Int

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

    @Query("SELECT * FROM account_bindings WHERE profileId = :profileId AND entryId = :entryId ORDER BY accountId LIMIT 1")
    abstract fun observeBinding(profileId: String, entryId: String): Flow<AccountBindingEntity?>

    @Query("SELECT * FROM account_bindings WHERE profileId = :profileId AND entryId = :entryId ORDER BY accountId LIMIT 1")
    abstract suspend fun binding(profileId: String, entryId: String): AccountBindingEntity?

    @Query("SELECT * FROM account_bindings WHERE profileId = :profileId AND entryId = :entryId ORDER BY accountId")
    abstract fun observeBindings(profileId: String, entryId: String): Flow<List<AccountBindingEntity>>

    @Query("SELECT * FROM account_bindings WHERE profileId = :profileId AND entryId = :entryId ORDER BY accountId")
    abstract suspend fun bindingsForEntry(profileId: String, entryId: String): List<AccountBindingEntity>

    @Query("SELECT entryId FROM account_bindings WHERE profileId = :profileId AND accountId = :accountId ORDER BY entryId")
    abstract suspend fun bindingsForAccount(profileId: String, accountId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putBinding(binding: AccountBindingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putBindings(bindings: List<AccountBindingEntity>)

    @Query("DELETE FROM account_bindings WHERE profileId = :profileId AND entryId = :entryId")
    abstract suspend fun deleteBinding(profileId: String, entryId: String)

    @Query(
        "SELECT DISTINCT a.* FROM financial_accounts a " +
            "INNER JOIN account_bindings b ON b.profileId = a.profileId AND b.accountId = a.id " +
            "WHERE b.profileId = :profileId AND (:includedOnly = 0 OR NOT EXISTS (" +
            "SELECT 1 FROM account_total_exclusions e WHERE e.profileId = a.profileId AND e.accountId = a.id)) " +
            "ORDER BY a.createdAt, a.id"
    )
    abstract suspend fun boundAccounts(profileId: String, includedOnly: Boolean = false): List<FinancialAccountEntity>

    @Query("SELECT b.accountId AS accountId, e.name AS name FROM account_bindings b JOIN entries e ON e.id = b.entryId WHERE b.profileId = :profileId ORDER BY e.name, e.id")
    abstract fun observeBoundCardNames(profileId: String): Flow<List<BoundCardName>>

    @Query(
        "SELECT b.accountId AS accountId, a.name AS accountName, b.entryId AS entryId, e.name AS cardName " +
            "FROM account_bindings b " +
            "LEFT JOIN financial_accounts a ON a.profileId = b.profileId AND a.id = b.accountId " +
            "JOIN entries e ON e.id = b.entryId " +
            "WHERE b.profileId = :profileId AND b.entryId != :entryId " +
            "ORDER BY b.accountId, e.name, e.id"
    )
    abstract suspend fun conflictingBindings(profileId: String, entryId: String): List<BoundCardWarning>

    @Query("SELECT * FROM account_bindings WHERE profileId = :profileId AND accountId = :accountId ORDER BY entryId")
    abstract suspend fun bindings(profileId: String, accountId: String): List<AccountBindingEntity>

    @Query("SELECT * FROM balance_snapshots WHERE accountId = :accountId AND id = :snapshotId")
    abstract suspend fun snapshot(accountId: String, snapshotId: String): BalanceSnapshotEntity?

    @Update
    abstract suspend fun updateSnapshot(snapshot: BalanceSnapshotEntity)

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

    @Query("SELECT COUNT(*) FROM transactions WHERE accountId = :accountId AND externalId = :externalId AND id != :excludedId")
    abstract suspend fun externalIdCount(accountId: String, externalId: String, excludedId: String): Int

    @Insert
    abstract suspend fun insertTransaction(transaction: TransactionEntity)

    @Update
    abstract suspend fun updateTransaction(transaction: TransactionEntity)

    @Query("UPDATE transactions SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE accountId = :accountId AND id = :transactionId")
    abstract suspend fun softDeleteTransaction(accountId: String, transactionId: String, deletedAt: Long, updatedAt: Long)
}
