package com.shettydev.cardfolio

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.shettydev.cardfolio.finance.*
import com.shettydev.cardfolio.finance.defaultCurrencyCode
import com.shettydev.cardfolio.finance.data.RoomAccountBindingRepository
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Currency
import java.util.Locale

sealed interface AccountPage {
    data object ListPage : AccountPage
    data class Detail(val id: String) : AccountPage
    data class Edit(val id: String?) : AccountPage
}

data class AccountDraft(
    val name: String = "",
    val category: AccountCategory = AccountCategory.BANK,
    val kind: AccountKind = AccountKind.ASSET,
    val currency: String = runCatching { Currency.getInstance(AppLocale.deviceLocale()).currencyCode }.getOrDefault(""),
    val note: String = "",
    val addCard: Boolean = false
)

internal fun restoreAccountDraft(savedState: SavedStateHandle, prefix: String): AccountDraft? {
    val name = savedState.get<String>("${prefix}_name") ?: return null
    val category = savedState.get<String>("${prefix}_category")
        ?.let { runCatching { AccountCategory.valueOf(it) }.getOrNull() } ?: AccountCategory.BANK
    val kind = savedState.get<String>("${prefix}_kind")
        ?.let { runCatching { AccountKind.valueOf(it) }.getOrNull() } ?: AccountKind.ASSET
    return AccountDraft(
        name = name,
        category = category,
        kind = kind,
        currency = savedState.get<String>("${prefix}_currency") ?: "",
        note = savedState.get<String>("${prefix}_note") ?: "",
        addCard = savedState.get<Boolean>("${prefix}_addCard") ?: false,
    )
}

internal fun persistAccountDraft(savedState: SavedStateHandle, prefix: String, draft: AccountDraft) {
    savedState["${prefix}_name"] = draft.name
    savedState["${prefix}_category"] = draft.category.name
    savedState["${prefix}_kind"] = draft.kind.name
    savedState["${prefix}_currency"] = draft.currency
    savedState["${prefix}_note"] = draft.note
    savedState["${prefix}_addCard"] = draft.addCard
}

internal fun encodeAccountPage(page: AccountPage): String = when (page) {
    AccountPage.ListPage -> "list"
    is AccountPage.Detail -> "detail:${page.id}"
    is AccountPage.Edit -> "edit:${page.id.orEmpty()}"
}

internal fun decodeAccountPage(value: String?): AccountPage = when {
    value == null || value == "list" -> AccountPage.ListPage
    value.startsWith("detail:") -> AccountPage.Detail(value.removePrefix("detail:"))
    value.startsWith("edit:") -> AccountPage.Edit(value.removePrefix("edit:").ifEmpty { null })
    else -> AccountPage.ListPage
}

