package com.cardfolio.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletTopBar(
    title: String,
    hideBalances: Boolean,
    canRetry: Boolean,
    openProfiles: () -> Unit,
    toggleBalances: () -> Unit,
    addCard: () -> Unit,
    openAccounts: () -> Unit,
    openLibrary: () -> Unit,
    rename: () -> Unit,
    retry: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val actions: @Composable RowScope.() -> Unit = {
        IconButton(onClick = openProfiles) { Icon(Icons.Default.People, "切换卡包") }
        IconButton(onClick = toggleBalances) { Icon(if (hideBalances) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (hideBalances) "余额已隐藏" else "隐藏所有余额") }
        IconButton(onClick = addCard) { Icon(Icons.Default.Add, "添加卡片") }
        Box {
            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "更多操作") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("账户管理") }, onClick = { menuOpen = false; openAccounts() })
                DropdownMenuItem(text = { Text("卡片素材库") }, onClick = { menuOpen = false; openLibrary() })
                DropdownMenuItem(text = { Text("重命名卡包") }, onClick = { menuOpen = false; rename() })
                if (canRetry) DropdownMenuItem(text = { Text("重试余额查询") }, onClick = { menuOpen = false; retry() })
            }
        }
    }
    val titleContent: @Composable () -> Unit = {
        Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (LocalDensity.current.fontScale >= 1.3f) MediumTopAppBar(title = titleContent, actions = actions)
    else TopAppBar(title = titleContent, actions = actions)
}
