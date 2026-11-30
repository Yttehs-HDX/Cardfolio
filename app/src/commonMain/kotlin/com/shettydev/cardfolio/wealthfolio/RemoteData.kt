package com.shettydev.cardfolio.wealthfolio

import androidx.room.*
import com.shettydev.cardfolio.ProfileEntity
import com.shettydev.cardfolio.ProfileEntry
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "remote_connections", foreignKeys = [ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE)], indices = [Index("profileId"), Index(value = ["profileId", "id"], unique = true)])
data class RemoteConnectionEntity(@PrimaryKey val id: String, val profileId: String, val url: String, val remoteProfileId: String, val skipTls: Boolean, val syncedAt: Long?, val truncated: Boolean, val lastFailure: String? = null, val originalCount: Int? = null, @ColumnInfo(defaultValue = "'MCP'") val authMode: String = "MCP", val displayName: String? = null)

@Entity(tableName = "remote_selection", foreignKeys = [ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = RemoteConnectionEntity::class, parentColumns = ["profileId", "id"], childColumns = ["profileId", "connectionId"], onDelete = ForeignKey.CASCADE)], indices = [Index("connectionId"), Index(value = ["profileId", "connectionId"])])
data class RemoteSelectionEntity(@PrimaryKey val profileId: String, val connectionId: String, val generation: Long)

data class RemoteSelected(@Embedded val connection: RemoteConnectionEntity, val generation: Long)

@Entity(tableName = "remote_accounts", primaryKeys = ["connectionId", "accountId"], foreignKeys = [ForeignKey(entity = RemoteConnectionEntity::class, parentColumns = ["id"], childColumns = ["connectionId"], onDelete = ForeignKey.CASCADE)])
data class RemoteAccountEntity(val connectionId: String, val accountId: String, val name: String, val currency: String, val type: String, val value: String?, val valueType: String?, val updatedAt: String?, val cachedAt: Long? = null, @ColumnInfo(defaultValue = "0") val stale: Boolean = false)

