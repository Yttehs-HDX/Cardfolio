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

class RemoteRepository(private val context: Context, private val db: WalletDatabase) {
    private val dao = db.remoteDao()
    private val secrets = SecretStore(context)
    suspend fun create(name: String, url: String, remoteProfileId: String, token: String, skipTls: Boolean): String = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && cleanName.length <= 60 && cleanName.none(Char::isISOControl)) { "请输入有效的卡包名称" }
        require(runCatching { UUID.fromString(remoteProfileId.trim()) }.isSuccess) { "远程 Profile ID 无效" }
        require(token.isNotBlank()) { "请输入只读令牌" }
        val result = WealthfolioMcpClient(url, remoteProfileId.trim(), token, skipTls).accounts()
        val localProfileId = UUID.randomUUID().toString(); val connectionId = UUID.randomUUID().toString()
        val connection = RemoteConnectionEntity(connectionId, localProfileId, url.trim(), remoteProfileId.trim(), skipTls, null, false)
        secrets.save(connectionId, token)
        try {
            db.withTransaction {
                db.walletDao().insertProfile(Profile(localProfileId, cleanName, sourceType = ProfileSource.WEALTHFOLIO).toEntity())
                dao.insertConnection(connection)
                dao.replaceCache(connection, result.entities(connectionId), System.currentTimeMillis(), result.truncated)
            }
        } catch (e: Throwable) { secrets.delete(connectionId); throw e }
        localProfileId
    }
    suspend fun refresh(profileId: String): McpAccounts = withContext(Dispatchers.IO) {
        val connection = dao.connection(profileId) ?: throw IllegalStateException("连接不存在")
        val result = try {
            val token = secrets.load(connection.id) ?: throw WealthfolioException(WealthfolioException.Reason.AUTH)
            WealthfolioMcpClient(connection.url, connection.remoteProfileId, token, connection.skipTls).accounts()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.recordFailure(connection.id, (e as? WealthfolioException)?.reason?.name ?: "ERROR", connection.syncedAt)
            if (dao.connection(profileId)?.id != connection.id) throw CancellationException("连接已更改")
            throw e
        }
        if (!dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), result.truncated)) {
            throw CancellationException("连接已更改")
        }
        result
    }
    suspend fun reauthenticate(profileId: String, token: String) = withContext(Dispatchers.IO) {
        val connection = dao.connection(profileId) ?: throw IllegalStateException("连接不存在")
        require(token.isNotBlank()) { "请输入令牌" }
        val result = WealthfolioMcpClient(connection.url, connection.remoteProfileId, token, connection.skipTls).accounts()
        db.withTransaction {
            require(dao.connection(profileId)?.id == connection.id) { "连接已删除" }
            secrets.save(connection.id, token)
            dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), result.truncated)
        }
    }
    suspend fun bind(profileId: String, entryId: String, accountId: String?) = db.withTransaction {
        val connection = dao.connection(profileId) ?: throw IllegalStateException("连接不存在")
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
