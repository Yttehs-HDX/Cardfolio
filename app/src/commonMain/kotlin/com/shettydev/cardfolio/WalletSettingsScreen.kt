package com.shettydev.cardfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletSettingsScreen(
    canRetry: Boolean,
    onBack: () -> Unit,
    openAccounts: () -> Unit,
    openLibrary: () -> Unit,
    openOrder: () -> Unit,
    openBackup: () -> Unit,
    retry: () -> Unit,
    openAbout: () -> Unit,
    primaryCurrency: String = com.shettydev.cardfolio.finance.defaultCurrencyCode(),
    onPrimaryCurrency: (String) -> Unit = {},
    appearance: AppearanceViewModel = rememberCardfolioViewModel("appearance") { scope, _ -> AppearanceViewModel(scope) },
) {
    val display by appearance.state.collectAsStateWithLifecycle()
    var themeDialog by remember { mutableStateOf(false) }
    var colorDialog by remember { mutableStateOf(false) }
    var currencyDialog by remember { mutableStateOf(false) }
    var languageDialog by remember { mutableStateOf(false) }
    val language = currentAppLanguage()
    val version = appVersionLabel()
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(CardfolioResources.string.settings_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.action_back)) }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = LocalHomeIndicatorInset.current)) {
            SettingsGroup(stringResource(CardfolioResources.string.settings_section_accounts)) {
                SettingRow(stringResource(CardfolioResources.string.settings_accounts), stringResource(CardfolioResources.string.settings_accounts_subtitle), Icons.Default.AccountBalanceWallet, openAccounts)
                SettingRow(
                    stringResource(CardfolioResources.string.settings_primary_currency),
                    stringResource(CardfolioResources.string.settings_primary_currency_subtitle, primaryCurrency, currencyName(primaryCurrency)),
                    Icons.Default.Payments,
                ) { currencyDialog = true }
                if (canRetry) SettingRow(stringResource(CardfolioResources.string.settings_retry_balance), stringResource(CardfolioResources.string.settings_retry_balance_subtitle), Icons.Default.Refresh, retry)
            }
            SettingsGroup(stringResource(CardfolioResources.string.settings_section_appearance)) {
                SettingRow(stringResource(CardfolioResources.string.settings_theme), stringResource(display.mode.labelRes), Icons.Default.DarkMode) { themeDialog = true }
                SettingRow(
                    stringResource(CardfolioResources.string.settings_color_scheme),
                    if (display.dynamicColor && LocalAppScope.current.platform.dynamicColorSupported) stringResource(CardfolioResources.string.settings_color_scheme_subtitle_dynamic)
                    else stringResource(display.colorPreset.labelRes),
                    Icons.Default.Palette,
                ) { colorDialog = true }
                SettingRow(stringResource(CardfolioResources.string.settings_library), stringResource(CardfolioResources.string.settings_library_subtitle), Icons.Default.PhotoLibrary, openLibrary)
                SettingRow(stringResource(CardfolioResources.string.settings_card_order), stringResource(CardfolioResources.string.settings_card_order_subtitle), Icons.Default.DragHandle, openOrder)
            }
            SettingsGroup(stringResource(CardfolioResources.string.settings_section_language)) {
                SettingRow(stringResource(CardfolioResources.string.settings_language), stringResource(language.labelRes), Icons.Default.Language) { languageDialog = true }
            }
            SettingsGroup(stringResource(CardfolioResources.string.settings_section_data)) {
                SettingRow(stringResource(CardfolioResources.string.settings_backup), stringResource(CardfolioResources.string.settings_backup_subtitle), Icons.Default.Backup, openBackup)
            }
            Text(
                stringResource(CardfolioResources.string.settings_uninstall_warning),
                Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingsGroup(stringResource(CardfolioResources.string.settings_section_about)) {
                SettingRow(stringResource(CardfolioResources.string.settings_about), version, Icons.Default.Info, openAbout)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    DialogWhen(themeDialog) {
        ThemeDialog(display.mode, onDismiss = { themeDialog = false }) { mode ->
            appearance.setMode(mode)
            themeDialog = false
        }
    }
    DialogWhen(colorDialog) {
        ColorSchemeDialog(
            current = display,
            dynamicSupported = LocalAppScope.current.platform.dynamicColorSupported,
            onDismiss = { colorDialog = false },
            onUseDynamic = { appearance.setDynamicColor(true) },
            onSelectPreset = { appearance.setColorPreset(it) },
        )
    }
    DialogWhen(languageDialog) {
        LanguageDialog(
            current = language,
            onDismiss = { languageDialog = false },
            onSelect = { selected ->
                languageDialog = false
                if (selected != language) setAppLanguage(selected)
            },
        )
    }
    DialogWhen(currencyDialog) {
        CurrencyPickerDialog(primaryCurrency, titleRes = CardfolioResources.string.settings_primary_currency, onDismiss = { currencyDialog = false }) { code ->
            onPrimaryCurrency(code)
            currencyDialog = false
        }
    }
}

@Composable
private fun SettingsGroup(text: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        text,
        Modifier.padding(start = 32.dp, end = 32.dp, top = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodyMedium) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun Modifier.choiceRow(selected: Boolean, onClick: () -> Unit): Modifier =
    fillMaxWidth().clip(MaterialTheme.shapes.large)
        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
        .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp)

@Composable
private fun ThemeDialog(current: ThemeMode, onDismiss: () -> Unit, onSelect: (ThemeMode) -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(CardfolioResources.string.settings_theme)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                ThemeMode.entries.forEach { mode ->
                    Row(
                        Modifier.choiceRow(mode == current) { onSelect(mode) },
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = mode == current, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(mode.labelRes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(CardfolioResources.string.action_close)) } },
    )
}

@Composable
private fun LanguageDialog(current: AppLanguage, onDismiss: () -> Unit, onSelect: (AppLanguage) -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(CardfolioResources.string.settings_language)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                AppLanguage.entries.forEach { language ->
                    Row(
                        Modifier.choiceRow(language == current) { onSelect(language) },
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = language == current, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(language.labelRes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(CardfolioResources.string.action_close)) } },
    )
}

