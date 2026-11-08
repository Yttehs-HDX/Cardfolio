package com.cardfolio.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletSettingsScreen(
    hideBalances: Boolean,
    canRetry: Boolean,
    onBack: () -> Unit,
    toggleBalances: () -> Unit,
    openAccounts: () -> Unit,
    openLibrary: () -> Unit,
    rename: () -> Unit,
    openBackup: () -> Unit,
    retry: () -> Unit
) {
    BackHandler(onBack = onBack)
    Scaffold(topBar = { TopAppBar(title = { Text("设置") }, navigationIcon = {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回卡包") }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(headlineContent = { Text("隐藏所有余额") },
                supportingContent = { Text(if (hideBalances) "余额已隐藏" else "余额显示已开启") },
                trailingContent = { Switch(checked = hideBalances, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = hideBalances, role = Role.Switch, onValueChange = { toggleBalances() }))
            HorizontalDivider()
            ListItem(headlineContent = { Text("账户管理") }, modifier = Modifier.clickable(onClick = openAccounts))
            ListItem(headlineContent = { Text("卡片素材库") }, modifier = Modifier.clickable(onClick = openLibrary))
            ListItem(headlineContent = { Text("重命名卡包") }, modifier = Modifier.clickable(onClick = rename))
            if (canRetry) ListItem(headlineContent = { Text("重试余额查询") }, modifier = Modifier.clickable(onClick = retry))
            HorizontalDivider()
            ListItem(headlineContent = { Text("备份与恢复") },
                supportingContent = { Text("导出为未加密文件；恢复仍在验证") },
                modifier = Modifier.clickable(onClick = openBackup))
            Text("卸载应用可能删除本地卡片与财务数据，请先导出备份。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}
