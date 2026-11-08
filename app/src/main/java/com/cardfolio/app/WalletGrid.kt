package com.cardfolio.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

@Composable
fun WalletGrid(
    cards: List<DisplayCard>,
    onReorder: (List<String>, (Boolean) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (DisplayCard) -> Unit
) {
    val order = remember { mutableStateListOf<String>() }
    val state = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edge = with(density) { 80.dp.toPx() }
    val maxSpeed = with(density) { 480.dp.toPx() }
    val latestCards by rememberUpdatedState(cards)
    val latestReorder by rememberUpdatedState(onReorder)
    val byId = remember(cards) { cards.associateBy { it.entry.id } }
    var dragging by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var draggedWidth by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(cards) {
        val ids = cards.map { it.entry.id }
        if (dragging == null && pending == null && order != ids) { order.clear(); order.addAll(ids) }
    }
    fun moveToPointer() {
        val id = dragging ?: return
        val from = order.indexOf(id)
        val target = state.layoutInfo.visibleItemsInfo
            .filter { it.key != id && it.key in order }
            .minByOrNull { item ->
                val x = item.offset.x + item.size.width / 2f - pointer.x
                val y = item.offset.y + item.size.height / 2f - pointer.y
                x * x + y * y
            } ?: return
        val to = order.indexOf(target.key)
        if (from >= 0 && to >= 0 && to != from && pointer.x >= target.offset.x &&
            pointer.x < target.offset.x + target.size.width && pointer.y >= target.offset.y &&
            pointer.y < target.offset.y + target.size.height) {
            order.add(to, order.removeAt(from))
        }
    }
    LaunchedEffect(dragging) {
        if (dragging == null) return@LaunchedEffect
        var last = 0L
        while (dragging != null) {
            val now = withFrameNanos { it }
            if (last != 0L) {
                val speed = when {
                    pointer.y < edge -> -maxSpeed * ((edge - pointer.y) / edge).coerceIn(0f, 1f)
                    pointer.y > viewportHeight - edge -> maxSpeed * ((pointer.y - viewportHeight + edge) / edge).coerceIn(0f, 1f)
                    else -> 0f
                }
                val elapsed = (now - last).coerceAtMost(32_000_000L) / 1_000_000_000f
                if (speed != 0f && state.scrollBy(speed * elapsed) != 0f) moveToPointer()
            }
            last = now
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds()
        .walletTopFade(blurEnabled = state.isScrollInProgress)
        .onSizeChanged { viewportHeight = it.height }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val press = awaitLongPressOrCancellation(down.id)
            if (press != null && pending == null) {
                val hit = state.layoutInfo.visibleItemsInfo.lastOrNull {
                    press.position.x >= it.offset.x && press.position.x < it.offset.x + it.size.width &&
                        press.position.y >= it.offset.y && press.position.y < it.offset.y + it.size.height
                }
                val id = hit?.key as? String
                if (id != null && id in order) {
                    val initialOrder = order.toList()
                    dragging = id
                    draggedWidth = hit.size.width
                    pointer = press.position
                    grab = press.position - Offset(hit.offset.x.toFloat(), hit.offset.y.toFloat())
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    var released = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (!change.pressed) { released = true; break }
                            pointer += change.positionChange()
                            change.consume()
                            moveToPointer()
                        }
                    } finally {
                        dragging = null
                        val current = latestCards.map { it.entry.id }
                        val desired = order.toList()
                        if (released && desired != initialOrder && desired.toSet() == current.toSet()) {
                            pending = desired
                            latestReorder(desired) { success ->
                                pending = null
                                val latest = latestCards.map { it.entry.id }
                                if (!success || latest != current) { order.clear(); order.addAll(latest) }
                            }
                        } else if (!released || desired.toSet() != current.toSet()) {
                            order.clear(); order.addAll(current)
                        }
                    }
                }
            }
        }
    }) {
        LazyVerticalGrid(GridCells.Adaptive(160.dp), modifier = modifier, state = state,
            contentPadding = PaddingValues(top = WalletTopFadeHeight, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(order.toList(), key = { it }) { id ->
                byId[id]?.let { card ->
                    Box(Modifier.animateItem().then(if (id == dragging) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier)) { content(card) }
                }
            }
        }
        dragging?.let { id ->
            val card = byId[id]
            if (card != null && draggedWidth > 0) {
                Box(Modifier.offset { IntOffset((pointer.x - grab.x).roundToInt(), (pointer.y - grab.y).roundToInt()) }
                    .width(with(density) { draggedWidth.toDp() }).zIndex(1f).clearAndSetSemantics { testTag = "grid-drag-preview" }) { CompositionLocalProvider(LocalCardCanShare provides false) { content(card) } }
            }
        }
    }
}
