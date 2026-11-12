package com.cardfolio.app

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/**
 * A dedicated drag surface for ordering. The wallet itself never reorders cards, so an
 * accidental drag while browsing cannot change the user's data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardOrderScreen(
    cards: List<DisplayCard>,
    onBack: () -> Unit,
    onReorder: (List<String>, (Boolean) -> Unit) -> Unit,
) {
    val order = remember { mutableStateListOf<String>() }
    val latestCards by rememberUpdatedState(cards)
    val latestReorder by rememberUpdatedState(onReorder)
    val haptic = LocalHapticFeedback.current
    val rowHeight = 72.dp
    val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var pending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cards) {
        if (draggingId == null && !pending) {
            val ids = cards.map { it.entry.id }
            if (order != ids) { order.clear(); order.addAll(ids) }
        }
    }

    fun persist(desired: List<String>) {
        pending = true
        latestReorder(desired) { success ->
            pending = false
            message = if (success) "顺序已保存" else "排序未保存，已恢复原顺序"
            if (!success) { order.clear(); order.addAll(latestCards.map { it.entry.id }) }
        }
    }

    fun commit() {
        val desired = order.toList()
        val current = latestCards.map { it.entry.id }
        draggingId = null
        if (desired != current) persist(desired)
    }

    fun moveBy(id: String, delta: Int) {
        if (pending || draggingId != null) return
        val from = order.indexOf(id)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (to == from) return
        order.add(to, order.removeAt(from))
        persist(order.toList())
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("卡片排序") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回设置") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                "长按右侧手柄拖动卡片。顺序只影响卡包展示，不会改动卡片内容。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            message?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(order, key = { it }) { id ->
                    val card = cards.firstOrNull { it.entry.id == id }
                    if (card != null) {
                        val dragging = draggingId == id
                        ListItem(
                            headlineContent = { Text(card.entry.name) },
                            supportingContent = {
                                Text(
                                    card.entry.category.ifBlank { card.entry.cardKind.label },
                                    maxLines = 1,
                                )
                            },
                            trailingContent = {
                                Box(
                                    Modifier
                                        .height(rowHeight)
                                        .width(56.dp)
                                        .testTag("drag-handle-$id")
                                        .semantics {
                                            contentDescription = "拖动排序"
                                            customActions = listOf(
                                                CustomAccessibilityAction("上移") { moveBy(id, -1); true },
                                                CustomAccessibilityAction("下移") { moveBy(id, 1); true },
                                            )
                                        }
                                        .pointerInput(id) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    if (!pending) {
                                                        draggingId = id
                                                        dragY = 0f
                                                        message = null
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    }
                                                },
                                                onDrag = { change, amount ->
                                                    change.consume()
                                                    if (!pending) dragY += amount.y
                                                },
                                                onDragEnd = {
                                                    val from = order.indexOf(id)
                                                    val target = (from + (dragY / rowHeightPx).roundToInt())
                                                        .coerceIn(0, order.lastIndex.coerceAtLeast(0))
                                                    if (from >= 0 && target != from) {
                                                        order.add(target, order.removeAt(from))
                                                        commit()
                                                    } else {
                                                        draggingId = null
                                                    }
                                                },
                                                onDragCancel = { draggingId = null; dragY = 0f },
                                            )
                                        }
                                ) {
                                    Icon(
                                        Icons.Default.DragHandle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            modifier = Modifier.height(rowHeight)
                                .offset { IntOffset(0, if (dragging) dragY.roundToInt() else 0) }
                                .animateItem()
                                .zIndex(if (dragging) 1f else 0f),
                        )
                        if (id != order.lastOrNull()) HorizontalDivider()
                    }
                }
            }
        }
    }
}
