package com.cardfolio.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDetailScreen(
    card: DisplayCard?,
    balance: CardBalance?,
    hideBalances: Boolean,
    sharedFace: Modifier = Modifier,
    onToggleBalances: () -> Unit,
    onBack: () -> Unit,
    onBind: () -> Unit,
    onEdit: () -> Unit,
    onEditMetadata: () -> Unit,
    onRemove: () -> Unit
) {
    var flipped by remember(card?.entry?.id) { mutableStateOf(false) }
    Scaffold(topBar = {
        TopAppBar(title = { Text("卡片详情") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回卡包") }
        }, actions = {
            if (card != null && !flipped) TextButton(onClick = { flipped = true }) { Text("翻转") }
            IconButton(onClick = onToggleBalances) {
                Icon(if (hideBalances) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    if (hideBalances) "余额已隐藏" else "隐藏所有余额")
            }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (card == null) {
                Text("卡片暂不可用或已从卡包移除。")
            } else {
                CardFaceView(card, sharedFace.fillMaxWidth(), expanded = true, balance = balance,
                    highResolution = true, flipped = flipped, onFlipChange = { flipped = it })
                Text(card.entry.name, style = MaterialTheme.typography.headlineSmall)
                if (card.entry.category.isNotBlank()) Text(card.entry.category, style = MaterialTheme.typography.labelLarge)
                if (card.entry.description.isNotBlank()) Text(card.entry.description)
                val network = card.entry.network?.takeIf { card.entry.cardKind.acceptsNetwork }
                val tier = card.entry.tier?.takeIf { network != null && CardRole.PAYMENT in card.entry.cardKind.roles }
                val metadataSummary = if (card.entry.cardKind.acceptsNetwork) {
                    listOfNotNull(card.entry.cardKind.label, network ?: "未填写卡组织", tier).joinToString(" · ")
                } else card.entry.cardKind.label
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    ListItem(
                        headlineContent = { Text("卡片信息") },
                        supportingContent = { Text(metadataSummary) },
                        leadingContent = { Icon(Icons.Default.CreditCard, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                        modifier = Modifier.clickable(onClick = onEditMetadata).semantics { contentDescription = "编辑卡片信息" },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
                DetailActionRow(
                    first = { modifier -> FilledTonalButton(onClick = onEdit, modifier = modifier.semantics { contentDescription = "编辑" }) { Text("编辑") } },
                    second = { modifier -> FilledTonalButton(onClick = onBind, modifier = modifier.semantics { contentDescription = "绑定账户" }) { Text("绑定账户") } },
                )
                TextButton(onClick = onRemove, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("从卡包移除") }
            }
        }
    }
}

/** Keeps two actions usable on narrow phones instead of squeezing their labels. */
@Composable
private fun DetailActionRow(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 320.dp) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}
