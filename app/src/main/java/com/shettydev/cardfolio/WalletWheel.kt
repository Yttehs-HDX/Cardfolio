package com.shettydev.cardfolio

import android.provider.Settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

private data class WheelCard(
    val index: Int,
    val card: DisplayCard,
    val point: WheelMath.Point,
    val distance: Float,
)

/** A right-centered card fan. The first card stays at the inner edge and later cards fan upward. */
@Composable
fun WalletWheel(
    cards: List<DisplayCard>,
    modifier: Modifier = Modifier,
    content: @Composable (DisplayCard) -> Unit,
) {
    if (cards.isEmpty()) {
        Box(modifier.fillMaxSize())
        return
    }
    val scope = rememberCoroutineScope()
    var centerIndex by rememberSaveable { mutableIntStateOf(0) }
    var position by remember { mutableFloatStateOf(centerIndex.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val latestCards by rememberUpdatedState(cards)
    val lastIndex = cards.lastIndex
    val activeIndex by remember(cards) {
        derivedStateOf { position.roundToInt().coerceIn(0, lastIndex) }
    }
    val spacingPx = with(LocalDensity.current) { 56.dp.toPx() }
    val dragScale = with(LocalDensity.current) { 56.dp.toPx() }
    val motionScale = Settings.Global.getFloat(LocalContext.current.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    val duration = if (motionScale == 0f) 0 else 220

    fun settle(target: Int) {
        val destination = target.coerceIn(0, cards.lastIndex)
        settleJob?.cancel()
        centerIndex = destination
        settleJob = scope.launch {
            if (duration == 0) {
                position = destination.toFloat()
            } else {
                val animation = Animatable(position)
                animation.animateTo(destination.toFloat(), tween(duration, easing = FastOutSlowInEasing)) {
                    position = value
                }
            }
        }
    }

    LaunchedEffect(cards.map { it.entry.id }) {
        if (dragging) return@LaunchedEffect
        val destination = cards.indexOfFirst { it.entry.id == latestCards.getOrNull(centerIndex)?.entry?.id }
            .takeIf { it >= 0 } ?: centerIndex.coerceIn(0, cards.lastIndex)
        centerIndex = destination
        position = destination.toFloat()
        settleJob?.cancel()
    }

    BoxWithConstraints(
        modifier.fillMaxSize().clipToBounds().walletTopFade(blurEnabled = false),
        contentAlignment = Alignment.Center,
    ) {
        val viewportWidthPx = constraints.maxWidth.toFloat()
        val viewportHeightPx = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        val horizontalPaddingPx = with(density) { 16.dp.toPx() }
        val topPaddingPx = with(density) { 24.dp.toPx() }
        val bottomPaddingPx = with(density) { 16.dp.toPx() }
        val fan = WheelMath.fit(
            width = viewportWidthPx,
            height = viewportHeightPx,
            cardWidth = viewportWidthPx,
            cardHeight = viewportWidthPx / BankCardAspectRatio,
            horizontalPadding = horizontalPaddingPx,
            topPadding = topPaddingPx,
            bottomPadding = bottomPaddingPx,
            step = spacingPx,
        )
        val cardWidthPx = viewportWidthPx * fan.widthFraction
        val cardHeightPx = cardWidthPx / BankCardAspectRatio
        val stateText = stringResource(R.string.layout_wheel_state, activeIndex + 1, cards.size)
        val wheelDescription = stringResource(R.string.layout_wheel_description)
        val nextLabel = stringResource(R.string.layout_wheel_next)
        val previousLabel = stringResource(R.string.layout_wheel_previous)
        val visibleCards = cards.mapIndexedNotNull { index, card ->
            val distance = ((index - position + cards.size) % cards.size).toFloat()
            if (distance > WheelMath.MAX_VISIBLE_CARDS - 0.5f) {
                null
            } else {
                val point = WheelMath.position(
                    distance = distance,
                    width = viewportWidthPx,
                    height = fan.viewportHeight,
                    cardWidth = cardWidthPx,
                    cardHeight = cardHeightPx,
                    step = spacingPx,
                    centerX = fan.centerX,
                    centerY = fan.centerY,
                )
                WheelCard(index, card, point, distance)
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(with(density) { (fan.viewportHeight / density.density).dp })
                .pointerInput(cards.map { it.entry.id }, spacingPx, dragScale, fan.widthFraction) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var total = 0f
                        var moved = false
                        var startPosition = position
                        var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                up = change
                                break
                            }
                            if (change.isConsumed) break
                            total += change.positionChange().y
                            if (!moved && abs(total) > viewConfiguration.touchSlop) {
                                moved = true
                                dragging = true
                                startPosition = position
                                settleJob?.cancel()
                            }
                            if (moved) {
                                change.consume()
                                position = (startPosition - total / dragScale).coerceIn(0f, lastIndex.toFloat())
                            }
                        }
                        if (moved) {
                            dragging = false
                            settle(position.roundToInt())
                        } else {
                            val tap = up?.position ?: down.position
                            val hit = visibleCards.sortedByDescending { it.distance }.firstOrNull { (_, _, point, _) ->
                                val angle = Math.toRadians(point.rotation.toDouble())
                                val pivotX = viewportWidthPx / 2f
                                val pivotY = fan.viewportHeight / 2f
                                val dx = tap.x - pivotX
                                val dy = tap.y - pivotY
                                val localX = dx * cos(angle) - dy * sin(angle) + pivotX - point.x
                                val localY = dx * sin(angle) + dy * cos(angle) + pivotY - point.y
                                localX in 0f..cardWidthPx && localY in 0f..cardHeightPx
                            }
                            if (hit != null && hit.index != activeIndex) {
                                up?.consume()
                                settle(hit.index)
                            }
                        }
                    }
                }
                .semantics {
                    collectionInfo = CollectionInfo(cards.size, 1)
                    verticalScrollAxisRange = ScrollAxisRange(
                        value = { position.coerceIn(0f, lastIndex.toFloat()) },
                        maxValue = { lastIndex.toFloat() },
                        reverseScrolling = false,
                    )
                    scrollBy { _, y ->
                        settle((position - y / spacingPx).roundToInt())
                        true
                    }
                    stateDescription = stateText
                    contentDescription = wheelDescription
                    customActions = listOf(
                        CustomAccessibilityAction(nextLabel) { settle(activeIndex + 1); true },
                        CustomAccessibilityAction(previousLabel) { settle(activeIndex - 1); true },
                    )
                },
        ) {
            visibleCards.forEach { (index, card, point, distance) ->
                key(card.entry.id) {
                    val depth = distance.coerceAtLeast(0f)
                    val corner = with(density) { card.face.corner.dp }
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .widthIn(max = 520.dp)
                            .fillMaxWidth(fan.widthFraction)
                            .graphicsLayer {
                                translationX = point.x
                                translationY = point.y
                                rotationZ = point.rotation
                                alpha = (1f - depth * 0.05f).coerceAtLeast(0f)
                                shadowElevation = (8f - depth).coerceAtLeast(0f) * density.density
                                shape = RoundedCornerShape(corner)
                                clip = true
                            }
                            .zIndex(-depth),
                    ) {
                        CompositionLocalProvider(LocalCardElevation provides 0.dp) {
                            content(card)
                        }
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .clearAndSetSemantics {
                        liveRegion = LiveRegionMode.Polite
                    },
            )
        }
    }
}

internal object WheelMath {
    const val MAX_VISIBLE_CARDS = 7f
    private const val MIN_CARD_FRACTION = 0.58f
    private const val MIN_CENTER_Y_FRACTION = 0.62f

    data class Fit(
        val widthFraction: Float,
        val centerX: Float,
        val centerY: Float,
        val viewportHeight: Float,
    )

    data class Point(val x: Float, val y: Float, val rotation: Float)

    fun fit(
        width: Float,
        height: Float,
        cardWidth: Float,
        cardHeight: Float,
        horizontalPadding: Float,
        topPadding: Float,
        bottomPadding: Float,
        step: Float,
    ): Fit {
        if (width <= 0f || height <= 0f || cardWidth <= 0f || cardHeight <= 0f) {
            return Fit(1f, 0f, 0f, 0f)
        }
        val availableWidth = (width - horizontalPadding * 2f).coerceAtLeast(1f)
        val availableHeight = (height - topPadding - bottomPadding).coerceAtLeast(1f)
        var low = MIN_CARD_FRACTION
        var high = 1f
        repeat(12) {
            val fraction = (low + high) / 2f
            val fittedWidth = cardWidth * fraction
            val radius = wheelRadius(fittedWidth, cardHeight * fraction, step)
            val fittedHeight = radius + cardHeight * fraction / 2f + topPadding + bottomPadding
            if (fittedHeight <= availableHeight && fittedWidth <= availableWidth) {
                low = fraction
            } else {
                high = fraction
            }
        }
        val fraction = low.coerceAtMost(availableWidth / cardWidth).coerceAtMost(
            availableHeight / (cardHeight / 2f + step * (MAX_VISIBLE_CARDS - 1f) + step / 2f)
        )
        val fittedWidth = cardWidth * fraction
        val fittedHeight = cardHeight * fraction
        val centerX = width - horizontalPadding - fittedWidth / 2f
        val centerY = minOf(
            topPadding + availableHeight * MIN_CENTER_Y_FRACTION,
            height - bottomPadding - fittedHeight / 2f,
        )
        return Fit(fraction, centerX, centerY, height)
    }

    fun position(
        distance: Float,
        width: Float,
        height: Float,
        cardWidth: Float,
        cardHeight: Float,
        step: Float,
        centerX: Float,
        centerY: Float,
    ): Point {
        val angle = (distance.coerceIn(-0.5f, MAX_VISIBLE_CARDS - 0.5f) / (MAX_VISIBLE_CARDS - 1f)) * 90f
        val radians = Math.toRadians(angle.toDouble())
        val sin = kotlin.math.sin(radians).toFloat()
        val cos = kotlin.math.cos(radians).toFloat()
        val radius = wheelRadius(cardWidth, cardHeight, step)
        val x = centerX - (1f - cos) * radius - cardWidth / 2f
        val y = centerY - sin * radius - cardHeight / 2f
        return Point(
            x.coerceIn(0f, (width - cardWidth).coerceAtLeast(0f)),
            y.coerceIn(0f, (height - cardHeight).coerceAtLeast(0f)),
            -angle,
        )
    }

    private fun wheelRadius(cardWidth: Float, cardHeight: Float, step: Float): Float =
        maxOf(cardWidth / 2f + step * (MAX_VISIBLE_CARDS - 1f), cardHeight + step / 2f)
}
