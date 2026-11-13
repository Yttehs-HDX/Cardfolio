package com.shettydev.cardfolio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.BalanceEvent
import com.shettydev.cardfolio.finance.BalanceLedger
import com.shettydev.cardfolio.finance.BalanceManagedAccount
import com.shettydev.cardfolio.finance.BalanceManagementMode
import com.shettydev.cardfolio.finance.BalanceManagementPolicy
import com.shettydev.cardfolio.finance.BalanceRemoteSource
import com.shettydev.cardfolio.finance.BalanceSnapshot
import com.shettydev.cardfolio.finance.CurrencyMismatchException
import com.shettydev.cardfolio.finance.DuplicateBindingException
import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.finance.InvalidCurrencyException
import com.shettydev.cardfolio.finance.ManualProfileRequiredException
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.MoneyOverflowException
import com.shettydev.cardfolio.finance.MoneyParseException
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.ReadOnlyBalanceAccountException
import com.shettydev.cardfolio.finance.SnapshotNotFoundException
import com.shettydev.cardfolio.finance.Transaction
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.finance.TransactionNotFoundException
import com.shettydev.cardfolio.finance.defaultCurrencyCode
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import com.shettydev.cardfolio.finance.data.toModel
import com.shettydev.cardfolio.wealthfolio.toAccountBalance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DateTimeException
import java.time.Instant
import java.util.Locale

data class BalanceEntryDraft(
    val id: String? = null,
    val accountId: String? = null,
    val mode: BalanceManagementMode = BalanceManagementMode.SNAPSHOT,
    val transactionKind: TransactionKind = TransactionKind.INCOME,
    val amount: String = "",
    val time: String = ledgerTime(Instant.now()),
    val description: String = "",
)

data class BalanceAccountDraft(
    val name: String = "",
    val currency: String = defaultCurrencyCode(),
    val category: AccountCategory = AccountCategory.BANK,
)

data class BalanceManagementState(
    val loading: Boolean = true,
    val accounts: List<BalanceManagedAccount> = emptyList(),
    val bindableAccounts: List<FinancialAccount> = emptyList(),
    val manualProfile: Boolean = false,
    /** A local account may be created and edited for the current card. */
    val localLedgerAllowed: Boolean = false,
    /** The current card already reads a Wealthfolio account, which wins over any local ledger. */
    val remoteBound: Boolean = false,
    val selectedKey: String? = null,
    val mode: BalanceManagementMode = BalanceManagementMode.SNAPSHOT,
    val snapshots: List<BalanceSnapshot> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val draft: BalanceEntryDraft? = null,
    val accountDraft: BalanceAccountDraft? = null,
    val saving: Boolean = false,
    val error: String? = null,
    val success: String? = null,
    val remoteSource: BalanceRemoteSource? = null,
)

private const val BALANCE_ENTRY_KEY = "balance.entry"
private const val BALANCE_SELECTED_KEY = "balance.selected"
private const val BALANCE_MODE_KEY = "balance.mode"
private const val BALANCE_DRAFT_ID = "balance.draft.id"
private const val BALANCE_DRAFT_ACCOUNT = "balance.draft.account"
private const val BALANCE_DRAFT_MODE = "balance.draft.mode"
private const val BALANCE_DRAFT_KIND = "balance.draft.kind"
private const val BALANCE_DRAFT_AMOUNT = "balance.draft.amount"
private const val BALANCE_DRAFT_TIME = "balance.draft.time"
private const val BALANCE_DRAFT_DESCRIPTION = "balance.draft.description"

