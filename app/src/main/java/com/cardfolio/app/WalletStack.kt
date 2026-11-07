package com.cardfolio.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WalletStack(cards: List<DisplayCard>, expanded: Boolean, onReorder: (List<String>) -> Unit, modifier: Modifier = Modifier, content: @Composable (DisplayCard) -> Unit) {
    val order = remember { mutableStateListOf<String>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var distance by remember { mutableFloatStateOf(0f) }
    var original by remember { mutableStateOf<List<String>>(emptyList()) }
    val heights = remember { mutableStateMapOf<String, Int>() }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val overlap = with(LocalDensity.current) { 56.dp.toPx() }
    val scope = rememberCoroutineScope()
    val settling = remember { Animatable(0f) }
    var settlingId by remember { mutableStateOf<String?>(null) }
    val latestReorder by rememberUpdatedState(onReorder)
    val latestCards by rememberUpdatedState(cards)
    LaunchedEffect(cards) {
        val ids = cards.map { it.entry.id }
        if (dragging == null && order != ids) { order.clear(); order.addAll(ids) }
    }
    val byId = remember(cards) { cards.associateBy { it.entry.id } }
    LazyColumn(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (expanded) 12.dp else (-56).dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(order.toList(), key = { it }) { id ->
            val card = byId[id]
            if (card != null) {
                Box(Modifier.animateItem(placementSpec = if (dragging == id) null else spring(stiffness = Spring.StiffnessMediumLow)).zIndex(if (dragging == id || settlingId == id) 2f else 0f)
                    .graphicsLayer { translationY = if (dragging == id) distance else if (settlingId == id) settling.value else 0f }
                    .onSizeChanged { heights[id] = it.height }
                    .pointerInput(id, expanded) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { original = order.toList(); dragging = id; distance = 0f; settlingId = null; settleJob?.cancel() },
                            onDragCancel = { order.clear(); order.addAll(latestCards.map { it.entry.id }); dragging = null; distance = 0f },
                            onDragEnd = {
                                val delta = distance
                                dragging = null; distance = 0f; settlingId = id
                                val final = order.toList()
                                if (final.toSet() != latestCards.map { it.entry.id }.toSet()) {
                                    order.clear(); order.addAll(latestCards.map { it.entry.id })
                                } else if (final != original) latestReorder(final)
                                settleJob?.cancel()
                                settleJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { settling.snapTo(delta); settling.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)); if (settlingId == id) settlingId = null }
                            }
                        ) { change, amount ->
                            change.consume(); distance += amount.y
                            var index = order.indexOf(id)
                            val direction = if (distance > 0f) 1 else -1
                            while (index >= 0 && distance * direction > 0f) {
                                val next = index + direction
                                if (next !in order.indices) break
                                val height = heights[if (next > index) order[next] else id] ?: break
                                val step = (height + if (expanded) 12.dp.toPx() else -overlap).coerceAtLeast(1f)
                                if (abs(distance) <= step / 2f) break
                                order.add(next, order.removeAt(index))
                                distance += if (next > index) -step else step
                                index = next
                            }
                        }
                    }) { content(card) }
            }
        }
    }
}
