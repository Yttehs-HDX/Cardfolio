package com.cardfolio.app.wealthfolio

import com.cardfolio.app.AppStorage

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
import com.google.gson.JsonObject
import com.google.gson.JsonParser

class RemoteRepository(private val context: Context, private val db: WalletDatabase,
    private val readAccounts: suspend (String, String, String, Boolean) -> McpAccounts = { url, profile, token, skipTls ->
        WealthfolioMcpClient(url, profile, token, skipTls).accounts()
    }, private val readRestAccounts: suspend (String, String, String, String?, Boolean) -> List<RemoteAccount> = { url, profile, password, proof, skipTls ->
        WealthfolioClient.create(url, skipTls).accounts(password, profile, proof)
    }, private val secrets: CredentialStore = AppStorage.secrets(context)) {
    private val dao = db.remoteDao()
    private fun restSecret(password: String, proof: String?) = JsonObject().apply {
        addProperty("password", password); if (!proof.isNullOrEmpty()) addProperty("proof", proof)
    }.toString()
    private suspend fun read(connection: RemoteConnectionEntity, credential: String): McpAccounts = when (connection.authMode) {
        "MCP" -> readAccounts(connection.url, connection.remoteProfileId, credential, connection.skipTls)
        "REST" -> {
            val secret = try { JsonParser.parseString(credential).asJsonObject } catch (_: Exception) { throw WealthfolioException(WealthfolioException.Reason.AUTH) }
            val password = secret.get("password")?.takeUnless { it.isJsonNull }?.asString ?: throw WealthfolioException(WealthfolioException.Reason.AUTH)
            val proof = secret.get("proof")?.takeUnless { it.isJsonNull }?.asString
            val accounts = readRestAccounts(connection.url, connection.remoteProfileId, password, proof, connection.skipTls)
            McpAccounts(accounts, false, "REST", accounts.size)
        }
        else -> throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
    }
    suspend fun discoverProfiles(url: String, password: String, skipTls: Boolean): List<RemoteProfile> =
        WealthfolioClient.create(url, skipTls).profiles(password)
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
        } catch (e: Throwable) {
            // Room may have committed before cancellation reached this coroutine.
            // Keep the credential whenever the outcome cannot be established.
            if (e !is CancellationException) withContext(kotlinx.coroutines.NonCancellable) {
                val absent = runCatching { dao.connectionById(localProfileId, connectionId) == null }.getOrDefault(false)
                if (absent) runCatching { secrets.delete(connectionId) }
            }
            throw e
        }
        localProfileId
    }
    suspend fun createRest(name: String, url: String, remoteProfile: RemoteProfile, password: String, proof: String?, skipTls: Boolean): String = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && cleanName.length <= 60 && cleanName.none(Char::isISOControl)) { "请输入有效的卡包名称" }
        require(password.isNotEmpty()) { "请输入服务器密码" }
        val remoteId = runCatching { UUID.fromString(remoteProfile.id).toString() }.getOrElse { throw IllegalArgumentException("远程 Profile ID 无效") }
        val localId = UUID.randomUUID().toString(); val connectionId = UUID.randomUUID().toString()
        val connection = RemoteConnectionEntity(connectionId, localId, url.trim(), remoteId, skipTls, null, false, authMode = "REST", displayName = remoteProfile.name)
        val credential = restSecret(password, proof)
        val result = read(connection, credential)
        secrets.save(connectionId, credential)
        try {
            db.withTransaction {
                db.walletDao().insertProfile(Profile(localId, cleanName, sourceType = ProfileSource.WEALTHFOLIO).toEntity())
                dao.insertConnection(connection)
                val page = result.asAccountPage()
                check(dao.replaceCache(connection, result.entities(connectionId), System.currentTimeMillis(), !page.isComplete, originalCount = page.originalCount))
            }
        } catch (e: Throwable) {
            withContext(kotlinx.coroutines.NonCancellable) { if (dao.connectionById(localId, connectionId) == null) secrets.delete(connectionId) }
            throw e
        }
        localId
    }
    /** Lightweight probe used before an automatic refresh on app open. */
    suspend fun reachable(profileId: String): Boolean = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: return@withContext false
        runCatching {
            WealthfolioClient.create(selected.connection.url, selected.connection.skipTls).reachable()
        }.getOrDefault(false)
    }

    suspend fun refresh(profileId: String): McpAccounts = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException("连接不存在")
        val connection = selected.connection
        val result = try {
            val token = secrets.load(connection.id) ?: throw WealthfolioException(WealthfolioException.Reason.AUTH)
            read(connection, token)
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
        require(connection.authMode == "MCP") { "该连接使用 REST 密码" }
        val result = read(connection, token)
        db.withTransaction {
            val now = dao.selected(profileId)
            if (now?.connection?.id != connection.id || now.generation != selected.generation) throw CancellationException("连接已更改")
            secrets.save(connection.id, token)
            val page = result.asAccountPage()
            dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), !page.isComplete, selected.generation, page.originalCount)
        }
    }
    suspend fun reauthenticateRest(profileId: String, password: String, proof: String?) = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException("连接不存在")
        val connection = selected.connection
        require(connection.authMode == "REST" && password.isNotBlank()) { "请输入服务器密码" }
        val credential = restSecret(password, proof)
        val result = read(connection, credential)
        db.withTransaction {
            val now = dao.selected(profileId)
            if (now?.connection?.id != connection.id || now.generation != selected.generation) throw CancellationException("连接已更改")
            secrets.save(connection.id, credential)
            val page = result.asAccountPage()
            check(dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), !page.isComplete, selected.generation, page.originalCount))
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
            dao.deleteConnection(connectionId)
        }
        try { secrets.delete(connectionId) }
        catch (failure: CancellationException) { throw failure }
        catch (failure: Exception) { throw IllegalStateException("连接已删除，但本地凭据清理失败", failure) }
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
                require(ids.none { existing -> dao.connectionById(profileId, existing)?.let { it.url == serverUrl && it.remoteProfileId == remoteId && it.authMode == "MCP" } == true }) { "该远程 Profile 已添加" }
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
    suspend fun addRestProfile(profileId: String, url: String, remoteProfile: RemoteProfile, password: String, proof: String?, skipTls: Boolean): String = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException("连接不存在")
        val serverUrl = url.trim()
        val remoteId = runCatching { UUID.fromString(remoteProfile.id).toString() }.getOrElse { throw IllegalArgumentException("远程 Profile ID 无效") }
        require(password.isNotEmpty()) { "请输入服务器密码" }
        val id = UUID.randomUUID().toString()
        val connection = RemoteConnectionEntity(id, profileId, serverUrl, remoteId, skipTls, null, false, authMode = "REST", displayName = remoteProfile.name)
        val credential = restSecret(password, proof)
        val result = read(connection, credential)
        secrets.save(id, credential)
        try {
            db.withTransaction {
                val now = dao.selected(profileId)
                if (now?.connection?.id != selected.connection.id || now.generation != selected.generation) throw CancellationException("连接已更改")
                require(dao.listConnectionIds(profileId).none { existing -> dao.connectionById(profileId, existing)?.let { it.url == serverUrl && it.remoteProfileId == remoteId && it.authMode == "REST" } == true }) { "该 REST Profile 已添加" }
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
    suspend fun setBindings(
        profileId: String,
        entryId: String,
        accountIds: Set<String>,
        displayCurrency: String?,
        expectedConnectionId: String? = null
    ) = db.withTransaction {
        val connection = dao.connection(profileId) ?: throw IllegalStateException("连接不存在")
        require(expectedConnectionId == null || expectedConnectionId == connection.id) { "远程 Profile 已更改，请重新选择账户" }
        require(db.financeDao().entryMembership(profileId, entryId) != 0) { "卡片不属于当前卡包" }
        val selected = accountIds.toSortedSet()
        val existing = dao.bindingsForEntry(profileId, entryId).map { it.accountId }.toSet()
        selected.forEach { accountId ->
            require(accountId in existing || dao.hasAccount(connection.id, accountId) != 0) { "远程账户不存在" }
        }
        dao.deleteBindingsForEntry(profileId, entryId, connection.id)
        if (selected.isNotEmpty()) {
            dao.putBindings(selected.map { RemoteBindingEntity(profileId, entryId, connection.id, it) })
        }
        db.walletDao().setDisplayCurrency(profileId, entryId, displayCurrency)
    }

    suspend fun bind(profileId: String, entryId: String, accountId: String?, expectedConnectionId: String? = null) {
        val currency = db.walletDao().displayCurrency(profileId, entryId)
        setBindings(profileId, entryId, accountId?.let(::setOf).orEmpty(), currency, expectedConnectionId)
    }
    private fun McpAccounts.entities(connectionId: String) = accounts.map {
        RemoteAccountEntity(connectionId, it.id, it.name, it.currency, it.type, it.value?.toPlainString(), it.valueType, it.updatedAt)
    }
}
