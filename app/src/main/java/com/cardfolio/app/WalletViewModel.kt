package com.cardfolio.app

import android.app.Application
import android.content.Context
import android.net.Uri
import com.cardfolio.app.finance.data.RoomFinancialAccountRepository
import com.cardfolio.app.finance.data.toModel
import com.cardfolio.app.finance.BalanceCalculator
import com.cardfolio.app.finance.Money
import com.cardfolio.app.fx.FxRateRepository
import com.cardfolio.app.fx.FxRates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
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
    private val _remoteRefreshing = MutableStateFlow(false)
    val remoteRefreshing = _remoteRefreshing.asStateFlow()
    fun refreshRemote() {
        if (!isRemote || !_remoteRefreshing.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                remoteRepo.refresh(profileId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: "刷新失败"
            } finally {
                _remoteRefreshing.value = false
            }
        }
    }
    private val balanceReloads = MutableStateFlow(0)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val rawBalances: Flow<Map<String, List<CardBalancePart>>> = balanceReloads.flatMapLatest {
        if (isRemote) {
            combine(db.remoteDao().observeConnection(profileId), remoteAccounts, db.remoteDao().observeBindings(profileId)) { connection, accounts, links ->
                val byId = accounts.associateBy { it.accountId }
                links.groupBy { it.entryId }.mapValues { (_, rows) ->
                    rows.sortedBy { it.accountId }.map { link ->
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
                        val unavailable = when {
                            account == null -> "远程账户不存在"
                            connection?.authMode == "REST" && account.type in setOf("SECURITIES", "CRYPTOCURRENCY") -> "估值不可用"
                            else -> null
                        }
                        CardBalancePart(
                            accountId = link.accountId,
                            accountName = account?.name ?: "远程账户不存在",
                            amount = amount,
                            label = label,
                            note = note,
                            unavailable = unavailable,
                            syncedAt = account?.cachedAt,
                            dataTime = account?.updatedAt,
                        )
                    }
                }
            }
        } else combine(db.financeDao().observeProfileBindings(profileId), db.financeDao().observeAccounts(profileId), db.financeDao().observeProfileSnapshots(profileId), db.financeDao().observeProfileTransactions(profileId)) { links, accounts, snapshots, transactions ->
            withContext(Dispatchers.Default) {
                val byAccount = accounts.associate { row ->
                    val account = row.toModel()
                    val balance = runCatching { BalanceCalculator.calculate(account, snapshots.filter { it.accountId == row.id }.map { it.toModel() }, transactions.filter { it.accountId == row.id }.map { it.toModel() }, Instant.now()) }.getOrNull()
                    row.id to Triple(account.name, account.archived, balance)
                }
                links.groupBy { it.entryId }.mapValues { (_, rows) ->
                    rows.sortedBy { it.accountId }.map { link ->
                        val account = byAccount[link.accountId]
                        CardBalancePart(
                            accountId = link.accountId,
                            accountName = account?.first ?: "账户",
                            amount = account?.third,
                            archived = account?.second == true,
                            unavailable = if (account == null) "账户不存在" else null,
                        )
                    }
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
    private var activeOperations = 0
    fun canSwitchProfile(): Boolean = activeOperations == 0 && saveJob?.isActive != true
    init {
        launch { repo.initialize() }
        viewModelScope.launch {
            combine(rawBalances, repo.cards) { raw, cards ->
                cards.any { card ->
                    val target = card.displayCurrency
                    target != null && raw[card.entry.id].orEmpty().any { part ->
                        part.amount?.currencyCode?.let { it != target } == true
                    }
                }
            }.distinctUntilChanged().collect { needed -> if (needed) fxRates.refreshIfNeeded() }
        }
    }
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
    fun moveToEdge(id: String, first: Boolean) = launch { repo.moveToEdge(id, first) }
    fun reorder(ids: List<String>, done: (Boolean) -> Unit) {
        activeOperations++
        viewModelScope.launch {
            try { repo.reorder(ids); done(true) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: "排序失败"; done(false) }
            finally { activeOperations-- }
        }
    }
    fun save(existing: DisplayCard?, name: String, description: String, category: String, image: Uri?, fit: String, ratio: Float, corner: Int, zoom: Float, offsetX: Float, offsetY: Float, overlay: CardOverlaySettings, done: (Boolean) -> Unit) {
        if (saveJob?.isActive == true) {
            _error.value = "上一项保存仍在进行，请稍后重试"
            done(false)
            return
        }
        saveJob = viewModelScope.launch {
            try {
                repo.save(existing, name, description, category, image, fit, ratio, corner, zoom, offsetX, offsetY, overlay)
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
