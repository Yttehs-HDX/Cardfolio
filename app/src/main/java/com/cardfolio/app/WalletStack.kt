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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WalletStack(
    cards: List<DisplayCard>,
    onReorder: (List<String>, (Boolean) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    peekHeight: Dp = 52.dp,
    content: @Composable (DisplayCard) -> Unit
) {
    val order = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val peekPx = with(density) { peekHeight.roundToPx() }
    val edge = with(density) { 80.dp.toPx() }
    val maxSpeed = with(density) { 480.dp.toPx() }
    val heights = remember { mutableMapOf<String, Int>() }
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
    suspend fun settleTarget(id: String, height: Int, fallback: Float): Float {
        val index = order.indexOf(id)
        if (index < 0) return fallback
        return withTimeoutOrNull(250) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } }
                .first { info ->
                    info != null && info.index == index &&
                        info.size == (if (index == 0) height else peekPx)
                }
                ?.let { (it.offset + it.size - height).toFloat() }
        } ?: fallback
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
    Box(Modifier.fillMaxSize().onSizeChanged { viewportHeight = it.height }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val press = awaitLongPressOrCancellation(down.id)
            if (press != null && pending == null) {
                settleJob?.cancel(); settling = false; dragging = null
                val hit = listState.layoutInfo.visibleItemsInfo.lastOrNull { press.position.y >= it.offset && press.position.y < it.offset + it.size }
                val id = hit?.key as? String
                val height = if (id == null) 0 else heights[id] ?: 0
                if (id != null && id in order && height > 0) {
                    val initialOrder = order.toList()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    dragging = id; pointerY = press.position.y
                    grabOffset = press.position.y - (hit.offset + hit.size - height)
                    var released = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (!change.pressed) { change.consume(); released = true; break }
                            pointerY += change.positionChange().y
                            change.consume()
                            moveToPointer()
                        }
                    } finally {
                        if (!released) {
                            val ids = latestCards.map { it.entry.id }
                            order.clear(); order.addAll(ids)
                            val from = pointerY - grabOffset
                            settling = true
                            settleJob = scope.launch {
                                top.snapTo(from)
                                top.animateTo(settleTarget(id, height, from), spring(stiffness = Spring.StiffnessMediumLow))
                                dragging = null; settling = false
                                val latest = latestCards.map { it.entry.id }
                                if (order.toSet() != latest.toSet()) { order.clear(); order.addAll(latest) }
                            }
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
                        settling = true
                        settleJob = scope.launch {
                            top.snapTo(from)
                            top.animateTo(settleTarget(id, height, from), spring(stiffness = Spring.StiffnessMediumLow))
                            dragging = null; settling = false
                            val latest = latestCards.map { it.entry.id }
                            if (order.toSet() != latest.toSet()) { order.clear(); order.addAll(latest) }
                        }
                    }
                }
            }
        }
    }) {
        LazyColumn(modifier = modifier, state = listState, contentPadding = PaddingValues(0.dp)) {
            itemsIndexed(order.toList(), key = { _, id -> id }) { index, id ->
                val card = byId[id]
                if (card != null) {
                    val placeholder = id == dragging
                    Box(
                        Modifier
                            .animateItem()
                            .zIndex(-index.toFloat())
                            .semantics { traversalIndex = index.toFloat() }
                            .then(if (placeholder) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier)
                            .cardStackSlot(index, peekPx) { heights[id] = it }
                    ) {
                        Box(Modifier.fillMaxWidth()) { content(card) }
                    }
                }
            }
        }
        dragging?.let { id -> byId[id]?.let { card ->
            Box(Modifier.fillMaxSize().clipToBounds().zIndex(1f)) {
                Box(Modifier.fillMaxWidth().offset { IntOffset(0, (if (settling) top.value else pointerY - grabOffset).roundToInt()) }
                    .pointerInput(card.entry.id) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    }
                    .testTag("stack-drag-preview")) {
                    CompositionLocalProvider(LocalCardCanShare provides false) { content(card) }
                }
            }
        } }
    }
}
