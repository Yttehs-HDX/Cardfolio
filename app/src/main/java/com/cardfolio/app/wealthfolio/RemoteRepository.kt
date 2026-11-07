package com.cardfolio.app.wealthfolio

import android.content.Context
import androidx.room.withTransaction
import com.cardfolio.app.Profile
import com.cardfolio.app.WalletDatabase
import com.cardfolio.app.finance.ProfileSource
import com.cardfolio.app.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.util.UUID

class RemoteRepository(private val context: Context, private val db: WalletDatabase,
    private val readAccounts: suspend (String, String, String, Boolean) -> McpAccounts = { url, profile, token, skipTls ->
        WealthfolioMcpClient(url, profile, token, skipTls).accounts()
    }) {
    private val dao = db.remoteDao()
    private val secrets = SecretStore(context)
    suspend fun create(name: String, url: String, remoteProfileId: String, token: String, skipTls: Boolean): String = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && cleanName.length <= 60 && cleanName.none(Char::isISOControl)) { "请输入有效的卡包名称" }
        require(runCatching { UUID.fromString(remoteProfileId.trim()) }.isSuccess) { "远程 Profile ID 无效" }
        require(token.isNotBlank()) { "请输入只读令牌" }
        val result = readAccounts(url, remoteProfileId.trim(), token, skipTls)
        val localProfileId = UUID.randomUUID().toString(); val connectionId = UUID.randomUUID().toString()
        val connection = RemoteConnectionEntity(connectionId, localProfileId, url.trim(), remoteProfileId.trim(), skipTls, null, false)
        secrets.save(connectionId, token)
        try {
            db.withTransaction {
                db.walletDao().insertProfile(Profile(localProfileId, cleanName, sourceType = ProfileSource.WEALTHFOLIO).toEntity())
                dao.insertConnection(connection)
                val page = result.asAccountPage()
                dao.replaceCache(connection, result.entities(connectionId), System.currentTimeMillis(), !page.isComplete, originalCount = page.originalCount)
            }
        } catch (e: Throwable) { secrets.delete(connectionId); throw e }
        localProfileId
    }
    suspend fun refresh(profileId: String): McpAccounts = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException("连接不存在")
        val connection = selected.connection
        val result = try {
            val token = secrets.load(connection.id) ?: throw WealthfolioException(WealthfolioException.Reason.AUTH)
            readAccounts(connection.url, connection.remoteProfileId, token, connection.skipTls)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.recordFailure(connection.id, (e as? WealthfolioException)?.reason?.name ?: "ERROR", connection.syncedAt, selected.generation)
            val now = dao.selected(profileId)
            if (now?.connection?.id != connection.id || now.generation != selected.generation) throw CancellationException("连接已更改")
            throw e
        }
        val page = result.asAccountPage()
        if (!dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), !page.isComplete, selected.generation, page.originalCount)) {
            throw CancellationException("连接已更改")
        }
        result
    }
    suspend fun reauthenticate(profileId: String, token: String) = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException("连接不存在")
        val connection = selected.connection
        require(token.isNotBlank()) { "请输入令牌" }
        val result = readAccounts(connection.url, connection.remoteProfileId, token, connection.skipTls)
        db.withTransaction {
            val now = dao.selected(profileId)
            if (now?.connection?.id != connection.id || now.generation != selected.generation) throw CancellationException("连接已更改")
            secrets.save(connection.id, token)
            val page = result.asAccountPage()
            dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), !page.isComplete, selected.generation, page.originalCount)
        }
    }
    suspend fun select(profileId: String, connectionId: String) = db.withTransaction {
        require(dao.selectConnection(profileId, connectionId)) { "远程 Profile 不属于当前卡包" }
    }
    suspend fun deleteConnection(profileId: String, connectionId: String) = withContext(Dispatchers.IO) {
        db.withTransaction {
            require(dao.connectionById(profileId, connectionId) != null) { "连接不存在" }
            val remaining = dao.listConnectionIds(profileId).filter { it != connectionId }
            require(remaining.isNotEmpty()) { "最后一个连接可通过删除卡包移除" }
            if (dao.connection(profileId)?.id == connectionId) check(dao.selectConnection(profileId, remaining.first()))
            secrets.delete(connectionId)
            dao.deleteConnection(connectionId)
        }
    }
    suspend fun addRemoteProfile(profileId: String, url: String, remoteProfileId: String, token: String, skipTls: Boolean) = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException("连接不存在")
        val origin = selected.connection
        val serverUrl = url.trim()
        val remoteId = runCatching { UUID.fromString(remoteProfileId.trim()).toString() }.getOrElse { throw IllegalArgumentException("远程 Profile ID 无效") }
        require(token.isNotBlank()) { "请输入只读令牌" }
        val result = readAccounts(serverUrl, remoteId, token, skipTls)
        val id = UUID.randomUUID().toString()
        val connection = RemoteConnectionEntity(id, profileId, serverUrl, remoteId, skipTls, null, false)
        secrets.save(id, token)
        try {
            db.withTransaction {
                val now = dao.selected(profileId)
                if (now?.connection?.id != origin.id || now.generation != selected.generation) throw CancellationException("连接已更改")
                val ids = dao.listConnectionIds(profileId)
                require(ids.none { existing -> dao.connectionById(profileId, existing)?.let { it.url == serverUrl && it.remoteProfileId == remoteId } == true }) { "该远程 Profile 已添加" }
                dao.insertConnection(connection)
                check(dao.selectConnection(profileId, id))
                val page = result.asAccountPage()
                check(dao.replaceCache(connection, result.entities(id), System.currentTimeMillis(), !page.isComplete, originalCount = page.originalCount))
            }
        } catch (e: Throwable) {
            withContext(kotlinx.coroutines.NonCancellable) { if (dao.connectionById(profileId, id) == null) secrets.delete(id) }
            throw e
        }
        id
    }
    suspend fun bind(profileId: String, entryId: String, accountId: String?, expectedConnectionId: String? = null) = db.withTransaction {
        val connection = dao.connection(profileId) ?: throw IllegalStateException("连接不存在")
        require(expectedConnectionId == null || expectedConnectionId == connection.id) { "远程 Profile 已更改，请重新选择账户" }
        if (accountId == null) dao.unbind(profileId, entryId) else {
            require(db.financeDao().entryMembership(profileId, entryId) != 0) { "卡片不属于当前卡包" }
            require(dao.hasAccount(connection.id, accountId) != 0) { "远程账户不存在" }
            dao.putBinding(RemoteBindingEntity(profileId, entryId, connection.id, accountId))
        }
    }
    private fun McpAccounts.entities(connectionId: String) = accounts.map {
        RemoteAccountEntity(connectionId, it.id, it.name, it.currency, it.type, it.value?.toPlainString(), it.valueType, it.updatedAt)
    }
}
