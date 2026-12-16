package com.shettydev.cardfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val COMMON_CURRENCIES = listOf("CNY", "USD", "EUR", "HKD", "GBP", "JPY", "SGD")

@Composable
fun BindingConflictDialog(vm: WalletViewModel) {
    val pending by vm.bindingConflict.collectAsStateWithLifecycle()
    DialogItem(pending) { value ->
        AppAlertDialog(
            onDismissRequest = vm::cancelBindingConflict,
            title = { Text(stringResource(CardfolioResources.string.account_conflict_title)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        stringResource(CardfolioResources.string.binding_conflict_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    value.conflicts.forEach { conflict ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    stringResource(
                                        CardfolioResources.string.binding_conflict_card,
                                        conflict.accountName.ifBlank { conflict.identity.accountId },
                                        conflict.cardNames.joinToString(stringResource(CardfolioResources.string.list_separator)).ifBlank { stringResource(CardfolioResources.string.account_conflict_other_cards) },
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                FilledTonalButton(onClick = vm::confirmBindingConflict) {
                    Text(stringResource(CardfolioResources.string.binding_still_bind))
                }
            },
            dismissButton = { TextButton(onClick = vm::cancelBindingConflict) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
        )
    }
}

@Composable
fun AccountBindingDialog(entryId: String, vm: WalletViewModel, displayCurrency: String?, suggestedCurrency: String, dismiss: () -> Unit) {
    val accounts by vm.allAccounts.collectAsState()
    val initial by remember(entryId) { vm.bindingIds(entryId) }.collectAsState(initial = null)
    var selected by remember(entryId) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(initial) { if (selected == null && initial != null) selected = initial }
    val checked = selected ?: initial.orEmpty()
    var query by rememberSaveable(entryId) { mutableStateOf("") }
    var currency by remember(entryId, displayCurrency) { mutableStateOf(displayCurrency ?: suggestedCurrency) }
    var explicitCurrency by remember(entryId, displayCurrency) { mutableStateOf(displayCurrency != null) }
    var choosingCurrency by remember { mutableStateOf(false) }
    val byId = accounts.associateBy { it.id }
    val missing = checked.filter { it !in byId }
    val filtered = accounts.filter { it.name.contains(query.trim(), ignoreCase = true) }
    val currencies = (checked.mapNotNull { byId[it]?.currencyCode } + COMMON_CURRENCIES + listOf(currency))
        .distinct()
        .sorted()

    AccountFormDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(CardfolioResources.string.binding_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(CardfolioResources.string.binding_search)) },
                    singleLine = true,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { vm.setBindings(entryId, emptySet(), currency); dismiss() }) {
                        Text(stringResource(CardfolioResources.string.binding_unbind))
                    }
                }
                if (filtered.isNotEmpty()) {
                    BindingGroup {
                        filtered.forEachIndexed { index, account ->
                            if (index > 0) {
                                HorizontalDivider(
                                    Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                )
                            }
                            val isChecked = account.id in checked
                            val enabled = !account.archived || isChecked
                            BindingAccountRow(
                                title = account.name + " · " + account.currencyCode,
                                supporting = if (account.archived) stringResource(CardfolioResources.string.state_archived) else null,
                                checked = isChecked,
                                enabled = enabled,
                                onToggle = {
                                    if (!explicitCurrency && checked.isEmpty() && !isChecked) currency = account.currencyCode
                                    selected = if (isChecked) checked - account.id else checked + account.id
                                },
                            )
                        }
                    }
                }
                if (missing.isNotEmpty()) {
                    BindingGroup {
                        missing.forEachIndexed { index, id ->
                            if (index > 0) {
                                HorizontalDivider(
                                    Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                )
                            }
                            BindingAccountRow(
                                title = stringResource(CardfolioResources.string.binding_account_unavailable, id),
                                checked = true,
                                onToggle = { selected = checked - id },
                            )
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Text(
                        stringResource(if (accounts.isEmpty()) CardfolioResources.string.binding_no_accounts else CardfolioResources.string.remote_binding_no_match),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (checked.isNotEmpty()) {
                    BindingCurrencyCard(
                        label = stringResource(CardfolioResources.string.binding_display_currency, currency),
                        hint = stringResource(CardfolioResources.string.binding_fx_hint),
                        onClick = { choosingCurrency = true },
                    )
                }
            }
        },
        confirmButton = { FilledTonalButton(enabled = initial != null, onClick = { vm.setBindings(entryId, checked, currency); dismiss() }) { Text(stringResource(CardfolioResources.string.action_done)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
    )
    DialogWhen(choosingCurrency) {
        BindingCurrencyDialog(
            title = stringResource(CardfolioResources.string.binding_choose_currency),
            currencies = currencies,
            selected = currency,
            onSelect = { code ->
                currency = code
                explicitCurrency = true
                choosingCurrency = false
            },
            onClose = { choosingCurrency = false },
        )
    }
}

@Composable
internal fun BindingGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(content = content)
    }
}

@Composable
internal fun BindingAccountRow(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    enabled: Boolean = true,
) {
    val containerColor = if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val contentColor = when {
        checked -> MaterialTheme.colorScheme.onSecondaryContainer
        enabled -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val supportingColor = when {
        checked -> MaterialTheme.colorScheme.onSecondaryContainer
        enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    Row(
        modifier
            .fillMaxWidth()
            .background(containerColor)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = contentColor,
            )
            if (supporting != null) {
                Text(
                    supporting,
                    style = MaterialTheme.typography.labelSmall,
                    color = supportingColor,
                )
            }
        }
    }
}

@Composable
internal fun BindingCurrencyCard(label: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
internal fun BindingCurrencyDialog(
    title: String,
    currencies: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
) {
    AppAlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).selectableGroup(),
            ) {
                BindingGroup {
                    currencies.forEachIndexed { index, code ->
                        if (index > 0) {
                            HorizontalDivider(
                                Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                        }
                        val isSelected = code == selected
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(code) }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                code + if (isSelected) " ✓" else "",
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(CardfolioResources.string.action_close)) } },
    )
}
