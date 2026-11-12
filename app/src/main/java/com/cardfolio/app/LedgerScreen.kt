package com.cardfolio.app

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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cardfolio.app.finance.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun LedgerScreen(
    account: FinancialAccount,
    onBack: () -> Unit,
    hideBalances: Boolean = false,
    profileId: String,
    active: Boolean = true,
    vm: LedgerViewModel = viewModel(key = "ledger:$profileId", factory = ProfileViewModelFactory(androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application, profileId)),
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
                    title = { Text("余额与历史") },
                    navigationIcon = { IconButton(onClick = { back() }, enabled = !state.saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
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
                            title = { Text("编辑记录") },
                            navigationIcon = { IconButton(onClick = { back() }, enabled = !state.saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                            actions = { TextButton(onClick = vm::save, enabled = !state.saving) { Text("保存") } },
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
    revoke?.let { event -> AlertDialog(onDismissRequest = { revoke = null }, title = { Text("撤销记录？") }, text = { Text("撤销后余额会按剩余有效记录重新计算。") }, confirmButton = { TextButton(onClick = { revoke = null; vm.revoke(event) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("确认撤销") } }, dismissButton = { TextButton(onClick = { revoke = null }) { Text("取消") } }) }
    state.error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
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
    val current by produceState<String?>(null, account, state.snapshots, state.transactions) {
        value = withContext(Dispatchers.Default) { runCatching { BalanceCalculator.calculate(account, state.snapshots, state.transactions, Instant.now()).format() }.getOrElse { "余额不可用" } }
    }
    val events = remember(state.snapshots, state.transactions) { (state.snapshots + state.transactions).sortedWith(compareByDescending<BalanceEvent> { it.occurredAt }.thenByDescending { it.recordedAt }.thenByDescending { it.id }) }
    LazyColumn(modifier.testTag("ledger-list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        if (hideBalances) "余额已隐藏" else current ?: "加载中…",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        if (account.archived) "已归档 · 仅可查看历史" else "当前余额",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            if (account.archived) {
                Text("账户已归档，只能查看历史。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LedgerKind.entries.forEach { kind ->
                        AssistChip(
                            onClick = { onCreate(kind) },
                            label = { Text(when (kind) { LedgerKind.SNAPSHOT -> "设置余额"; LedgerKind.INCOME -> "收入"; LedgerKind.EXPENSE -> "支出"; LedgerKind.ADJUSTMENT -> "调整" }) },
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
                    Text("查询历史余额", style = MaterialTheme.typography.titleMedium)
                    DateTimeField(
                        value = state.queryTime,
                        label = "历史时点",
                        supporting = "本地时间：yyyy-MM-dd HH:mm:ss",
                        enabled = true,
                        onValueChange = onQueryTime,
                    )
                    Button(onClick = onQuery, modifier = Modifier.fillMaxWidth()) { Text("查询余额") }
                    state.queryBalance?.let {
                        Text(
                            if (hideBalances) "余额已隐藏" else "该时点余额：${it.format()}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    state.success?.let { message ->
                        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { Text("历史记录", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp)) }
        if (state.loading) item { CircularProgressIndicator() }
        else if (events.isEmpty()) item {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
                Text("还没有余额记录", style = MaterialTheme.typography.titleMedium)
                Text(
                    "记录一次余额快照，或添加一笔收入或支出。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(events, key = { it.javaClass.simpleName + it.id }) { event ->
            val editable = event !is Transaction || event.kind in listOf(TransactionKind.INCOME, TransactionKind.EXPENSE, TransactionKind.ADJUSTMENT)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) { Column(Modifier.padding(16.dp)) {
                val title = when (event) { is BalanceSnapshot -> "余额快照"; is Transaction -> when(event.kind) { TransactionKind.INCOME -> "收入"; TransactionKind.EXPENSE -> "支出"; TransactionKind.ADJUSTMENT -> "调整"; else -> event.kind.name } }
                Text("$title · ${if (hideBalances) "••••" else event.amount.format()}${if (event.deletedAt != null) " · 已撤销" else ""}")
                Text(ledgerTime(event.occurredAt))
                val note = when(event) { is BalanceSnapshot -> event.note; is Transaction -> event.description }
                if (note.isNotBlank()) Text(note)
                if (!editable && event.deletedAt == null) Text("此类记录暂不支持编辑")
                if (event.deletedAt == null && !account.archived) Row { TextButton(onClick = { onEdit(event) }, enabled = editable && !state.saving) { Text("编辑") }; TextButton(onClick = { onRevoke(event) }, enabled = !state.saving) { Text("撤销") } }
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
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(when (draft.kind) { LedgerKind.SNAPSHOT -> "余额快照"; LedgerKind.INCOME -> "收入"; LedgerKind.EXPENSE -> "支出"; LedgerKind.ADJUSTMENT -> "调整" }, style = MaterialTheme.typography.titleLarge)
        if (draft.kind == LedgerKind.SNAPSHOT) Text("快照是绝对余额，会改变后续余额的计算基准。最新快照之前及同一时间的交易不会重复计入；修改历史快照可能影响历史余额。")
        OutlinedTextField(draft.amount, { onChange(draft.copy(amount = it)) }, Modifier.fillMaxWidth(), visualTransformation = if (hideBalances) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None, enabled = !state.saving, label = { Text("金额（${account.currencyCode}）") }, singleLine = true)
        DateTimeField(
            value = draft.time,
            label = "生效时间",
            supporting = "本地时间：yyyy-MM-dd HH:mm:ss",
            enabled = !state.saving,
            onValueChange = { onChange(draft.copy(time = it)) },
        )
        OutlinedTextField(draft.note, { onChange(draft.copy(note = it)) }, Modifier.fillMaxWidth(), enabled = !state.saving, label = { Text("备注") })
        val preview by produceState<Pair<Money, Money>?>(null, draft, state.snapshots, state.transactions, account) {
            value = withContext(Dispatchers.Default) { runCatching {
                val now = Instant.now()
                val before = BalanceCalculator.calculate(account, state.snapshots, state.transactions, now)
                val amount = Money.parse(draft.amount.trim(), account.currencyCode)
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
        if (!hideBalances) preview?.let { Text("当前余额：${it.first.format()} → 保存后：${it.second.format()}") }
        val amount = runCatching { Money.parse(draft.amount.trim(), account.currencyCode) }.getOrNull()
        if (!hideBalances && amount != null) Text(if (draft.kind == LedgerKind.SNAPSHOT) "设置的绝对余额：${amount.format()}" else "变动金额：${if (draft.kind == LedgerKind.EXPENSE) "−" else if (draft.kind == LedgerKind.INCOME) "+" else ""}${amount.format()}")
        if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

private val ledgerPickerFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateTimeField(
    value: String,
    label: String,
    supporting: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    fun current(): LocalDateTime =
        runCatching { LocalDateTime.parse(value.trim(), ledgerPickerFormat) }.getOrNull() ?: LocalDateTime.now()

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        supportingText = { Text(supporting) },
        trailingIcon = {
            IconButton(enabled = enabled, onClick = { pickingDate = true }) {
                Icon(Icons.Default.EditCalendar, contentDescription = "选择日期和时间")
            }
        },
        singleLine = true,
    )
    if (pickingDate) {
        val initial = current()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    val date = state.selectedDateMillis
                        ?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                        ?: initial.toLocalDate()
                    onValueChange(ledgerPickerFormat.format(LocalDateTime.of(date, initial.toLocalTime())))
                    pickingDate = false
                    pickingTime = true
                }) { Text("下一步") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("取消") } },
        ) { DatePicker(state = state) }
    }
    if (pickingTime) {
        val initial = current()
        val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text("选择时间") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    val date = current().toLocalDate()
                    onValueChange(ledgerPickerFormat.format(LocalDateTime.of(date, LocalTime.of(state.hour, state.minute))))
                    pickingTime = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text("取消") } },
        )
    }
}