@Composable
private fun ColorSchemeDialog(
    current: Appearance,
    dynamicSupported: Boolean,
    onDismiss: () -> Unit,
    onUseDynamic: () -> Unit,
    onSelectPreset: (ColorPreset) -> Unit,
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(CardfolioResources.string.settings_color_scheme)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (dynamicSupported) {
                    ListItem(
                        headlineContent = { Text(stringResource(CardfolioResources.string.color_dynamic_wallpaper)) },
                        supportingContent = { Text(stringResource(CardfolioResources.string.color_dynamic_description)) },
                        leadingContent = {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(
                                    Brush.sweepGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.tertiary,
                                            MaterialTheme.colorScheme.secondary,
                                            MaterialTheme.colorScheme.primary,
                                        )
                                    )
                                )
                            )
                        },
                        trailingContent = if (current.dynamicColor) {
                            ({ Icon(Icons.Default.Check, contentDescription = stringResource(CardfolioResources.string.state_current_color), tint = MaterialTheme.colorScheme.primary) })
                        } else null,
                        modifier = Modifier.clickable {
                            onUseDynamic()
                            onDismiss()
                        },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                    HorizontalDivider()
                }
                ColorPreset.entries.forEach { preset ->
                    ListItem(
                        headlineContent = { Text(stringResource(preset.labelRes)) },
                        supportingContent = { Text(stringResource(preset.descriptionRes)) },
                        leadingContent = {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(colorPresetSwatch(preset)))
                        },
                        trailingContent = if (!current.dynamicColor && current.colorPreset == preset) {
                            ({ Icon(Icons.Default.Check, contentDescription = stringResource(CardfolioResources.string.state_current_color), tint = MaterialTheme.colorScheme.primary) })
                        } else null,
                        modifier = Modifier.clickable {
                            onSelectPreset(preset)
                            onDismiss()
                        },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(CardfolioResources.string.action_close)) } },
    )
}
