package com.cardfolio.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal val LocalCardScrim = compositionLocalOf { 0f }

/**
 * A full card height of finger travel moves slightly less than one card. The extra
 * distance makes long stacks easier to stop on a chosen card without changing the
 * visual spacing of the stack.
 */
private const val STACK_DRAG_SCALE = 1.35f

/**
 * A vertical wallet stack that browses cards continuously. One card is in the
 * foreground and fully visible; the remaining cards stay stacked behind it and
 * expose one narrow band each. A drag moves the stack by any number of cards,
 * handing the foreground slot to whichever card settles at the top. Tapping an
 * exposed band brings that card to the foreground.
 */
@Composable
fun WalletStack(
    cards: List<DisplayCard>,
    modifier: Modifier = Modifier,
    peekHeight: Dp = 52.dp,
    content: @Composable (DisplayCard) -> Unit
) {
    if (cards.isEmpty()) {
        Box(modifier.fillMaxSize())
        return
    }
    val density = LocalDensity.current
    val peekPx = with(density) { peekHeight.roundToPx() }.toFloat()
    val topInsetPx = with(density) { WalletTopFadeHeight.roundToPx() }.toFloat()
    val topFadeColor = MaterialTheme.colorScheme.background
    val scope = rememberCoroutineScope()
    var position by rememberSaveable { mutableFloatStateOf(0f) }
    var pageHeightPx by remember { mutableFloatStateOf(0f) }
    var viewportHeightPx by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    // Shrink the exposed edges when the stack would otherwise run past the viewport.
    val minPeekPx = with(density) { 28.dp.roundToPx() }.toFloat()
    val fittedPeekPx = if (cards.size > 1 && viewportHeightPx > 0f && pageHeightPx > 0f) {
        ((viewportHeightPx - topInsetPx - pageHeightPx) / (cards.size - 1)).coerceIn(minPeekPx, peekPx)
    } else peekPx

    LaunchedEffect(cards.size) {
        settleJob?.cancel()
        position = position.coerceIn(0f, cards.lastIndex.toFloat()).roundToInt().toFloat()
    }

    val moving = position != position.roundToInt().toFloat()

    Box(
        modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { viewportHeightPx = it.height.toFloat() }
            .walletTopFade(blurEnabled = moving)
            .pointerInput(cards.size, peekPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var total = 0f
                    var startPosition = position
                    var dragging = false
                    var page = pageHeightPx.takeIf { it > 0f } ?: (peekPx * 6f)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        if (!change.pressed) { change.consume(); break }
                        total += change.positionChange().y
                        if (!dragging && abs(total) > viewConfiguration.touchSlop) {
                            dragging = true
                            settleJob?.cancel()
                            startPosition = position
                            page = pageHeightPx.takeIf { it > 0f } ?: (peekPx * 6f)
                        }
                        if (dragging) {
                            change.consume()
                            position = (startPosition - total / (page * STACK_DRAG_SCALE))
                                .coerceIn(0f, cards.lastIndex.toFloat())
                        }
                    }
                    if (dragging) {
                        val target = position.roundToInt()
                            .coerceIn(0, cards.lastIndex).toFloat()
                        settleJob = scope.launch {
                            if (position != target) {
                                Animatable(position).animateTo(target, tween(220)) { position = value }
                            }
                        }
                    }
                }
            }
    ) {
        val page = pageHeightPx.takeIf { it > 0f } ?: (peekPx * 6f)
        val front = floor(position).toInt().coerceIn(0, cards.lastIndex)
        val fraction = (position - front).coerceIn(0f, 1f)
        cards.forEachIndexed { index, card ->
            val y = topInsetPx + when {
                index == front -> -fraction * page
                index > front -> (index - position) * fittedPeekPx
                else -> -page - (front - index) * fittedPeekPx
            }
            val z = when {
                index == front -> 0f
                index > front -> -(index - front).toFloat()
                else -> -(cards.size + 1).toFloat()
            }
            key(card.entry.id) {
                val scrim by animateFloatAsState(
                    targetValue = if (index == front) 0f else 0.42f,
                    animationSpec = tween(durationMillis = 180),
                    label = "stack-scrim-${card.entry.id}",
                )
                Box(
                    Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .offset { IntOffset(0, y.roundToInt()) }
                        .zIndex(z)
                        .then(
                            if (index == front) {
                                Modifier.onSizeChanged {
                                    if (it.height > 0) pageHeightPx = it.height.toFloat()
                                }
                            } else {
                                Modifier
                            }
                        )
                ) {
                    CompositionLocalProvider(LocalCardScrim provides scrim) { content(card) }
                    if (index != front) {
                        Box(
                            Modifier.fillMaxSize().clickable {
                                settleJob?.cancel()
                                val target = index.toFloat()
                                settleJob = scope.launch {
                                    Animatable(position).animateTo(target, tween(220)) { position = value }
                                }
                            }
                        )
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(WalletTopFadeHeight)
                .background(topFadeColor)
                .zIndex(-0.5f)
                .pointerInput(Unit) { detectTapGestures { } }
        )
    }
}
