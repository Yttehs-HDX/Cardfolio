@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.shettydev.cardfolio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.BalanceCalculator
import com.shettydev.cardfolio.finance.BalanceEvent
import com.shettydev.cardfolio.finance.BalanceLedger
import com.shettydev.cardfolio.finance.BalanceManagedAccount
import com.shettydev.cardfolio.finance.BalanceManagementMode
import com.shettydev.cardfolio.finance.BalanceManagementPolicy
import com.shettydev.cardfolio.finance.BalanceRemoteSource
import com.shettydev.cardfolio.finance.BalanceSnapshot
import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.Transaction
import com.shettydev.cardfolio.finance.TransactionKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlinx.datetime.Instant

private data class BalancePreview(
    val before: Money,
    val after: Money,
    val transactionCounts: Boolean?,
    val occurredAt: Instant,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BalanceManagementScreen(
    card: DisplayCard?,
    profileId: String,
    hideBalances: Boolean,
    onBack: () -> Unit,
    onRequestBind: (String) -> Unit,
    walletVm: WalletViewModel,
    active: Boolean = true,
    vm: BalanceManagementViewModel = rememberCardfolioViewModel("balance:$profileId") { scope, savedState ->
        BalanceManagementViewModel(scope, profileId, savedState)
    },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val excludedAccounts by walletVm.excludedAccounts.collectAsStateWithLifecycle()
    val entryId = card?.entry?.id
    LaunchedEffect(entryId) { entryId?.let(vm::open) }
    var revoke by remember { mutableStateOf<BalanceEvent?>(null) }
    var confirmDeleteAccount by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var retainedDraft by remember { mutableStateOf<BalanceEntryDraft?>(null) }
    SideEffect { if (state.draft != null) retainedDraft = state.draft }
    val shownDraft = state.draft ?: retainedDraft
    val draftDirty = state.draft?.let { it.amount.isNotBlank() || it.description.isNotBlank() } == true
    LaunchedEffect(state.draft) { if (state.draft == null) confirmDiscard = false }
    fun requestDraftBack(): Boolean {
        if (state.saving) return false
        if (draftDirty) {
            confirmDiscard = true
            return true
        }
        vm.closeDraft()
        return true
    }
    val pageEnter = fadeIn(tween(180)) + slideInHorizontally(tween(260)) { it / 8 }
    val pageExit = fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { it / 8 }

    Box(Modifier.fillMaxSize()) {
        PredictiveBackLayer(
            onBack = { if (state.saving) false else { onBack(); true } },
            active = active && state.draft == null,
            predictive = !state.saving,
        ) {
            Scaffold(topBar = {
                TopAppBar(
                    title = { Text(stringResource(CardfolioResources.string.bm_title)) },
                    navigationIcon = {
                        IconButton(
                            onClick = { if (state.draft == null) onBack() else vm.closeDraft() },
                            enabled = !state.saving,
                            modifier = Modifier.testTag("balance-management-back"),
                        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.bm_back_detail)) }
                    },
                    actions = {
                        if (state.localLedgerAllowed) {
                            IconButton(
                                onClick = vm::startCreateAccount,
                                enabled = !state.saving && state.draft == null,
                                modifier = Modifier.testTag("balance-create-account"),
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    stringResource(
                                        if (state.manualProfile) CardfolioResources.string.bm_new_manual_account
                                        else CardfolioResources.string.bm_new_local_account
                                    ),
                                )
                            }
                        }
                    },
                )
            }) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when {
                        card == null -> MissingCard(onBack)
                        state.loading && state.accounts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        else -> BalancePage(
                            card = card,
                            state = state,
                            hideBalances = hideBalances,
                            onSelectAccount = vm::selectAccount,
                            onMode = vm::setMode,
                            onSnapshot = vm::startSnapshot,
                            onIncome = { vm.startTransaction(TransactionKind.INCOME) },
                            onExpense = { vm.startTransaction(TransactionKind.EXPENSE) },
                            onEdit = vm::edit,
                            onRevoke = { revoke = it },
                            onCreateAccount = vm::startCreateAccount,
                            onDeleteAccount = { confirmDeleteAccount = true },
                            onRequestBind = { onRequestBind(card.entry.id) },
                            onDismissSuccess = vm::clearSuccess,
                            excludedAccounts = excludedAccounts,
                            onAccountIncludedChange = walletVm::setAccountIncluded,
                        )
                    }
                    if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                }
            }
        }
        AnimatedVisibility(visible = state.draft != null && card != null, enter = pageEnter, exit = pageExit) {
            val draft = shownDraft
            if (draft != null) {
                PredictiveBackLayer(
                    onBack = { requestDraftBack() },
                    active = active && state.draft != null,
                    predictive = !state.saving,
                ) {
                    BalanceDraftScaffold(
                        draft = draft,
                        account = state.accounts.firstOrNull { it.key == state.selectedKey },
                        state = state,
                        hideBalances = hideBalances,
                        onChange = vm::changeDraft,
                        onClose = { requestDraftBack() },
                        onSave = vm::save,
                    )
                }
            }
        }
    }

    DialogItem(state.accountDraft, usePlatformDefaultWidth = false) { draft ->
        AccountCreateDialog(
            draft = draft,
            localInRemoteProfile = !state.manualProfile,
            error = state.error,
            saving = state.saving,
            onChange = vm::changeAccountDraft,
            onDismiss = vm::cancelCreateAccount,
            onSave = vm::saveAccount,
        )
    }
    DialogItem(state.error.takeIf { state.accountDraft == null }) { message ->
        AppAlertDialog(
            onDismissRequest = vm::clearError,
            title = { Text(stringResource(CardfolioResources.string.error_operation_failed)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = vm::clearError) { Text(stringResource(CardfolioResources.string.action_ok)) } },
            dismissButton = {
                if (state.accounts.isEmpty()) TextButton(onClick = vm::retry) { Text(stringResource(CardfolioResources.string.action_retry)) }
            },
        )
    }
    DialogWhen(confirmDiscard && state.draft != null) {
        AppAlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(CardfolioResources.string.bm_discard_title)) },
            text = { Text(stringResource(CardfolioResources.string.bm_discard_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; vm.closeDraft() }) { Text(stringResource(CardfolioResources.string.bm_discard)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(CardfolioResources.string.action_continue_editing)) } },
        )
    }
    DialogWhen(confirmDeleteAccount && state.accounts.any { it.key == state.selectedKey && it.source == ProfileSource.MANUAL }) {
        AppAlertDialog(
            onDismissRequest = { confirmDeleteAccount = false },
            title = { Text(stringResource(CardfolioResources.string.bm_delete_account_title)) },
            text = { Text(stringResource(CardfolioResources.string.bm_delete_account_body)) },
            confirmButton = {
                TextButton(
                    onClick = { confirmDeleteAccount = false; vm.deleteAccount() },
                    modifier = Modifier.testTag("balance-delete-confirm"),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(CardfolioResources.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAccount = false }) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
        )
    }
    DialogItem(revoke) { event ->
        AppAlertDialog(
            onDismissRequest = { revoke = null },
            title = { Text(stringResource(CardfolioResources.string.bm_revoke_title)) },
            text = { Text(stringResource(CardfolioResources.string.bm_revoke_body)) },
            confirmButton = {
                TextButton(
                    onClick = { revoke = null; vm.revoke(event) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(CardfolioResources.string.bm_confirm_revoke)) }
            },
            dismissButton = { TextButton(onClick = { revoke = null }) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
        )
    }
}

@Composable
private fun MissingCard(onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(CardfolioResources.string.bm_missing_card_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(CardfolioResources.string.bm_missing_card_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onBack) { Text(stringResource(CardfolioResources.string.bm_back_detail)) }
        }
    }
}

