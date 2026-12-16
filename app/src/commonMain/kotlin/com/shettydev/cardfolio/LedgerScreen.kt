package com.shettydev.cardfolio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shettydev.cardfolio.finance.*
import kotlin.time.Clock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun LedgerScreen(
    account: FinancialAccount,
    onBack: () -> Unit,
    hideBalances: Boolean = false,
    profileId: String,
    active: Boolean = true,
    vm: LedgerViewModel = rememberCardfolioViewModel("ledger:$profileId") { scope, savedState -> LedgerViewModel(scope, profileId, savedState) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var revoke by remember { mutableStateOf<BalanceEvent?>(null) }
    LaunchedEffect(account) { vm.open(account) }
    fun back(): Boolean {
        if (state.saving) return false
        if (state.draft != null) { vm.closeDraft(); return true }
        onBack()
        return true
    }
    val draft = state.draft
    // Keep the draft page composed while it slides back to the history list.
    var retainedDraft by remember { mutableStateOf<LedgerDraft?>(null) }
    SideEffect { if (draft != null) retainedDraft = draft }
    val shownDraft = draft ?: retainedDraft
    val pageEnter = fadeIn(tween(180)) + slideInHorizontally(tween(260)) { it / 8 }
    val pageExit = fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { it / 8 }
    Box(Modifier.fillMaxSize()) {
        PredictiveBackLayer(
            onBack = ::back,
            active = active && draft == null,
            predictive = !state.saving,
        ) {
            Scaffold(topBar = {
                TopAppBar(
                    title = { Text(stringResource(CardfolioResources.string.ledger_title)) },
                    navigationIcon = { IconButton(onClick = { back() }, enabled = !state.saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.action_back)) } },
                )
            }) { padding ->
                LedgerHistoryPage(
                    state = state,
                    account = account,
                    hideBalances = hideBalances,
                    onCreate = vm::create,
                    onEdit = vm::edit,
                    onRevoke = { revoke = it },
                    onQueryTime = vm::queryTime,
                    onQuery = vm::query,
                    modifier = Modifier.fillMaxSize().padding(padding),
                )
            }
        }
        AnimatedVisibility(visible = draft != null, enter = pageEnter, exit = pageExit) {
            val editing = shownDraft
            if (editing != null) {
                PredictiveBackLayer(
                    onBack = ::back,
                    active = active && draft != null,
                    predictive = !state.saving,
                ) {
                    Scaffold(topBar = {
                        TopAppBar(
                            title = { Text(stringResource(CardfolioResources.string.ledger_edit_record)) },
                            navigationIcon = { IconButton(onClick = { back() }, enabled = !state.saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.action_back)) } },
                            actions = { TextButton(onClick = vm::save, enabled = !state.saving) { Text(stringResource(CardfolioResources.string.action_save)) } },
                        )
                    }) { padding ->
                        LedgerDraftPage(
                            account = account,
                            state = state,
                            hideBalances = hideBalances,
                            draft = editing,
                            onChange = vm::change,
                            modifier = Modifier.fillMaxSize().padding(padding),
                        )
                    }
                }
            }
        }
    }
    DialogItem(revoke) { event -> AppAlertDialog(onDismissRequest = { revoke = null }, title = { Text(stringResource(CardfolioResources.string.ledger_revoke_title)) }, text = { Text(stringResource(CardfolioResources.string.ledger_revoke_body)) }, confirmButton = { TextButton(onClick = { revoke = null; vm.revoke(event) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(CardfolioResources.string.ledger_confirm_revoke)) } }, dismissButton = { TextButton(onClick = { revoke = null }) { Text(stringResource(CardfolioResources.string.action_cancel)) } }) }
    DialogItem(state.error) { AppAlertDialog(onDismissRequest = vm::clearError, title = { Text(stringResource(CardfolioResources.string.ledger_operation_failed)) }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text(stringResource(CardfolioResources.string.action_ok)) } }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LedgerHistoryPage(
    state: LedgerState,
    account: FinancialAccount,
    hideBalances: Boolean,
    onCreate: (LedgerKind) -> Unit,
    onEdit: (BalanceEvent) -> Unit,
    onRevoke: (BalanceEvent) -> Unit,
    onQueryTime: (String) -> Unit,
    onQuery: () -> Unit,
    modifier: Modifier,
) {
    val accountLocale = AppLocale.currentLocale()
    val current by produceState<String?>(null, account, state.snapshots, state.transactions, accountLocale) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                BalanceCalculator.calculate(account, state.snapshots, state.transactions, Clock.System.now()).format(accountLocale)
            }.getOrElse { AppLocale.text(CardfolioResources.string.ledger_balance_unavailable) }
        }
    }
    val events = remember(state.snapshots, state.transactions) { (state.snapshots + state.transactions).sortedWith(compareByDescending<BalanceEvent> { it.occurredAt }.thenByDescending { it.recordedAt }.thenByDescending { it.id }) }
    LazyColumn(modifier.testTag("ledger-list"), contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 16.dp + LocalHomeIndicatorInset.current), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(account.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (hideBalances) stringResource(CardfolioResources.string.state_balance_hidden) else current ?: stringResource(CardfolioResources.string.ledger_loading),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        if (account.archived) stringResource(CardfolioResources.string.ledger_archived_only) else stringResource(CardfolioResources.string.ledger_current_balance),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            if (account.archived) {
                Text(stringResource(CardfolioResources.string.ledger_archived_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LedgerKind.entries.forEach { kind ->
                        AssistChip(
                            onClick = { onCreate(kind) },
                            label = { Text(stringResource(ledgerCreateLabelRes(kind))) },
                            leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                        )
                    }
                }
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(CardfolioResources.string.ledger_query_history), style = MaterialTheme.typography.titleMedium)
                    DateTimeField(
                        value = state.queryTime,
                        label = stringResource(CardfolioResources.string.ledger_history_time),
                        supporting = stringResource(CardfolioResources.string.ledger_local_time_pattern),
                        enabled = true,
                        onValueChange = onQueryTime,
                    )
                    Button(onClick = onQuery, modifier = Modifier.fillMaxWidth()) { Text(stringResource(CardfolioResources.string.ledger_query_balance)) }
                    state.queryBalance?.let {
                        Text(
                            if (hideBalances) stringResource(CardfolioResources.string.state_balance_hidden) else stringResource(CardfolioResources.string.ledger_balance_at, it.format()),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    state.success?.let { message ->
                        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { Text(stringResource(CardfolioResources.string.ledger_history_records), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp)) }
        if (state.loading) item { CircularProgressIndicator() }
        else if (events.isEmpty()) item {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
                Text(stringResource(CardfolioResources.string.ledger_no_records), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(CardfolioResources.string.ledger_no_records_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(events, key = { (if (it is BalanceSnapshot) "snapshot" else "transaction") + it.id }) { event ->
            val editable = event !is Transaction || event.kind in listOf(TransactionKind.INCOME, TransactionKind.EXPENSE, TransactionKind.ADJUSTMENT)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) { Column(Modifier.padding(16.dp)) {
                val title = stringResource(ledgerRecordLabelRes(event))
                Text(title + " · " + (if (hideBalances) "••••" else event.amount.format()) + (if (event.deletedAt != null) " · " + stringResource(CardfolioResources.string.ledger_revoked_badge) else ""))
                Text(ledgerDisplayTime(event.occurredAt))
                val note = when(event) { is BalanceSnapshot -> event.note; is Transaction -> event.description }
                if (note.isNotBlank()) Text(note)
                if (!editable && event.deletedAt == null) Text(stringResource(CardfolioResources.string.ledger_unsupported_edit))
                if (event.deletedAt == null && !account.archived) Row { TextButton(onClick = { onEdit(event) }, enabled = editable && !state.saving) { Text(stringResource(CardfolioResources.string.action_edit)) }; TextButton(onClick = { onRevoke(event) }, enabled = !state.saving) { Text(stringResource(CardfolioResources.string.ledger_revoke)) } }
            } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LedgerDraftPage(
    account: FinancialAccount,
    state: LedgerState,
    hideBalances: Boolean,
    draft: LedgerDraft,
    onChange: (LedgerDraft) -> Unit,
    modifier: Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = LocalHomeIndicatorInset.current).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val locale = AppLocale.currentLocale()
        Text(stringResource(ledgerRecordLabelRes(draft.kind)), style = MaterialTheme.typography.titleLarge)
        if (draft.kind == LedgerKind.SNAPSHOT) HelpCard(stringResource(CardfolioResources.string.ledger_snapshot_help))
        OutlinedTextField(draft.amount, { onChange(draft.copy(amount = it)) }, Modifier.fillMaxWidth(), visualTransformation = if (hideBalances) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None, enabled = !state.saving, label = { Text(stringResource(CardfolioResources.string.ledger_amount_label, account.currencyCode)) }, supportingText = { Text(stringResource(CardfolioResources.string.amount_locale_hint)) }, singleLine = true)
        DateTimeField(
            value = draft.time,
            label = stringResource(CardfolioResources.string.label_time),
            supporting = stringResource(CardfolioResources.string.ledger_local_time_pattern),
            enabled = !state.saving,
            onValueChange = { onChange(draft.copy(time = it)) },
        )
        OutlinedTextField(draft.note, { onChange(draft.copy(note = it)) }, Modifier.fillMaxWidth(), enabled = !state.saving, label = { Text(stringResource(CardfolioResources.string.label_note)) })
        val preview by produceState<Pair<Money, Money>?>(null, draft, state.snapshots, state.transactions, account) {
            value = withContext(Dispatchers.Default) { runCatching {
                val now = Clock.System.now()
                val before = BalanceCalculator.calculate(account, state.snapshots, state.transactions, now)
                val amount = Money.parseLocalized(draft.amount.trim(), account.currencyCode, locale)
                require(draft.kind !in listOf(LedgerKind.INCOME, LedgerKind.EXPENSE) || amount.minorUnits > 0)
                val value = if (draft.kind == LedgerKind.EXPENSE) amount.negate() else amount
                val time = parseLedgerTime(draft.time)
                val snapshots = state.snapshots.filterNot { it.id == draft.id }.toMutableList()
                val transactions = state.transactions.filterNot { it.id == draft.id }.toMutableList()
                if (draft.kind == LedgerKind.SNAPSHOT) {
                    val existing = state.snapshots.firstOrNull { it.id == draft.id }
                    snapshots.add(existing?.copy(occurredAt = time, amount = value, note = draft.note, updatedAt = now)
                        ?: BalanceSnapshot("preview", account.id, time, now, value, "", draft.note, now, now, null))
                }
                else transactions.add(Transaction(draft.id ?: "preview", account.id, time, now, value, when (draft.kind) { LedgerKind.INCOME -> TransactionKind.INCOME; LedgerKind.EXPENSE -> TransactionKind.EXPENSE; else -> TransactionKind.ADJUSTMENT }, "", draft.note, null, null, now, now, null))
                before to BalanceCalculator.calculate(account, snapshots, transactions, now)
            }.getOrNull() }
        }
        if (!hideBalances) preview?.let { Text(stringResource(CardfolioResources.string.ledger_current_after_preview, it.first.format(), it.second.format())) }
        val amount = runCatching { Money.parseLocalized(draft.amount.trim(), account.currencyCode, locale) }.getOrNull()
        if (!hideBalances && amount != null) Text(
            if (draft.kind == LedgerKind.SNAPSHOT) {
                stringResource(CardfolioResources.string.ledger_absolute_balance, amount.format())
            } else {
                stringResource(CardfolioResources.string.ledger_change_amount, (if (draft.kind == LedgerKind.EXPENSE) "−" else if (draft.kind == LedgerKind.INCOME) "+" else "") + amount.format())
            }
        )
        if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

private fun ledgerCreateLabelRes(kind: LedgerKind): ResourceId = when (kind) {
    LedgerKind.SNAPSHOT -> CardfolioResources.string.ledger_set_balance
    LedgerKind.INCOME -> CardfolioResources.string.ledger_income
    LedgerKind.EXPENSE -> CardfolioResources.string.ledger_expense
    LedgerKind.ADJUSTMENT -> CardfolioResources.string.ledger_adjustment
}

private fun ledgerRecordLabelRes(kind: LedgerKind): ResourceId = when (kind) {
    LedgerKind.SNAPSHOT -> CardfolioResources.string.ledger_snapshot_title
    LedgerKind.INCOME -> CardfolioResources.string.ledger_income
    LedgerKind.EXPENSE -> CardfolioResources.string.ledger_expense
    LedgerKind.ADJUSTMENT -> CardfolioResources.string.ledger_adjustment
}

private fun ledgerRecordLabelRes(event: BalanceEvent): ResourceId = when (event) {
    is BalanceSnapshot -> CardfolioResources.string.ledger_snapshot_title
    is Transaction -> ledgerRecordLabelRes(
        when (event.kind) {
            TransactionKind.INCOME -> LedgerKind.INCOME
            TransactionKind.EXPENSE -> LedgerKind.EXPENSE
            else -> LedgerKind.ADJUSTMENT
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateTimeField(
    value: String,
    label: String,
    supporting: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    fun current(): LocalDateTime = parseLocalDateTimeOrNow(value)

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        supportingText = { Text(supporting) },
        trailingIcon = {
            IconButton(enabled = enabled, onClick = { pickingDate = true }) {
                Icon(Icons.Default.EditCalendar, contentDescription = stringResource(CardfolioResources.string.ledger_choose_datetime))
            }
        },
        singleLine = true,
    )
    DialogWhen(pickingDate, usePlatformDefaultWidth = false) {
        val initial = current()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = formatDateAtMidnightUtc(initial.date)
        )
        val frame = LocalDialogFrame.current
        DatePickerDialog(
            modifier = frame?.modifier ?: Modifier,
            properties = frame?.properties ?: androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    val date = state.selectedDateMillis
                        ?.let(::localDateAtMidnightUtc)
                        ?: initial.date
                    onValueChange(formatLocalDateTime(LocalDateTime(date, initial.time)))
                    pickingDate = false
                    pickingTime = true
                }) { Text(stringResource(CardfolioResources.string.ledger_next)) }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
        ) { DatePicker(state = state) }
    }
    DialogWhen(pickingTime) {
        val initial = current()
        val state = rememberTimePickerState(
            initialHour = initial.hour,
            initialMinute = initial.minute,
            is24Hour = Platform.is24Hour,
        )
        AppAlertDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text(stringResource(CardfolioResources.string.ledger_choose_time)) },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    val date = current().date
                    onValueChange(formatLocalDateTime(LocalDateTime(current().date, LocalTime(state.hour, state.minute))))
                    pickingTime = false
                }) { Text(stringResource(CardfolioResources.string.action_ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
        )
    }
}
