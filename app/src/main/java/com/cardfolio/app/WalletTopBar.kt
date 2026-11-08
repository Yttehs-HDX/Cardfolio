package com.cardfolio.app

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletTopBar(
    title: String,
    openProfiles: () -> Unit,
    addCard: () -> Unit,
    openSettings: () -> Unit,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null
) {
    val titleContent: @Composable () -> Unit = {
        Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        IconButton(onClick = openProfiles) { Icon(Icons.Default.People, "切换卡包") }
        IconButton(onClick = addCard) { Icon(Icons.Default.Add, "添加卡片") }
        if (onRefresh != null) {
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Refresh, "刷新余额")
            }
        }
        IconButton(onClick = openSettings) { Icon(Icons.Default.Settings, "设置") }
    }
    if (LocalDensity.current.fontScale >= 1.3f) MediumTopAppBar(title = titleContent, actions = actions)
    else TopAppBar(title = titleContent, actions = actions)
}
