package com.shettydev.cardfolio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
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

/**
 * Finger travel per card. Values below 1 make Stack paging more sensitive; the visual
 * spacing of the stack is unchanged, only the distance needed to advance a card.
 */
internal const val STACK_DRAG_SCALE = 0.75f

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
    val cardHeights = remember { mutableStateMapOf<String, Float>() }
    // Keep the measured geometry across the detail page so returning with the top-bar back
    // button does not lay the stack out with a placeholder page height for one frame.
    var pageHeightPx by rememberSaveable { mutableFloatStateOf(0f) }
    var viewportHeightPx by rememberSaveable { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    val measuredPage = cardHeights.values.maxOrNull() ?: 0f
    LaunchedEffect(measuredPage) {
        if (measuredPage > 0f && pageHeightPx != measuredPage) pageHeightPx = measuredPage
    }
    // Shrink the exposed edges when the stack would otherwise run past the viewport.
    val minPeekPx = with(density) { 28.dp.roundToPx() }.toFloat()
    val fittedPeekPx = if (cards.size > 1 && viewportHeightPx > 0f && pageHeightPx > 0f) {
        ((viewportHeightPx - topInsetPx - pageHeightPx) / (cards.size - 1)).coerceIn(minPeekPx, peekPx)
    } else peekPx

    LaunchedEffect(cards.size) {
        settleJob?.cancel()
        position = position.coerceIn(0f, cards.lastIndex.toFloat()).roundToInt().toFloat()
    }

    Box(
        modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { viewportHeightPx = it.height.toFloat() }
            .walletTopFade(blurEnabled = false)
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
        val front by remember(cards) {
            derivedStateOf { floor(position).toInt().coerceIn(0, cards.lastIndex) }
        }
        cards.forEachIndexed { index, card ->
            val z = when {
                index == front -> 0f
                index > front -> -(index - front).toFloat()
                else -> -(cards.size + 1).toFloat()
            }
            key(card.entry.id) {
                Box(
                    Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .offset {
                            val p = position
                            val f = floor(p).toInt().coerceIn(0, cards.lastIndex)
                            val fraction = (p - f).coerceIn(0f, 1f)
                            val page = pageHeightPx.takeIf { it > 0f } ?: (peekPx * 6f)
                            val y = topInsetPx + when {
                                index == f -> -fraction * page
                                index > f -> (index - p) * fittedPeekPx
                                else -> -page - (f - index) * fittedPeekPx
                            }
                            IntOffset(0, y.roundToInt())
                        }
                        .zIndex(z)
                        .onSizeChanged {
                            if (it.height > 0) cardHeights[card.entry.id] = it.height.toFloat()
                        }
                ) {
                    content(card)
                    if (index != front) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(with(density) { fittedPeekPx.toDp() })
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    settleJob?.cancel()
                                    val target = index.toFloat()
                                    val duration = (200 + 55 * abs(target - position)).toInt().coerceAtMost(620)
                                    settleJob = scope.launch {
                                        Animatable(position).animateTo(target, tween(duration)) { position = value }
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
