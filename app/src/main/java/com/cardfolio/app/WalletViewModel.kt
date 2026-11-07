package com.cardfolio.app

import android.app.Application
import android.net.Uri
import com.cardfolio.app.finance.data.RoomFinancialAccountRepository
import com.cardfolio.app.finance.data.RoomBalanceEventRepository
import com.cardfolio.app.finance.data.RoomAccountBindingRepository
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

private val Application.settings by preferencesDataStore("settings")
private val HIDE_BALANCES = booleanPreferencesKey("hide_balances")
class WalletViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Room.databaseBuilder(app, WalletDatabase::class.java, "wallet.db")
        .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4).enableMultiInstanceInvalidation()
        .build()
    private val repo = WalletRepository(app, db.walletDao())
    private val financeAccounts = RoomFinancialAccountRepository(db, db.financeDao())
    private val financeEvents = RoomBalanceEventRepository(db, db.financeDao())
    private val bindings = RoomAccountBindingRepository(db, db.financeDao(), financeEvents)
    val bindableAccounts = financeAccounts.observeAccounts("default").map { list -> list.filterNot { it.archived } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun binding(entryId: String) = bindings.observeBinding("default", entryId)
    fun bind(entryId: String, accountId: String?) = launch {
        if (accountId == null) bindings.unbind("default", entryId) else bindings.bind("default", entryId, accountId)
    }
    val cards = repo.cards.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val profile = repo.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val hideBalances = app.settings.data.map { it[HIDE_BALANCES] ?: false }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private var saveJob: Job? = null
    init { launch { repo.initialize() } }
    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "操作失败" }
        }
    }
    fun clearError() { _error.value = null }
    fun setLayout(layout: String) = launch { repo.layout(layout) }
    fun rename(name: String) = launch { repo.rename(name) }
    fun delete(id: String) = launch { repo.delete(id) }
    fun move(id: String, delta: Int) = launch { repo.move(id, delta) }
    fun reorder(ids: List<String>, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            try { repo.reorder(ids); done(true) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "排序失败"; done(false) }
        }
    }
    fun save(existing: DisplayCard?, name: String, description: String, category: String, image: Uri?, fit: String, ratio: Float, corner: Int, zoom: Float, offsetX: Float, offsetY: Float, done: (Boolean) -> Unit) {
        if (saveJob?.isActive == true) return
        saveJob = viewModelScope.launch {
            try {
                repo.save(existing, name, description, category, image, fit, ratio, corner, zoom, offsetX, offsetY)
                done(true)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "操作失败"; done(false) }
        }
    }
    override fun onCleared() { db.close() }
}

internal fun moveCard(ids: List<String>, id: String, delta: Int): List<String> {
    val from = ids.indexOf(id)
    if (from < 0 || ids.isEmpty()) return ids
    val to = (from + delta).coerceIn(0, ids.lastIndex)
    if (from == to) return ids
    return ids.toMutableList().apply { add(to, removeAt(from)) }
}
