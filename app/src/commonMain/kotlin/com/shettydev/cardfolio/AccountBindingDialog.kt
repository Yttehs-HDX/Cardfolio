package com.shettydev.cardfolio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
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
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(CardfolioResources.string.binding_conflict_body))
                    value.conflicts.forEach { conflict ->
                        Text(
                            stringResource(
                                CardfolioResources.string.binding_conflict_card,
                                conflict.accountName.ifBlank { conflict.identity.accountId },
                                conflict.cardNames.joinToString(stringResource(CardfolioResources.string.list_separator)).ifBlank { stringResource(CardfolioResources.string.account_conflict_other_cards) },
                            ),
                            Modifier.padding(top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = vm::confirmBindingConflict) { Text(stringResource(CardfolioResources.string.binding_still_bind)) } },
            dismissButton = { TextButton(onClick = vm::cancelBindingConflict) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
        )
    }
}

@Composable
fun AccountBindingDialog(entryId: String, vm: WalletViewModel, includeInTotal: Boolean, displayCurrency: String?, suggestedCurrency: String, dismiss: () -> Unit) {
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

    AppAlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(CardfolioResources.string.binding_title)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            BindingTotalToggle(entryId, vm, includeInTotal)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(CardfolioResources.string.binding_search)) }, singleLine = true)
            TextButton(onClick = { vm.setBindings(entryId, emptySet(), currency); dismiss() }) { Text(stringResource(CardfolioResources.string.binding_unbind)) }
            filtered.forEach { account ->
                val isChecked = account.id in checked
                val enabled = !account.archived || isChecked
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = enabled) {
                            if (!explicitCurrency && checked.isEmpty() && !isChecked) currency = account.currencyCode
                            selected = if (isChecked) checked - account.id else checked + account.id
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = isChecked, onCheckedChange = null, enabled = enabled)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(account.name + " · " + account.currencyCode)
                        if (account.archived) Text(stringResource(CardfolioResources.string.state_archived), style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                    }
                }
            }
            missing.forEach { id ->
                Row(Modifier.fillMaxWidth().clickable { selected = checked - id }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = true, onCheckedChange = null)
                    Text(stringResource(CardfolioResources.string.binding_account_unavailable, id), Modifier.padding(start = 8.dp))
                }
            }
            if (accounts.isEmpty()) Text(stringResource(CardfolioResources.string.binding_no_accounts))
            if (checked.isNotEmpty()) {
                TextButton(onClick = { choosingCurrency = true }) { Text(stringResource(CardfolioResources.string.binding_display_currency, currency)) }
                Text(stringResource(CardfolioResources.string.binding_fx_hint), style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
        }
    }, confirmButton = { TextButton(enabled = initial != null, onClick = { vm.setBindings(entryId, checked, currency); dismiss() }) { Text(stringResource(CardfolioResources.string.action_done)) } }, dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(CardfolioResources.string.action_cancel)) } })
    DialogWhen(choosingCurrency) {
        AppAlertDialog(onDismissRequest = { choosingCurrency = false }, title = { Text(stringResource(CardfolioResources.string.binding_choose_currency)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                currencies.forEach { code ->
                    TextButton(onClick = { currency = code; explicitCurrency = true; choosingCurrency = false }) { Text(code + if (code == currency) " ✓" else "") }
                }
            }
        }, confirmButton = { TextButton(onClick = { choosingCurrency = false }) { Text(stringResource(CardfolioResources.string.action_close)) } })
    }
}

@Composable
internal fun BindingTotalToggle(entryId: String, vm: WalletViewModel, includeInTotal: Boolean) {
    LabeledSwitch(stringResource(CardfolioResources.string.detail_include_in_total), includeInTotal) {
        vm.setCardIncludedInTotal(entryId, it)
    }
}
