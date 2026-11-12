package com.cardfolio.app

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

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
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val rowHeight = 72.dp
    val dividerColor = MaterialTheme.colorScheme.outlineVariant
    val listState = rememberLazyListState()
    var pending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        order.add(to.index, order.removeAt(from.index))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    LaunchedEffect(cards) {
        if (!pending) {
            val ids = cards.map { it.entry.id }
            if (order != ids) { order.clear(); order.addAll(ids) }
        }
    }

    fun persist(desired: List<String>) {
        pending = true
        latestReorder(desired) { success ->
            pending = false
            if (success) {
                Toast.makeText(context, "顺序已保存", Toast.LENGTH_SHORT).show()
            } else {
                message = "排序未保存，已恢复原顺序"
                order.clear(); order.addAll(latestCards.map { it.entry.id })
            }
        }
    }

    fun commit() {
        val desired = order.toList()
        val current = latestCards.map { it.entry.id }
        if (desired.isNotEmpty() && desired != current) persist(desired)
    }

    fun moveBy(id: String, delta: Int) {
        if (pending) return
        val from = order.indexOf(id)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (to == from) return
        order.add(to, order.removeAt(from))
        persist(order.toList())
    }

    val commitDrag by rememberUpdatedState(::commit)

    Scaffold(topBar = {
        TopAppBar(title = { Text("卡片排序") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回设置") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                "长按右侧手柄拖动排序；其他卡片会实时让位，手柄支持无障碍上移/下移。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            message?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(order, key = { it }) { id ->
                    val card = cards.firstOrNull { it.entry.id == id }
                    if (card != null) {
                        ReorderableItem(reorderableState, key = id) { isDragging ->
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
                                            .longPressDraggableHandle(
                                                enabled = !pending,
                                                onDragStarted = {
                                                    message = null
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDragStopped = { commitDrag() },
                                            )
                                            .testTag("drag-handle-$id")
                                            .semantics {
                                                contentDescription = "拖动排序"
                                                customActions = listOf(
                                                    CustomAccessibilityAction("上移") { moveBy(id, -1); true },
                                                    CustomAccessibilityAction("下移") { moveBy(id, 1); true },
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Default.DragHandle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowHeight)
                                    .zIndex(if (isDragging) 1f else 0f)
                                    .graphicsLayer {
                                        shadowElevation = if (isDragging) 8.dp.toPx() else 0f
                                        scaleX = if (isDragging) 1.01f else 1f
                                        scaleY = if (isDragging) 1.01f else 1f
                                    }
                                    .background(if (isDragging) MaterialTheme.colorScheme.surface else Color.Transparent)
                                    .drawBehind {
                                        if (!isDragging && id != order.lastOrNull()) {
                                            val stroke = 1.dp.toPx()
                                            drawLine(
                                                color = dividerColor,
                                                start = Offset(0f, size.height - stroke / 2f),
                                                end = Offset(size.width, size.height - stroke / 2f),
                                                strokeWidth = stroke,
                                            )
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
}
