package com.cardfolio.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCard
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Unarchive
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
fun AccountScreen(
    onBack: () -> Unit,
    hideBalances: Boolean = false,
    profileId: String,
    active: Boolean = true,
    vm: AccountViewModel = viewModel(key = "account:$profileId", factory = ProfileViewModelFactory(androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application, profileId)),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var ledgerId by rememberSaveable { mutableStateOf<String?>(null) }
    val ledgerAccount = state.items.firstOrNull { it.account.id == ledgerId }?.account
    var confirmation by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    fun back(): Boolean {
        if (state.saving) return false
        if (state.page is AccountPage.Edit && state.draft != state.initialDraft) { confirmDiscard = true; return false }
        if (vm.back()) return true
        onBack()
        return true
    }
    val page = state.page
    val detailId = when (page) {
        is AccountPage.Detail -> page.id
        is AccountPage.Edit -> page.id
        AccountPage.ListPage -> null
    }
    // Keep the leaving page composed while its exit animation runs.
    var retainedDetailId by remember { mutableStateOf<String?>(null) }
    var retainedEdit by remember { mutableStateOf<AccountPage.Edit?>(null) }
    var retainedLedger by remember { mutableStateOf<FinancialAccount?>(null) }
    SideEffect {
        if (detailId != null) retainedDetailId = detailId
        if (page is AccountPage.Edit) retainedEdit = page
        if (ledgerAccount != null) retainedLedger = ledgerAccount
    }
    val shownDetailId = detailId ?: retainedDetailId
    val editingPage = (page as? AccountPage.Edit) ?: retainedEdit
    val shownLedger = ledgerAccount ?: retainedLedger
    val selected = shownDetailId?.let { id -> state.items.firstOrNull { it.account.id == id } }
    val ledgerOpen = ledgerId != null && ledgerAccount != null
    val pageEnter = fadeIn(tween(180)) + slideInHorizontally(tween(260)) { it / 8 }
    val pageExit = fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { it / 8 }
    Box(Modifier.fillMaxSize()) {
        PredictiveBackLayer(
            onBack = ::back,
            active = active && !ledgerOpen && page == AccountPage.ListPage,
            predictive = !state.saving,
        ) {
            AccountPageScaffold("账户", state.saving, { back() }, onCreate = vm::create) {
                AccountList(state, vm::toggleArchived, vm::detail, vm::create, hideBalances)
            }
        }
        AnimatedVisibility(visible = detailId != null, enter = pageEnter, exit = pageExit) {
            PredictiveBackLayer(
                onBack = ::back,
                active = active && !ledgerOpen && page is AccountPage.Detail,
                predictive = !state.saving,
            ) {
                AccountPageScaffold("账户详情", state.saving, { back() }) {
                    if (selected != null) AccountDetail(selected, state.boundNames[selected.account.id].orEmpty(), state.saving, hideBalances, { vm.edit(selected.account.id) }, { ledgerId = selected.account.id }, { vm.createAccountCard(selected.account.id) }, { confirmation = if (selected.account.archived) "restore" else "archive" }, { confirmation = "delete" })
                    else if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center)) else Text("账户不存在或已删除", Modifier.align(Alignment.Center))
                }
            }
        }
        AnimatedVisibility(visible = page is AccountPage.Edit, enter = pageEnter, exit = pageExit) {
            val editing = editingPage
            if (editing != null) {
                PredictiveBackLayer(
                    onBack = ::back,
                    active = active && !ledgerOpen && page is AccountPage.Edit,
                    predictive = !state.saving,
                ) {
                    AccountPageScaffold(if (editing.id == null) "新建账户" else "编辑账户", state.saving, { back() }, onSave = vm::save) {
                        AccountEditor(state.draft, state.saving, editing.id == null, vm::changeDraft)
                    }
                }
            }
        }
        AnimatedVisibility(visible = ledgerOpen, enter = pageEnter, exit = pageExit) {
            val account = shownLedger
            if (account != null) {
                LedgerScreen(account, onBack = { ledgerId = null }, hideBalances = hideBalances, profileId = profileId, active = active && ledgerOpen)
            }
        }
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
            confirmButton = { TextButton(onClick = { confirmation = null; when (choice) { "archive" -> vm.archive(selected.account.id, false); "restore" -> vm.archive(selected.account.id, true); else -> vm.delete(selected.account.id) } }, colors = if (choice == "delete") ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()) { Text(if (choice == "delete") "删除" else "确认") } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } }
        )
    }
    state.error?.let { error ->
        AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败") }, text = { Text(error) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }, dismissButton = if (state.page == AccountPage.ListPage) ({ TextButton(onClick = vm::retry) { Text("重试") } }) else null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountPageScaffold(
    title: String,
    saving: Boolean,
    onBack: () -> Unit,
    onCreate: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onBack, enabled = !saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            actions = {
                if (onCreate != null) IconButton(onClick = onCreate, enabled = !saving) { Icon(Icons.Default.Add, "新建账户") }
                if (onSave != null) TextButton(onClick = onSave, enabled = !saving) { Text("保存") }
            },
        )
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            content()
            if (saving) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun AccountList(state: AccountUiState, toggleArchived: (Boolean) -> Unit, open: (String) -> Unit, create: () -> Unit, hideBalances: Boolean) {
    val shown = state.items.filter { state.showArchived || !it.account.archived }
    Column(Modifier.fillMaxSize()) {
        if (state.items.isNotEmpty()) {
            ListItem(
                headlineContent = { Text("显示已归档账户") },
                supportingContent = { Text("归档账户保留历史，但不参与余额汇总") },
                trailingContent = { Switch(checked = state.showArchived, onCheckedChange = toggleArchived) },
                modifier = Modifier.toggleable(value = state.showArchived, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = toggleArchived),
            )
            HorizontalDivider()
        }
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("暂无账户", style = MaterialTheme.typography.titleLarge)
                    Text("创建账户后可以记录快照、交易和卡面余额。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilledTonalButton(onClick = create) { Text("新建账户") }
                }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown, key = { it.account.id }) { item ->
                    Card(
                        onClick = { open(item.account.id) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    ) {
                        ListItem(
                            headlineContent = { Text(item.account.name, style = MaterialTheme.typography.titleMedium) },
                            supportingContent = { Text("${categoryName(item.account.category)} · ${kindName(item.account.kind)} · ${item.account.currencyCode}") },
                            leadingContent = {
                                Icon(
                                    categoryIcon(item.account.category),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        if (hideBalances) "余额已隐藏" else item.balance?.format() ?: item.balanceError ?: "余额不可用",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (item.account.archived) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (item.account.archived) Text("已归档", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountDetail(item: AccountItem, names: List<String>, saving: Boolean, hideBalances: Boolean, edit: () -> Unit, openLedger: () -> Unit, createCard: () -> Unit, changeArchive: () -> Unit, delete: () -> Unit) {
    val account = item.account
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(categoryIcon(account.category), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(account.name, style = MaterialTheme.typography.headlineSmall)
                }
                Text(
                    if (hideBalances) "余额已隐藏" else item.balance?.format() ?: item.balanceError ?: "余额不可用",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    "${categoryName(account.category)} · ${kindName(account.kind)} · ${account.currencyCode}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (account.archived) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            "已归档",
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                if (account.note.isNotBlank()) Text(account.note, style = MaterialTheme.typography.bodyMedium)
            }
        }

        Text("已绑定卡片", style = MaterialTheme.typography.titleMedium)
        if (names.isEmpty()) {
            Text("尚未绑定卡片", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                names.forEach { name ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(name, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            AccountAction("余额与历史", "快照、收入、支出和调整", Icons.AutoMirrored.Filled.ReceiptLong, !saving, openLedger)
            HorizontalDivider()
            AccountAction("添加账户卡", "一个账户可以有多张卡面", Icons.Default.AddCard, !saving && !account.archived, createCard)
            HorizontalDivider()
            AccountAction("编辑", "修改名称、类别、币种或备注", Icons.Default.Edit, !saving, edit)
            HorizontalDivider()
            AccountAction(
                if (account.archived) "恢复账户" else "归档账户",
                if (account.archived) "恢复后可以继续记账" else "保留历史，不再参与汇总",
                if (account.archived) Icons.Default.Unarchive else Icons.Default.Archive,
                !saving,
                changeArchive,
            )
            HorizontalDivider()
            AccountAction("删除账户", "删除账户、账本和绑定，无法撤销", Icons.Default.Delete, !saving, delete, destructive = true)
        }
    }
}

@Composable
private fun AccountAction(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit, destructive: Boolean = false) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = {
            Icon(
                icon,
                contentDescription = null,
                tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        colors = if (destructive) {
            ListItemDefaults.colors(
                headlineColor = MaterialTheme.colorScheme.error,
                leadingIconColor = MaterialTheme.colorScheme.error,
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
            )
        } else {
            ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
        },
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    )
}

private fun categoryIcon(category: AccountCategory) = when (category) {
    AccountCategory.CASH -> Icons.Default.Payments
    AccountCategory.BANK -> Icons.Default.AccountBalance
    AccountCategory.CREDIT_CARD -> Icons.Default.CreditCard
    AccountCategory.INVESTMENT -> Icons.AutoMirrored.Filled.TrendingUp
    AccountCategory.OTHER -> Icons.Default.Category
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountEditor(draft: AccountDraft, saving: Boolean, creating: Boolean, change: (AccountDraft) -> Unit) {
    var categoryMenu by remember { mutableStateOf(false) }
    var kindMenu by remember { mutableStateOf(false) }
    var currencyPicker by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(draft.name, { change(draft.copy(name = it)) }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("账户名称") }, singleLine = true)
        ExposedDropdownMenuBox(expanded = categoryMenu, onExpandedChange = { if (!saving) categoryMenu = it }) {
            OutlinedTextField(categoryName(draft.category), {}, Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !saving).fillMaxWidth(), readOnly = true, enabled = !saving, label = { Text("账户类别") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(categoryMenu) })
            ExposedDropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                AccountCategory.entries.forEach { category -> DropdownMenuItem(text = { Text(categoryName(category)) }, onClick = { change(draft.copy(category = category)); categoryMenu = false }) }
            }
        }
        ExposedDropdownMenuBox(expanded = kindMenu, onExpandedChange = { if (!saving) kindMenu = it }) {
            OutlinedTextField(kindName(draft.kind), {}, Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !saving).fillMaxWidth(), readOnly = true, enabled = !saving, label = { Text("资产或负债") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(kindMenu) })
            ExposedDropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
                AccountKind.entries.forEach { kind -> DropdownMenuItem(text = { Text(kindName(kind)) }, onClick = { change(draft.copy(kind = kind)); kindMenu = false }) }
            }
        }
        OutlinedTextField(
            draft.currency,
            { change(draft.copy(currency = it.uppercase(Locale.ROOT).take(3))) },
            Modifier.fillMaxWidth(),
            enabled = !saving,
            label = { Text("货币代码（ISO 4217）") },
            supportingText = { Text("例如 TWD、EUR、JPY。有账本记录的账户不能更改币种。") },
            trailingIcon = {
                IconButton(enabled = !saving, onClick = { currencyPicker = true }) {
                    Icon(Icons.Default.ArrowDropDown, "选择常见货币")
                }
            },
            singleLine = true,
        )
        if (currencyPicker) CurrencyPickerDialog(current = draft.currency, onDismiss = { currencyPicker = false }) { code ->
            change(draft.copy(currency = code))
            currencyPicker = false
        }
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

private val COMMON_CURRENCY_CODES = listOf(
    "CNY", "TWD", "HKD", "USD", "EUR", "JPY", "GBP", "KRW", "SGD", "AUD", "CAD", "CHF",
)

private fun currencyName(code: String): String =
    runCatching { java.util.Currency.getInstance(code).getDisplayName(java.util.Locale.SIMPLIFIED_CHINESE) }.getOrDefault(code)

@Composable
private fun CurrencyPickerDialog(current: String, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择货币") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                COMMON_CURRENCY_CODES.forEach { code ->
                    ListItem(
                        headlineContent = { Text("$code · ${currencyName(code)}") },
                        trailingContent = if (code == current) {
                            ({ Icon(Icons.Default.Check, contentDescription = "当前货币") })
                        } else null,
                        modifier = Modifier.clickable { onSelect(code) },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
