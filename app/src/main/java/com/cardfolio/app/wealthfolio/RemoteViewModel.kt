package com.cardfolio.app.wealthfolio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.cardfolio.app.WalletDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Room.databaseBuilder(app, WalletDatabase::class.java, "wallet.db")
        .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8).enableMultiInstanceInvalidation().build()
    private val repo = RemoteRepository(app, db)
    private val _busy = MutableStateFlow(false); val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null); val error = _error.asStateFlow()
    private val _refreshedProfile = MutableStateFlow<String?>(null); val refreshedProfile = _refreshedProfile.asStateFlow()
    fun connection(profileId: String) = db.remoteDao().observeConnection(profileId)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun accounts(profileId: String) = connection(profileId).flatMapLatest { c -> if (c == null) flowOf(emptyList()) else db.remoteDao().observeAccounts(c.id) }
    fun create(name: String, url: String, remoteProfileId: String, token: String, skipTls: Boolean, done: (String) -> Unit) = action {
        done(repo.create(name, url, remoteProfileId, token, skipTls))
    }
    fun refresh(profileId: String) = action { repo.refresh(profileId); _refreshedProfile.value = profileId }
    fun reauthenticate(profileId: String, token: String) = action { repo.reauthenticate(profileId, token) }
    fun clearError() { _error.value = null }
    private fun action(block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true; _error.value = null
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "连接失败" }
            finally { _busy.value = false }
        }
    }
    override fun onCleared() { db.close() }
}
