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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletSettingsScreen(
    hideBalances: Boolean,
    canRetry: Boolean,
    onBack: () -> Unit,
    toggleBalances: () -> Unit,
    openAccounts: () -> Unit,
    openLibrary: () -> Unit,
    openOrder: () -> Unit,
    rename: () -> Unit,
    openBackup: () -> Unit,
    retry: () -> Unit,
    openProfiles: () -> Unit = {},
    appearance: AppearanceViewModel = viewModel(),
) {
    val display by appearance.state.collectAsStateWithLifecycle()
    var themeDialog by remember { mutableStateOf(false) }
    var colorDialog by remember { mutableStateOf(false) }
    var aboutDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val version = remember(context) { versionLabel(context) }
    Scaffold(topBar = {
        TopAppBar(title = { Text("设置") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回卡包") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(
                headlineContent = { Text("隐藏所有余额") },
                supportingContent = {
                    Text(
                        if (hideBalances) "余额已隐藏" else "余额显示已开启",
                        modifier = Modifier.testTag("settings-balance-state"),
                    )
                },
                leadingContent = {
                    Icon(
                        if (hideBalances) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = { Switch(checked = hideBalances, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = hideBalances, role = Role.Switch, onValueChange = { toggleBalances() }),
            )
            HorizontalDivider()
            SectionHeader("账户")
            SettingRow("切换卡包", "Manual 与 Wealthfolio 账户", Icons.Default.People, openProfiles)
            SettingRow("账户管理", "创建、编辑与绑定账户", Icons.Default.AccountBalanceWallet, openAccounts)
            SettingRow("卡片素材库", "复用卡片或永久删除", Icons.Default.PhotoLibrary, openLibrary)
            SettingRow("卡片排序", "拖动调整卡包内卡片顺序", Icons.Default.DragHandle, openOrder)
            SettingRow("重命名卡包", "修改当前卡包的名称", Icons.Default.Edit, rename)
            HorizontalDivider()
            SectionHeader("外观")
            SettingRow("主题", display.mode.label, Icons.Default.DarkMode) { themeDialog = true }
            SettingRow(
                "配色方案",
                if (display.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "跟随系统壁纸"
                else display.colorPreset.label,
                Icons.Default.Palette,
            ) { colorDialog = true }
            HorizontalDivider()
            SectionHeader("数据")
            SettingRow("备份与恢复", "导出加密备份；恢复会替换本机数据", Icons.Default.Backup, openBackup)
            if (canRetry) SettingRow("重试余额查询", "余额查询失败时重新尝试", Icons.Default.Refresh, retry)
            Text(
                "卸载应用可能删除本地卡片与财务数据，请先导出备份。",
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            SectionHeader("关于")
            SettingRow("关于 Cardfolio", version, Icons.Default.Info) { aboutDialog = true }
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
        title = { Text("主题") },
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
                        Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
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
        title = { Text("配色方案") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (dynamicSupported) {
                    ListItem(
                        headlineContent = { Text("跟随系统壁纸") },
                        supportingContent = { Text("Android 12 及以上的动态取色") },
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
                            ({ Icon(Icons.Default.Check, contentDescription = "当前配色", tint = MaterialTheme.colorScheme.primary) })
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
                        headlineContent = { Text(preset.label) },
                        supportingContent = { Text(preset.description) },
                        leadingContent = {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(colorPresetSwatch(preset)))
                        },
                        trailingContent = if (!current.dynamicColor && current.colorPreset == preset) {
                            ({ Icon(Icons.Default.Check, contentDescription = "当前配色", tint = MaterialTheme.colorScheme.primary) })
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
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun AboutDialog(version: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cardfolio") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(version, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("离线卡面收藏应用。卡片、账户和账本都保存在本机。", style = MaterialTheme.typography.bodyMedium)
                Text("应用不提供支付或银行卡认证功能，也不会读取真实卡号。", style = MaterialTheme.typography.bodyMedium)
                Text("卸载应用会删除本机数据；请定期导出备份，备份密码丢失后无法恢复。", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Suppress("DEPRECATION")
private fun versionLabel(context: Context): String {
    val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    val debug = (packageInfo?.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE != 0
    return "版本 ${packageInfo?.versionName ?: "未知"} · ${if (debug) "调试构建" else "正式构建"}"
}
