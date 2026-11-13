package com.cardfolio.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletSettingsScreen(
    canRetry: Boolean,
    onBack: () -> Unit,
    openAccounts: () -> Unit,
    openLibrary: () -> Unit,
    openOrder: () -> Unit,
    rename: () -> Unit,
    openBackup: () -> Unit,
    retry: () -> Unit,
    openProfiles: () -> Unit = {},
    primaryCurrency: String = com.cardfolio.app.finance.defaultCurrencyCode(),
    onPrimaryCurrency: (String) -> Unit = {},
    appearance: AppearanceViewModel = viewModel(),
) {
    val display by appearance.state.collectAsStateWithLifecycle()
    var themeDialog by remember { mutableStateOf(false) }
    var colorDialog by remember { mutableStateOf(false) }
    var currencyDialog by remember { mutableStateOf(false) }
    var languageDialog by remember { mutableStateOf(false) }
    var aboutDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = LocalActivity.current
    val language = remember(context, languageDialog) { AppLanguage.current(context) }
    val version = remember(context) { versionLabel(context) }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.settings_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.settings_section_accounts))
            SettingRow(
                stringResource(R.string.settings_primary_currency),
                stringResource(
                    R.string.settings_primary_currency_subtitle,
                    primaryCurrency,
                    currencyName(primaryCurrency),
                ),
                Icons.Default.Payments,
            ) { currencyDialog = true }
            SettingRow(stringResource(R.string.settings_switch_profile), stringResource(R.string.settings_switch_profile_subtitle), Icons.Default.People, openProfiles)
            SettingRow(stringResource(R.string.settings_accounts), stringResource(R.string.settings_accounts_subtitle), Icons.Default.AccountBalanceWallet, openAccounts)
            SettingRow(stringResource(R.string.settings_library), stringResource(R.string.settings_library_subtitle), Icons.Default.PhotoLibrary, openLibrary)
            SettingRow(stringResource(R.string.settings_card_order), stringResource(R.string.settings_card_order_subtitle), Icons.Default.DragHandle, openOrder)
            SettingRow(stringResource(R.string.settings_rename_profile), stringResource(R.string.settings_rename_profile_subtitle), Icons.Default.Edit, rename)
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_section_appearance))
            SettingRow(stringResource(R.string.settings_theme), stringResource(display.mode.labelRes), Icons.Default.DarkMode) { themeDialog = true }
            SettingRow(
                stringResource(R.string.settings_color_scheme),
                if (display.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) stringResource(R.string.settings_color_scheme_subtitle_dynamic)
                else stringResource(display.colorPreset.labelRes),
                Icons.Default.Palette,
            ) { colorDialog = true }
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_section_language))
            SettingRow(
                stringResource(R.string.settings_language),
                stringResource(R.string.settings_language_subtitle),
                Icons.Default.Language,
            ) { languageDialog = true }
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_section_data))
            SettingRow(stringResource(R.string.settings_backup), stringResource(R.string.settings_backup_subtitle), Icons.Default.Backup, openBackup)
            if (canRetry) SettingRow(stringResource(R.string.settings_retry_balance), stringResource(R.string.settings_retry_balance_subtitle), Icons.Default.Refresh, retry)
            Text(
                stringResource(R.string.settings_uninstall_warning),
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_section_about))
            SettingRow(stringResource(R.string.settings_about), version, Icons.Default.Info) { aboutDialog = true }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (themeDialog) ThemeDialog(display.mode, onDismiss = { themeDialog = false }) { mode ->
        appearance.setMode(mode)
        themeDialog = false
    }
    if (colorDialog) ColorSchemeDialog(
        current = display,
        dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
        onDismiss = { colorDialog = false },
        onUseDynamic = { appearance.setDynamicColor(true) },
        onSelectPreset = { appearance.setColorPreset(it) },
    )
    if (languageDialog) LanguageDialog(
        current = language,
        onDismiss = { languageDialog = false },
        onSelect = { selected ->
            languageDialog = false
            if (activity != null && selected != language) AppLocale.set(activity, selected)
        },
    )
    if (currencyDialog) CurrencyPickerDialog(primaryCurrency, titleRes = R.string.settings_primary_currency, onDismiss = { currencyDialog = false }) { code ->
        onPrimaryCurrency(code)
        currencyDialog = false
    }
    if (aboutDialog) AboutDialog(version, onDismiss = { aboutDialog = false })
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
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
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun ThemeDialog(current: ThemeMode, onDismiss: () -> Unit, onSelect: (ThemeMode) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_theme)) },
        text = {
            Column {
                ThemeMode.entries.forEach { mode ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(mode == current, role = Role.RadioButton, onClick = { onSelect(mode) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = mode == current, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(mode.labelRes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun LanguageDialog(current: AppLanguage, onDismiss: () -> Unit, onSelect: (AppLanguage) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_language)) },
        text = {
            Column {
                AppLanguage.entries.forEach { language ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(language == current, role = Role.RadioButton, onClick = { onSelect(language) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = language == current, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(language.labelRes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_color_scheme)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (dynamicSupported) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.color_dynamic_wallpaper)) },
                        supportingContent = { Text(stringResource(R.string.color_dynamic_description)) },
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
                            ({ Icon(Icons.Default.Check, contentDescription = stringResource(R.string.state_current_color), tint = MaterialTheme.colorScheme.primary) })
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
                            ({ Icon(Icons.Default.Check, contentDescription = stringResource(R.string.state_current_color), tint = MaterialTheme.colorScheme.primary) })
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
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun AboutDialog(version: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.app_name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(version, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.about_body_offline), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.about_body_no_payment), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.about_body_backup), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Suppress("DEPRECATION")
private fun versionLabel(context: Context): String {
    val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    val debug = (packageInfo?.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE != 0
    return context.getString(
        R.string.settings_version,
        packageInfo?.versionName ?: context.getString(R.string.state_unknown),
        context.getString(if (debug) R.string.settings_build_debug else R.string.settings_build_release),
    )
}