@Entity(tableName = "remote_bindings", primaryKeys = ["profileId", "entryId", "connectionId", "accountId"], foreignKeys = [ForeignKey(entity = ProfileEntry::class, parentColumns = ["profileId", "entryId"], childColumns = ["profileId", "entryId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = RemoteConnectionEntity::class, parentColumns = ["profileId", "id"], childColumns = ["profileId", "connectionId"], onDelete = ForeignKey.CASCADE)], indices = [Index("connectionId"), Index(value = ["profileId", "connectionId"])])
data class RemoteBindingEntity(val profileId: String, val entryId: String, val connectionId: String, val accountId: String)

data class RemoteBoundCardWarning(
    val accountId: String,
    val accountName: String?,
    val entryId: String,
    val cardName: String,
)

@Dao
abstract class RemoteDao {
    @Query("SELECT c.* FROM remote_connections c JOIN remote_selection s ON s.connectionId = c.id AND s.profileId = c.profileId WHERE s.profileId = :profileId") abstract fun observeConnection(profileId: String): Flow<RemoteConnectionEntity?>
    @Query("SELECT c.* FROM remote_connections c JOIN remote_selection s ON s.connectionId = c.id AND s.profileId = c.profileId WHERE s.profileId = :profileId") abstract suspend fun connection(profileId: String): RemoteConnectionEntity?
    @Query("SELECT c.*, s.generation FROM remote_connections c JOIN remote_selection s ON s.connectionId = c.id AND s.profileId = c.profileId WHERE s.profileId = :profileId") abstract suspend fun selected(profileId: String): RemoteSelected?
    @Query("SELECT * FROM remote_connections WHERE profileId = :profileId ORDER BY url, remoteProfileId, id") abstract fun observeConnections(profileId: String): Flow<List<RemoteConnectionEntity>>
    @Query("SELECT * FROM remote_connections WHERE profileId = :profileId AND id = :connectionId") abstract suspend fun connectionById(profileId: String, connectionId: String): RemoteConnectionEntity?
    @Query("SELECT id FROM remote_connections WHERE profileId = :profileId ORDER BY url, remoteProfileId, id") abstract suspend fun listConnectionIds(profileId: String): List<String>
    @Query("SELECT id FROM remote_connections") abstract suspend fun allConnectionIds(): List<String>
    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertConnectionRow(connection: RemoteConnectionEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertSelection(selection: RemoteSelectionEntity): Long
    @Query("UPDATE remote_selection SET connectionId = :connectionId, generation = generation + 1 WHERE profileId = :profileId") abstract suspend fun updateSelection(profileId: String, connectionId: String): Int
    @Transaction open suspend fun insertConnection(connection: RemoteConnectionEntity) {
        insertConnectionRow(connection)
        insertSelection(RemoteSelectionEntity(connection.profileId, connection.id, 0))
    }
    @Transaction open suspend fun selectConnection(profileId: String, connectionId: String): Boolean {
        if (connectionById(profileId, connectionId) == null) return false
        val previous = selected(profileId)
        if (previous?.connection?.id == connectionId) return true
        if (previous == null) return insertSelection(RemoteSelectionEntity(profileId, connectionId, 0)) != -1L
        return updateSelection(profileId, connectionId) == 1
    }
    @Query("UPDATE remote_connections SET syncedAt = :at, truncated = :truncated, originalCount = :originalCount, lastFailure = NULL WHERE id = :id") abstract suspend fun updateSync(id: String, at: Long, truncated: Boolean, originalCount: Int? = null)
    @Query("UPDATE remote_connections SET url = :url, skipTls = :skipTls WHERE profileId = :profileId AND id = :id") abstract suspend fun updateConnectionLocation(profileId: String, id: String, url: String, skipTls: Boolean): Int
    @Query("UPDATE remote_connections SET lastFailure = :failure WHERE id = :id AND syncedAt IS :expectedSync AND EXISTS (SELECT 1 FROM remote_selection s WHERE s.profileId = remote_connections.profileId AND s.connectionId = remote_connections.id AND (:expectedGeneration IS NULL OR s.generation = :expectedGeneration))") abstract suspend fun recordFailure(id: String, failure: String, expectedSync: Long?, expectedGeneration: Long? = null)
    @Query("DELETE FROM remote_connections WHERE id = :id") abstract suspend fun deleteConnection(id: String)
    @Query("SELECT * FROM remote_accounts WHERE connectionId = :connectionId ORDER BY name, accountId") abstract fun observeAccounts(connectionId: String): Flow<List<RemoteAccountEntity>>
    @Query("SELECT * FROM remote_accounts WHERE connectionId = :connectionId ORDER BY name, accountId") abstract suspend fun accounts(connectionId: String): List<RemoteAccountEntity>
    @Query("SELECT COUNT(*) FROM remote_accounts WHERE connectionId = :connectionId AND accountId = :accountId") abstract suspend fun hasAccount(connectionId: String, accountId: String): Int
    @Query("DELETE FROM remote_accounts WHERE connectionId = :connectionId") abstract suspend fun clearAccounts(connectionId: String)
    @Query("UPDATE remote_accounts SET stale = 1 WHERE connectionId = :connectionId") abstract suspend fun markAccountsStale(connectionId: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertAccounts(accounts: List<RemoteAccountEntity>)
    @Query("SELECT b.* FROM remote_bindings b JOIN remote_selection s ON s.profileId = b.profileId AND s.connectionId = b.connectionId WHERE b.profileId = :profileId") abstract fun observeBindings(profileId: String): Flow<List<RemoteBindingEntity>>
    @Query("SELECT b.* FROM remote_bindings b JOIN remote_selection s ON s.profileId = b.profileId AND s.connectionId = b.connectionId WHERE b.profileId = :profileId AND b.entryId = :entryId ORDER BY b.accountId LIMIT 1") abstract fun observeBinding(profileId: String, entryId: String): Flow<RemoteBindingEntity?>
    @Query("SELECT b.* FROM remote_bindings b JOIN remote_selection s ON s.profileId = b.profileId AND s.connectionId = b.connectionId WHERE b.profileId = :profileId AND b.entryId = :entryId ORDER BY b.accountId") abstract fun observeBindingsForEntry(profileId: String, entryId: String): Flow<List<RemoteBindingEntity>>
    @Query("SELECT b.* FROM remote_bindings b JOIN remote_selection s ON s.profileId = b.profileId AND s.connectionId = b.connectionId WHERE b.profileId = :profileId AND b.entryId = :entryId ORDER BY b.accountId") abstract suspend fun bindingsForEntry(profileId: String, entryId: String): List<RemoteBindingEntity>
    @Query(
        "SELECT b.accountId AS accountId, a.name AS accountName, b.entryId AS entryId, e.name AS cardName " +
            "FROM remote_bindings b " +
            "LEFT JOIN remote_accounts a ON a.connectionId = b.connectionId AND a.accountId = b.accountId " +
            "JOIN entries e ON e.id = b.entryId " +
            "WHERE b.profileId = :profileId AND b.connectionId = :connectionId AND b.entryId != :entryId " +
            "ORDER BY b.accountId, e.name, e.id"
    ) abstract suspend fun conflictingBindings(profileId: String, connectionId: String, entryId: String): List<RemoteBoundCardWarning>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putBinding(binding: RemoteBindingEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putBindings(bindings: List<RemoteBindingEntity>)
    @Query("DELETE FROM remote_bindings WHERE profileId = :profileId AND entryId = :entryId AND connectionId = :connectionId") abstract suspend fun deleteBindingsForEntry(profileId: String, entryId: String, connectionId: String)
    @Query("DELETE FROM remote_bindings WHERE profileId = :profileId AND entryId = :entryId AND connectionId = (SELECT connectionId FROM remote_selection WHERE profileId = :profileId)") abstract suspend fun unbind(profileId: String, entryId: String)
    @Transaction open suspend fun replaceCache(connection: RemoteConnectionEntity, values: List<RemoteAccountEntity>, at: Long, truncated: Boolean, expectedGeneration: Long? = null, originalCount: Int? = null): Boolean {
        val selected = selected(connection.profileId)
        if (selected?.connection?.id != connection.id || (expectedGeneration != null && selected.generation != expectedGeneration)) return false
        if (truncated) markAccountsStale(connection.id) else clearAccounts(connection.id)
        insertAccounts(values.map { it.copy(cachedAt = at, stale = false) })
        updateSync(connection.id, at, truncated, originalCount)
        return true
    }
}
