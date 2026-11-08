package com.cardfolio.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WalletStack(
    cards: List<DisplayCard>,
    expanded: Boolean,
    onReorder: (List<String>, (Boolean) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    focusedId: String? = null,
    content: @Composable (DisplayCard) -> Unit
) {
    val order = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val strip = with(density) { 64.dp.roundToPx() }
    val edge = with(density) { 80.dp.toPx() }
    val maxSpeed = with(density) { 480.dp.toPx() }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    var grabOffset by remember { mutableFloatStateOf(0f) }
    var pending by remember { mutableStateOf<List<String>?>(null) }
    var settling by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val top = remember { Animatable(0f) }
    val latestCards by rememberUpdatedState(cards)
    val latestReorder by rememberUpdatedState(onReorder)
    val byId = remember(cards) { cards.associateBy { it.entry.id } }

    LaunchedEffect(cards) {
        val ids = cards.map { it.entry.id }
        if (dragging == null && pending == null && order != ids) { order.clear(); order.addAll(ids) }
    }
    fun moveToPointer() {
        val id = dragging ?: return
        val from = order.indexOf(id)
        if (from < 0) return
        val target = listState.layoutInfo.visibleItemsInfo
            .filter { it.key != id && it.key in order }
            .minByOrNull { abs((it.offset + it.size / 2f) - pointerY) } ?: return
        val to = order.indexOf(target.key)
        if (to < 0 || to == from) return
        val center = target.offset + target.size / 2f
        if ((to > from && pointerY >= center) || (to < from && pointerY <= center)) {
            order.add(to, order.removeAt(from))
        }
    }
    LaunchedEffect(dragging, settling) {
        if (dragging == null || settling) return@LaunchedEffect
        var last = 0L
        while (dragging != null && !settling) {
            val now = withFrameNanos { it }
            if (last != 0L) {
                val speed = when {
                    pointerY < edge -> -maxSpeed * ((edge - pointerY) / edge).coerceIn(0f, 1f)
                    pointerY > viewportHeight - edge -> maxSpeed * ((pointerY - viewportHeight + edge) / edge).coerceIn(0f, 1f)
                    else -> 0f
                }
                val elapsed = (now - last).coerceAtMost(32_000_000L) / 1_000_000_000f
                if (speed != 0f && listState.scrollBy(speed * elapsed) != 0f) moveToPointer()
            }
            last = now
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { viewportHeight = it.height }.pointerInput(expanded) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val press = awaitLongPressOrCancellation(down.id)
            if (press != null && pending == null) {
                settleJob?.cancel(); settling = false; dragging = null
                val hit = listState.layoutInfo.visibleItemsInfo.lastOrNull { press.position.y >= it.offset && press.position.y < it.offset + it.size }
                val id = hit?.key as? String
                if (id != null && id in order) {
                    val initialOrder = order.toList()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    dragging = id; pointerY = press.position.y; grabOffset = press.position.y - hit.offset
                    var released = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (!change.pressed) { released = true; break }
                            pointerY += change.positionChange().y
                            change.consume()
                            moveToPointer()
                        }
                    } finally {
                        if (!released) {
                            dragging = null; settling = false
                            val ids = latestCards.map { it.entry.id }
                            order.clear(); order.addAll(ids)
                        }
                    }
                    if (released) {
                        val desired = order.toList()
                        val current = latestCards.map { it.entry.id }
                        if (desired.toSet() != current.toSet()) {
                            order.clear(); order.addAll(current)
                        } else if (desired != initialOrder) {
                            pending = desired
                            latestReorder(desired) { success ->
                                pending = null
                                val latest = latestCards.map { it.entry.id }
                                if (!success || latest != current) { order.clear(); order.addAll(latest) }
                            }
                        }
                        val from = pointerY - grabOffset
                        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.offset?.toFloat() ?: from
                        settling = true
                        settleJob = scope.launch {
                            top.snapTo(from)
                            top.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow))
                            dragging = null; settling = false
                        }
                    }
                }
            }
        }
    }) {
        LazyColumn(modifier = modifier, state = listState, verticalArrangement = Arrangement.spacedBy(if (expanded) 12.dp else 0.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(order.toList(), key = { it }) { id ->
                val card = byId[id]
                if (card != null) {
                    val last = id == order.lastOrNull()
                    val placeholder = id == dragging
                    Box(Modifier.animateItem().then(if (placeholder) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier)
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints.copy(maxHeight = Constraints.Infinity))
                            val height = if (!expanded && !last && id != focusedId) minOf(strip, placeable.height) else placeable.height
                            layout(placeable.width, height) { placeable.place(0, 0) }
                        }) { content(card) }
                }
            }
        }
        dragging?.let { id -> byId[id]?.let { card ->
            Box(Modifier.fillMaxWidth().offset { IntOffset(0, (if (settling) top.value else pointerY - grabOffset).roundToInt()) }.zIndex(1f)) { CompositionLocalProvider(LocalCardCanShare provides false) { content(card) } }
        } }
    }
}
