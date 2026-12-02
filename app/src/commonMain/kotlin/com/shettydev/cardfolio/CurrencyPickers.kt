package com.shettydev.cardfolio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shettydev.cardfolio.finance.Money

internal val COMMON_CURRENCY_CODES = listOf(
    "CNY", "TWD", "HKD", "USD", "EUR", "JPY", "GBP", "KRW", "SGD", "AUD", "CAD", "CHF",
)

internal fun currencyName(code: String, locale: String = AppLocale.currentLocale()): String =
    runCatching { currencyDisplayName(code, locale) }.getOrDefault(code)

internal fun isCurrencyCode(code: String): Boolean =
    code.matches(Regex("[A-Z]{3}")) && runCatching { Money.zero(code) }.isSuccess

@Composable
internal fun CurrencyPickerDialog(
    current: String,
    titleRes: ResourceId = CardfolioResources.string.currency_choose_title,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val normalized = query.trim().uppercase()
    val options = (COMMON_CURRENCY_CODES + current).filter { it.isNotBlank() }.distinct().sorted()
    val visible = options.filter {
        normalized.isEmpty() || it.contains(normalized) ||
            currencyName(it).contains(query.trim(), ignoreCase = true)
    }
    val custom = normalized.takeIf { it.length == 3 && it !in options && isCurrencyCode(it) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    query,
                    { query = it.uppercase().take(12) },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(CardfolioResources.string.currency_search_label)) },
                    singleLine = true,
                )
                if (custom != null) {
                    ListItem(
                        headlineContent = { Text(stringResource(CardfolioResources.string.currency_use_custom, custom, currencyName(custom))) },
                        modifier = Modifier.clickable { onSelect(custom) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
                visible.forEach { code ->
                    ListItem(
                        headlineContent = { Text("$code · ${currencyName(code)}") },
                        trailingContent = if (code == current) {
                            ({ Icon(Icons.Default.Check, contentDescription = stringResource(CardfolioResources.string.state_current_currency)) })
                        } else null,
                        modifier = Modifier.clickable { onSelect(code) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
                if (visible.isEmpty() && custom == null) {
                    Text(stringResource(CardfolioResources.string.currency_none_match), Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(CardfolioResources.string.action_close)) } },
    )
}

@Composable
internal fun CurrencyMultiPickerDialog(
    selected: Set<String>,
    auto: Boolean,
    autoTarget: String,
    options: List<String>,
    titleRes: ResourceId,
    subtitleRes: ResourceId,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, Set<String>) -> Unit,
) {
    var autoChosen by remember(selected, auto) { mutableStateOf(auto) }
    var chosen by remember(selected, auto) { mutableStateOf(if (auto) emptySet() else selected) }
    var customCodes by remember(selected) { mutableStateOf(emptySet<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    val normalized = query.trim().uppercase()
    val all = (COMMON_CURRENCY_CODES + options + chosen + customCodes).distinct().sorted()
    val canAdd = normalized.length == 3 && normalized !in all && isCurrencyCode(normalized)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(subtitleRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { autoChosen = true; chosen = emptySet() }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = autoChosen, onClick = { autoChosen = true; chosen = emptySet() })
                    Text(stringResource(CardfolioResources.string.spend_currency_auto, autoTarget), Modifier.padding(start = 8.dp))
                }
                OutlinedTextField(
                    query,
                    { query = it.uppercase().take(12) },
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    label = { Text(stringResource(CardfolioResources.string.currency_add_other)) },
                    singleLine = true,
                )
                if (canAdd) {
                    TextButton(onClick = {
                        customCodes = customCodes + normalized
                        chosen = chosen + normalized
                        autoChosen = false
                        query = ""
                    }) { Text(stringResource(CardfolioResources.string.currency_add, normalized, currencyName(normalized))) }
                }
                all.forEach { code ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                autoChosen = false
                                chosen = if (code in chosen) chosen - code else chosen + code
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = code in chosen, onCheckedChange = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text("$code · ${currencyName(code)}")
                        }
                    }
                }
                Text(
                    stringResource(CardfolioResources.string.currency_multi_hint),
                    Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(autoChosen, if (autoChosen) emptySet() else chosen) }) {
                Text(stringResource(CardfolioResources.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
    )
}
