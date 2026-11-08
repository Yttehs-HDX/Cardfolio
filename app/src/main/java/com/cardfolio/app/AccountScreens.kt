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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cardfolio.app.finance.AccountCategory
import com.cardfolio.app.finance.AccountKind
import com.cardfolio.app.finance.FinancialAccount
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(onBack: () -> Unit, hideBalances: Boolean = false, profileId: String, vm: AccountViewModel = viewModel(key = "account:$profileId", factory = ProfileViewModelFactory(androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application, profileId))) {
    val state by vm.state.collectAsStateWithLifecycle()
    var ledgerId by rememberSaveable { mutableStateOf<String?>(null) }
    val ledgerAccount = state.items.firstOrNull { it.account.id == ledgerId }?.account
    if (ledgerId != null && ledgerAccount != null) { LedgerScreen(ledgerAccount, onBack = { ledgerId = null }, hideBalances = hideBalances, profileId = profileId); return }
    var confirmation by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    fun back() {
        if (state.saving) return
        if (state.page is AccountPage.Edit && state.draft != state.initialDraft) confirmDiscard = true
        else if (!vm.back()) onBack()
    }
    val page = state.page
    val selected = (page as? AccountPage.Detail)?.let { detail -> state.items.firstOrNull { it.account.id == detail.id } }
    val rootBack = state.page == AccountPage.ListPage && !state.saving
    val screen: @Composable () -> Unit = {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text(when (page) { AccountPage.ListPage -> "账户"; is AccountPage.Detail -> "账户详情"; is AccountPage.Edit -> if (page.id == null) "新建账户" else "编辑账户" }) },
                navigationIcon = { IconButton(onClick = { back() }, enabled = !state.saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                actions = {
                    if (page == AccountPage.ListPage) IconButton(onClick = vm::create, enabled = !state.saving) { Icon(Icons.Default.Add, "新建账户") }
                    if (page is AccountPage.Edit) TextButton(onClick = vm::save, enabled = !state.saving) { Text("保存") }
                }
            )
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (page) {
                    AccountPage.ListPage -> AccountList(state, vm::toggleArchived, vm::detail, vm::create, hideBalances)
                    is AccountPage.Detail -> if (selected != null) AccountDetail(selected, state.boundNames[selected.account.id].orEmpty(), state.saving, hideBalances, { vm.edit(selected.account.id) }, { ledgerId = selected.account.id }, { vm.createAccountCard(selected.account.id) }, { confirmation = if (selected.account.archived) "restore" else "archive" }, { confirmation = "delete" })
                        else if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center)) else Text("账户不存在或已删除", Modifier.align(Alignment.Center))
                    is AccountPage.Edit -> AccountEditor(state.draft, state.saving, page.id == null, vm::changeDraft)
                }
                if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }
    if (rootBack) PredictiveBackLayer(onBack = { onBack(); true }) { screen() }
    else {
        BackHandler { back() }
        screen()
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false }, title = { Text("放弃未保存的更改？") },
        text = { Text("返回将丢失当前账户编辑内容。") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; vm.back() }) { Text("放弃更改") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("继续编辑") } }
    )
    if (confirmation != null && selected != null) {
        val choice = confirmation
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(when (choice) { "archive" -> "归档账户？"; "restore" -> "恢复账户？"; else -> "删除账户？" }) },
            text = { Text(when (choice) { "archive" -> "归档后不能新增余额记录或绑定，但保留历史记录。"; "restore" -> "恢复后可再次新增记录和绑定。"; else -> "将删除账户、所有账本记录和账户绑定。此操作无法撤销。" }) },
            confirmButton = { TextButton(onClick = { confirmation = null; when (choice) { "archive" -> vm.archive(selected.account.id, false); "restore" -> vm.archive(selected.account.id, true); else -> vm.delete(selected.account.id) } }) { Text(if (choice == "delete") "删除" else "确认") } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } }
        )
    }
    state.error?.let { error ->
        AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败") }, text = { Text(error) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }, dismissButton = if (state.page == AccountPage.ListPage) ({ TextButton(onClick = vm::retry) { Text("重试") } }) else null)
    }
}

