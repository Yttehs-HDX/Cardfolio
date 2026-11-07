package com.cardfolio.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cardfolio.app.finance.*
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun LedgerScreen(account: FinancialAccount, onBack: () -> Unit, hideBalances: Boolean = false, profileId: String, vm: LedgerViewModel = viewModel(key = "ledger:$profileId", factory = ProfileViewModelFactory(androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application, profileId))) {
    val state by vm.state.collectAsStateWithLifecycle()
    var revoke by remember { mutableStateOf<BalanceEvent?>(null) }
    LaunchedEffect(account) { vm.open(account) }
    fun back() { if (state.draft != null) vm.closeDraft() else if (!state.saving) onBack() }
    BackHandler { back() }
    Scaffold(topBar = { TopAppBar(title = { Text(if (state.draft == null) "余额与历史" else "编辑记录") }, navigationIcon = { IconButton(onClick = { back() }, enabled = !state.saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } }, actions = { if (state.draft != null) TextButton(onClick = vm::save, enabled = !state.saving) { Text("保存") } }) }) { padding ->
        val draft = state.draft
        if (draft != null) {
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when (draft.kind) { LedgerKind.SNAPSHOT -> "余额快照"; LedgerKind.INCOME -> "收入"; LedgerKind.EXPENSE -> "支出"; LedgerKind.ADJUSTMENT -> "调整" }, style = MaterialTheme.typography.titleLarge)
                if (draft.kind == LedgerKind.SNAPSHOT) Text("快照是绝对余额，会改变后续余额的计算基准。最新快照之前及同一时间的交易不会重复计入；修改历史快照可能影响历史余额。")
                OutlinedTextField(draft.amount, { vm.change(draft.copy(amount = it)) }, Modifier.fillMaxWidth(), visualTransformation = if (hideBalances) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None, enabled = !state.saving, label = { Text("金额（${account.currencyCode}）") }, singleLine = true)
                OutlinedTextField(draft.time, { vm.change(draft.copy(time = it)) }, Modifier.fillMaxWidth(), enabled = !state.saving, label = { Text("生效时间") }, supportingText = { Text("本地时间：yyyy-MM-dd HH:mm:ss") }, singleLine = true)
                OutlinedTextField(draft.note, { vm.change(draft.copy(note = it)) }, Modifier.fillMaxWidth(), enabled = !state.saving, label = { Text("备注") })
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
        } else {
            val current by produceState<String?>(null, account, state.snapshots, state.transactions) {
                value = withContext(Dispatchers.Default) { runCatching { BalanceCalculator.calculate(account, state.snapshots, state.transactions, Instant.now()).format() }.getOrElse { "余额不可用" } }
            }
            val events = remember(state.snapshots, state.transactions) { (state.snapshots + state.transactions).sortedWith(compareByDescending<BalanceEvent> { it.occurredAt }.thenByDescending { it.recordedAt }.thenByDescending { it.id }) }
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(account.name, style = MaterialTheme.typography.titleLarge) }
                item { Text(if (hideBalances) "余额已隐藏" else "当前余额：${current ?: "加载中"}") }
                item { if (account.archived) Text("账户已归档，只能查看历史。") else Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { LedgerKind.entries.forEach { kind -> TextButton(onClick = { vm.create(kind) }) { Text(when(kind) { LedgerKind.SNAPSHOT -> "设置余额"; LedgerKind.INCOME -> "收入"; LedgerKind.EXPENSE -> "支出"; LedgerKind.ADJUSTMENT -> "调整" }) } } } }
                item { OutlinedTextField(state.queryTime, vm::queryTime, Modifier.fillMaxWidth(), label = { Text("历史时点") }, supportingText = { Text("本地时间：yyyy-MM-dd HH:mm:ss") }, singleLine = true) }
                item { Row { Button(onClick = vm::query) { Text("查询余额") }; state.queryBalance?.let { Text(if (hideBalances) "余额已隐藏" else it.format(), Modifier.padding(12.dp)) } } }
                state.success?.let { message -> item { Text(message) } }
                item { Text("历史记录", style = MaterialTheme.typography.titleMedium) }
                if (state.loading) item { CircularProgressIndicator() }
                else if (events.isEmpty()) item { Text("暂无记录") }
                items(events, key = { it.javaClass.simpleName + it.id }) { event ->
                    val editable = event !is Transaction || event.kind in listOf(TransactionKind.INCOME, TransactionKind.EXPENSE, TransactionKind.ADJUSTMENT)
                    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                        val title = when (event) { is BalanceSnapshot -> "余额快照"; is Transaction -> when(event.kind) { TransactionKind.INCOME -> "收入"; TransactionKind.EXPENSE -> "支出"; TransactionKind.ADJUSTMENT -> "调整"; else -> event.kind.name } }
                        Text("$title · ${if (hideBalances) "••••" else event.amount.format()}${if (event.deletedAt != null) " · 已撤销" else ""}")
                        Text(ledgerTime(event.occurredAt))
                        val note = when(event) { is BalanceSnapshot -> event.note; is Transaction -> event.description }
                        if (note.isNotBlank()) Text(note)
                        if (!editable && event.deletedAt == null) Text("此类记录暂不支持编辑")
                        if (event.deletedAt == null && !account.archived) Row { TextButton(onClick = { vm.edit(event) }, enabled = editable && !state.saving) { Text("编辑") }; TextButton(onClick = { revoke = event }, enabled = !state.saving) { Text("撤销") } }
                    } }
                }
            }
        }
    }
    revoke?.let { event -> AlertDialog(onDismissRequest = { revoke = null }, title = { Text("撤销记录？") }, text = { Text("撤销后余额会按剩余有效记录重新计算。") }, confirmButton = { TextButton(onClick = { revoke = null; vm.revoke(event) }) { Text("确认撤销") } }, dismissButton = { TextButton(onClick = { revoke = null }) { Text("取消") } }) }
    state.error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}
