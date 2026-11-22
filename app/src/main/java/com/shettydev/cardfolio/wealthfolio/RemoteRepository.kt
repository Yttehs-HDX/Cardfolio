package com.shettydev.cardfolio.wealthfolio

import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.AppStorage
import com.shettydev.cardfolio.R
import androidx.annotation.StringRes
import android.content.Context
import androidx.room.withTransaction
import com.shettydev.cardfolio.Profile
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.BindingConflict
import com.shettydev.cardfolio.finance.DuplicateBindingException
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID
import com.google.gson.JsonObject
import com.google.gson.JsonParser

class RemoteInputException(@StringRes val messageRes: Int) : IllegalArgumentException("Remote input error")

class RemoteRepository(private val context: Context, private val db: WalletDatabase,
    private val readAccounts: suspend (String, String, String, Boolean) -> McpAccounts = { url, profile, token, skipTls ->
        WealthfolioMcpClient(url, profile, token, skipTls).accounts()
    }, private val readRestAccounts: suspend (String, String, String, String?, Boolean) -> List<RemoteAccount> = { url, profile, password, proof, skipTls ->
        WealthfolioClient.create(url, skipTls).accounts(password, profile, proof)
    }, private val readRestAccountsSession: suspend (String, String, String, String, String?, Boolean) -> List<RemoteAccount> = { connectionId, url, profile, password, proof, skipTls ->
        RemoteSessionStore.shared.accounts(connectionId, url, skipTls, password, profile, proof)
    }, private val readRestHistory: suspend (String, String, String, String, String?, Boolean, Map<String, String>, LocalDate, LocalDate) -> List<RemoteAccountHistory> = { connectionId, url, profile, password, proof, skipTls, accounts, start, end ->
        RemoteSessionStore.shared.history(connectionId, url, skipTls, password, profile, proof, accounts, start, end)
    }, private val secrets: CredentialStore = AppStorage.secrets(context)) {
    private val dao = db.remoteDao()
    private fun restSecret(password: String, proof: String?) = JsonObject().apply {
        addProperty("password", password); if (!proof.isNullOrEmpty()) addProperty("proof", proof)
    }.toString()
    private suspend fun read(connection: RemoteConnectionEntity, credential: String, useSession: Boolean = false): McpAccounts = when (connection.authMode) {
        "MCP" -> readAccounts(connection.url, connection.remoteProfileId, credential, connection.skipTls)
        "REST" -> {
            val secret = try { JsonParser.parseString(credential).asJsonObject } catch (_: Exception) { throw WealthfolioException(WealthfolioException.Reason.AUTH) }
            val password = secret.get("password")?.takeUnless { it.isJsonNull }?.asString ?: throw WealthfolioException(WealthfolioException.Reason.AUTH)
            val proof = secret.get("proof")?.takeUnless { it.isJsonNull }?.asString
            val accounts = if (useSession) {
                readRestAccountsSession(connection.id, connection.url, connection.remoteProfileId, password, proof, connection.skipTls)
            } else {
                readRestAccounts(connection.url, connection.remoteProfileId, password, proof, connection.skipTls)
            }
            McpAccounts(accounts, false, "REST", accounts.size)
        }
        else -> throw WealthfolioException(WealthfolioException.Reason.INCOMPATIBLE)
    }
    suspend fun discoverProfiles(url: String, password: String, skipTls: Boolean): List<RemoteProfile> =
        WealthfolioClient.create(url, skipTls).profiles(password)
    suspend fun create(name: String, url: String, remoteProfileId: String, token: String, skipTls: Boolean): String = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && cleanName.length <= 60 && cleanName.none(Char::isISOControl)) { AppLocale.text(context, R.string.remote_error_invalid_name) }
        require(runCatching { UUID.fromString(remoteProfileId.trim()) }.isSuccess) { AppLocale.text(context, R.string.remote_error_invalid_profile_id) }
        require(token.isNotBlank()) { AppLocale.text(context, R.string.remote_error_token_required) }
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
        require(cleanName.isNotEmpty() && cleanName.length <= 60 && cleanName.none(Char::isISOControl)) { AppLocale.text(context, R.string.remote_error_invalid_name) }
        require(password.isNotEmpty()) { AppLocale.text(context, R.string.remote_error_password_required) }
        val remoteId = runCatching { UUID.fromString(remoteProfile.id).toString() }.getOrElse { throw IllegalArgumentException(AppLocale.text(context, R.string.remote_error_invalid_profile_id)) }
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
        val selected = dao.selected(profileId) ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        val connection = selected.connection
        val result = try {
            val token = secrets.load(connection.id) ?: throw WealthfolioException(WealthfolioException.Reason.AUTH)
            read(connection, token, useSession = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.recordFailure(connection.id, (e as? WealthfolioException)?.reason?.name ?: "ERROR", connection.syncedAt, selected.generation)
            val now = dao.selected(profileId)
            if (now?.connection?.id != connection.id || now.generation != selected.generation) throw CancellationException("Connection changed")
            throw e
        }
        val page = result.asAccountPage()
        if (!dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), !page.isComplete, selected.generation, page.originalCount)) {
            throw CancellationException("Connection changed")
        }
        result
    }
    /**
     * Loads REST valuation history for exactly the accounts currently bound to [entryId] on
     * [connectionId]. If the selected connection or bindings change while the request is in
     * flight, the result is discarded instead of being attached to the new context.
     */
    suspend fun history(
        profileId: String,
        entryId: String,
        connectionId: String,
        accountIds: List<String>,
        startDate: LocalDate,
        endDate: LocalDate,
    ): List<RemoteAccountHistory> = withContext(Dispatchers.IO) {
        val requested = accountIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        require(requested.isNotEmpty()) { AppLocale.text(context, R.string.remote_error_unbound) }
        require(!endDate.isBefore(startDate)) { AppLocale.text(context, R.string.remote_error_history_range) }
        val selected = dao.selected(profileId) ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        if (selected.connection.id != connectionId) throw CancellationException("Connection changed")
        val bound = dao.bindingsForEntry(profileId, entryId).map { it.accountId }.distinct().sorted()
        if (bound != requested) throw CancellationException("Bindings changed")
        val connection = selected.connection
        require(connection.authMode == "REST") { AppLocale.text(context, R.string.remote_error_history_unsupported) }
        val cached = dao.accounts(connection.id).associateBy { it.accountId }
        val currencies = requested.associateWith { accountId ->
            cached[accountId]?.currency ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_remote_account_missing))
        }
        val secret = try {
            JsonParser.parseString(secrets.load(connection.id) ?: throw WealthfolioException(WealthfolioException.Reason.AUTH)).asJsonObject
        } catch (e: WealthfolioException) {
            throw e
        } catch (_: Exception) {
            throw WealthfolioException(WealthfolioException.Reason.AUTH)
        }
        val password = secret.get("password")?.takeUnless { it.isJsonNull }?.asString
            ?: throw WealthfolioException(WealthfolioException.Reason.AUTH)
        val proof = secret.get("proof")?.takeUnless { it.isJsonNull }?.asString
        val result = readRestHistory(
            connectionId,
            connection.url,
            connection.remoteProfileId,
            password,
            proof,
            connection.skipTls,
            currencies,
            startDate,
            endDate,
        )
        val now = dao.selected(profileId)
        if (now?.connection?.id != connectionId || now.generation != selected.generation) {
            throw CancellationException("Connection changed")
        }
        val after = dao.bindingsForEntry(profileId, entryId).map { it.accountId }.distinct().sorted()
        if (after != requested) throw CancellationException("Bindings changed")
        val returned = result.map { it.accountId }
        require(returned.size == requested.size && returned.toSet() == requested.toSet()) {
            AppLocale.text(context, R.string.remote_error_history_mismatch)
        }
        result.sortedBy { it.accountId }
    }

    suspend fun reauthenticate(profileId: String, token: String) = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        val connection = selected.connection
        require(token.isNotBlank()) { AppLocale.text(context, R.string.remote_error_token_required_short) }
        require(connection.authMode == "MCP") { AppLocale.text(context, R.string.remote_error_rest_required) }
        val result = read(connection, token)
        db.withTransaction {
            val now = dao.selected(profileId)
            if (now?.connection?.id != connection.id || now.generation != selected.generation) throw CancellationException("Connection changed")
            secrets.save(connection.id, token)
            val page = result.asAccountPage()
            dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), !page.isComplete, selected.generation, page.originalCount)
        }
    }
    suspend fun reauthenticateRest(profileId: String, password: String, proof: String?) = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        val connection = selected.connection
        require(connection.authMode == "REST" && password.isNotBlank()) { AppLocale.text(context, R.string.remote_error_password_required) }
        val credential = restSecret(password, proof)
        val result = read(connection, credential)
        db.withTransaction {
            val now = dao.selected(profileId)
            if (now?.connection?.id != connection.id || now.generation != selected.generation) throw CancellationException("Connection changed")
            secrets.save(connection.id, credential)
            val page = result.asAccountPage()
            check(dao.replaceCache(connection, result.entities(connection.id), System.currentTimeMillis(), !page.isComplete, selected.generation, page.originalCount))
        }
        RemoteSessionStore.shared.invalidate(connection.id)
    }
    suspend fun updateConnection(profileId: String, connectionId: String, url: String, skipTls: Boolean, credential: String?, proof: String?) = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        if (selected.connection.id != connectionId) throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        val connection = selected.connection
        val serverUrl = url.trim()
        val updated = connection.copy(url = serverUrl, skipTls = skipTls)
        val stored = secrets.load(connectionId)
        val storedProof = if (connection.authMode == "REST" && stored != null) runCatching {
            JsonParser.parseString(stored).asJsonObject.get("proof")?.takeUnless { it.isJsonNull }?.asString
        }.getOrNull() else null
        val effectiveCredential = when {
            !credential.isNullOrBlank() && connection.authMode == "REST" -> restSecret(credential, proof ?: storedProof)
            !credential.isNullOrBlank() -> credential
            stored != null -> stored
            connection.authMode == "REST" -> throw RemoteInputException(R.string.remote_error_password_required)
            else -> throw RemoteInputException(R.string.remote_error_token_required)
        }
        require(effectiveCredential.isNotBlank()) { AppLocale.text(context, R.string.remote_error_token_required_short) }
        val result = read(updated, effectiveCredential)
        db.withTransaction {
            val now = dao.selected(profileId)
            if (now?.connection?.id != connectionId || now.generation != selected.generation) throw CancellationException("Connection changed")
            val duplicate = dao.listConnectionIds(profileId).any { existing ->
                existing != connectionId && dao.connectionById(profileId, existing)?.let {
                    it.url == serverUrl && it.remoteProfileId == updated.remoteProfileId && it.authMode == updated.authMode
                } == true
            }
            require(!duplicate) { AppLocale.text(context, if (updated.authMode == "REST") R.string.remote_error_rest_profile_exists else R.string.remote_error_profile_exists) }
            if (effectiveCredential != stored) secrets.save(connectionId, effectiveCredential)
            check(dao.updateConnectionLocation(profileId, connectionId, serverUrl, skipTls) == 1)
            // Reads started against the old address must not write their cache.
            check(dao.updateSelection(profileId, connectionId) == 1)
            val page = result.asAccountPage()
            check(dao.replaceCache(updated, result.entities(connectionId), System.currentTimeMillis(), !page.isComplete, selected.generation + 1, page.originalCount))
        }
        // A session opened against the old address or credential must not be reused.
        RemoteSessionStore.shared.invalidate(connectionId)
    }
    suspend fun select(profileId: String, connectionId: String) = db.withTransaction {
        require(dao.selectConnection(profileId, connectionId)) { AppLocale.text(context, R.string.remote_error_profile_not_in_wallet) }
    }
    suspend fun deleteConnection(profileId: String, connectionId: String) = withContext(Dispatchers.IO) {
        db.withTransaction {
            require(dao.connectionById(profileId, connectionId) != null) { AppLocale.text(context, R.string.remote_error_connection_missing) }
            val remaining = dao.listConnectionIds(profileId).filter { it != connectionId }
            require(remaining.isNotEmpty()) { AppLocale.text(context, R.string.remote_error_last_connection) }
            if (dao.connection(profileId)?.id == connectionId) check(dao.selectConnection(profileId, remaining.first()))
            dao.deleteConnection(connectionId)
        }
        RemoteSessionStore.shared.invalidate(connectionId)
        try { secrets.delete(connectionId) }
        catch (failure: CancellationException) { throw failure }
        catch (failure: Exception) { throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_deleted_cleanup), failure) }
    }
    suspend fun addRemoteProfile(profileId: String, url: String, remoteProfileId: String, token: String, skipTls: Boolean) = withContext(Dispatchers.IO) {
        val selected = dao.selected(profileId) ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        val origin = selected.connection
        val serverUrl = url.trim()
        val remoteId = runCatching { UUID.fromString(remoteProfileId.trim()).toString() }.getOrElse { throw IllegalArgumentException(AppLocale.text(context, R.string.remote_error_invalid_profile_id)) }
        require(token.isNotBlank()) { AppLocale.text(context, R.string.remote_error_token_required) }
        val result = readAccounts(serverUrl, remoteId, token, skipTls)
        val id = UUID.randomUUID().toString()
        val connection = RemoteConnectionEntity(id, profileId, serverUrl, remoteId, skipTls, null, false)
        secrets.save(id, token)
        try {
            db.withTransaction {
                val now = dao.selected(profileId)
                if (now?.connection?.id != origin.id || now.generation != selected.generation) throw CancellationException("Connection changed")
                val ids = dao.listConnectionIds(profileId)
                require(ids.none { existing -> dao.connectionById(profileId, existing)?.let { it.url == serverUrl && it.remoteProfileId == remoteId && it.authMode == "MCP" } == true }) { AppLocale.text(context, R.string.remote_error_profile_exists) }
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
        val selected = dao.selected(profileId) ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        val serverUrl = url.trim()
        val remoteId = runCatching { UUID.fromString(remoteProfile.id).toString() }.getOrElse { throw IllegalArgumentException(AppLocale.text(context, R.string.remote_error_invalid_profile_id)) }
        require(password.isNotEmpty()) { AppLocale.text(context, R.string.remote_error_password_required) }
        val id = UUID.randomUUID().toString()
        val connection = RemoteConnectionEntity(id, profileId, serverUrl, remoteId, skipTls, null, false, authMode = "REST", displayName = remoteProfile.name)
        val credential = restSecret(password, proof)
        val result = read(connection, credential)
        secrets.save(id, credential)
        try {
            db.withTransaction {
                val now = dao.selected(profileId)
                if (now?.connection?.id != selected.connection.id || now.generation != selected.generation) throw CancellationException("Connection changed")
                require(dao.listConnectionIds(profileId).none { existing ->
                    dao.connectionById(profileId, existing)?.let {
                        it.url == serverUrl && it.remoteProfileId == remoteId && it.authMode == "REST"
                    } == true
                }) { AppLocale.text(context, R.string.remote_error_rest_profile_exists) }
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
        expectedConnectionId: String? = null,
        confirmedConflicts: Set<AccountIdentity> = emptySet(),
    ) = db.withTransaction {
        val connection = dao.connection(profileId) ?: throw IllegalStateException(AppLocale.text(context, R.string.remote_error_connection_missing))
        require(expectedConnectionId == null || expectedConnectionId == connection.id) { AppLocale.text(context, R.string.remote_error_profile_changed) }
        require(db.financeDao().entryMembership(profileId, entryId) != 0) { AppLocale.text(context, R.string.remote_error_entry_not_in_wallet) }
        val selected = accountIds.toSortedSet()
        val existing = dao.bindingsForEntry(profileId, entryId).map { it.accountId }.toSet()
        selected.forEach { accountId ->
            require(accountId in existing || dao.hasAccount(connection.id, accountId) != 0) { AppLocale.text(context, R.string.remote_error_remote_account_missing) }
        }
        // Conflicts are scoped to this connection: the same remote account id in another
        // connection is a different account and must not block this binding.
        val conflicts = conflicts(profileId, connection.id, entryId, selected - existing)
        if (conflicts.isNotEmpty() && conflicts.map { it.identity }.toSet() != confirmedConflicts) {
            throw DuplicateBindingException(conflicts)
        }
        dao.deleteBindingsForEntry(profileId, entryId, connection.id)
        if (selected.isNotEmpty()) {
            dao.putBindings(selected.map { RemoteBindingEntity(profileId, entryId, connection.id, it) })
        }
        db.walletDao().setDisplayCurrency(profileId, entryId, displayCurrency)
    }

    suspend fun bind(
        profileId: String,
        entryId: String,
        accountId: String?,
        expectedConnectionId: String? = null,
        confirmedConflicts: Set<AccountIdentity> = emptySet(),
    ) {
        val currency = db.walletDao().displayCurrency(profileId, entryId)
        setBindings(profileId, entryId, accountId?.let(::setOf).orEmpty(), currency, expectedConnectionId, confirmedConflicts)
    }
    private suspend fun conflicts(
        profileId: String,
        connectionId: String,
        entryId: String,
        newAccountIds: Set<String>,
    ): List<BindingConflict> {
        if (newAccountIds.isEmpty()) return emptyList()
        return dao.conflictingBindings(profileId, connectionId, entryId)
            .filter { it.accountId in newAccountIds }
            .groupBy { it.accountId }
            .map { (accountId, rows) ->
                BindingConflict(
                    identity = AccountIdentity(AccountSource.REMOTE, profileId, connectionId, accountId),
                    accountName = rows.firstNotNullOfOrNull { it.accountName?.takeIf(String::isNotBlank) }.orEmpty(),
                    cardNames = rows.map { it.cardName }.filter { it.isNotBlank() }.distinct(),
                )
            }
            .sortedBy { it.identity.accountId }
    }

    private fun McpAccounts.entities(connectionId: String) = accounts.map {
        RemoteAccountEntity(connectionId, it.id, it.name, it.currency, it.type, it.value?.toPlainString(), it.valueType, it.updatedAt)
    }
}
