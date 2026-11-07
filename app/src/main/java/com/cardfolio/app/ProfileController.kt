package com.cardfolio.app

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

private val CURRENT_PROFILE = stringPreferencesKey("current_profile")
data class ProfileSelection(val profiles: List<ProfileEntity> = emptyList(), val current: ProfileEntity? = null)

class ProfileController(private val app: Application) : AndroidViewModel(app) {
    private val db = Room.databaseBuilder(app, WalletDatabase::class.java, "wallet.db")
        .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
        .enableMultiInstanceInvalidation().build()
    private val dao = db.walletDao()
    private val errorState = MutableStateFlow<String?>(null)
    private val busyState = MutableStateFlow(false)
    val busy = busyState.asStateFlow()
    val error = errorState.asStateFlow()
    val selection = combine(dao.profiles(), app.settings.data) { profiles, preferences ->
        val requested = preferences[CURRENT_PROFILE] ?: "default"
        ProfileSelection(profiles, profiles.firstOrNull { it.id == requested } ?: profiles.firstOrNull { it.id == "default" })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ProfileSelection())
    init { action { dao.insertProfile(Profile("default", "我的卡包").toEntity()) } }

    private fun name(value: String): String {
        val result = value.trim()
        require(result.isNotEmpty() && result.length <= 60 && result.none(Char::isISOControl)) { "名称须为 1 至 60 个字符，且不能包含控制字符" }
        return result
    }
    fun create(value: String) = action {
        val id = UUID.randomUUID().toString()
        dao.insertProfile(Profile(id, name(value)).toEntity())
        app.settings.edit { it[CURRENT_PROFILE] = id }
        selection.first { it.current?.id == id }
    }
    fun rename(id: String, value: String) = action { dao.renameProfile(id, name(value)) }
    fun select(id: String) = action {
        require(dao.profile(id).first() != null) { "卡包不存在" }
        selection.first { state -> state.profiles.any { it.id == id } }
        app.settings.edit { it[CURRENT_PROFILE] = id }
        selection.first { it.current?.id == id }
    }
    fun delete(id: String) = action {
        require(id != "default") { "不能删除默认卡包" }
        if (selection.value.current?.id == id) app.settings.edit { it[CURRENT_PROFILE] = "default" }
        db.withTransaction {
            val connectionIds = db.remoteDao().listConnectionIds(id)
            if (connectionIds.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val secrets = com.cardfolio.app.wealthfolio.SecretStore(app)
                connectionIds.forEach(secrets::delete)
            }
            dao.deleteProfile(id)
        }
        selection.first { state -> state.profiles.none { it.id == id } && state.current != null }
    }
    fun clearError() { errorState.value = null }
    private fun action(block: suspend () -> Unit) {
        if (busyState.value) return
        busyState.value = true
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { errorState.value = e.message ?: "操作失败" }
            finally { busyState.value = false }
        }
    }
    override fun onCleared() { db.close() }
}

class ProfileViewModelFactory(private val app: Application, private val profileId: String, private val isRemote: Boolean = false) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        WalletViewModel::class.java -> WalletViewModel(app, profileId, isRemote)
        AccountViewModel::class.java -> AccountViewModel(app, profileId)
        LedgerViewModel::class.java -> LedgerViewModel(app, profileId)
        else -> error("Unknown ViewModel: $modelClass")
    } as T
}