internal fun restoreBalanceEntryDraft(savedState: SavedStateHandle): BalanceEntryDraft? {
    val mode = savedState.get<String>(BALANCE_DRAFT_MODE)
        ?.let { runCatching { BalanceManagementMode.valueOf(it) }.getOrNull() } ?: return null
    val kind = savedState.get<String>(BALANCE_DRAFT_KIND)
        ?.let { runCatching { TransactionKind.valueOf(it) }.getOrNull() } ?: TransactionKind.INCOME
    return BalanceEntryDraft(
        id = savedState.get<String>(BALANCE_DRAFT_ID),
        accountId = savedState.get<String>(BALANCE_DRAFT_ACCOUNT),
        mode = mode,
        transactionKind = kind,
        amount = savedState.get<String>(BALANCE_DRAFT_AMOUNT) ?: "",
        time = savedState.get<String>(BALANCE_DRAFT_TIME) ?: ledgerTime(Instant.now()),
        description = savedState.get<String>(BALANCE_DRAFT_DESCRIPTION) ?: "",
    )
}

internal fun persistBalanceEntryDraft(savedState: SavedStateHandle, draft: BalanceEntryDraft?) {
    if (draft == null) {
        listOf(
            BALANCE_DRAFT_ID,
            BALANCE_DRAFT_ACCOUNT,
            BALANCE_DRAFT_MODE,
            BALANCE_DRAFT_KIND,
            BALANCE_DRAFT_AMOUNT,
            BALANCE_DRAFT_TIME,
            BALANCE_DRAFT_DESCRIPTION,
        ).forEach { savedState.remove<String>(it) }
    } else {
        savedState[BALANCE_DRAFT_ID] = draft.id
        savedState[BALANCE_DRAFT_ACCOUNT] = draft.accountId
        savedState[BALANCE_DRAFT_MODE] = draft.mode.name
        savedState[BALANCE_DRAFT_KIND] = draft.transactionKind.name
        savedState[BALANCE_DRAFT_AMOUNT] = draft.amount
        savedState[BALANCE_DRAFT_TIME] = draft.time
        savedState[BALANCE_DRAFT_DESCRIPTION] = draft.description
    }
}

