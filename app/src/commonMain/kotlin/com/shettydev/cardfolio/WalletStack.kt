package com.shettydev.cardfolio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A vertical wallet stack that browses cards continuously. One card is in the
 * foreground at the bottom of the stack and fully visible; the remaining cards
 * stay stacked above it and expose one narrow top band each. Dragging down pulls
 * the foreground card out by any number of cards, handing the slot to whichever
 * card settles at the bottom. Tapping an exposed top band springs that card to
 * the foreground.
 *
 * Every card's translation, opacity and elevation are a pure function of its
 * distance from [position], so drags, flicks, taps and reversals all bend the
 * same shape and are rendered in the draw phase via [graphicsLayer]. Cards keep
 * their full width at every depth, so only the exposed top header identifies
 * the cards behind the foreground.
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
    val minPeekPx = with(density) { 28.dp.roundToPx() }.toFloat()
    val topInsetPx = with(density) { WalletTopFadeHeight.roundToPx() }.toFloat()
    val topFadeColor = MaterialTheme.colorScheme.background
    val scope = rememberCoroutineScope()
    var position by rememberSaveable { mutableFloatStateOf(0f) }
    val cardHeights = remember { mutableStateMapOf<String, Float>() }
    // Keep the measured geometry across the detail page so returning with the top-bar back
    // button does not lay the stack out with a placeholder page height for one frame.
    var pageHeightPx by rememberSaveable { mutableFloatStateOf(0f) }
    var viewportHeightPx by rememberSaveable { mutableFloatStateOf(0f) }
    // How far the pile is scrolled away from the position that keeps the foreground card
    // fully visible at the bottom. 0 shows the foreground card; larger values reveal cards above.
    var scrollAwayPx by rememberSaveable { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    val measuredPage = cardHeights.values.maxOrNull() ?: 0f
    LaunchedEffect(measuredPage) {
        if (measuredPage > 0f && pageHeightPx != measuredPage) pageHeightPx = measuredPage
    }
    // Shrink the exposed edges when the stack would otherwise run past the viewport.
    val fittedPeekPx = StackMath.fittedPeekPx(
        viewportHeightPx = viewportHeightPx,
        topInsetPx = topInsetPx,
        pageHeightPx = pageHeightPx,
        cardCount = cards.size,
        peekPx = peekPx,
        minPeekPx = minPeekPx,
    )

    LaunchedEffect(cards.size) {
        settleJob?.cancel()
        position = position.coerceIn(0f, cards.lastIndex.toFloat()).roundToInt().toFloat()
        scrollAwayPx = 0f
    }

    fun settleTo(target: Float, initialVelocity: Float = 0f) {
        settleJob?.cancel()
        settleJob = scope.launch {
            val motionScale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
            if (motionScale == 0f) {
                position = target
                scrollAwayPx = 0f
                return@launch
            }
            coroutineScope {
                launch {
                    Animatable(position).animateTo(
                        targetValue = target,
                        animationSpec = spring(
                            dampingRatio = StackMath.SNAP_DAMPING,
                            stiffness = StackMath.SNAP_STIFFNESS,
                        ),
                        initialVelocity = initialVelocity.coerceIn(
                            -StackMath.MAX_SETTLE_VELOCITY,
                            StackMath.MAX_SETTLE_VELOCITY,
                        ),
                    ) { position = value }
                }
                if (scrollAwayPx != 0f) {
                    launch {
                        Animatable(scrollAwayPx).animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 1f, stiffness = StackMath.SNAP_STIFFNESS),
                        ) { scrollAwayPx = value.coerceAtLeast(0f) }
                    }
                }
            }
        }
    }

    fun settleScroll(target: Float, velocity: Float, limit: Float) {
        settleJob?.cancel()
        settleJob = scope.launch {
            val destination = target.coerceIn(0f, limit)
            val motionScale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
            if (motionScale == 0f) {
                scrollAwayPx = destination
                return@launch
            }
            Animatable(scrollAwayPx).animateTo(
                targetValue = destination,
                animationSpec = spring(dampingRatio = 1f, stiffness = StackMath.SNAP_STIFFNESS),
                initialVelocity = velocity,
            ) { scrollAwayPx = value.coerceIn(0f, limit) }
        }
    }

    Box(
        modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { viewportHeightPx = it.height.toFloat() }
            .walletTopFade(blurEnabled = false)
            .pointerInput(cards.size, peekPx, fittedPeekPx, pageHeightPx, viewportHeightPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downY = down.position.y
                    val tracker = VelocityTracker()
                    tracker.addPointerInputChange(down)
                    var total = 0f
                    var startPosition = position
                    var startScrollAway = scrollAwayPx
                    var scrollLimit = 0f
                    var mode = 0 // 0 undecided, 1 paging, 2 scrolling
                    var page = pageHeightPx.takeIf { it > 0f } ?: (peekPx * 6f)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        tracker.addPointerInputChange(change)
                        if (change.isConsumed) break
                        if (!change.pressed) { change.consume(); break }
                        total += change.positionChange().y
                        if (mode == 0 && abs(total) > viewConfiguration.touchSlop) {
                            settleJob?.cancel()
                            startPosition = position
                            page = pageHeightPx.takeIf { it > 0f } ?: (peekPx * 6f)
                            val follow = StackMath.followScroll(
                                position = position,
                                lastIndex = cards.lastIndex,
                                topInsetPx = topInsetPx,
                                peekPx = fittedPeekPx,
                                pagePx = page,
                                viewportHeightPx = viewportHeightPx,
                            )
                            val scroll = (follow - scrollAwayPx).coerceIn(0f, follow)
                            val frontTop = topInsetPx + (cards.lastIndex - position) * fittedPeekPx - scroll
                            // When the pile overflows, dragging a visible band scrolls the pile;
                            // dragging the foreground card itself keeps paging through cards.
                            val onForeground = scrollAwayPx <= 0.5f && downY >= frontTop
                            mode = if (follow > 0.5f && !onForeground) 2 else 1
                            startScrollAway = scrollAwayPx
                            scrollLimit = follow
                        }
                        if (mode == 1) {
                            change.consume()
                            position = (startPosition + total / (page * StackMath.DRAG_SCALE))
                                .coerceIn(0f, cards.lastIndex.toFloat())
                        } else if (mode == 2) {
                            change.consume()
                            scrollAwayPx = (startScrollAway + total).coerceIn(0f, scrollLimit)
                        }
                    }
                    when (mode) {
                        1 -> {
                            val velocityCards = tracker.calculateVelocity().y / (page * StackMath.DRAG_SCALE)
                            val target = StackMath.snapTarget(
                                position = position,
                                anchor = startPosition.roundToInt(),
                                velocityCards = velocityCards,
                                lastIndex = cards.lastIndex,
                            )
                            settleTo(target.toFloat(), velocityCards)
                        }
                        2 -> {
                            val velocity = tracker.calculateVelocity().y
                            val target = (scrollAwayPx + velocity * 0.18f).coerceIn(0f, scrollLimit)
                            settleScroll(target, velocity, scrollLimit)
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
                val shape = remember(card.face.corner) { RoundedCornerShape(card.face.corner.dp) }
                Box(
                    Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .zIndex(z)
                        .graphicsLayer {
                            val pagePx = pageHeightPx.takeIf { it > 0f } ?: (peekPx * 6f)
                            val visual = StackMath.visual(
                                distance = index - position,
                                pagePx = pagePx,
                                peekPx = fittedPeekPx,
                            )
                            // The pile is top-anchored: each card's expanded slot moves up one
                            // band per card passed, while the bands above stay fixed in place.
                            val frontTopPx = topInsetPx + (cards.lastIndex - position) * fittedPeekPx
                            val follow = StackMath.followScroll(
                                position = position,
                                lastIndex = cards.lastIndex,
                                topInsetPx = topInsetPx,
                                peekPx = fittedPeekPx,
                                pagePx = pagePx,
                                viewportHeightPx = viewportHeightPx,
                            )
                            val scroll = (follow - scrollAwayPx).coerceIn(0f, follow)
                            translationY = frontTopPx + visual.translationY - scroll
                            this.alpha = visual.alpha
                            shadowElevation = visual.elevationDp.dp.toPx()
                            this.shape = shape
                            clip = true
                        }
                        .onSizeChanged {
                            if (it.height > 0) cardHeights[card.entry.id] = it.height.toFloat()
                        }
                ) {
                    CompositionLocalProvider(LocalCardElevation provides 0.dp) { content(card) }
                    if (index != front) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(with(density) { fittedPeekPx.toDp() })
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { settleTo(index.toFloat()) }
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
