package com.cardfolio.app

import android.app.Application
import android.content.Context
import android.net.Uri
import com.cardfolio.app.finance.data.RoomFinancialAccountRepository
import com.cardfolio.app.finance.Money
import com.cardfolio.app.fx.FxRateRepository
import com.cardfolio.app.fx.FxRates
import com.cardfolio.app.finance.data.RoomBalanceEventRepository
import com.cardfolio.app.finance.data.RoomAccountBindingRepository
import androidx.datastore.preferences.core.edit
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class CardBalance(val accountName: String, val amount: Money?, val archived: Boolean, val loading: Boolean = false, val label: String? = null, val syncedAt: Long? = null, val note: String? = null, val unavailable: String? = null, val dataTime: String? = null, val subtotals: List<Money> = emptyList(), val converted: Boolean = false)
sealed interface WalletBalanceState {
    data object Loading : WalletBalanceState
    data class Ready(val cards: Map<String, CardBalance>) : WalletBalanceState
    data object Error : WalletBalanceState
}
class WalletViewModel(private val app: Application, val profileId: String, val isRemote: Boolean = false,
    database: WalletDatabase? = null, settingsStore: DataStore<Preferences>? = null, remoteContext: Context? = null,
    fxRepository: FxRateRepository? = null) : AndroidViewModel(app) {
    private val db = database ?: AppStorage.openDatabase(app)
    private val settings = settingsStore ?: app.settings
    private val fxRates = fxRepository ?: FxRateRepository(settings)
    private val repo = WalletRepository(app, db.walletDao(), profileId)
    private val financeAccounts = RoomFinancialAccountRepository(db, db.financeDao())
    private val financeEvents = RoomBalanceEventRepository(db, db.financeDao())
    private val bindings = RoomAccountBindingRepository(db, db.financeDao(), financeEvents)
    val allAccounts = (if (isRemote) flowOf(emptyList()) else financeAccounts.observeAccounts(profileId))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val bindableAccounts = allAccounts.map { list -> list.filterNot { it.archived } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun binding(entryId: String) = bindings.observeBinding(profileId, entryId)
    fun bindingIds(entryId: String): Flow<Set<String>> =
        if (isRemote) db.remoteDao().observeBindingsForEntry(profileId, entryId).map { rows -> rows.map { it.accountId }.toSet() }
        else bindings.observeBindings(profileId, entryId).map { rows -> rows.map { it.accountId }.toSet() }
    fun bind(entryId: String, accountId: String?) = launch {
        if (accountId == null) bindings.unbind(profileId, entryId) else bindings.bind(profileId, entryId, accountId)
    }
    fun setBindings(entryId: String, accountIds: Set<String>, displayCurrency: String?) = launch {
        bindings.setBindings(profileId, entryId, accountIds, displayCurrency)
    }
    val bindingCounts: StateFlow<Map<String, Int>?> = (if (isRemote) {
        db.remoteDao().observeBindings(profileId).map { rows -> rows.groupingBy { it.entryId }.eachCount() }
    } else {
        db.financeDao().observeProfileBindings(profileId).map { rows -> rows.groupingBy { it.entryId }.eachCount() }
    }).map<Map<String, Int>, Map<String, Int>?> { it }
        .catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val cards = repo.cards.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val library = db.walletDao().library().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val libraryReferences = db.walletDao().libraryReferences().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun addFromLibrary(entryId: String) = launch { db.walletDao().addToProfile(profileId, entryId) }
    fun permanentlyDelete(entryId: String) = launch { repo.permanentlyDelete(entryId) }
    val profile = repo.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val forcedHide = MutableStateFlow(false)
    private val privacyMutex = Mutex()
    private var privacyGeneration = 0
    private val savedHide = settings.data.map { it[HIDE_BALANCES] ?: false }
    val hideBalances = combine(savedHide, forcedHide) { saved, forced -> saved || forced }.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setHideBalances(hide: Boolean) {
        val generation = ++privacyGeneration
        if (hide) forcedHide.value = true
        launch {
            privacyMutex.withLock {
                if (generation != privacyGeneration) return@withLock
                DataSafetyCoordinator.locked { settings.edit { it[HIDE_BALANCES] = hide } }
                savedHide.first { it == hide }
                if (generation == privacyGeneration) forcedHide.value = false
            }
        }
    }
    fun setCardBalance(entryId: String, shown: Boolean) = launch { db.walletDao().setShowBalance(profileId, entryId, shown) }
    private val remoteRepo = com.cardfolio.app.wealthfolio.RemoteRepository(remoteContext ?: app, db)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val remoteConnection = db.remoteDao().observeConnection(profileId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val remoteAccounts = remoteConnection.flatMapLatest { c -> if (c == null) flowOf(emptyList()) else db.remoteDao().observeAccounts(c.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun remoteBinding(entryId: String) = db.remoteDao().observeBinding(profileId, entryId)
    fun remoteBindingIds(entryId: String) = db.remoteDao().observeBindingsForEntry(profileId, entryId).map { rows -> rows.map { it.accountId }.toSet() }
    fun bindRemote(entryId: String, accountId: String?, expectedConnectionId: String? = null) = launch { remoteRepo.bind(profileId, entryId, accountId, expectedConnectionId) }
    fun setRemoteBindings(entryId: String, accountIds: Set<String>, displayCurrency: String?, expectedConnectionId: String?) = launch {
        remoteRepo.setBindings(profileId, entryId, accountIds, displayCurrency, expectedConnectionId)
    }
    private val balanceProvider: com.cardfolio.app.finance.BalanceProvider =
        if (isRemote) com.cardfolio.app.wealthfolio.WealthfolioBalanceProvider(db.remoteDao()) { remoteRepo.refresh(it) }
        else com.cardfolio.app.finance.ManualBalanceProvider(financeAccounts, financeEvents)
    private data class BindingRef(val entryId: String, val accountId: String)
    private val bindingRefs: Flow<List<BindingRef>> =
        if (isRemote) db.remoteDao().observeBindings(profileId).map { rows -> rows.map { BindingRef(it.entryId, it.accountId) } }
        else db.financeDao().observeProfileBindings(profileId).map { rows -> rows.map { BindingRef(it.entryId, it.accountId) } }
    private val _remoteRefreshing = MutableStateFlow(false)
    val remoteRefreshing = _remoteRefreshing.asStateFlow()
    fun refreshRemote() {
        if (!isRemote || !_remoteRefreshing.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                balanceProvider.refresh(profileId).exceptionOrNull()?.let { _error.value = it.message ?: "刷新失败" }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _remoteRefreshing.value = false
            }
        }
    }
    /** Refresh once per screen creation, but only when the Wealthfolio server answers. */
    private fun autoRefreshOnOpen() {
        viewModelScope.launch {
            val connection = withTimeoutOrNull(10_000) { remoteConnection.filterNotNull().first() } ?: return@launch
            if (connection.url.isBlank()) return@launch
            if (remoteRepo.reachable(profileId)) refreshRemote()
        }
    }
    private val balanceReloads = MutableStateFlow(0)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val rawBalances: Flow<Map<String, List<CardBalancePart>>> = balanceReloads.flatMapLatest {
        combine(balanceProvider.observe(profileId), bindingRefs) { balances, links ->
            links.groupBy { it.entryId }.mapValues { (_, rows) ->
                rows.sortedBy { it.accountId }.map { link ->
                    val account = balances[link.accountId]
                    val missingName = if (isRemote) "远程账户不存在" else "账户"
                    val missingUnavailable = if (isRemote) "远程账户不存在" else "账户不存在"
                    CardBalancePart(
                        accountId = link.accountId,
                        accountName = account?.accountName ?: missingName,
                        amount = account?.amount,
                        archived = account?.archived == true,
                        label = account?.label,
                        note = account?.note,
                        unavailable = account?.unavailable ?: if (account == null) missingUnavailable else null,
                        syncedAt = account?.syncedAt,
                        dataTime = account?.dataTime,
                    )
                }
            }
        }
    }
    val balanceState = combine(rawBalances, repo.cards, fxRates.rates) { raw, cards, rates ->
        val currencyByEntry = cards.associate { it.entry.id to it.displayCurrency }
        WalletBalanceState.Ready(raw.mapNotNull { (entryId, parts) ->
            aggregateCardBalance(parts, currencyByEntry[entryId], rates)?.let { entryId to it }
        }.toMap()) as WalletBalanceState
    }.onStart { emit(WalletBalanceState.Loading) }.catch { emit(WalletBalanceState.Error) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WalletBalanceState.Loading)
    fun retryBalances() { balanceReloads.update { it + 1 } }
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private var saveJob: Job? = null
    private val _savingSession = MutableStateFlow<String?>(null)
    val savingSession = _savingSession.asStateFlow()
    private val _lastSaveResult = MutableStateFlow<SaveResult?>(null)
    val lastSaveResult = _lastSaveResult.asStateFlow()
    data class SaveResult(val sessionId: String, val success: Boolean)
    private var activeOperations = 0
    fun canSwitchProfile(): Boolean = activeOperations == 0 && saveJob?.isActive != true
    init {
        launch { repo.initialize() }
        if (isRemote) autoRefreshOnOpen()
        viewModelScope.launch {
            combine(rawBalances, repo.cards) { raw, cards ->
                cards.any { card ->
                    val target = card.displayCurrency
                    target != null && raw[card.entry.id].orEmpty().any { part ->
                        part.amount?.currencyCode?.let { it != target } == true
                    }
                }
            }.distinctUntilChanged()
                // balanceState owns the user-visible error; this auxiliary FX collector must
                // not crash the process when an account or profile disappears mid-emission.
                .catch { }
                .collect { needed -> if (needed) fxRates.refreshIfNeeded() }
        }
    }
    private fun launch(block: suspend () -> Unit) {
        activeOperations++
        viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                android.util.Log.e("WalletViewModel", "operation failed", e)
                _error.value = e.message ?: "操作失败"
            }
            finally { activeOperations-- }
        }
    }
    fun clearError() { _error.value = null }
    fun updateMetadata(id: String, kind: CardKind, network: String?, tier: String?) = launch { repo.updateMetadata(id, kind, network, tier) }
    fun setLayout(layout: String) = launch { repo.layout(layout) }
    fun rename(name: String) = launch {
        val value = name.trim()
        require(value.isNotEmpty() && value.length <= 60 && value.none(Char::isISOControl)) { "名称须为 1 至 60 个字符，且不能包含控制字符" }
        repo.rename(value)
    }
    fun delete(id: String) = launch { repo.delete(id) }
    fun reorder(ids: List<String>, done: (Boolean) -> Unit) {
        activeOperations++
        viewModelScope.launch {
            try { repo.reorder(ids); done(true) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "排序失败"; done(false) }
            finally { activeOperations-- }
        }
    }
    fun save(sessionId: String, existing: DisplayCard?, name: String, description: String, category: String, image: Uri?, fit: String, ratio: Float, corner: Int, zoom: Float, offsetX: Float, offsetY: Float, overlay: CardOverlaySettings, cardKind: CardKind?, network: String?, tier: String?, done: (Boolean) -> Unit) {
        if (saveJob?.isActive == true) {
            _error.value = "上一项保存仍在进行，请稍后重试"
            done(false)
            return
        }
        _savingSession.value = sessionId
        saveJob = viewModelScope.launch {
            var success = false
            try {
                repo.save(existing, name, description, category, image, fit, ratio, corner, zoom, offsetX, offsetY, overlay, cardKind, network, tier)
                success = true
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "操作失败" }
            finally {
                if (_savingSession.value == sessionId) _savingSession.value = null
                _lastSaveResult.value = SaveResult(sessionId, success)
            }
            done(success)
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
