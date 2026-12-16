package com.shettydev.cardfolio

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.FinancialAccount

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(
    onBack: () -> Unit,
    hideBalances: Boolean = false,
    profileId: String,
    walletVm: WalletViewModel,
    active: Boolean = true,
    vm: AccountViewModel = rememberCardfolioViewModel("account:$profileId") { scope, savedState -> AccountViewModel(scope, profileId, savedState) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val excludedAccounts by walletVm.excludedAccounts.collectAsStateWithLifecycle()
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
            AccountPageScaffold(stringResource(CardfolioResources.string.account_title), state.saving, { back() }, onCreate = vm::create) {
                AccountList(state, vm::toggleArchived, vm::detail, vm::create, hideBalances, profileId, excludedAccounts, walletVm::setAccountIncluded)
            }
        }
        AnimatedVisibility(visible = detailId != null, enter = pageEnter, exit = pageExit) {
            PredictiveBackLayer(
                onBack = ::back,
                active = active && !ledgerOpen && page is AccountPage.Detail,
                predictive = !state.saving,
            ) {
                AccountPageScaffold(stringResource(CardfolioResources.string.account_detail_title), state.saving, { back() }) {
                    if (selected != null) AccountDetail(selected, state.boundNames[selected.account.id].orEmpty(), state.saving, hideBalances, { vm.edit(selected.account.id) }, { ledgerId = selected.account.id }, { vm.createAccountCard(selected.account.id) }, { confirmation = if (selected.account.archived) "restore" else "archive" }, { confirmation = "delete" })
                    else if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center)) else Text(stringResource(CardfolioResources.string.account_missing), Modifier.align(Alignment.Center))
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
                    AccountPageScaffold(stringResource(if (editing.id == null) CardfolioResources.string.account_new else CardfolioResources.string.account_edit), state.saving, { back() }, onSave = vm::save) {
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
    DialogWhen(confirmDiscard) {
        AppAlertDialog(
            onDismissRequest = { confirmDiscard = false }, title = { Text(stringResource(CardfolioResources.string.account_discard_title)) },
            text = { Text(stringResource(CardfolioResources.string.account_discard_body)) },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; vm.back() }) { Text(stringResource(CardfolioResources.string.action_discard_changes)) } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(CardfolioResources.string.action_continue_editing)) } }
        )
    }
    if (selected != null) DialogItem(confirmation) { choice ->
        AppAlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(stringResource(when (choice) { "archive" -> CardfolioResources.string.account_confirm_archive_title; "restore" -> CardfolioResources.string.account_confirm_restore_title; else -> CardfolioResources.string.account_confirm_delete_title })) },
            text = { Text(stringResource(when (choice) { "archive" -> CardfolioResources.string.account_confirm_archive_body; "restore" -> CardfolioResources.string.account_confirm_restore_body; else -> CardfolioResources.string.account_confirm_delete_body })) },
            confirmButton = { TextButton(onClick = { confirmation = null; when (choice) { "archive" -> vm.archive(selected.account.id, false); "restore" -> vm.archive(selected.account.id, true); else -> vm.delete(selected.account.id) } }, colors = if (choice == "delete") ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()) { Text(stringResource(if (choice == "delete") CardfolioResources.string.action_delete else CardfolioResources.string.action_confirm)) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(CardfolioResources.string.action_cancel)) } }
        )
    }
    DialogItem(state.pendingCardConflict) { pending ->
        AppAlertDialog(
            onDismissRequest = vm::cancelCreateAccountCard,
            title = { Text(stringResource(CardfolioResources.string.account_conflict_title)) },
            text = {
                Column {
                    Text(stringResource(CardfolioResources.string.account_conflict_body))
                    pending.conflicts.forEach { conflict ->
                        Text(
                            stringResource(
                                CardfolioResources.string.account_conflict_card,
                                conflict.accountName.ifBlank { conflict.identity.accountId },
                                conflict.cardNames.joinToString(stringResource(CardfolioResources.string.list_separator)).ifBlank { stringResource(CardfolioResources.string.account_conflict_other_cards) },
                            ),
                            Modifier.padding(top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = vm::confirmCreateAccountCard) { Text(stringResource(CardfolioResources.string.account_create_anyway)) } },
            dismissButton = { TextButton(onClick = vm::cancelCreateAccountCard) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
        )
    }
    DialogItem(state.error) { error ->
        AppAlertDialog(onDismissRequest = vm::clearError, title = { Text(stringResource(CardfolioResources.string.error_operation_failed)) }, text = { Text(error) }, confirmButton = { TextButton(onClick = vm::clearError) { Text(stringResource(CardfolioResources.string.action_ok)) } }, dismissButton = if (state.page == AccountPage.ListPage) ({ TextButton(onClick = vm::retry) { Text(stringResource(CardfolioResources.string.action_retry)) } }) else null)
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
            navigationIcon = { IconButton(onClick = onBack, enabled = !saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.action_back)) } },
            actions = {
                if (onCreate != null) IconButton(onClick = onCreate, enabled = !saving) { Icon(Icons.Default.Add, stringResource(CardfolioResources.string.account_new)) }
                if (onSave != null) TextButton(onClick = onSave, enabled = !saving) { Text(stringResource(CardfolioResources.string.action_save)) }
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
private fun AccountList(
    state: AccountUiState,
    toggleArchived: (Boolean) -> Unit,
    open: (String) -> Unit,
    create: () -> Unit,
    hideBalances: Boolean,
    profileId: String,
    excludedAccounts: Set<AccountIdentity>,
    onAccountIncludedChange: (AccountIdentity, Boolean) -> Unit,
) {
    val shown = state.items.filter { state.showArchived || !it.account.archived }
    Column(Modifier.fillMaxSize()) {
        if (state.items.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                    .clip(MaterialTheme.shapes.extraLarge),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                ListItem(
                    headlineContent = { Text(stringResource(CardfolioResources.string.account_show_archived)) },
                    supportingContent = { Text(stringResource(CardfolioResources.string.account_show_archived_subtitle)) },
                    trailingContent = { Switch(checked = state.showArchived, onCheckedChange = toggleArchived) },
                    modifier = Modifier.toggleable(value = state.showArchived, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = toggleArchived),
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                )
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(CardfolioResources.string.account_empty_title), style = MaterialTheme.typography.titleLarge)
                        Text(
                            stringResource(CardfolioResources.string.account_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        FilledTonalButton(onClick = create) { Text(stringResource(CardfolioResources.string.account_new)) }
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 12.dp + LocalHomeIndicatorInset.current),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shown, key = { it.account.id }) { item ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            ListItem(
                                modifier = Modifier.clickable { open(item.account.id) },
                                headlineContent = { Text(item.account.name, style = MaterialTheme.typography.titleMedium) },
                                supportingContent = { Text(stringResource(CardfolioResources.string.account_row_meta, categoryName(item.account.category), kindName(item.account.kind), item.account.currencyCode)) },
                                leadingContent = {
                                    Icon(
                                        categoryIcon(item.account.category),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                trailingContent = {
                                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            if (hideBalances) stringResource(CardfolioResources.string.state_balance_hidden) else item.balance?.format() ?: item.balanceError ?: stringResource(CardfolioResources.string.state_balance_unavailable),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (item.account.archived) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                        )
                                        if (item.account.archived) Text(stringResource(CardfolioResources.string.state_archived), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            )
                            val identity = manualAccountIdentity(profileId, item.account.id)
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                            AccountTotalSwitch(
                                accountName = item.account.name,
                                identity = identity,
                                excluded = identity in excludedAccounts,
                                onIncludedChange = { included -> onAccountIncludedChange(identity, included) },
                                modifier = Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp),
                            )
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
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalHomeIndicatorInset.current).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(categoryIcon(account.category), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(account.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                }
                Text(
                    if (hideBalances) stringResource(CardfolioResources.string.state_balance_hidden) else item.balance?.format() ?: item.balanceError ?: stringResource(CardfolioResources.string.state_balance_unavailable),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    stringResource(CardfolioResources.string.account_row_meta, categoryName(account.category), kindName(account.kind), account.currencyCode),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (account.archived) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            stringResource(CardfolioResources.string.state_archived),
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                if (account.note.isNotBlank()) Text(account.note, style = MaterialTheme.typography.bodyMedium)
            }
        }

        Text(
            stringResource(CardfolioResources.string.account_bound_cards),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (names.isEmpty()) {
            Text(
                stringResource(CardfolioResources.string.account_no_bound_cards),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column {
                    names.forEachIndexed { index, name ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                Icons.Default.CreditCard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        }
                        if (index < names.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column {
                AccountAction(stringResource(CardfolioResources.string.account_action_ledger), stringResource(CardfolioResources.string.account_action_ledger_subtitle), Icons.AutoMirrored.Filled.ReceiptLong, !saving, openLedger)
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                AccountAction(stringResource(CardfolioResources.string.account_action_add_card), stringResource(CardfolioResources.string.account_action_add_card_subtitle), Icons.Default.AddCard, !saving && !account.archived, createCard)
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                AccountAction(stringResource(CardfolioResources.string.action_edit), stringResource(CardfolioResources.string.account_action_edit_subtitle), Icons.Default.Edit, !saving, edit)
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                AccountAction(
                    stringResource(if (account.archived) CardfolioResources.string.account_action_restore else CardfolioResources.string.account_action_archive),
                    stringResource(if (account.archived) CardfolioResources.string.account_action_restore_subtitle else CardfolioResources.string.account_action_archive_subtitle),
                    if (account.archived) Icons.Default.Unarchive else Icons.Default.Archive,
                    !saving,
                    changeArchive,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                AccountAction(stringResource(CardfolioResources.string.account_action_delete), stringResource(CardfolioResources.string.account_action_delete_subtitle), Icons.Default.Delete, !saving, delete, destructive = true)
            }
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
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalHomeIndicatorInset.current).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(draft.name, { change(draft.copy(name = it)) }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text(stringResource(CardfolioResources.string.account_editor_name)) }, singleLine = true)
                ExposedDropdownMenuBox(expanded = categoryMenu, onExpandedChange = { if (!saving) categoryMenu = it }) {
                    OutlinedTextField(categoryName(draft.category), {}, Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !saving).fillMaxWidth(), readOnly = true, enabled = !saving, label = { Text(stringResource(CardfolioResources.string.account_editor_category)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(categoryMenu) })
                    ExposedDropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                        AccountCategory.entries.forEach { category -> DropdownMenuItem(text = { Text(categoryName(category)) }, onClick = { change(draft.copy(category = category)); categoryMenu = false }) }
                    }
                }
                ExposedDropdownMenuBox(expanded = kindMenu, onExpandedChange = { if (!saving) kindMenu = it }) {
                    OutlinedTextField(kindName(draft.kind), {}, Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !saving).fillMaxWidth(), readOnly = true, enabled = !saving, label = { Text(stringResource(CardfolioResources.string.account_editor_kind)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(kindMenu) })
                    ExposedDropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
                        AccountKind.entries.forEach { kind -> DropdownMenuItem(text = { Text(kindName(kind)) }, onClick = { change(draft.copy(kind = kind)); kindMenu = false }) }
                    }
                }
                OutlinedTextField(
                    draft.currency,
                    { change(draft.copy(currency = it.uppercase().take(3))) },
                    Modifier.fillMaxWidth(),
                    enabled = !saving,
                    label = { Text(stringResource(CardfolioResources.string.account_editor_currency)) },
                    supportingText = { Text(stringResource(CardfolioResources.string.account_editor_currency_hint)) },
                    trailingIcon = {
                        IconButton(enabled = !saving, onClick = { currencyPicker = true }) {
                            Icon(Icons.Default.ArrowDropDown, stringResource(CardfolioResources.string.account_choose_common_currency))
                        }
                    },
                    singleLine = true,
                )
                DialogWhen(currencyPicker) {
                    CurrencyPickerDialog(current = draft.currency, onDismiss = { currencyPicker = false }) { code ->
                        change(draft.copy(currency = code))
                        currencyPicker = false
                    }
                }
                OutlinedTextField(draft.note, { change(draft.copy(note = it)) }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text(stringResource(CardfolioResources.string.account_editor_note)) })
            }
        }
        if (creating) Surface(
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = draft.addCard, enabled = !saving, role = androidx.compose.ui.semantics.Role.Checkbox) {
                        change(draft.copy(addCard = it))
                    }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = draft.addCard, onCheckedChange = null, enabled = !saving)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(CardfolioResources.string.account_editor_add_card),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (saving) Text(stringResource(CardfolioResources.string.account_saving))
    }
}

@Composable
private fun categoryName(category: AccountCategory): String = stringResource(
    when (category) {
        AccountCategory.CASH -> CardfolioResources.string.account_category_cash
        AccountCategory.BANK -> CardfolioResources.string.account_category_bank
        AccountCategory.CREDIT_CARD -> CardfolioResources.string.account_category_credit_card
        AccountCategory.INVESTMENT -> CardfolioResources.string.account_category_investment
        AccountCategory.OTHER -> CardfolioResources.string.account_category_other
    }
)

@Composable
private fun kindName(kind: AccountKind): String = stringResource(
    when (kind) {
        AccountKind.ASSET -> CardfolioResources.string.account_kind_asset
        AccountKind.LIABILITY -> CardfolioResources.string.account_kind_liability
    }
)