@Composable
private fun AccountList(state: AccountUiState, toggleArchived: (Boolean) -> Unit, open: (String) -> Unit, create: () -> Unit, hideBalances: Boolean) {
    val shown = state.items.filter { state.showArchived || !it.account.archived }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("显示已归档账户")
            Switch(checked = state.showArchived, onCheckedChange = toggleArchived)
        }
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("暂无账户", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = create) { Text("新建账户") }
                }
            }
            else -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.account.id }) { item ->
                    Card(Modifier.fillMaxWidth().clickable { open(item.account.id) }) {
                        Column(Modifier.padding(16.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(item.account.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                if (item.account.archived) Text("已归档", style = MaterialTheme.typography.labelMedium)
                            }
                            Text("${categoryName(item.account.category)} · ${kindName(item.account.kind)} · ${item.account.currencyCode}")
                            Text(if (hideBalances) "余额已隐藏" else item.balance?.format() ?: item.balanceError ?: "余额不可用", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountDetail(item: AccountItem, names: List<String>, saving: Boolean, hideBalances: Boolean, edit: () -> Unit, openLedger: () -> Unit, createCard: () -> Unit, changeArchive: () -> Unit, delete: () -> Unit) {
    val account = item.account
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(account.name, style = MaterialTheme.typography.headlineMedium)
        Text(if (hideBalances) "余额已隐藏" else item.balance?.format() ?: item.balanceError ?: "余额不可用", style = MaterialTheme.typography.headlineSmall)
        Text("${categoryName(account.category)} · ${kindName(account.kind)} · ${account.currencyCode}")
        Text(if (account.archived) "已归档" else "使用中")
        if (account.note.isNotBlank()) Text(account.note)
        HorizontalDivider()
        Text("已绑定卡片", style = MaterialTheme.typography.titleMedium)
        if (names.isEmpty()) Text("尚未绑定卡片") else names.forEach { Text(it) }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = openLedger, enabled = !saving) { Text("余额与历史") }
        OutlinedButton(onClick = createCard, enabled = !saving && !account.archived) { Text("添加账户卡") }
        OutlinedButton(onClick = edit, enabled = !saving) { Text("编辑") }
        OutlinedButton(onClick = changeArchive, enabled = !saving) { Text(if (account.archived) "恢复账户" else "归档账户") }
        TextButton(onClick = delete, enabled = !saving, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除账户") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountEditor(draft: AccountDraft, saving: Boolean, creating: Boolean, change: (AccountDraft) -> Unit) {
    var categoryMenu by remember { mutableStateOf(false) }
    var kindMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(draft.name, { change(draft.copy(name = it)) }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("账户名称") }, singleLine = true)
        ExposedDropdownMenuBox(expanded = categoryMenu, onExpandedChange = { if (!saving) categoryMenu = it }) {
            OutlinedTextField(categoryName(draft.category), {}, Modifier.menuAnchor().fillMaxWidth(), readOnly = true, enabled = !saving, label = { Text("账户类别") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(categoryMenu) })
            ExposedDropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                AccountCategory.entries.forEach { category -> DropdownMenuItem(text = { Text(categoryName(category)) }, onClick = { change(draft.copy(category = category)); categoryMenu = false }) }
            }
        }
        ExposedDropdownMenuBox(expanded = kindMenu, onExpandedChange = { if (!saving) kindMenu = it }) {
            OutlinedTextField(kindName(draft.kind), {}, Modifier.menuAnchor().fillMaxWidth(), readOnly = true, enabled = !saving, label = { Text("资产或负债") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(kindMenu) })
            ExposedDropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
                AccountKind.entries.forEach { kind -> DropdownMenuItem(text = { Text(kindName(kind)) }, onClick = { change(draft.copy(kind = kind)); kindMenu = false }) }
            }
        }
        OutlinedTextField(draft.currency, { change(draft.copy(currency = it.uppercase(Locale.ROOT))) }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("货币代码（ISO 4217）") }, supportingText = { Text("例如 TWD、EUR、JPY。有账本记录的账户不能更改币种。") }, singleLine = true)
        OutlinedTextField(draft.note, { change(draft.copy(note = it)) }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("备注（可选）") })
        if (creating) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = draft.addCard, onCheckedChange = { change(draft.copy(addCard = it)) }, enabled = !saving)
            Text("添加账户卡到当前卡包")
        }
        if (saving) Text("正在保存…")
    }
}

private fun categoryName(category: AccountCategory) = when (category) {
    AccountCategory.CASH -> "现金"
    AccountCategory.BANK -> "银行"
    AccountCategory.CREDIT_CARD -> "信用卡"
    AccountCategory.INVESTMENT -> "投资"
    AccountCategory.OTHER -> "其他"
}
private fun kindName(kind: AccountKind) = when (kind) { AccountKind.ASSET -> "资产"; AccountKind.LIABILITY -> "负债" }
