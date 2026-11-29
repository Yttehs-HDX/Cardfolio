package com.shettydev.cardfolio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.shettydev.cardfolio.finance.*
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timestampFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(java.time.format.ResolverStyle.STRICT)
fun ledgerTime(value: Instant): String = timestampFormat.format(value.atZone(ZoneId.systemDefault()))

/** Locale-aware timestamp for display; [ledgerTime] stays the canonical editable format. */
fun ledgerDisplayTime(value: Instant): String {
    val locale = java.util.Locale.getDefault()
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMdHm")
    return DateTimeFormatter.ofPattern(pattern, locale).format(value.atZone(ZoneId.systemDefault()))
}
internal class InvalidLedgerTimeException : IllegalArgumentException("Local time does not exist or is ambiguous")

internal fun parseLedgerTime(value: String): Instant {
    val local = LocalDateTime.parse(value.trim(), timestampFormat)
    val zone = ZoneId.systemDefault()
    val offsets = zone.rules.getValidOffsets(local)
    if (offsets.size != 1) throw InvalidLedgerTimeException()
    return local.toInstant(offsets.single())
}

enum class LedgerKind { SNAPSHOT, INCOME, EXPENSE, ADJUSTMENT }
data class LedgerDraft(val id: String? = null, val kind: LedgerKind = LedgerKind.SNAPSHOT, val amount: String = "", val time: String = ledgerTime(Instant.now()), val note: String = "")

private const val LEDGER_DRAFT_ID = "ledger.draft.id"
private const val LEDGER_DRAFT_KIND = "ledger.draft.kind"
private const val LEDGER_DRAFT_AMOUNT = "ledger.draft.amount"
private const val LEDGER_DRAFT_TIME = "ledger.draft.time"
private const val LEDGER_DRAFT_NOTE = "ledger.draft.note"

internal fun restoreLedgerDraft(savedState: SavedStateHandle): LedgerDraft? {
    val kind = savedState.get<String>(LEDGER_DRAFT_KIND)
        ?.let { runCatching { LedgerKind.valueOf(it) }.getOrNull() } ?: return null
    return LedgerDraft(
        id = savedState.get<String>(LEDGER_DRAFT_ID),
        kind = kind,
        amount = savedState.get<String>(LEDGER_DRAFT_AMOUNT) ?: "",
        time = savedState.get<String>(LEDGER_DRAFT_TIME) ?: ledgerTime(Instant.now()),
        note = savedState.get<String>(LEDGER_DRAFT_NOTE) ?: "",
    )
}

internal fun persistLedgerDraft(savedState: SavedStateHandle, draft: LedgerDraft?) {
    if (draft == null) {
        listOf(LEDGER_DRAFT_ID, LEDGER_DRAFT_KIND, LEDGER_DRAFT_AMOUNT, LEDGER_DRAFT_TIME, LEDGER_DRAFT_NOTE)
            .forEach { savedState.remove<String>(it) }
    } else {
        savedState[LEDGER_DRAFT_ID] = draft.id
        savedState[LEDGER_DRAFT_KIND] = draft.kind.name
        savedState[LEDGER_DRAFT_AMOUNT] = draft.amount
        savedState[LEDGER_DRAFT_TIME] = draft.time
        savedState[LEDGER_DRAFT_NOTE] = draft.note
    }
}
data class LedgerState(val account: FinancialAccount? = null, val loading: Boolean = true, val snapshots: List<BalanceSnapshot> = emptyList(), val transactions: List<Transaction> = emptyList(), val draft: LedgerDraft? = null, val saving: Boolean = false, val error: String? = null, val queryTime: String = ledgerTime(Instant.now()), val queryBalance: Money? = null, val success: String? = null)

