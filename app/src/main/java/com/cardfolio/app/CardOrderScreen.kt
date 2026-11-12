package com.cardfolio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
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
    val density = LocalDensity.current
    val rowHeight = 72.dp
    val rowHeightPx = with(density) { rowHeight.toPx() }
    val dividerColor = MaterialTheme.colorScheme.outlineVariant
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var dragStartOrder by remember { mutableStateOf<List<String>>(emptyList()) }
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
        dragOffsetPx = 0f
        if (desired.isNotEmpty() && desired != current) persist(desired)
    }

    fun cancelDrag() {
        if (dragStartOrder.isNotEmpty()) { order.clear(); order.addAll(dragStartOrder) }
        draggingId = null
        dragOffsetPx = 0f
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

    val commitDrag by rememberUpdatedState(::commit)
    val cancelDragState by rememberUpdatedState(::cancelDrag)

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
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(order, key = { it }) { id ->
                    val card = cards.firstOrNull { it.entry.id == id }
                    if (card != null) {
                        val dragging = draggingId == id
                        var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                        var startFingerY by remember { mutableFloatStateOf(0f) }
                        var startIndex by remember { mutableIntStateOf(0) }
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
                                        .onGloballyPositioned { handleCoords = it }
                                        .pointerInput(id, rowHeightPx) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { down ->
                                                    if (pending || order.isEmpty()) return@detectDragGesturesAfterLongPress
                                                    draggingId = id
                                                    dragOffsetPx = 0f
                                                    dragStartOrder = order.toList()
                                                    startIndex = order.indexOf(id)
                                                    startFingerY = handleCoords?.localToRoot(down)?.y ?: return@detectDragGesturesAfterLongPress
                                                    message = null
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDrag = { change, _ ->
                                                    if (draggingId == null) return@detectDragGesturesAfterLongPress
                                                    change.consume()
                                                    val fingerY = handleCoords?.localToRoot(change.position)?.y
                                                        ?: return@detectDragGesturesAfterLongPress
                                                    val fingerDelta = fingerY - startFingerY
                                                    val from = order.indexOf(id)
                                                    if (from < 0) return@detectDragGesturesAfterLongPress
                                                    val offset = fingerDelta - (from - startIndex) * rowHeightPx
                                                    dragOffsetPx = offset
                                                    val target = (from + (offset / rowHeightPx).roundToInt())
                                                        .coerceIn(0, order.lastIndex)
                                                    if (target != from) {
                                                        order.add(target, order.removeAt(from))
                                                        dragOffsetPx = fingerDelta - (target - startIndex) * rowHeightPx
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                },
                                                onDragEnd = { commitDrag() },
                                                onDragCancel = { cancelDragState() },
                                            )
                                        }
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
                                .offset { IntOffset(0, if (dragging) dragOffsetPx.roundToInt() else 0) }
                                .then(if (dragging) Modifier else Modifier.animateItem())
                                .zIndex(if (dragging) 1f else 0f)
                                .graphicsLayer {
                                    shadowElevation = if (dragging) 8.dp.toPx() else 0f
                                    scaleX = if (dragging) 1.01f else 1f
                                    scaleY = if (dragging) 1.01f else 1f
                                }
                                .background(if (dragging) MaterialTheme.colorScheme.surface else Color.Transparent)
                                .drawBehind {
                                    if (!dragging && id != order.lastOrNull()) {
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