@Composable
private fun BalancePage(
    card: DisplayCard,
    state: BalanceManagementState,
    hideBalances: Boolean,
    onSelectAccount: (String) -> Unit,
    onMode: (BalanceManagementMode) -> Unit,
    onSnapshot: () -> Unit,
    onIncome: () -> Unit,
    onExpense: () -> Unit,
    onEdit: (BalanceEvent) -> Unit,
    onRevoke: (BalanceEvent) -> Unit,
    onCreateAccount: () -> Unit,
    onDeleteAccount: () -> Unit,
    onRequestBind: () -> Unit,
    onDismissSuccess: () -> Unit,
    excludedAccounts: Set<AccountIdentity>,
    onAccountIncludedChange: (AccountIdentity, Boolean) -> Unit,
) {
    val selected = state.accounts.firstOrNull { it.key == state.selectedKey }
    val records = remember(state.snapshots, state.transactions, state.mode) {
        BalanceLedger(state.snapshots, state.transactions).visible(state.mode)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("balance-management-page"),
        contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 16.dp + LocalHomeIndicatorInset.current),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PageHeader(card, state, onSelectAccount) }
        state.success?.let { message ->
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            message,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        TextButton(
                            onClick = onDismissSuccess,
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSecondaryContainer),
                        ) { Text(stringResource(CardfolioResources.string.bm_dismiss_success)) }
                    }
                }
            }
        }
        if (state.accounts.isEmpty()) {
            item {
                EmptyAccounts(
                    state = state,
                    onCreateAccount = onCreateAccount,
                    onRequestBind = onRequestBind,
                )
            }
        } else {
            if (selected == null) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Text(
                            stringResource(CardfolioResources.string.bm_account_unavailable),
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item { AccountSummary(selected, hideBalances) }
            }
            item {
                AccountTotalsSection(
                    accounts = state.accounts,
                    excludedAccounts = excludedAccounts,
                    onAccountIncludedChange = onAccountIncludedChange,
                )
            }
            if (selected != null) {
                if (selected.source == ProfileSource.MANUAL) {
                    item {
                        ModeSection(
                            mode = state.mode,
                            enabled = !state.saving && state.draft == null,
                            onMode = onMode,
                        )
                    }
                    item { BaselineSummary(selected, state.snapshots, state.transactions, hideBalances) }
                    if (selected.archived) {
                        item {
                            Notice(
                                icon = Icons.Default.Lock,
                                title = stringResource(CardfolioResources.string.bm_archived_title),
                                text = stringResource(CardfolioResources.string.bm_archived_body),
                            )
                        }
                    } else if (state.remoteBound) {
                        item {
                            Notice(
                                icon = Icons.Default.Lock,
                                title = stringResource(CardfolioResources.string.bm_local_paused_title),
                                text = stringResource(CardfolioResources.string.bm_local_paused_body),
                            )
                        }
                    } else if (selected.writable) {
                        item {
                            AddActions(
                                mode = state.mode,
                                enabled = !state.saving,
                                onSnapshot = onSnapshot,
                                onIncome = onIncome,
                                onExpense = onExpense,
                            )
                        }
                    } else {
                        item {
                            Notice(
                                icon = Icons.Default.Lock,
                                title = stringResource(CardfolioResources.string.bm_readonly_title),
                                text = stringResource(CardfolioResources.string.bm_readonly_body),
                            )
                        }
                    }
                    item {
                        Text(
                            if (state.mode == BalanceManagementMode.SNAPSHOT) stringResource(CardfolioResources.string.bm_snapshot_records) else stringResource(CardfolioResources.string.bm_transaction_records),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                        )
                    }
                    if (records.isEmpty()) {
                        item { EmptyLedger(state.mode, selected.writable) }
                    } else {
                        items(records, key = { it.id }) { event ->
                            BalanceEntryRow(
                                event = event,
                                mode = state.mode,
                                hideBalances = hideBalances,
                                editable = selected.writable && !state.saving &&
                                    (event is BalanceSnapshot || (event as? Transaction)?.kind in
                                        setOf(TransactionKind.INCOME, TransactionKind.EXPENSE)),
                                canRevoke = selected.writable && !state.saving,
                                onEdit = { onEdit(event) },
                                onRevoke = { onRevoke(event) },
                            )
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onDeleteAccount,
                            enabled = !state.saving && state.draft == null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("balance-delete-account"),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(CardfolioResources.string.bm_delete_account))
                        }
                    }
                } else {
                    item { RemoteSection(state.remoteSource) }
                }
            }
        }
        item {
            Text(
                stringResource(CardfolioResources.string.bm_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun PageHeader(
    card: DisplayCard,
    state: BalanceManagementState,
    onSelectAccount: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.AccountBalanceWallet,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        card.entry.name.ifBlank { stringResource(CardfolioResources.string.state_unnamed_card) },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        when {
                            state.manualProfile -> stringResource(CardfolioResources.string.bm_manual_mode)
                            state.remoteBound -> stringResource(CardfolioResources.string.bm_remote_mode)
                            else -> stringResource(CardfolioResources.string.bm_local_remote_mode)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Text(
                        when {
                            state.accounts.isEmpty() -> stringResource(CardfolioResources.string.bm_unbound)
                            state.accounts.size == 1 -> pluralStringResource(CardfolioResources.plurals.accounts_count, 1, 1)
                            else -> pluralStringResource(CardfolioResources.plurals.accounts_count, state.accounts.size, state.accounts.size)
                        },
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.accounts.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(CardfolioResources.string.account_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    AccountSelector(
                        accounts = state.accounts,
                        selectedKey = state.selectedKey,
                        enabled = !state.saving && state.draft == null,
                        onSelect = onSelectAccount,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountSelector(
    accounts: List<BalanceManagedAccount>,
    selectedKey: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        accounts.forEach { account ->
            val archivedSuffix = if (account.archived) stringResource(CardfolioResources.string.bm_archived_suffix) else ""
            val readonlySuffix = if (account.source == null) stringResource(CardfolioResources.string.bm_readonly_suffix) else ""
            SelectChip(
                selected = account.key == selectedKey,
                enabled = enabled,
                label = buildString {
                    append(account.name)
                    if (account.currencyCode.isNotBlank()) append(" · ${account.currencyCode}")
                    append(archivedSuffix)
                    append(readonlySuffix)
                },
                onClick = { onSelect(account.key) },
                modifier = Modifier.testTag("balance-account-${account.key}"),
            )
        }
    }
}

@Composable
private fun SelectChip(
    selected: Boolean,
    enabled: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.large,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        leadingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else null,
        label = { Text(label) },
    )
}

@Composable
private fun AccountTotalsSection(
    accounts: List<BalanceManagedAccount>,
    excludedAccounts: Set<AccountIdentity>,
    onAccountIncludedChange: (AccountIdentity, Boolean) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            accounts.forEach { account ->
                val identity = account.identity
                AccountTotalSwitch(
                    accountName = account.name,
                    identity = identity,
                    excluded = identity in excludedAccounts,
                    onIncludedChange = { included -> onAccountIncludedChange(identity, included) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun AccountSummary(account: BalanceManagedAccount, hideBalances: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(account.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.width(8.dp))
                SourceBadge(account)
            }
            Text(
                if (hideBalances) stringResource(CardfolioResources.string.state_balance_hidden) else account.balance?.format() ?: account.balanceError?.text() ?: stringResource(CardfolioResources.string.state_balance_unavailable),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (!hideBalances && account.balance == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            val originalCurrency = stringResource(CardfolioResources.string.balance_original_currency, account.currencyCode.ifBlank { stringResource(CardfolioResources.string.state_unknown) })
            val labelText = account.label?.text().orEmpty()
            Text(
                if (labelText.isBlank()) originalCurrency else originalCurrency + " · " + labelText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val accountNote = account.note.composedText().takeIf { it.isNotBlank() }
            if (accountNote != null) {
                Text(accountNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (account.source == null) {
                account.dataTime?.takeIf { it.isNotBlank() }?.let {
                    Text(stringResource(CardfolioResources.string.bm_upstream_updated, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                account.cachedAt?.let {
                    Text(stringResource(CardfolioResources.string.bm_cached_at, formatTimestamp(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (account.stale) {
                    Text(stringResource(CardfolioResources.string.bm_cache_incomplete), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun SourceBadge(account: BalanceManagedAccount) {
    val text = when {
        account.source == null -> stringResource(CardfolioResources.string.state_read_only)
        account.archived -> stringResource(CardfolioResources.string.state_archived)
        account.writable -> stringResource(CardfolioResources.string.state_manual)
        else -> stringResource(CardfolioResources.string.state_read_only)
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (account.writable) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (account.writable) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ModeSelector(mode: BalanceManagementMode, enabled: Boolean, onMode: (BalanceManagementMode) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SelectChip(
            selected = mode == BalanceManagementMode.SNAPSHOT,
            enabled = enabled,
            label = stringResource(CardfolioResources.string.bm_snapshot_mode),
            onClick = { onMode(BalanceManagementMode.SNAPSHOT) },
            modifier = Modifier.testTag("balance-mode-snapshot"),
        )
        SelectChip(
            selected = mode == BalanceManagementMode.TRANSACTION,
            enabled = enabled,
            label = stringResource(CardfolioResources.string.bm_transaction_mode),
            onClick = { onMode(BalanceManagementMode.TRANSACTION) },
            modifier = Modifier.testTag("balance-mode-transaction"),
        )
    }
}

@Composable
private fun ModeSection(mode: BalanceManagementMode, enabled: Boolean, onMode: (BalanceManagementMode) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ModeSelector(mode, enabled, onMode)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (mode == BalanceManagementMode.SNAPSHOT) {
                        stringResource(CardfolioResources.string.bm_snapshot_help)
                    } else {
                        stringResource(CardfolioResources.string.bm_transaction_help)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(CardfolioResources.string.bm_mode_shared),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BaselineSummary(
    account: BalanceManagedAccount,
    snapshots: List<BalanceSnapshot>,
    transactions: List<Transaction>,
    hideBalances: Boolean,
) {
    val now = Clock.System.now()
    val baseline = remember(snapshots, now) { BalanceCalculator.latestSnapshot(snapshots, now) }
    val counted = remember(snapshots, transactions, now) {
        transactions.count { transaction ->
            transaction.deletedAt == null &&
                BalanceManagementPolicy.transactionCountsAt(transaction.occurredAt, snapshots, now)
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(CardfolioResources.string.bm_baseline_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (baseline != null) {
                Text(
                    if (hideBalances) stringResource(CardfolioResources.string.bm_baseline_hidden, ledgerDisplayTime(baseline.occurredAt))
                    else stringResource(CardfolioResources.string.bm_baseline_with, baseline.amount.format(), ledgerDisplayTime(baseline.occurredAt)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Text(stringResource(CardfolioResources.string.bm_baseline_none), style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                pluralStringResource(CardfolioResources.plurals.bm_baseline_count, counted, counted),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (snapshots.any { it.deletedAt == null }) {
                Text(
                    stringResource(CardfolioResources.string.bm_baseline_history),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AddActions(
    mode: BalanceManagementMode,
    enabled: Boolean,
    onSnapshot: () -> Unit,
    onIncome: () -> Unit,
    onExpense: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (mode == BalanceManagementMode.SNAPSHOT) {
            Button(
                onClick = onSnapshot,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("balance-add-snapshot"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(CardfolioResources.string.bm_set_snapshot), textAlign = TextAlign.Center)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onIncome,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("balance-add-income"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(CardfolioResources.string.bm_record_income), textAlign = TextAlign.Center)
                }
                OutlinedButton(
                    onClick = onExpense,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("balance-add-expense"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(CardfolioResources.string.bm_record_expense), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun BalanceEntryRow(
    event: BalanceEvent,
    mode: BalanceManagementMode,
    hideBalances: Boolean,
    editable: Boolean,
    canRevoke: Boolean,
    onEdit: () -> Unit,
    onRevoke: () -> Unit,
) {
    val title = stringResource(
        when (event) {
            is BalanceSnapshot -> CardfolioResources.string.ledger_snapshot_title
            is Transaction -> when (event.kind) {
                TransactionKind.INCOME -> CardfolioResources.string.ledger_income
                TransactionKind.EXPENSE -> CardfolioResources.string.ledger_expense
                TransactionKind.ADJUSTMENT -> CardfolioResources.string.ledger_adjustment
                TransactionKind.TRANSFER -> CardfolioResources.string.bm_record_transfer
                TransactionKind.OPENING -> CardfolioResources.string.bm_record_opening
            }
        }
    )
    val description = when (event) {
        is BalanceSnapshot -> event.note
        is Transaction -> event.description
    }
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("balance-entry-${event.id}"),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(ledgerDisplayTime(event.occurredAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    if (hideBalances) "••••" else event.amount.format(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                )
            }
            if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium)
            if (mode == BalanceManagementMode.TRANSACTION && event is Transaction &&
                event.kind !in setOf(TransactionKind.INCOME, TransactionKind.EXPENSE)
            ) {
                Text(stringResource(CardfolioResources.string.bm_record_unsupported), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (editable) {
                    FilledTonalButton(
                        onClick = onEdit,
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(CardfolioResources.string.action_edit))
                    }
                }
                TextButton(
                    onClick = onRevoke,
                    enabled = canRevoke,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(CardfolioResources.string.ledger_revoke))
                }
            }
        }
    }
}

@Composable
private fun EmptyAccounts(
    state: BalanceManagementState,
    onCreateAccount: () -> Unit,
    onRequestBind: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(CardfolioResources.string.bm_empty_unbound_title), style = MaterialTheme.typography.titleLarge)
            Text(
                when {
                    state.manualProfile -> stringResource(CardfolioResources.string.bm_empty_unbound_manual)
                    state.localLedgerAllowed -> stringResource(CardfolioResources.string.bm_empty_unbound_local_remote)
                    else -> stringResource(CardfolioResources.string.bm_empty_unbound_remote)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (state.localLedgerAllowed) {
                Button(
                    onClick = onCreateAccount,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("balance-empty-create-account"),
                ) {
                    Text(
                        stringResource(
                            if (state.manualProfile) CardfolioResources.string.bm_new_manual_account
                            else CardfolioResources.string.bm_new_local_account
                        ),
                        textAlign = TextAlign.Center,
                    )
                }
                if (state.manualProfile) {
                    if (state.bindableAccounts.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onRequestBind,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("balance-empty-bind-account"),
                        ) {
                            Text(stringResource(CardfolioResources.string.bm_choose_existing), textAlign = TextAlign.Center)
                        }
                    } else {
                        Text(
                            stringResource(CardfolioResources.string.bm_no_bindable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onRequestBind,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("balance-empty-bind-remote"),
                    ) {
                        Text(stringResource(CardfolioResources.string.bm_bind_remote), textAlign = TextAlign.Center)
                    }
                }
                Text(
                    stringResource(
                        if (state.manualProfile) CardfolioResources.string.bm_create_hint
                        else CardfolioResources.string.bm_create_local_hint
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            } else {
                OutlinedButton(
                    onClick = onRequestBind,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("balance-empty-bind-remote"),
                ) {
                    Text(stringResource(CardfolioResources.string.bm_bind_remote), textAlign = TextAlign.Center)
                }
                Text(
                    stringResource(CardfolioResources.string.bm_bind_remote_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun EmptyLedger(mode: BalanceManagementMode, writable: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                if (mode == BalanceManagementMode.SNAPSHOT) stringResource(CardfolioResources.string.bm_empty_no_snapshot) else stringResource(CardfolioResources.string.bm_empty_no_transaction),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                when {
                    !writable -> stringResource(CardfolioResources.string.bm_empty_readonly)
                    mode == BalanceManagementMode.SNAPSHOT -> stringResource(CardfolioResources.string.bm_empty_snapshot_hint)
                    else -> stringResource(CardfolioResources.string.bm_empty_transaction_hint)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Notice(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    text: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RemoteSection(source: BalanceRemoteSource?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(CardfolioResources.string.bm_remote_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(CardfolioResources.string.bm_remote_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (source != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(CardfolioResources.string.bm_remote_connection),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(source.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val synced = source.syncedAt?.let(::formatTimestamp)
                    val syncLabel = if (synced != null) stringResource(CardfolioResources.string.bm_last_sync, synced) else stringResource(CardfolioResources.string.bm_not_synced)
                    Text(
                        syncLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (source.lastFailure != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (source.lastFailure == "AUTH") stringResource(CardfolioResources.string.bm_auth_failed_cache) else stringResource(CardfolioResources.string.bm_refresh_failed_cache),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    if (source.truncated) {
                        Text(stringResource(CardfolioResources.string.bm_remote_truncated), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        stringResource(CardfolioResources.string.bm_remote_switch_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                stringResource(CardfolioResources.string.bm_remote_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BalanceDraftScaffold(
    draft: BalanceEntryDraft,
    account: BalanceManagedAccount?,
    state: BalanceManagementState,
    hideBalances: Boolean,
    onChange: (BalanceEntryDraft) -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
) {
    val title = stringResource(
        when {
            draft.mode == BalanceManagementMode.SNAPSHOT && draft.id == null -> CardfolioResources.string.bm_draft_set_snapshot
            draft.mode == BalanceManagementMode.SNAPSHOT -> CardfolioResources.string.bm_draft_edit_snapshot
            draft.id == null && draft.transactionKind == TransactionKind.INCOME -> CardfolioResources.string.bm_draft_record_income
            draft.id == null -> CardfolioResources.string.bm_draft_record_expense
            else -> CardfolioResources.string.bm_draft_edit_transaction
        }
    )
    val editable = account?.writable == true
    val amountLocale = AppLocale.currentLocale()
    val visual = if (hideBalances) PasswordVisualTransformation() else VisualTransformation.None
    val preview by produceState<BalancePreview?>(null, draft, account?.key, state.snapshots, state.transactions) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val row = account ?: return@runCatching null
                if (row.source != ProfileSource.MANUAL) return@runCatching null
                val model = FinancialAccount(
                    id = row.accountId,
                    profileId = "",
                    name = row.name,
                    category = AccountCategory.OTHER,
                    kind = AccountKind.ASSET,
                    currencyCode = row.currencyCode,
                    sourceType = ProfileSource.MANUAL,
                    archived = row.archived,
                    createdAt = Instant.fromEpochMilliseconds(0),
                    updatedAt = Instant.fromEpochMilliseconds(0),
                )
                val now = Clock.System.now()
                val before = BalanceCalculator.calculate(model, state.snapshots, state.transactions, now)
                val occurredAt = parseLedgerTime(draft.time)
                val snapshots = state.snapshots.filterNot { it.id == draft.id }.toMutableList()
                val transactions = state.transactions.filterNot { it.id == draft.id }.toMutableList()
                when (draft.mode) {
                    BalanceManagementMode.SNAPSHOT -> {
                        val amount = BalanceManagementPolicy.snapshotAmount(draft.amount, row.currencyCode, amountLocale)
                        val existing = state.snapshots.firstOrNull { it.id == draft.id }
                        snapshots.add(
                            existing?.copy(occurredAt = occurredAt, amount = amount, note = draft.description, updatedAt = now)
                                ?: BalanceSnapshot(
                                    id = "preview",
                                    accountId = row.accountId,
                                    occurredAt = occurredAt,
                                    recordedAt = now,
                                    amount = amount,
                                    description = "",
                                    note = draft.description,
                                    createdAt = now,
                                    updatedAt = now,
                                    deletedAt = null,
                                )
                        )
                    }
                    BalanceManagementMode.TRANSACTION -> {
                        val amount = BalanceManagementPolicy.transactionAmount(
                            draft.amount,
                            row.currencyCode,
                            draft.transactionKind,
                            amountLocale,
                        )
                        val existing = state.transactions.firstOrNull { it.id == draft.id }
                        transactions.add(
                            existing?.copy(
                                occurredAt = occurredAt,
                                amount = amount,
                                kind = draft.transactionKind,
                                description = draft.description,
                                updatedAt = now,
                            ) ?: Transaction(
                                id = "preview",
                                accountId = row.accountId,
                                occurredAt = occurredAt,
                                recordedAt = now,
                                amount = amount,
                                kind = draft.transactionKind,
                                category = "",
                                description = draft.description,
                                externalId = null,
                                transferGroupId = null,
                                createdAt = now,
                                updatedAt = now,
                                deletedAt = null,
                            )
                        )
                    }
                }
                val after = BalanceCalculator.calculate(model, snapshots, transactions, now)
                BalancePreview(
                    before = before,
                    after = after,
                    transactionCounts = if (draft.mode == BalanceManagementMode.TRANSACTION) {
                        BalanceManagementPolicy.transactionCountsAt(occurredAt, state.snapshots, now)
                    } else null,
                    occurredAt = occurredAt,
                )
            }.getOrNull()
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("balance-draft-page"),
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onClose, enabled = !state.saving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.bm_back_balance))
                    }
                },
                actions = {
                    TextButton(
                        onClick = onSave,
                        enabled = editable && draft.amount.isNotBlank() && !state.saving,
                        modifier = Modifier.testTag("balance-draft-save"),
                    ) { Text(stringResource(CardfolioResources.string.action_save)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(bottom = LocalHomeIndicatorInset.current).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val accountName = account?.name ?: stringResource(CardfolioResources.string.wallet_account_fallback)
            Text(
                account?.currencyCode?.takeIf { it.isNotBlank() }?.let { "$accountName · $it" } ?: accountName,
                style = MaterialTheme.typography.titleMedium,
            )
            if (account != null && !editable) {
                Text(stringResource(CardfolioResources.string.bm_readonly_source_hint), color = MaterialTheme.colorScheme.error)
            }
            if (draft.mode == BalanceManagementMode.TRANSACTION) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SelectChip(
                        selected = draft.transactionKind == TransactionKind.INCOME,
                        enabled = !state.saving,
                        label = stringResource(CardfolioResources.string.bm_income),
                        onClick = { onChange(draft.copy(transactionKind = TransactionKind.INCOME)) },
                        modifier = Modifier.testTag("balance-draft-income"),
                    )
                    SelectChip(
                        selected = draft.transactionKind == TransactionKind.EXPENSE,
                        enabled = !state.saving,
                        label = stringResource(CardfolioResources.string.bm_expense),
                        onClick = { onChange(draft.copy(transactionKind = TransactionKind.EXPENSE)) },
                        modifier = Modifier.testTag("balance-draft-expense"),
                    )
                }
            }
            OutlinedTextField(
                value = draft.amount,
                onValueChange = { onChange(draft.copy(amount = it)) },
                modifier = Modifier.fillMaxWidth().testTag("balance-draft-amount"),
                enabled = !state.saving && editable,
                label = { Text(stringResource(CardfolioResources.string.bm_amount_currency, account?.currencyCode ?: stringResource(CardfolioResources.string.balance_original_currency, stringResource(CardfolioResources.string.state_unknown)))) },
                supportingText = {
                    val currency = account?.currencyCode
                    val digits = currency?.let { runCatching { Money.zero(it).scale }.getOrNull() }
                    val digitsHint = if (currency != null && digits != null) pluralStringResource(CardfolioResources.plurals.bm_amount_digits_hint, digits, currency, digits) else ""
                    val separatorHint = stringResource(CardfolioResources.string.amount_locale_hint)
                    val baseHint = when {
                        draft.mode == BalanceManagementMode.SNAPSHOT -> stringResource(CardfolioResources.string.bm_snapshot_amount_hint) + digitsHint
                        else -> stringResource(CardfolioResources.string.bm_transaction_positive) + digitsHint
                    }
                    Text(stringResource(CardfolioResources.string.amount_hint_format, baseHint, separatorHint))
                },
                visualTransformation = visual,
                singleLine = true,
            )
            DateTimeField(
                value = draft.time,
                label = stringResource(CardfolioResources.string.bm_effective_time),
                supporting = stringResource(CardfolioResources.string.ledger_local_time_pattern),
                enabled = !state.saving && editable,
                onValueChange = { onChange(draft.copy(time = it)) },
            )
            OutlinedTextField(
                value = draft.description,
                onValueChange = { onChange(draft.copy(description = it)) },
                modifier = Modifier.fillMaxWidth().testTag("balance-draft-description"),
                enabled = !state.saving && editable,
                label = { Text(stringResource(CardfolioResources.string.bm_description)) },
            )
            if (!hideBalances) {
                preview?.let { value ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Text(
                            stringResource(CardfolioResources.string.bm_draft_preview, value.before.format(), value.after.format()),
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (draft.mode == BalanceManagementMode.TRANSACTION) {
                preview?.let { value ->
                    if (value.transactionCounts == false) {
                        val future = value.occurredAt > Clock.System.now()
                        Text(
                            if (future) stringResource(CardfolioResources.string.bm_future_transaction)
                            else stringResource(CardfolioResources.string.bm_past_transaction),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            } else {
                preview?.let { value ->
                    if (value.occurredAt > Clock.System.now()) {
                        Text(
                            stringResource(CardfolioResources.string.bm_future_snapshot),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Text(
                    stringResource(CardfolioResources.string.bm_snapshot_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.error?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountCreateDialog(
    draft: BalanceAccountDraft,
    localInRemoteProfile: Boolean,
    error: String?,
    saving: Boolean,
    onChange: (BalanceAccountDraft) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    var picker by remember { mutableStateOf(false) }
    AccountFormDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                stringResource(
                    if (localInRemoteProfile) CardfolioResources.string.bm_create_local_account_title
                    else CardfolioResources.string.bm_create_account_title
                )
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { onChange(draft.copy(name = it)) },
                    modifier = Modifier.fillMaxWidth().testTag("balance-account-name"),
                    enabled = !saving,
                    label = { Text(stringResource(CardfolioResources.string.label_account_name)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = draft.currency,
                    onValueChange = { onChange(draft.copy(currency = it.uppercase().take(3))) },
                    modifier = Modifier.fillMaxWidth().testTag("balance-account-currency"),
                    enabled = !saving,
                    label = { Text(stringResource(CardfolioResources.string.account_editor_currency)) },
                    supportingText = { Text(stringResource(CardfolioResources.string.bm_currency_hint)) },
                    trailingIcon = {
                        TextButton(enabled = !saving, onClick = { picker = true }) { Text(stringResource(CardfolioResources.string.action_choose)) }
                    },
                    singleLine = true,
                )
                Text(stringResource(CardfolioResources.string.account_editor_category), style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AccountCategory.entries.forEach { category ->
                        SelectChip(
                            selected = draft.category == category,
                            enabled = !saving,
                            label = balanceCategoryName(category),
                            onClick = { onChange(draft.copy(category = category)) },
                        )
                    }
                }
                Text(
                    stringResource(
                        if (localInRemoteProfile) CardfolioResources.string.bm_create_local_bind_hint
                        else CardfolioResources.string.bm_create_bind_hint
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = onSave,
                enabled = !saving && draft.name.isNotBlank() && draft.currency.length == 3,
                modifier = Modifier.testTag("balance-account-save"),
            ) { Text(stringResource(CardfolioResources.string.bm_create_and_bind)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
    )
    DialogWhen(picker) {
        CurrencyPickerDialog(current = draft.currency, onDismiss = { picker = false }) { code ->
            onChange(draft.copy(currency = code))
            picker = false
        }
    }
}

@Composable
private fun balanceCategoryName(category: AccountCategory): String = stringResource(
    when (category) {
        AccountCategory.CASH -> CardfolioResources.string.account_category_cash
        AccountCategory.BANK -> CardfolioResources.string.account_category_bank
        AccountCategory.CREDIT_CARD -> CardfolioResources.string.account_category_credit_card
        AccountCategory.INVESTMENT -> CardfolioResources.string.account_category_investment
        AccountCategory.OTHER -> CardfolioResources.string.account_category_other
    }
)

private fun formatTimestamp(value: Long): String {
    val locale = AppLocale.currentLocale()
    return Platform.formatDate(value, Platform.bestDatePattern("yMMMdHm", locale), locale)
}