class LedgerViewModel(
    app: Application,
    private val profileId: String,
    private val savedState: SavedStateHandle = SavedStateHandle()
) : AndroidViewModel(app) {
    private val db = AppStorage.openDatabase(app)
    private val repo = RoomBalanceEventRepository(db, db.financeDao())
    private val restoredAccountId: String? = savedState.get<String>(KEY_ACCOUNT)
    private val _state = MutableStateFlow(restoreState())
    val state = _state.asStateFlow()
    private var observer: Job? = null

    init {
        viewModelScope.launch { _state.collect(::persistState) }
    }

    fun open(account: FinancialAccount) {
        val current = _state.value
        if (current.account?.id == account.id) {
            _state.update { it.copy(account = account) }
            return
        }
        // After process death the draft is restored before the screen reloads the account.
        if (current.account == null && restoredAccountId == account.id) {
            _state.update { it.copy(account = account) }
            observe(account)
            return
        }
        observer?.cancel()
        _state.value = LedgerState(account = account)
        observe(account)
    }

    private fun observe(account: FinancialAccount) {
        observer = viewModelScope.launch {
            combine(repo.observeSnapshots(profileId, account.id), repo.observeTransactions(profileId, account.id)) { s, t -> s to t }
                .catch { e -> _state.update { it.copy(loading = false, error = message(e)) } }
                .collect { (s, t) ->
                    val requery = _state.value.queryBalance != null
                    _state.update { it.copy(loading = false, snapshots = s, transactions = t) }
                    if (requery) query()
                }
        }
    }
    fun create(kind: LedgerKind) { if (!state.value.saving) _state.update { it.copy(draft = LedgerDraft(kind = kind), error = null, success = null) } }
    fun edit(event: BalanceEvent) {
        if (event.deletedAt != null || state.value.saving) return
        val kind = when (event) { is BalanceSnapshot -> LedgerKind.SNAPSHOT; is Transaction -> when (event.kind) { TransactionKind.INCOME -> LedgerKind.INCOME; TransactionKind.EXPENSE -> LedgerKind.EXPENSE; else -> LedgerKind.ADJUSTMENT } }
        val amount = try { if (kind == LedgerKind.EXPENSE) event.amount.negate() else event.amount }
        catch (e: MoneyOverflowException) { _state.update { it.copy(error = message(e)) }; return }
        val text = amount.formatInput(AppLocale.currentLocale(getApplication()))
        _state.update { it.copy(draft = LedgerDraft(event.id, kind, text, ledgerTime(event.occurredAt), when (event) { is BalanceSnapshot -> event.note; is Transaction -> event.description }), error = null) }
    }
    fun change(draft: LedgerDraft) { if (!state.value.saving) _state.update { it.copy(draft = draft) } }
    fun closeDraft() { if (!state.value.saving) _state.update { it.copy(draft = null, error = null) } }
    fun queryTime(value: String) { _state.update { it.copy(queryTime = value, queryBalance = null) } }
    fun query() { val account = state.value.account ?: return; val input = state.value.queryTime; viewModelScope.launch { try { val result = repo.balance(profileId, account.id, parseLedgerTime(input)); _state.update { if (it.queryTime == input) it.copy(queryBalance = result, error = null) else it } } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(error = message(e)) } } } }
    fun clearError() { _state.update { it.copy(error = null) } }
    fun save() {
        val snapshot = state.value
        val account = snapshot.account ?: return
        val draft = snapshot.draft ?: return
        if (snapshot.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                val amount = Money.parseLocalized(draft.amount.trim(), account.currencyCode, AppLocale.currentLocale(getApplication()))
                require(draft.kind !in listOf(LedgerKind.INCOME, LedgerKind.EXPENSE) || amount.minorUnits > 0) { AppLocale.text(getApplication(), R.string.error_invalid_amount_positive) }
                val value = if (draft.kind == LedgerKind.EXPENSE) amount.negate() else amount
                val occurred = parseLedgerTime(draft.time)
                if (draft.kind == LedgerKind.SNAPSHOT) {
                    val existing = snapshot.snapshots.firstOrNull { it.id == draft.id }
                    if (draft.id == null) repo.addSnapshot(profileId, account.id, occurred, value, note = draft.note)
                    else repo.updateSnapshot(profileId, account.id, draft.id, occurred, value, existing?.description.orEmpty(), draft.note)
                } else {
                    val kind = when (draft.kind) { LedgerKind.INCOME -> TransactionKind.INCOME; LedgerKind.EXPENSE -> TransactionKind.EXPENSE; else -> TransactionKind.ADJUSTMENT }
                    val existing = snapshot.transactions.firstOrNull { it.id == draft.id }
                    if (draft.id == null) repo.addTransaction(profileId, account.id, occurred, value, kind, description = draft.note)
                    else { requireNotNull(existing); repo.updateTransaction(profileId, account.id, draft.id, occurred, value, kind, existing.category, draft.note, existing.externalId, existing.transferGroupId) }
                }
                _state.update { it.copy(saving = false, draft = null, success = AppLocale.text(getApplication(), R.string.ledger_saved)) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(saving = false, error = message(e)) } }
        }
    }
    fun revoke(event: BalanceEvent) {
        val account = state.value.account ?: return
        if (state.value.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try { when (event) { is BalanceSnapshot -> repo.deleteSnapshot(profileId, account.id, event.id); is Transaction -> repo.deleteTransaction(profileId, account.id, event.id) }; _state.update { it.copy(saving = false, success = AppLocale.text(getApplication(), R.string.ledger_revoked)) } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(saving = false, error = message(e)) } }
        }
    }
    private fun message(e: Throwable): String = when (e) {
        is MoneyOverflowException -> AppLocale.text(getApplication(), R.string.error_amount_out_of_range)
        is MoneyParseException -> AppLocale.text(getApplication(), R.string.error_amount_format)
        is InvalidLedgerTimeException -> AppLocale.text(getApplication(), R.string.ledger_error_time_invalid)
        is java.time.DateTimeException -> AppLocale.text(getApplication(), R.string.error_time_format)
        is IllegalArgumentException -> AppLocale.text(getApplication(), R.string.error_input_invalid)
        else -> e.message ?: AppLocale.text(getApplication(), R.string.error_generic)
    }

    private fun restoreState(): LedgerState = LedgerState(
        draft = restoreLedgerDraft(savedState),
        queryTime = savedState.get<String>(KEY_QUERY_TIME) ?: ledgerTime(Instant.now()),
    )

    private fun persistState(state: LedgerState) {
        if (state.account != null) savedState[KEY_ACCOUNT] = state.account.id
        else if (restoredAccountId == null) savedState.remove<String>(KEY_ACCOUNT)
        savedState[KEY_QUERY_TIME] = state.queryTime
        persistLedgerDraft(savedState, state.draft)
    }

    private companion object {
        const val KEY_ACCOUNT = "ledger.account"
        const val KEY_QUERY_TIME = "ledger.queryTime"
    }

    override fun onCleared() { db.close() }
}