/**
 * Backing state for the card detail → balance-management page.
 *
 * Accounts are discovered from their real binding source. Local accounts are writable through
 * [RoomBalanceEventRepository] inside a manual profile, or inside a Wealthfolio profile while the
 * card has no remote binding. Remote cache rows are read-only and never converted into a local
 * ledger. Displayed balances come from [com.shettydev.cardfolio.finance.BalanceCalculator], so snapshots
 * and later transactions keep the same time and rounding rules as the rest of the app.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BalanceManagementViewModel(
    application: Application,
    private val profileId: String,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    database: WalletDatabase? = null,
) : AndroidViewModel(application) {
    private val ownsDatabase = database == null
    private val db = database ?: AppStorage.openDatabase(application)
    private val financeDao = db.financeDao()
    private val walletDao = db.walletDao()
    private val remoteDao = db.remoteDao()
    private val accounts = RoomFinancialAccountRepository(db, financeDao)
    private val events = RoomBalanceEventRepository(db, financeDao)

    private val entryId = MutableStateFlow(savedState.get<String>(BALANCE_ENTRY_KEY))
    private val selectedKey = MutableStateFlow(savedState.get<String>(BALANCE_SELECTED_KEY))
    private val pendingSelection = MutableStateFlow<String?>(null)
    private val reloads = MutableStateFlow(0)
    private val _state = MutableStateFlow(restoreState())
    val state = _state.asStateFlow()

    private val profileSource = walletDao.profile(profileId)
        .map { entity ->
            entity?.let { runCatching { ProfileSource.valueOf(it.sourceType) }.getOrNull() }
        }
        .distinctUntilChanged()

    /**
     * Local bindings are read with the raw DAO so a local account stays visible after its card is
     * bound to Wealthfolio; it becomes read-only instead of disappearing behind a guard.
     */
    private val manualRows: kotlinx.coroutines.flow.Flow<List<BalanceManagedAccount>> = entryId
        .filterNotNull()
        .distinctUntilChanged()
        .flatMapLatest { id ->
            combine(
                financeDao.observeBindings(profileId, id),
                financeDao.observeAccounts(profileId),
            ) { rows, accountRows ->
                val byId = accountRows.associateBy { it.id }
                rows.sortedBy { it.accountId }.mapNotNull { byId[it.accountId] }
            }.flatMapLatest { boundAccounts ->
                if (boundAccounts.isEmpty()) flowOf(emptyList<BalanceManagedAccount>())
                else combine(
                    boundAccounts.map { account ->
                        combine(
                            financeDao.observeSnapshots(account.id),
                            financeDao.observeTransactions(account.id),
                        ) { snapshots, transactions ->
                            val model = account.toModel()
                            val computed = withContext(Dispatchers.Default) {
                                try {
                                    Result.success(
                                        com.shettydev.cardfolio.finance.BalanceCalculator.calculate(
                                            model,
                                            snapshots.map { it.toModel() },
                                            transactions.map { it.toModel() },
                                            Instant.now(),
                                        )
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Result.failure(e)
                                }
                            }
                            BalanceManagedAccount(
                                key = manualAccountKey(account.id),
                                accountId = account.id,
                                name = account.name,
                                currencyCode = account.currencyCode,
                                archived = account.archived,
                                source = model.sourceType,
                                writable = false,
                                balance = computed.getOrNull(),
                                balanceError = if (computed.isSuccess) null else TextRef.Resource(R.string.state_balance_unavailable),
                            )
                        }.catch { failure ->
                            if (failure is CancellationException) throw failure
                            emit(
                                BalanceManagedAccount(
                                    key = manualAccountKey(account.id),
                                    accountId = account.id,
                                    name = account.name,
                                    currencyCode = account.currencyCode,
                                    archived = account.archived,
                                    source = runCatching { ProfileSource.valueOf(account.sourceType) }.getOrNull(),
                                    writable = false,
                                    balance = null,
                                    balanceError = TextRef.Resource(R.string.state_balance_unavailable),
                                )
                            )
                        }
                    }
                ) { it.toList() }
            }
        }

    private val remoteRows: kotlinx.coroutines.flow.Flow<List<BalanceManagedAccount>> = entryId
        .filterNotNull()
        .distinctUntilChanged()
        .flatMapLatest { id ->
            remoteDao.observeConnection(profileId).flatMapLatest { connection ->
                if (connection == null) flowOf(emptyList<BalanceManagedAccount>())
                else combine(
                    remoteDao.observeBindingsForEntry(profileId, id),
                    remoteDao.observeAccounts(connection.id),
                ) { rows, accountRows ->
                    val byId = accountRows.associateBy { it.accountId }
                    rows.sortedBy { it.accountId }.map { binding ->
                        val account = byId[binding.accountId]
                        val parsed = account?.toAccountBalance(connection)
                        BalanceManagedAccount(
                            key = remoteAccountKey(connection.id, binding.accountId),
                            accountId = binding.accountId,
                            name = account?.name ?: parsed?.accountName ?: AppLocale.text(getApplication(), R.string.wallet_remote_account_missing),
                            currencyCode = parsed?.amount?.currencyCode ?: account?.currency.orEmpty(),
                            archived = false,
                            source = null,
                            writable = false,
                            balance = parsed?.amount,
                            balanceError = parsed?.unavailable ?: when {
                                account == null -> TextRef.Resource(R.string.wallet_remote_account_missing)
                                parsed?.amount == null -> TextRef.Resource(R.string.state_balance_unavailable)
                                else -> null
                            },
                            label = parsed?.label,
                            note = listOfNotNull(
                                parsed?.note,
                                if (account?.stale == true || connection.truncated) TextRef.Resource(R.string.balance_cache_incomplete) else null,
                            ).distinct(),
                            dataTime = parsed?.dataTime ?: account?.updatedAt,
                            cachedAt = parsed?.syncedAt ?: account?.cachedAt,
                            stale = account?.stale == true || connection.truncated,
                        )
                    }
                }
            }
        }

    private val bindableAccounts = combine(
        financeDao.observeAccounts(profileId),
        entryId.filterNotNull().distinctUntilChanged()
            .flatMapLatest { id -> financeDao.observeBindings(profileId, id) },
    ) { accountRows, rows ->
        val bound = rows.map { it.accountId }.toSet()
        accountRows.map { it.toModel() }
            .filter { it.sourceType == ProfileSource.MANUAL && !it.archived && it.id !in bound }
    }

    private data class PageRows(
        val entryId: String?,
        val profileSource: ProfileSource?,
        val remoteBound: Boolean,
        val accounts: List<BalanceManagedAccount>,
        val bindableAccounts: List<FinancialAccount>,
    ) {
        val localLedgerAllowed: Boolean
            get() = profileSource == ProfileSource.MANUAL ||
                (profileSource == ProfileSource.WEALTHFOLIO && !remoteBound)
    }

    private val remoteBound: kotlinx.coroutines.flow.Flow<Boolean> = entryId
        .filterNotNull()
        .distinctUntilChanged()
        .flatMapLatest { id -> remoteDao.observeBindingsForEntry(profileId, id).map { it.isNotEmpty() } }
        .catch { failure ->
            if (failure is CancellationException) throw failure
            emit(false)
        }

    private val pageRows: StateFlow<PageRows> = reloads.flatMapLatest {
        entryId.flatMapLatest { id ->
            combine(profileSource, manualRows, remoteRows, bindableAccounts, remoteBound) { source, manual, remote, bindable, bound ->
                PageRows(
                    entryId = id,
                    profileSource = source,
                    remoteBound = bound,
                    accounts = (if (bound) remote + manual else manual + remote).map {
                        it.copy(
                            writable = BalanceManagementPolicy.canWrite(
                                source,
                                it.source,
                                it.archived,
                                cardRemoteBound = bound,
                            )
                        )
                    },
                    bindableAccounts = bindable,
                )
            }.catch { failure ->
                if (failure is CancellationException) throw failure
                _state.update { it.copy(loading = false, error = readable(failure)) }
                emit(PageRows(id, null, false, emptyList(), emptyList()))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PageRows(null, null, false, emptyList(), emptyList()))

    private val remoteSource: StateFlow<BalanceRemoteSource?> = remoteDao.observeConnection(profileId)
        .map { connection ->
            connection?.let {
                BalanceRemoteSource(
                    url = it.url,
                    syncedAt = it.syncedAt,
                    lastFailure = it.lastFailure,
                    truncated = it.truncated,
                )
            }
        }
        .catch { failure ->
            if (failure is CancellationException) throw failure
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch { _state.collect(::persistState) }
        viewModelScope.launch {
            combine(pageRows, remoteSource) { rows, remote -> rows to remote }
                .collect { (rows, remote) ->
                    if (rows.entryId != entryId.value) return@collect
                    val draftKey = _state.value.draft?.accountId?.let { id ->
                        rows.accounts.firstOrNull { it.accountId == id }?.key
                    }
                    val pendingKey = pendingSelection.value?.takeIf { key -> rows.accounts.any { it.key == key } }
                    if (pendingKey != null) pendingSelection.value = null
                    val selected = draftKey
                        ?: pendingKey
                        ?: selectedKey.value?.takeIf { key -> rows.accounts.any { it.key == key } }
                        ?: rows.accounts.firstOrNull { it.writable && !it.archived }?.key
                        ?: rows.accounts.firstOrNull()?.key
                    if (selected != selectedKey.value) selectedKey.value = selected
                    _state.update { current ->
                        val currentAccount = current.draft?.accountId?.let { id ->
                            rows.accounts.firstOrNull { it.accountId == id }
                        } ?: current.selectedKey?.let { key ->
                            rows.accounts.firstOrNull { it.key == key }
                        }
                        val draftClosed = current.draft != null &&
                            (currentAccount == null || !currentAccount.writable)
                        current.copy(
                            loading = false,
                            accounts = rows.accounts,
                            bindableAccounts = rows.bindableAccounts,
                            manualProfile = rows.profileSource == ProfileSource.MANUAL,
                            localLedgerAllowed = rows.localLedgerAllowed,
                            remoteBound = rows.remoteBound,
                            selectedKey = selected,
                            remoteSource = remote,
                            draft = if (draftClosed) null else current.draft,
                            error = if (draftClosed) {
                                AppLocale.text(getApplication(), R.string.bm_draft_closed)
                            } else current.error,
                        )
                    }
                }
        }
        viewModelScope.launch {
            combine(selectedKey, pageRows) { key, rows ->
                if (rows.entryId != entryId.value) null
                else rows.accounts.firstOrNull { it.key == key }?.let { rows.entryId to it.key }
            }
                .distinctUntilChanged()
                .flatMapLatest { selection ->
                    val key = selection?.second
                    val row = pageRows.value.accounts.firstOrNull { it.key == key }
                    if (row == null || row.source != ProfileSource.MANUAL) {
                        flowOf(BalanceLedger())
                    } else {
                        combine(
                            financeDao.observeSnapshots(row.accountId),
                            financeDao.observeTransactions(row.accountId),
                        ) { snapshots, transactions ->
                            BalanceLedger(
                                snapshots = snapshots.map { it.toModel() },
                                transactions = transactions.map { it.toModel() },
                            )
                        }.catch { failure ->
                            if (failure is CancellationException) throw failure
                            _state.update { it.copy(error = readable(failure, row.currencyCode)) }
                            emit(BalanceLedger())
                        }
                    }
                }
                .collect { ledger ->
                    _state.update {
                        it.copy(snapshots = ledger.snapshots, transactions = ledger.transactions)
                    }
                }
        }
    }

    /** Selects the card being managed. Reopening the same card keeps a restored draft. */
    fun open(cardEntryId: String) {
        if (entryId.value == cardEntryId) return
        entryId.value = cardEntryId
        savedState[BALANCE_ENTRY_KEY] = cardEntryId
        selectedKey.value = null
        pendingSelection.value = null
        _state.update {
            it.copy(
                accounts = emptyList(),
                bindableAccounts = emptyList(),
                manualProfile = false,
                localLedgerAllowed = false,
                remoteBound = false,
                selectedKey = null,
                mode = BalanceManagementMode.SNAPSHOT,
                snapshots = emptyList(),
                transactions = emptyList(),
                draft = null,
                accountDraft = null,
                error = null,
                success = null,
                remoteSource = null,
                loading = true,
            )
        }
    }

    fun selectAccount(key: String) {
        if (_state.value.saving || _state.value.draft != null) return
        if (_state.value.accounts.none { it.key == key }) return
        pendingSelection.value = null
        selectedKey.value = key
        _state.update { it.copy(selectedKey = key, error = null, success = null) }
    }

    fun setMode(mode: BalanceManagementMode) {
        if (_state.value.saving || _state.value.draft != null) return
        _state.update { it.copy(mode = mode, error = null, success = null) }
    }

    fun startSnapshot() {
        val row = selectedAccount() ?: return
        if (!writableOrReport(row)) return
        _state.update {
            it.copy(
                mode = BalanceManagementMode.SNAPSHOT,
                draft = BalanceEntryDraft(
                    accountId = row.accountId,
                    mode = BalanceManagementMode.SNAPSHOT,
                ),
                error = null,
                success = null,
            )
        }
    }

    fun startTransaction(kind: TransactionKind) {
        if (kind != TransactionKind.INCOME && kind != TransactionKind.EXPENSE) return
        val row = selectedAccount() ?: return
        if (!writableOrReport(row)) return
        _state.update {
            it.copy(
                mode = BalanceManagementMode.TRANSACTION,
                draft = BalanceEntryDraft(
                    accountId = row.accountId,
                    mode = BalanceManagementMode.TRANSACTION,
                    transactionKind = kind,
                ),
                error = null,
                success = null,
            )
        }
    }

    fun edit(event: BalanceEvent) {
        if (event.deletedAt != null || _state.value.saving) return
        val row = selectedAccountFor(event) ?: return
        if (!writableOrReport(row)) return
        val draft = when (event) {
            is BalanceSnapshot -> BalanceEntryDraft(
                id = event.id,
                accountId = event.accountId,
                mode = BalanceManagementMode.SNAPSHOT,
                amount = plainAmount(event.amount),
                time = ledgerTime(event.occurredAt),
                description = event.note,
            )
            is Transaction -> {
                if (event.kind != TransactionKind.INCOME && event.kind != TransactionKind.EXPENSE) return
                val display = if (event.kind == TransactionKind.EXPENSE) event.amount.negate() else event.amount
                BalanceEntryDraft(
                    id = event.id,
                    accountId = event.accountId,
                    mode = BalanceManagementMode.TRANSACTION,
                    transactionKind = event.kind,
                    amount = plainAmount(display),
                    time = ledgerTime(event.occurredAt),
                    description = event.description,
                )
            }
        }
        _state.update { it.copy(draft = draft, mode = draft.mode, error = null, success = null) }
    }

    fun changeDraft(draft: BalanceEntryDraft) {
        if (_state.value.saving) return
        _state.update { it.copy(draft = draft, error = null) }
    }

    fun closeDraft() {
        if (_state.value.saving) return
        _state.update { it.copy(draft = null, error = null) }
    }

    /** Returns true when the back press closed a draft instead of leaving the page. */
    fun back(): Boolean {
        if (_state.value.saving) return true
        if (_state.value.draft != null) {
            closeDraft()
            return true
        }
        return false
    }

    fun save() {
        val current = _state.value
        val row = selectedAccount() ?: return
        val draft = current.draft ?: return
        if (current.saving) return
        if (draft.accountId != null && row.accountId != draft.accountId) {
            _state.update { it.copy(draft = null, error = AppLocale.text(getApplication(), R.string.bm_account_changed)) }
            return
        }
        if (!writableOrReport(row)) {
            _state.update { it.copy(draft = null) }
            return
        }
        _state.update { it.copy(saving = true, error = null, success = null) }
        viewModelScope.launch {
            try {
                val occurredAt = parseLedgerTime(draft.time)
                when (draft.mode) {
                    BalanceManagementMode.SNAPSHOT -> {
                        val amount = BalanceManagementPolicy.snapshotAmount(draft.amount, row.currencyCode)
                        if (draft.id == null) {
                            events.addSnapshot(
                                profileId = profileId,
                                accountId = row.accountId,
                                occurredAt = occurredAt,
                                amount = amount,
                                note = draft.description,
                            )
                        } else {
                            val existing = current.snapshots.firstOrNull { it.id == draft.id }
                                ?: throw SnapshotNotFoundException(row.accountId, draft.id)
                            events.updateSnapshot(
                                profileId = profileId,
                                accountId = row.accountId,
                                snapshotId = draft.id,
                                occurredAt = occurredAt,
                                amount = amount,
                                description = existing.description,
                                note = draft.description,
                            )
                        }
                    }
                    BalanceManagementMode.TRANSACTION -> {
                        val amount = BalanceManagementPolicy.transactionAmount(
                            draft.amount,
                            row.currencyCode,
                            draft.transactionKind,
                        )
                        if (draft.id == null) {
                            events.addTransaction(
                                profileId = profileId,
                                accountId = row.accountId,
                                occurredAt = occurredAt,
                                amount = amount,
                                kind = draft.transactionKind,
                                description = draft.description,
                            )
                        } else {
                            val existing = current.transactions.firstOrNull { it.id == draft.id }
                                ?: throw TransactionNotFoundException(row.accountId, draft.id)
                            events.updateTransaction(
                                profileId = profileId,
                                accountId = row.accountId,
                                transactionId = draft.id,
                                occurredAt = occurredAt,
                                amount = amount,
                                kind = draft.transactionKind,
                                category = existing.category,
                                description = draft.description,
                                externalId = existing.externalId,
                                transferGroupId = existing.transferGroupId,
                            )
                        }
                    }
                }
                _state.update {
                    it.copy(saving = false, draft = null, success = AppLocale.text(getApplication(), R.string.bm_saved))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = readable(e, row.currencyCode)) }
            }
        }
    }

    fun revoke(event: BalanceEvent) {
        val row = selectedAccountFor(event) ?: return
        if (_state.value.saving) return
        if (!writableOrReport(row)) return
        _state.update { it.copy(saving = true, error = null, success = null) }
        viewModelScope.launch {
            try {
                when (event) {
                    is BalanceSnapshot -> events.deleteSnapshot(profileId, row.accountId, event.id)
                    is Transaction -> events.deleteTransaction(profileId, row.accountId, event.id)
                }
                _state.update { it.copy(saving = false, success = AppLocale.text(getApplication(), R.string.bm_revoked_success)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = readable(e, row.currencyCode)) }
            }
        }
    }

    /**
     * Deletes the selected local account together with its ledger and every card binding.
     *
     * This is the only account-management path available in a Wealthfolio profile, where local
     * accounts created for unbound cards would otherwise stay behind forever. The account row is
     * local by definition, so the remote-binding read-only rule does not apply: removing it cannot
     * rewrite remote data or the local records kept for reference.
     */
    fun deleteAccount() {
        val row = selectedAccount() ?: return
        if (_state.value.saving || _state.value.draft != null) return
        if (row.source != ProfileSource.MANUAL) {
            _state.update { it.copy(error = AppLocale.text(getApplication(), R.string.error_read_only_balance)) }
            return
        }
        _state.update { it.copy(saving = true, error = null, success = null) }
        viewModelScope.launch {
            try {
                accounts.deleteAccountAndLedger(profileId, row.accountId)
                selectedKey.value = null
                pendingSelection.value = null
                _state.update {
                    it.copy(
                        saving = false,
                        selectedKey = null,
                        success = AppLocale.text(getApplication(), R.string.bm_account_deleted),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = readable(e, row.currencyCode)) }
            }
        }
    }

    fun startCreateAccount() {
        if (!_state.value.localLedgerAllowed || _state.value.saving || _state.value.draft != null) return
        _state.update {
            it.copy(
                accountDraft = BalanceAccountDraft(
                    currency = selectedAccount()?.currencyCode ?: defaultCurrencyCode(),
                ),
                error = null,
                success = null,
            )
        }
    }

    fun changeAccountDraft(draft: BalanceAccountDraft) {
        if (_state.value.saving) return
        _state.update { it.copy(accountDraft = draft, error = null) }
    }

    fun cancelCreateAccount() {
        if (_state.value.saving) return
        _state.update { it.copy(accountDraft = null, error = null) }
    }

    fun saveAccount() {
        val current = _state.value
        val draft = current.accountDraft ?: return
        val cardEntryId = entryId.value ?: return
        if (current.saving) return
        _state.update { it.copy(saving = true, error = null, success = null) }
        viewModelScope.launch {
            try {
                require(pageRows.value.localLedgerAllowed) {
                    AppLocale.text(getApplication(), R.string.bm_remote_bound_local_blocked)
                }
                require(financeDao.entryMembership(profileId, cardEntryId) != 0) {
                    AppLocale.text(getApplication(), R.string.bm_card_removed_retry)
                }
                require(draft.name.isNotBlank()) { AppLocale.text(getApplication(), R.string.account_error_name_required) }
                val currency = draft.currency.trim().uppercase(Locale.ROOT)
                Money.zero(currency)
                val account = accounts.createAccountAndBind(
                    profileId = profileId,
                    entryId = cardEntryId,
                    name = draft.name.trim(),
                    category = draft.category,
                    kind = AccountKind.ASSET,
                    currencyCode = currency,
                )
                selectedKey.value = manualAccountKey(account.id)
                pendingSelection.value = manualAccountKey(account.id)
                _state.update {
                    it.copy(
                        saving = false,
                        accountDraft = null,
                        selectedKey = manualAccountKey(account.id),
                        success = AppLocale.text(getApplication(), R.string.bm_account_created),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = readable(e, draft.currency)) }
            }
        }
    }

    fun retry() {
        _state.update { it.copy(loading = true, error = null) }
        reloads.update { it + 1 }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun clearSuccess() {
        _state.update { it.copy(success = null) }
    }

    private fun selectedAccount(): BalanceManagedAccount? =
        _state.value.accounts.firstOrNull { it.key == _state.value.selectedKey }

    private fun selectedAccountFor(event: BalanceEvent): BalanceManagedAccount? =
        _state.value.accounts.firstOrNull {
            it.key == _state.value.selectedKey && it.accountId == event.accountId
        }

    private fun writableOrReport(row: BalanceManagedAccount): Boolean = try {
        BalanceManagementPolicy.requireWritable(
            profileSource = pageRows.value.profileSource,
            accountSource = row.source,
            archived = row.archived,
            accountName = row.name,
            cardRemoteBound = pageRows.value.remoteBound,
        )
        true
    } catch (e: ReadOnlyBalanceAccountException) {
        _state.update { it.copy(error = AppLocale.text(getApplication(), R.string.error_read_only_balance)) }
        false
    }

    private fun readable(e: Throwable, currency: String? = null): String = when (e) {
        is BalanceManagementPolicy.AmountRequiredException -> AppLocale.text(getApplication(), R.string.error_enter_amount)
        is BalanceManagementPolicy.UnsupportedTransactionKindException -> AppLocale.text(getApplication(), R.string.error_operation_failed)
        is BalanceManagementPolicy.NonPositiveAmountException -> AppLocale.text(getApplication(), R.string.error_invalid_amount_positive)
        is MoneyParseException -> {
            val digits = currency?.let { code ->
                runCatching { Money.zero(code).scale }.getOrNull()
            }
            if (digits != null) AppLocale.quantityText(getApplication(), R.plurals.error_amount_format_digits, digits, currency, digits)
            else AppLocale.text(getApplication(), R.string.error_amount_format)
        }
        is MoneyOverflowException -> AppLocale.text(getApplication(), R.string.error_amount_out_of_range)
        is InvalidCurrencyException -> AppLocale.text(getApplication(), R.string.error_iso_currency)
        is ReadOnlyBalanceAccountException -> AppLocale.text(getApplication(), R.string.error_read_only_balance)
        is ManualProfileRequiredException -> AppLocale.text(getApplication(), R.string.error_manual_profile_only)
        is com.shettydev.cardfolio.finance.ArchivedAccountException -> AppLocale.text(getApplication(), R.string.error_archived_account)
        is CurrencyMismatchException -> AppLocale.text(getApplication(), R.string.error_currency_mismatch)
        is DuplicateBindingException -> AppLocale.text(getApplication(), R.string.error_duplicate_binding)
        is SnapshotNotFoundException -> AppLocale.text(getApplication(), R.string.error_record_revoked)
        is TransactionNotFoundException -> AppLocale.text(getApplication(), R.string.error_record_revoked)
        is DateTimeException -> AppLocale.text(getApplication(), R.string.error_time_format)
        is IllegalArgumentException -> e.message ?: AppLocale.text(getApplication(), R.string.error_input_invalid)
        else -> e.message ?: AppLocale.text(getApplication(), R.string.error_generic)
    }

    private fun restoreState(): BalanceManagementState {
        val mode = savedState.get<String>(BALANCE_MODE_KEY)
            ?.let { runCatching { BalanceManagementMode.valueOf(it) }.getOrNull() }
            ?: BalanceManagementMode.SNAPSHOT
        return BalanceManagementState(
            mode = mode,
            selectedKey = savedState.get<String>(BALANCE_SELECTED_KEY),
            draft = restoreBalanceEntryDraft(savedState),
        )
    }

    private fun persistState(state: BalanceManagementState) {
        state.selectedKey?.let { savedState[BALANCE_SELECTED_KEY] = it }
            ?: savedState.remove<String>(BALANCE_SELECTED_KEY)
        savedState[BALANCE_MODE_KEY] = state.mode.name
        persistBalanceEntryDraft(savedState, state.draft)
    }

    private fun plainAmount(amount: Money): String =
        amount.formatInput(AppLocale.currentLocale(getApplication()))

    override fun onCleared() {
        if (ownsDatabase) db.close()
    }

    private companion object {
        fun manualAccountKey(accountId: String): String = "manual:$accountId"
        fun remoteAccountKey(connectionId: String, accountId: String): String = "remote:$connectionId:$accountId"
    }
}
