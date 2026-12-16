package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.BindingConflict
import com.shettydev.cardfolio.finance.DuplicateBindingException
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import com.shettydev.cardfolio.finance.data.toModel
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.defaultCurrencyCode
import com.shettydev.cardfolio.fx.FxRateRepository
import com.shettydev.cardfolio.fx.FxRates
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import com.shettydev.cardfolio.finance.data.RoomAccountBindingRepository
import androidx.datastore.preferences.core.edit
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class CardBalance(val accountName: String, val amount: Money?, val archived: Boolean, val loading: Boolean = false, val label: List<TextRef> = emptyList(), val syncedAt: Long? = null, val note: List<TextRef> = emptyList(), val unavailable: List<TextRef> = emptyList(), val dataTime: String? = null, val subtotals: List<Money> = emptyList(), val converted: Boolean = false, val missingRate: Boolean = false, val perCurrency: List<Money> = emptyList(), val missingAccounts: List<MissingBalanceAccount> = emptyList())
/** Rates shown to the balance UI; [pending] is true while the first snapshot is still loading. */
data class FxUiState(val rates: FxRates?, val pending: Boolean)
sealed interface WalletBalanceState {
    data object Loading : WalletBalanceState
    data class Ready(val cards: Map<String, CardBalance>) : WalletBalanceState
    data object Error : WalletBalanceState
}
/** A pending save that must be confirmed because newly selected accounts are already bound. */
data class PendingBindingConfirmation(
    val entryId: String,
    val accountIds: Set<String>,
    val displayCurrency: String?,
    val connectionId: String?,
    val conflicts: List<BindingConflict>,
)
class WalletViewModel(private val appScope: AppScope, val profileId: String, val isRemote: Boolean = false,
    database: WalletDatabase? = null, settingsStore: DataStore<Preferences>? = null,
    fxRepository: FxRateRepository? = null) : ViewModel() {
    private val db = database ?: appScope.database
    private val settings = settingsStore ?: appScope.settings
    val primaryCurrency: StateFlow<String?> = settings.data
        .map { it[PRIMARY_CURRENCY] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val fxNeeded = MutableStateFlow(false)
    private val fxFailed = MutableStateFlow(false)
    private val fxRates = fxRepository ?: FxRateRepository(settings)
    private val fxUi: StateFlow<FxUiState> = combine(fxRates.rates, fxFailed) { rates, failed ->
        FxUiState(rates, pending = rates == null && !failed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FxUiState(null, pending = true))
    private val repo = WalletRepository(appScope.platform, db.walletDao(), profileId)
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
    fun setPrimaryCurrency(code: String) = launch {
        val value = code.trim().uppercase()
        Money.zero(value)
        DataSafetyCoordinator.locked { settings.edit { it[PRIMARY_CURRENCY] = value } }
    }
    private val _bindingConflict = MutableStateFlow<PendingBindingConfirmation?>(null)
    val bindingConflict = _bindingConflict.asStateFlow()
    fun setBindings(entryId: String, accountIds: Set<String>, displayCurrency: String?) =
        submitBindings(entryId, accountIds, displayCurrency, emptySet())
    private fun submitBindings(
        entryId: String,
        accountIds: Set<String>,
        displayCurrency: String?,
        confirmedConflicts: Set<AccountIdentity>,
    ) {
        _bindingConflict.value = null
        activeOperations++
        viewModelScope.launch {
            try {
                bindings.setBindings(profileId, entryId, accountIds, displayCurrency, confirmedConflicts)
            } catch (e: DuplicateBindingException) {
                _bindingConflict.value = PendingBindingConfirmation(entryId, accountIds, displayCurrency, null, e.conflicts)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: AppLocale.text(CardfolioResources.string.error_generic)
            } finally {
                activeOperations--
            }
        }
    }
    fun confirmBindingConflict() {
        val pending = _bindingConflict.value ?: return
        _bindingConflict.value = null
        val confirmed = pending.conflicts.map { it.identity }.toSet()
        if (pending.connectionId == null) {
            submitBindings(pending.entryId, pending.accountIds, pending.displayCurrency, confirmed)
        } else {
            submitRemoteBindings(pending.entryId, pending.accountIds, pending.displayCurrency, pending.connectionId, confirmed)
        }
    }
    fun cancelBindingConflict() { _bindingConflict.value = null }
    val bindingCounts: StateFlow<Map<String, Int>?> = (if (isRemote) {
        // A card with a Wealthfolio binding shows the remote balance only. Local accounts fill in
        // for cards that have no remote binding, so both sources share one visibility count.
        combine(
            db.remoteDao().observeBindings(profileId),
            db.financeDao().observeProfileBindings(profileId),
        ) { remote, local ->
            val remoteCounts = remote.groupingBy { it.entryId }.eachCount()
            val localCounts = local.groupingBy { it.entryId }.eachCount()
            (remoteCounts.keys + localCounts.keys).associateWith { entryId ->
                remoteCounts[entryId] ?: localCounts.getValue(entryId)
            }
        }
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
    private val exclusions = db.walletDao().observeExcludedAccounts(profileId)
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), replay = 1)
    val excludedAccounts = exclusions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    fun setAccountIncluded(identity: AccountIdentity, included: Boolean) = launch {
        require(identity.profileId == profileId)
        DataSafetyCoordinator.locked { db.walletDao().setAccountIncluded(identity, included) }
    }
    private val remoteRepo = com.shettydev.cardfolio.wealthfolio.RemoteRepository(db, secrets = appScope.credentials)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val remoteConnection = db.remoteDao().observeConnection(profileId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val remoteAccounts = remoteConnection.flatMapLatest { c -> if (c == null) flowOf(emptyList()) else db.remoteDao().observeAccounts(c.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val historyController = CardHistoryController(
        scope = viewModelScope,
        loader = { request -> loadCardHistory(request) },
    )
    private val rawCardHistory: StateFlow<CardHistoryUiState> = historyController.state

    /**
     * Ready history with the card's cross-currency total added in its own currency. Deferred so
     * the flow can read [cardCurrencies], and recomputed whenever the FX snapshot changes rather
     * than freezing the rate that was current when the request was cached.
     */
    val cardHistory: StateFlow<CardHistoryUiState> by lazy {
        combine(rawCardHistory, fxUi, cardCurrencies) { state, fx, currencies ->
            if (state is CardHistoryUiState.Ready) {
                CardHistoryUiState.Ready(
                    state.entryId,
                    withTotalSeries(state.history, currencies[state.entryId], fx.rates),
                    state.fromCache,
                )
            } else {
                state
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CardHistoryUiState.Idle)
    }
    private var historyRange = HistoryRange.YEAR
    private var historyLookup: Job? = null

    /**
     * Every input an already-loaded history was read from: the selected connection, its auth mode,
     * and both binding kinds per card. A manual profile has no connection, which is itself a value
     * that changes when the profile source does.
     */
    private fun historyBindings(): Flow<HistoryBindings> =
        combine(
            if (isRemote) remoteConnection else flowOf(null),
            db.financeDao().observeProfileBindings(profileId),
            if (isRemote) db.remoteDao().observeBindings(profileId) else flowOf(emptyList()),
        ) { connection, localRows, remoteRows ->
            HistoryBindings(
                connectionId = connection?.id,
                authMode = connection?.authMode,
                url = connection?.url,
                local = localRows.groupBy({ it.entryId }, { it.accountId })
                    .mapValues { (_, ids) -> ids.sorted() },
                remote = remoteRows.groupBy({ it.entryId }, { it.accountId })
                    .mapValues { (_, ids) -> ids.sorted() },
            )
        }

    /**
     * Reads the series behind one request: upstream valuations for remote accounts, the local
     * ledger for manual ones, then merges same-currency totals over their common dates.
     */
    private suspend fun loadCardHistory(request: HistoryRequest): HistoryLoad {
        var cachedAt: Long? = null
        val series = ArrayList<HistorySeries>()
        if (request.remoteAccountIds.isNotEmpty()) {
            val connectionId = requireNotNull(request.connectionId) { "Remote accounts require a connection" }
            val remote = remoteRepo.history(
                profileId = profileId,
                entryId = request.entryId,
                connectionId = connectionId,
                accountIds = request.remoteAccountIds,
                startDate = request.startDate,
                endDate = request.endDate,
            )
            cachedAt = remote.cachedAt
            series += remoteHistorySeries(remote.accounts, request)
        }
        if (request.localAccountIds.isNotEmpty()) {
            val dao = db.financeDao()
            val accounts = dao.accounts(profileId)
                .filter { it.id in request.localAccountIds }
                .map { it.toModel() }
            val snapshots = accounts.associate { it.id to dao.snapshots(it.id).map { row -> row.toModel() } }
            val transactions = accounts.associate { it.id to dao.transactions(it.id).map { row -> row.toModel() } }
            series += localHistorySeries(accounts, snapshots, transactions, request)
        }
        return HistoryLoad(mergeHistorySeries(series), cachedAt)
    }

    /**
     * Resolves both binding kinds for the card, then starts (or reuses) one history request.
     * Unsupported upstream account kinds are rejected here so the UI never asks for a curve
     * upstream cannot represent honestly; local ledger accounts are always readable.
     */
    fun requestCardHistory(entryId: String) {
        val current = historyController.state.value
        if (current is CardHistoryUiState.Loading && current.entryId == entryId) return
        // Opening a different card starts from the default window again. The range is a per-card
        // view choice, so carrying one card's 3M over to the next card hid the 1Y default.
        if (current.entryId != entryId) historyRange = HistoryRange.YEAR
        historyLookup?.cancel()
        historyLookup = viewModelScope.launch {
            try {
                val localIds = db.financeDao().bindingsForEntry(profileId, entryId)
                    .map { it.accountId }.distinct().sorted()
                // A manual profile never reads upstream bindings; a Wealthfolio profile reads both,
                // because one card may hold a remote and a local account at the same time.
                val connection = if (isRemote) remoteConnection.firstOrNull() else null
                val remoteIds = if (!isRemote) {
                    emptyList()
                } else {
                    db.remoteDao().bindingsForEntry(profileId, entryId)
                        .map { it.accountId }.distinct().sorted()
                }
                var visibleRemoteIds = remoteIds
                if (connection != null && remoteIds.isNotEmpty()) {
                    val accounts = db.remoteDao().accounts(connection.id)
                        .filter { it.accountId in remoteIds }
                        .associate { it.accountId to HistoryAccount(it.accountId, it.currency, it.type) }
                    val support = historySupport(connection.authMode, remoteIds.toSet(), accounts)
                    if (support != HistorySupport.SUPPORTED) {
                        // Upstream cannot value these accounts. Without a local ledger there is
                        // nothing honest to draw; with one, the local curve is still real and the
                        // source label names it instead of implying a complete card total.
                        if (localIds.isEmpty()) {
                            // Non-null by the branch above: only SUPPORTED has no message.
                            val message = checkNotNull(historySupportMessageRes(support)) { "SUPPORTED has no message" }
                            historyController.unsupported(entryId, support, TextRef.Resource(message))
                            return@launch
                        }
                        visibleRemoteIds = emptyList()
                    }
                }
                if (visibleRemoteIds.isEmpty() && localIds.isEmpty()) {
                    historyController.unsupported(
                        entryId,
                        HistorySupport.UNBOUND,
                        TextRef.Resource(checkNotNull(historySupportMessageRes(HistorySupport.UNBOUND))),
                    )
                    return@launch
                }
                historyController.show(
                    HistoryRequest.create(entryId, connection?.id, visibleRemoteIds, localIds, historyRange)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                historyController.unsupported(
                    entryId,
                    HistorySupport.MISSING_ACCOUNT,
                    TextRef.Resource(CardfolioResources.string.error_history_unavailable),
                )
            }
        }
    }

    fun setCardHistoryRange(range: HistoryRange) {
        historyRange = range
        historyController.changeRange(range)
    }

    fun retryCardHistory() = historyController.retry()
    fun remoteBinding(entryId: String) = db.remoteDao().observeBinding(profileId, entryId)
    fun remoteBindingIds(entryId: String) = db.remoteDao().observeBindingsForEntry(profileId, entryId).map { rows -> rows.map { it.accountId }.toSet() }
    fun bindRemote(entryId: String, accountId: String?, expectedConnectionId: String? = null) = launch { remoteRepo.bind(profileId, entryId, accountId, expectedConnectionId) }
    fun setRemoteBindings(entryId: String, accountIds: Set<String>, displayCurrency: String?, expectedConnectionId: String?) =
        submitRemoteBindings(entryId, accountIds, displayCurrency, expectedConnectionId, emptySet())
    private fun submitRemoteBindings(
        entryId: String,
        accountIds: Set<String>,
        displayCurrency: String?,
        expectedConnectionId: String?,
        confirmedConflicts: Set<AccountIdentity>,
    ) {
        _bindingConflict.value = null
        activeOperations++
        viewModelScope.launch {
            try {
                remoteRepo.setBindings(profileId, entryId, accountIds, displayCurrency, expectedConnectionId, confirmedConflicts)
            } catch (e: DuplicateBindingException) {
                val connectionId = e.conflicts.firstOrNull()?.identity?.connectionId
                _bindingConflict.value = PendingBindingConfirmation(entryId, accountIds, displayCurrency, connectionId, e.conflicts)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: AppLocale.text(CardfolioResources.string.error_generic)
            } finally {
                activeOperations--
            }
        }
    }
    private val balanceProvider: com.shettydev.cardfolio.finance.BalanceProvider =
        if (isRemote) com.shettydev.cardfolio.wealthfolio.WealthfolioBalanceProvider(db.remoteDao()) { remoteRepo.refresh(it) }
        else com.shettydev.cardfolio.finance.ManualBalanceProvider(financeAccounts, financeEvents)
    private val remoteBalanceProvider =
        com.shettydev.cardfolio.wealthfolio.WealthfolioBalanceProvider(db.remoteDao()) { remoteRepo.refresh(it) }
    private val localBalanceProvider =
        com.shettydev.cardfolio.finance.ManualBalanceProvider(financeAccounts, financeEvents)
    private data class BindingRef(
        val entryId: String,
        val connectionId: String?,
        val accountId: String,
        val remote: Boolean,
    )
    private val bindingRefs: Flow<List<BindingRef>> =
        if (isRemote) combine(
            db.remoteDao().observeBindings(profileId).map { rows ->
                rows.map { BindingRef(it.entryId, it.connectionId, it.accountId, remote = true) }
            },
            db.financeDao().observeProfileBindings(profileId).map { rows ->
                rows.map { BindingRef(it.entryId, null, it.accountId, remote = false) }
            },
        ) { remote, local ->
            val remoteEntries = remote.map { it.entryId }.toSet()
            remote + local.filter { it.entryId !in remoteEntries }
        } else db.financeDao().observeProfileBindings(profileId).map { rows ->
            rows.map { BindingRef(it.entryId, null, it.accountId, remote = false) }
        }
    private val _remoteRefreshing = MutableStateFlow(false)
    val remoteRefreshing = _remoteRefreshing.asStateFlow()
    fun refreshRemote() {
        if (!isRemote || !_remoteRefreshing.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                balanceProvider.refresh(profileId).exceptionOrNull()?.let { _error.value = it.message ?: AppLocale.text(CardfolioResources.string.error_refresh_failed) }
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
        if (isRemote) {
            combine(
                remoteBalanceProvider.observe(profileId),
                localBalanceProvider.observe(profileId),
                bindingRefs,
            ) { remote, local, links -> cardBalanceParts(links, remote, local) }
        } else {
            combine(localBalanceProvider.observe(profileId), bindingRefs) { local, links ->
                cardBalanceParts(links, null, local)
            }
        }
    }

    private fun cardBalanceParts(
        links: List<BindingRef>,
        remote: com.shettydev.cardfolio.finance.ProfileBalances?,
        local: com.shettydev.cardfolio.finance.ProfileBalances,
    ): Map<String, List<CardBalancePart>> = links.groupBy { it.entryId }.mapValues { (_, rows) ->
        rows.sortedWith(compareBy({ it.accountId }, { it.connectionId.orEmpty() })).map { link ->
            val account = (if (link.remote) remote else local)?.get(link.accountId)
            val missingName = if (link.remote) {
                AppLocale.text(CardfolioResources.string.wallet_remote_account_missing)
            } else {
                AppLocale.text(CardfolioResources.string.wallet_account_fallback)
            }
            val missingUnavailable = if (link.remote) {
                TextRef.Resource(CardfolioResources.string.wallet_remote_account_missing)
            } else {
                TextRef.Resource(CardfolioResources.string.wallet_account_missing)
            }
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
                identity = AccountIdentity(
                    source = if (link.remote) AccountSource.REMOTE else AccountSource.MANUAL,
                    profileId = profileId,
                    connectionId = link.connectionId,
                    accountId = link.accountId,
                ),
            )
        }
    }
    /**
     * The currency each card uses for its large balance and face overlay. An explicit card
     * currency wins; otherwise the currency holding the largest bound balance is used, and only
     * an unbound card falls back to the system locale. The global primary currency never leaks
     * into a card.
     */
    val cardCurrencies: StateFlow<Map<String, String>> = combine(repo.cards, rawBalances) { cards, raw ->
        val fallback = defaultCurrencyCode()
        cards.associate { card -> card.entry.id to cardCurrency(card, raw[card.entry.id], fallback) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val balanceState = combine(rawBalances, repo.cards, fxUi) { raw, cards, fx ->
        val fallback = defaultCurrencyCode()
        val currencyByEntry = cards.associate { card ->
            card.entry.id to cardCurrency(card, raw[card.entry.id], fallback)
        }
        WalletBalanceState.Ready(raw.mapNotNull { (entryId, parts) ->
            aggregateCardBalance(parts, currencyByEntry[entryId], fx.rates, fx.pending)?.let { entryId to it }
        }.toMap()) as WalletBalanceState
    }.onStart { emit(WalletBalanceState.Loading) }.catch { emit(WalletBalanceState.Error) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WalletBalanceState.Loading)
    /** Top-bar total computed from raw accounts, so duplicate card bindings never double-count. */
    private val totalCards = combine(repo.cards, exclusions) { cards, excluded -> cards to excluded }
    val totalBalance = combine(rawBalances, totalCards, primaryCurrency, fxUi, hideBalances) { raw, (cards, excluded), primary, fx, hidden ->
        totalAccountBalance(cards, raw, hidden, primary ?: defaultCurrencyCode(), fx.rates, fx.pending, excluded)
    }.catch {
        emit(if (hideBalances.value) TextRef.Resource(CardfolioResources.string.state_balance_hidden) else TextRef.Resource(CardfolioResources.string.state_balance_unavailable))
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TextRef.Resource(CardfolioResources.string.state_balance_hidden))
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
        // Local-only cache read so the first balance emission already sees stored rates.
        viewModelScope.launch { fxRates.loadCached() }
        if (isRemote) autoRefreshOnOpen()
        // A late history response must not survive a connection or binding change, and the card
        // back must not keep showing a curve read from accounts it no longer binds. Both binding
        // kinds take part because one card can hold a remote account and a manual ledger at the
        // same time, and a manual-only profile has no remote bindings to watch at all.
        historyController.invalidateOn(historyBindings()) { historyLookup?.cancel() }
        viewModelScope.launch {
            combine(rawBalances, repo.cards, primaryCurrency) { raw, cards, primary ->
                val primaryTarget = primary ?: defaultCurrencyCode()
                val needsPrimary = raw.values.flatten().any { part ->
                    part.amount?.currencyCode?.let { it != primaryTarget } == true
                }
                val needsCardTarget = cards.any { card ->
                    val target = cardCurrency(card, raw[card.entry.id], primaryTarget)
                    raw[card.entry.id].orEmpty().any { part ->
                        part.amount?.currencyCode?.let { it != target } == true
                    }
                }
                needsPrimary || needsCardTarget
            }.distinctUntilChanged()
                // balanceState owns the user-visible error; this auxiliary FX collector must
                // not crash the process when an account or profile disappears mid-emission.
                .catch { }
                .collect { needed -> fxNeeded.value = needed }
        }
        // Frankfurter/ECB is free; refresh every six hours while FX conversion is in use so a
        // long-lived session does not keep yesterday's reference rates forever. Failed fetches
        // retry with exponential backoff instead of waiting for the next six-hour tick.
        viewModelScope.launch {
            var backoff = FX_RETRY_INITIAL_MILLIS
            var force = false
            while (isActive) {
                if (!fxNeeded.value) {
                    fxNeeded.first { it }
                    backoff = FX_RETRY_INITIAL_MILLIS
                    force = false
                }
                val snapshot = try {
                    fxRates.refreshIfNeeded(force)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (snapshot == null) {
                    // No cache yet: retry sooner than the regular refresh cadence.
                    fxFailed.value = true
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(FX_RETRY_MAX_MILLIS)
                    force = false
                } else {
                    fxFailed.value = false
                    if (snapshot.stale) {
                        // Keep showing the cached rates, but retry until the service answers.
                        delay(backoff)
                        backoff = (backoff * 2).coerceAtMost(FX_RETRY_MAX_MILLIS)
                    } else {
                        backoff = FX_RETRY_INITIAL_MILLIS
                        delay(FX_REFRESH_CHECK_MILLIS)
                    }
                    force = true
                }
            }
        }
    }
    private fun launch(block: suspend () -> Unit) {
        activeOperations++
        viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                _error.value = e.message ?: AppLocale.text(CardfolioResources.string.error_generic)
            }
            finally { activeOperations-- }
        }
    }
    fun clearError() { _error.value = null }
        fun setLayout(layout: String) = launch { repo.layout(layout) }
    fun delete(id: String) = launch { repo.delete(id) }
    fun reorder(ids: List<String>, done: (Boolean) -> Unit) {
        activeOperations++
        viewModelScope.launch {
            try { repo.reorder(ids); done(true) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: AppLocale.text(CardfolioResources.string.error_sort_failed); done(false) }
            finally { activeOperations-- }
        }
    }
    fun save(sessionId: String, existing: DisplayCard?, name: String, description: String, provider: String, category: String, image: String?, fit: String, ratio: Float, corner: Int, zoom: Float, offsetX: Float, offsetY: Float, overlay: CardOverlaySettings, cardKind: CardKind?, network: String?, networkTiers: Map<String, String>, supportedCurrencies: Set<String>, spendCurrencyAuto: Boolean, displayCurrency: String?, clearImage: Boolean, done: (Boolean) -> Unit) {
        if (saveJob?.isActive == true) {
            _error.value = AppLocale.text(CardfolioResources.string.error_save_in_progress)
            done(false)
            return
        }
        _savingSession.value = sessionId
        saveJob = viewModelScope.launch {
            var success = false
            try {
                repo.save(existing, name, description, provider, category, image, fit, ratio, corner, zoom, offsetX, offsetY, overlay, cardKind, network, networkTiers, supportedCurrencies, spendCurrencyAuto, displayCurrency, clearImage)
                success = true
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = e.message ?: AppLocale.text(CardfolioResources.string.error_generic) }
            finally {
                _lastSaveResult.value = SaveResult(sessionId, success)
            }
            done(success)
        }
    }
    override fun onCleared() { db.close() }
    private companion object {
        const val FX_REFRESH_CHECK_MILLIS = 6L * 60 * 60 * 1000
        const val FX_RETRY_INITIAL_MILLIS = 30L * 1000
        const val FX_RETRY_MAX_MILLIS = 30L * 60 * 1000
    }
}

internal fun moveCard(ids: List<String>, id: String, delta: Int): List<String> {
    val from = ids.indexOf(id)
    if (from < 0 || ids.isEmpty()) return ids
    val to = (from + delta).coerceIn(0, ids.lastIndex)
    if (from == to) return ids
    return ids.toMutableList().apply { add(to, removeAt(from)) }
}