data class AccountItem(val account: FinancialAccount, val balance: Money?, val balanceError: String? = null)
data class PendingAccountCard(val accountId: String, val conflicts: List<BindingConflict>)
data class AccountUiState(
    val loading: Boolean = true,
    val items: List<AccountItem> = emptyList(),
    val boundNames: Map<String, List<String>> = emptyMap(),
    val page: AccountPage = AccountPage.ListPage,
    val draft: AccountDraft = AccountDraft(),
    val initialDraft: AccountDraft = draft,
    val showArchived: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val pendingCardConflict: PendingAccountCard? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModel(
    application: Application,
    private val profileId: String,
    private val savedState: SavedStateHandle = SavedStateHandle()
) : AndroidViewModel(application) {
    private val db = AppStorage.openDatabase(application)
    private val dao = db.financeDao()
    private val accounts = RoomFinancialAccountRepository(db, dao)
    private val events = RoomBalanceEventRepository(db, dao)
    private val bindings = RoomAccountBindingRepository(db, dao, events)
    private val wallet = WalletRepository(application, db.walletDao(), profileId)
    private val _state = MutableStateFlow(restoreState())
    val state = _state.asStateFlow()
    private val reloads = MutableStateFlow(0)
    private var defaultCurrency = defaultCurrencyCode()

    init {
        viewModelScope.launch {
            getApplication<Application>().settings.data
                .map { it[PRIMARY_CURRENCY] ?: defaultCurrencyCode() }
                .collect { defaultCurrency = it }
        }
        viewModelScope.launch { _state.collect(::persistState) }
        viewModelScope.launch {
            reloads.flatMapLatest {
                accounts.observeAccounts(profileId).flatMapLatest { list ->
                    if (list.isEmpty()) flowOf(emptyList()) else combine(list.map { account ->
                        combine(events.observeSnapshots(profileId, account.id), events.observeTransactions(profileId, account.id)) { snapshots, transactions ->
                            try { AccountItem(account, withContext(Dispatchers.Default) { BalanceCalculator.calculate(account, snapshots, transactions, Instant.now()) }) }
                            catch (e: Exception) { AccountItem(account, null, readable(e)) }
                        }
                    }) { it.toList() }
                }.combine(dao.observeBoundCardNames(profileId).map { rows ->
                    rows.groupBy({ it.accountId }, { it.name })
                }) { items, names -> items to names }
                .catch { e -> _state.update { it.copy(loading = false, error = readable(e)) } }
            }.collect { (items, names) -> _state.update { it.copy(loading = false, items = items, boundNames = names) } }
        }
    }

    fun retry() { _state.update { it.copy(loading = true, error = null) }; reloads.update { it + 1 } }
    fun clearError() { _state.update { it.copy(error = null) } }
    fun toggleArchived(value: Boolean) { _state.update { it.copy(showArchived = value) } }
    fun detail(id: String) { _state.update { it.copy(page = AccountPage.Detail(id)) } }
    fun create() { val draft = AccountDraft(currency = defaultCurrency); _state.update { it.copy(page = AccountPage.Edit(null), draft = draft, initialDraft = draft, error = null) } }
    fun edit(id: String) {
        val account = _state.value.items.firstOrNull { it.account.id == id }?.account ?: return
        val draft = AccountDraft(account.name, account.category, account.kind, account.currencyCode, account.note)
        _state.update { it.copy(page = AccountPage.Edit(id), draft = draft, initialDraft = draft, error = null) }
    }
    fun changeDraft(draft: AccountDraft) { if (!_state.value.saving) _state.update { it.copy(draft = draft) } }
    fun back(): Boolean {
        val state = _state.value
        if (state.saving) return true
        return when (val page = state.page) {
            AccountPage.ListPage -> false
            is AccountPage.Detail -> { _state.update { it.copy(page = AccountPage.ListPage, error = null) }; true }
            is AccountPage.Edit -> { _state.update { it.copy(page = page.id?.let(AccountPage::Detail) ?: AccountPage.ListPage, error = null) }; true }
        }
    }
    fun save() {
        if (_state.value.saving) return
        val page = _state.value.page as? AccountPage.Edit ?: return
        val draft = _state.value.draft
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                require(draft.name.isNotBlank()) { AppLocale.text(getApplication(), R.string.account_error_name_required) }
                val currency = draft.currency.trim().uppercase(Locale.ROOT)
                Money.zero(currency)
                val previousName = page.id?.let { id ->
                    _state.value.items.firstOrNull { it.account.id == id }?.account?.name
                        ?: accounts.account(profileId, id)?.name
                }
                val account = if (page.id == null && draft.addCard) {
                    createAccountWithCard(getApplication(), db, accounts, profileId, draft, currency)
                } else if (page.id == null) accounts.createAccount(profileId, draft.name.trim(), draft.category, draft.kind, currency, draft.note.trim())
                else accounts.updateAccount(profileId, page.id, draft.name.trim(), draft.category, draft.kind, currency, draft.note.trim())
                if (previousName != null && previousName != account.name) {
                    runCatching {
                        AccountCardCreator(getApplication(), db).refreshName(profileId, account.id, previousName, account.name)
                    }.onFailure { Log.w("AccountViewModel", "Could not refresh generated account cards", it) }
                }
                _state.update { it.copy(page = AccountPage.Detail(account.id), saving = false) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = readable(e)) }
            }
        }
    }
    fun createAccountCard(id: String) = createAccountCard(id, emptySet())
    private fun createAccountCard(id: String, confirmedConflicts: Set<AccountIdentity>) {
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, error = null, pendingCardConflict = null) }
        viewModelScope.launch {
            try {
                val account = accounts.account(profileId, id) ?: throw AccountNotFoundException(profileId, id)
                AccountCardCreator(getApplication(), db).create(profileId, id, account.name, confirmedConflicts)
                _state.update { it.copy(saving = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DuplicateBindingException) {
                _state.update {
                    it.copy(saving = false, pendingCardConflict = PendingAccountCard(id, e.conflicts))
                }
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = readable(e)) }
            }
        }
    }
    fun confirmCreateAccountCard() {
        val pending = _state.value.pendingCardConflict ?: return
        createAccountCard(pending.accountId, pending.conflicts.map { it.identity }.toSet())
    }
    fun cancelCreateAccountCard() { _state.update { it.copy(pendingCardConflict = null) } }
    fun archive(id: String, restore: Boolean) = action {
        if (restore) accounts.restoreAccount(profileId, id) else accounts.archiveAccount(profileId, id)
    }
    fun delete(id: String) = action {
        accounts.deleteAccountAndLedger(profileId, id)
        _state.update { it.copy(page = AccountPage.ListPage) }
    }
    private fun action(block: suspend () -> Unit) {
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try { block(); _state.update { it.copy(saving = false) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(saving = false, error = readable(e)) } }
        }
    }
    private fun readable(e: Throwable): String = when (e) {
        is InvalidCurrencyException -> AppLocale.text(getApplication(), R.string.error_iso_currency)
        is MoneyOverflowException -> AppLocale.text(getApplication(), R.string.error_amount_out_of_range)
        is ManualProfileRequiredException -> AppLocale.text(getApplication(), R.string.account_error_profile_unsupported)
        is AccountNotFoundException -> AppLocale.text(getApplication(), R.string.account_missing)
        is AccountCurrencyLockedException -> AppLocale.text(getApplication(), R.string.account_error_currency_locked)
        else -> e.message ?: AppLocale.text(getApplication(), R.string.error_generic)
    }

    private fun restoreState(): AccountUiState {
        val draft = restoreAccountDraft(savedState, KEY_DRAFT) ?: AccountDraft()
        return AccountUiState(
            page = decodeAccountPage(savedState.get<String>(KEY_PAGE)),
            draft = draft,
            initialDraft = restoreAccountDraft(savedState, KEY_INITIAL) ?: draft,
            showArchived = savedState.get<Boolean>(KEY_SHOW_ARCHIVED) ?: false,
        )
    }

    private fun persistState(state: AccountUiState) {
        savedState[KEY_PAGE] = encodeAccountPage(state.page)
        savedState[KEY_SHOW_ARCHIVED] = state.showArchived
        persistAccountDraft(savedState, KEY_DRAFT, state.draft)
        persistAccountDraft(savedState, KEY_INITIAL, state.initialDraft)
    }

    private companion object {
        const val KEY_PAGE = "account.page"
        const val KEY_SHOW_ARCHIVED = "account.showArchived"
        const val KEY_DRAFT = "account.draft"
        const val KEY_INITIAL = "account.initial"
    }

    override fun onCleared() { db.close() }
}
