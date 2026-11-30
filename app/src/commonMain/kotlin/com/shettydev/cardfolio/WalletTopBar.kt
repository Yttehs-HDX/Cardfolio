package com.shettydev.cardfolio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletTopBar(
    title: String,
    subtitle: String? = null,
    openProfiles: () -> Unit,
    addCard: () -> Unit,
    openSettings: () -> Unit,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    layoutAction: @Composable () -> Unit = {},
    onBalanceClick: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val titleContent: @Composable () -> Unit = {
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.then(
                        if (onBalanceClick != null) Modifier.clickable(
                            onClickLabel = stringResource(CardfolioResources.string.topbar_toggle_balance),
                            onClick = onBalanceClick,
                        ) else Modifier
                    ).testTag("wallet-balance-subtitle"),
                )
            }
        }
    }
    val actions: @Composable RowScope.() -> Unit = {
        layoutAction()
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, stringResource(CardfolioResources.string.topbar_more))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(CardfolioResources.string.profile_switch)) },
                    leadingIcon = { Icon(Icons.Default.People, contentDescription = null) },
                    onClick = { menuOpen = false; openProfiles() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(CardfolioResources.string.topbar_new_card)) },
                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
                    onClick = { menuOpen = false; addCard() },
                )
                if (onRefresh != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (refreshing) CardfolioResources.string.topbar_refreshing else CardfolioResources.string.topbar_refresh_balance)) },
                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                        trailingIcon = if (refreshing) {
                            { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }
                        } else null,
                        enabled = !refreshing,
                        onClick = { menuOpen = false; onRefresh() },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(CardfolioResources.string.settings_title)) },
                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    onClick = { menuOpen = false; openSettings() },
                )
            }
        }
    }
    if (LocalDensity.current.fontScale >= 1.3f) MediumTopAppBar(title = titleContent, actions = actions)
    else TopAppBar(title = titleContent, actions = actions)
}
