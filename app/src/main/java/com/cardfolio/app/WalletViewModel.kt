package com.cardfolio.app

import android.app.Application
import android.net.Uri
import com.cardfolio.app.finance.data.RoomFinancialAccountRepository
import com.cardfolio.app.finance.data.toModel
import com.cardfolio.app.finance.BalanceCalculator
import com.cardfolio.app.finance.Money
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal val Application.settings by preferencesDataStore("settings")
private val HIDE_BALANCES = booleanPreferencesKey("hide_balances")
data class CardBalance(val accountName: String, val amount: Money?, val archived: Boolean, val loading: Boolean = false, val label: String? = null, val syncedAt: Long? = null, val note: String? = null, val unavailable: String? = null, val dataTime: String? = null)
sealed interface WalletBalanceState {
    data object Loading : WalletBalanceState
    data class Ready(val cards: Map<String, CardBalance>) : WalletBalanceState
    data object Error : WalletBalanceState
}
class WalletViewModel(private val app: Application, val profileId: String, val isRemote: Boolean = false) : AndroidViewModel(app) {
    private val db = Room.databaseBuilder(app, WalletDatabase::class.java, "wallet.db")
        .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10).enableMultiInstanceInvalidation()
        .build()
    private val repo = WalletRepository(app, db.walletDao(), profileId)
    private val financeAccounts = RoomFinancialAccountRepository(db, db.financeDao())
    private val financeEvents = RoomBalanceEventRepository(db, db.financeDao())
    private val bindings = RoomAccountBindingRepository(db, db.financeDao(), financeEvents)
    val bindableAccounts = (if (isRemote) flowOf(emptyList()) else financeAccounts.observeAccounts(profileId).map { list -> list.filterNot { it.archived } })
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun binding(entryId: String) = bindings.observeBinding(profileId, entryId)
    fun bind(entryId: String, accountId: String?) = launch {
        if (accountId == null) bindings.unbind(profileId, entryId) else bindings.bind(profileId, entryId, accountId)
    }
    val cards = repo.cards.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val library = db.walletDao().library().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val libraryReferences = db.walletDao().libraryReferences().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun addFromLibrary(entryId: String) = launch { db.walletDao().addToProfile(profileId, entryId) }
    fun permanentlyDelete(entryId: String) = launch { repo.permanentlyDelete(entryId) }
    val profile = repo.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val forcedHide = MutableStateFlow(false)
    private val privacyMutex = Mutex()
    private var privacyGeneration = 0
    private val savedHide = app.settings.data.map { it[HIDE_BALANCES] ?: false }
    val hideBalances = combine(savedHide, forcedHide) { saved, forced -> saved || forced }.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setHideBalances(hide: Boolean) {
        val generation = ++privacyGeneration
        if (hide) forcedHide.value = true
        launch {
            privacyMutex.withLock {
                if (generation != privacyGeneration) return@withLock
                app.settings.edit { it[HIDE_BALANCES] = hide }
                savedHide.first { it == hide }
                if (generation == privacyGeneration) forcedHide.value = false
            }
        }
    }
    fun setCardBalance(entryId: String, shown: Boolean) = launch { db.walletDao().setShowBalance(profileId, entryId, shown) }
    private val remoteRepo = com.cardfolio.app.wealthfolio.RemoteRepository(app, db)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val remoteConnection = db.remoteDao().observeConnection(profileId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val remoteAccounts = remoteConnection.flatMapLatest { c -> if (c == null) flowOf(emptyList()) else db.remoteDao().observeAccounts(c.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun remoteBinding(entryId: String) = db.remoteDao().observeBinding(profileId, entryId)
    fun bindRemote(entryId: String, accountId: String?, expectedConnectionId: String? = null) = launch { remoteRepo.bind(profileId, entryId, accountId, expectedConnectionId) }
    private val balanceReloads = MutableStateFlow(0)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val balanceState = balanceReloads.flatMapLatest {
        if (isRemote) {
            combine(db.remoteDao().observeConnection(profileId), remoteAccounts, db.remoteDao().observeBindings(profileId)) { connection, accounts, links ->
                val byId = accounts.associateBy { it.accountId }
                WalletBalanceState.Ready(links.associate { link ->
                    val account = byId[link.accountId]?.takeIf { connection != null && link.connectionId == connection.id && it.connectionId == connection.id }
                    val amount = runCatching {
                        val value = requireNotNull(account?.value).toBigDecimal()
                        val digits = java.util.Currency.getInstance(account.currency).defaultFractionDigits
                        require(digits >= 0)
                        Money.fromMinorUnits(value.setScale(digits, java.math.RoundingMode.HALF_EVEN).movePointRight(digits).longValueExact(), account.currency)
                    }.getOrNull()
                    val stale = account?.stale == true
                    val cacheStatus = when { connection?.lastFailure == "AUTH" -> "缓存（认证失败）"; connection?.lastFailure != null -> "缓存（刷新失败）"; stale -> "未在本次结果中，显示缓存"; account != null -> "缓存"; else -> null }
                    val label = listOfNotNull(account?.valueType, cacheStatus).joinToString(" · ").ifEmpty { null }
                    val note = if (connection?.authMode != "REST" && account?.type in setOf("SECURITIES", "CRYPTOCURRENCY") && account?.value != null) "资产市值暂不支持" else null
                    val unavailable = if (connection?.authMode == "REST" && account?.type in setOf("SECURITIES", "CRYPTOCURRENCY")) "估值不可用" else null
                    link.entryId to CardBalance(account?.name ?: "远程账户不存在", amount, false, label = label, syncedAt = account?.cachedAt, note = note, unavailable = unavailable, dataTime = account?.updatedAt)
                }) as WalletBalanceState
            }.onStart { emit(WalletBalanceState.Loading) }.catch { emit(WalletBalanceState.Error) }
        } else combine(db.financeDao().observeProfileBindings(profileId), db.financeDao().observeAccounts(profileId), db.financeDao().observeProfileSnapshots(profileId), db.financeDao().observeProfileTransactions(profileId)) { links, accounts, snapshots, transactions ->
            withContext(Dispatchers.Default) {
                val byAccount = accounts.associate { row ->
                    val account = row.toModel()
                    val balance = runCatching { BalanceCalculator.calculate(account, snapshots.filter { it.accountId == row.id }.map { it.toModel() }, transactions.filter { it.accountId == row.id }.map { it.toModel() }, Instant.now()) }.getOrNull()
                    row.id to CardBalance(account.name, balance, account.archived)
                }
                WalletBalanceState.Ready(links.associate { link -> link.entryId to (byAccount[link.accountId] ?: CardBalance("账户", null, false)) }) as WalletBalanceState
            }
        }.onStart { emit(WalletBalanceState.Loading) }.catch { emit(WalletBalanceState.Error) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WalletBalanceState.Loading)
    fun retryBalances() { balanceReloads.update { it + 1 } }
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private var saveJob: Job? = null
    private var activeOperations = 0
    fun canSwitchProfile(): Boolean = activeOperations == 0 && saveJob?.isActive != true
    init { launch { repo.initialize() } }
    private fun launch(block: suspend () -> Unit) {
        activeOperations++
        viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "操作失败" }
            finally { activeOperations-- }
        }
    }
    fun clearError() { _error.value = null }
    fun setLayout(layout: String) = launch { repo.layout(layout) }
    fun rename(name: String) = launch {
        val value = name.trim()
        require(value.isNotEmpty() && value.length <= 60 && value.none(Char::isISOControl)) { "名称须为 1 至 60 个字符，且不能包含控制字符" }
        repo.rename(value)
    }
    fun delete(id: String) = launch { repo.delete(id) }
    fun move(id: String, delta: Int) = launch { repo.move(id, delta) }
    fun reorder(ids: List<String>, done: (Boolean) -> Unit) {
        activeOperations++
        viewModelScope.launch {
            try { repo.reorder(ids); done(true) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "排序失败"; done(false) }
            finally { activeOperations-- }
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
