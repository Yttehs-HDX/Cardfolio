package com.cardfolio.app.wealthfolio

import androidx.room.*
import com.cardfolio.app.ProfileEntity
import com.cardfolio.app.ProfileEntry
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "remote_connections", foreignKeys = [ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId", unique = true)])
data class RemoteConnectionEntity(@PrimaryKey val id: String, val profileId: String, val url: String, val remoteProfileId: String, val skipTls: Boolean, val syncedAt: Long?, val truncated: Boolean, val lastFailure: String? = null)

@Entity(tableName = "remote_accounts", primaryKeys = ["connectionId", "accountId"], foreignKeys = [ForeignKey(entity = RemoteConnectionEntity::class, parentColumns = ["id"], childColumns = ["connectionId"], onDelete = ForeignKey.CASCADE)])
data class RemoteAccountEntity(val connectionId: String, val accountId: String, val name: String, val currency: String, val type: String, val value: String?, val valueType: String?, val updatedAt: String?, val cachedAt: Long? = null, @ColumnInfo(defaultValue = "0") val stale: Boolean = false)

@Entity(tableName = "remote_bindings", primaryKeys = ["profileId", "entryId"], foreignKeys = [ForeignKey(entity = ProfileEntry::class, parentColumns = ["profileId", "entryId"], childColumns = ["profileId", "entryId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = RemoteConnectionEntity::class, parentColumns = ["id"], childColumns = ["connectionId"], onDelete = ForeignKey.CASCADE)], indices = [Index("connectionId")])
data class RemoteBindingEntity(val profileId: String, val entryId: String, val connectionId: String, val accountId: String)

@Dao
abstract class RemoteDao {
    @Query("SELECT * FROM remote_connections WHERE profileId = :profileId") abstract fun observeConnection(profileId: String): Flow<RemoteConnectionEntity?>
    @Query("SELECT * FROM remote_connections WHERE profileId = :profileId") abstract suspend fun connection(profileId: String): RemoteConnectionEntity?
    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertConnection(connection: RemoteConnectionEntity)
    @Query("UPDATE remote_connections SET syncedAt = :at, truncated = :truncated, lastFailure = NULL WHERE id = :id") abstract suspend fun updateSync(id: String, at: Long, truncated: Boolean)
    @Query("UPDATE remote_connections SET lastFailure = :failure WHERE id = :id AND syncedAt IS :expectedSync") abstract suspend fun recordFailure(id: String, failure: String, expectedSync: Long?)
    @Query("DELETE FROM remote_connections WHERE id = :id") abstract suspend fun deleteConnection(id: String)
    @Query("SELECT * FROM remote_accounts WHERE connectionId = :connectionId ORDER BY name, accountId") abstract fun observeAccounts(connectionId: String): Flow<List<RemoteAccountEntity>>
    @Query("SELECT COUNT(*) FROM remote_accounts WHERE connectionId = :connectionId AND accountId = :accountId") abstract suspend fun hasAccount(connectionId: String, accountId: String): Int
    @Query("DELETE FROM remote_accounts WHERE connectionId = :connectionId") abstract suspend fun clearAccounts(connectionId: String)
    @Query("UPDATE remote_accounts SET stale = 1 WHERE connectionId = :connectionId") abstract suspend fun markAccountsStale(connectionId: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertAccounts(accounts: List<RemoteAccountEntity>)
    @Query("SELECT * FROM remote_bindings WHERE profileId = :profileId") abstract fun observeBindings(profileId: String): Flow<List<RemoteBindingEntity>>
    @Query("SELECT * FROM remote_bindings WHERE profileId = :profileId AND entryId = :entryId") abstract fun observeBinding(profileId: String, entryId: String): Flow<RemoteBindingEntity?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putBinding(binding: RemoteBindingEntity)
    @Query("DELETE FROM remote_bindings WHERE profileId = :profileId AND entryId = :entryId") abstract suspend fun unbind(profileId: String, entryId: String)
    @Transaction open suspend fun replaceCache(connection: RemoteConnectionEntity, values: List<RemoteAccountEntity>, at: Long, truncated: Boolean): Boolean {
        if (connection(connection.profileId)?.id != connection.id) return false
        if (truncated) markAccountsStale(connection.id) else clearAccounts(connection.id)
        insertAccounts(values.map { it.copy(cachedAt = at, stale = false) })
        updateSync(connection.id, at, truncated)
        return true
    }
}
