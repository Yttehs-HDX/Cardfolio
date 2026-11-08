package com.cardfolio.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onEdit: () -> Unit,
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
                    flipped = flipped, onFlipChange = { flipped = it })
                Text(card.entry.name, style = MaterialTheme.typography.headlineSmall)
                if (card.entry.category.isNotBlank()) Text(card.entry.category, style = MaterialTheme.typography.labelLarge)
                if (card.entry.description.isNotBlank()) Text(card.entry.description)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onEdit, modifier = Modifier.weight(1f).semantics { contentDescription = "编辑" }) { Text("编辑") }
                    FilledTonalButton(onClick = onBind, modifier = Modifier.weight(1f).semantics { contentDescription = "绑定账户" }) { Text("绑定账户") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onMove(-1) }, enabled = canMoveUp, modifier = Modifier.weight(1f)) { Text("上移") }
                    OutlinedButton(onClick = { onMove(1) }, enabled = canMoveDown, modifier = Modifier.weight(1f)) { Text("下移") }
                }
                TextButton(onClick = onRemove) { Text("从卡包移除") }
            }
        }
    }
}
