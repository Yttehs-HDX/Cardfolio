package com.shettydev.cardfolio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal val LocalCardElevation = compositionLocalOf { 4.dp }

@Composable
fun WalletCarousel(cards: List<DisplayCard>, modifier: Modifier = Modifier, content: @Composable (DisplayCard) -> Unit) {
    if (cards.isEmpty()) {
        Box(modifier.fillMaxWidth())
        return
    }
    val scope = rememberCoroutineScope()
    var centeredId by rememberSaveable { mutableStateOf<String?>(cards.first().entry.id) }
    val restoredIndex = remember { cards.indexOfFirst { it.entry.id == centeredId }.coerceAtLeast(0) }
    var offset by remember { mutableFloatStateOf(restoredIndex.toFloat()) }
    var phase by remember { mutableStateOf(CarouselPhase.Idle) }
    val pendingTarget = remember { mutableStateOf<Int?>(null) }
    var snapJob by remember { mutableStateOf<Job?>(null) }
    val latestCards by rememberUpdatedState(cards)

    fun settle(target: Int, velocityCards: Float, boundary: Boolean) {
        val available = latestCards
        if (available.isEmpty()) return
        val destination = target.coerceIn(0, available.lastIndex)
        val destinationId = available[destination].entry.id
        snapJob?.cancel()
        centeredId = destinationId
        pendingTarget.value = destination
        phase = CarouselPhase.Snapping
        val spec = if (boundary) spring<Float>(dampingRatio = 0.90f, stiffness = 500f)
            else tween<Float>(durationMillis = 240, easing = FastOutSlowInEasing)
        val initialVelocity = if (boundary) velocityCards.coerceIn(-2f, 2f) else 0f
        snapJob = scope.launch {
            val animation = Animatable(offset)
            animation.animateTo(destination.toFloat(), spec, initialVelocity = initialVelocity) { offset = value }
            phase = CarouselPhase.Idle
            centeredId = destinationId
        }
    }

    LaunchedEffect(cards.map { it.entry.id }) {
        if (phase == CarouselPhase.Dragging || phase == CarouselPhase.BoundaryResistance) return@LaunchedEffect
        val ids = latestCards.map { it.entry.id }
        if (ids.isEmpty()) return@LaunchedEffect
        val target = centeredId?.let { ids.indexOf(it) }?.takeIf { it >= 0 }
            ?: offset.roundToInt().coerceIn(ids.indices)
        offset = target.toFloat()
        phase = CarouselPhase.Idle
        centeredId = ids[target]
    }

    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val spacingPx = with(LocalDensity.current) {
            (maxWidth * CarouselMath.CARD_SPACING_FRACTION).toPx()
        }
        val indicatorStepPx = with(LocalDensity.current) {
            CarouselMath.INDICATOR_STEP_DP.dp.toPx()
        }
        val lastIndex = cards.lastIndex
        val activeIndex by remember(cards) {
            derivedStateOf { offset.roundToInt().coerceIn(0, cards.lastIndex) }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.fillMaxWidth()
                .pointerInput(spacingPx) {
                    if (spacingPx <= 0f) return@pointerInput
                    val slopPx = 8.dp.toPx()
                    val maxResistancePx = CarouselMath.MAX_BOUNDARY_DP.dp.toPx()
                    val densityScale = density
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val resume = if (phase == CarouselPhase.Snapping && latestCards.isNotEmpty()) {
                            pendingTarget.value?.coerceIn(0, latestCards.lastIndex)
                        } else null
                        snapJob?.cancel()
                        snapJob = null
                        phase = CarouselPhase.Idle
                        val tracker = VelocityTracker()
                        tracker.addPointerInputChange(down)
                        var dragged = false
                        var released = false
                        var dragStartOffset = offset
                        var currentOffset = dragStartOffset
                        var dragDx = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            tracker.addPointerInputChange(change)
                            if (!change.pressed) { released = true; break }
                            val dx = change.positionChange().x
                            if (!dragged) {
                                dragDx += dx
                                if (abs(dragDx) > slopPx) {
                                    dragged = true
                                    dragStartOffset = offset
                                    currentOffset = dragStartOffset
                                    dragDx = 0f
                                    phase = CarouselPhase.Dragging
                                    change.consume()
                                }
                            } else {
                                dragDx += dx
                                val raw = dragStartOffset - dragDx / spacingPx
                                val rawLast = latestCards.lastIndex.toFloat()
                                val anchor = dragStartOffset.roundToInt().coerceIn(0, latestCards.lastIndex)
                                val lower = max(0, anchor - 1).toFloat()
                                val upper = min(latestCards.lastIndex, anchor + 1).toFloat()
                                val limited = when {
                                    raw < 0f -> raw
                                    raw > rawLast -> raw
                                    else -> raw.coerceIn(lower, upper)
                                }
                                val overflowPx = when {
                                    limited < 0f -> -limited * spacingPx
                                    limited > rawLast -> (limited - rawLast) * spacingPx
                                    else -> 0f
                                }
                                currentOffset = when {
                                    limited < 0f -> -CarouselMath.resistedOverscroll(overflowPx, maxResistancePx) / spacingPx
                                    limited > rawLast -> rawLast + CarouselMath.resistedOverscroll(overflowPx, maxResistancePx) / spacingPx
                                    else -> limited
                                }
                                phase = if (overflowPx > 0f) CarouselPhase.BoundaryResistance else CarouselPhase.Dragging
                                offset = currentOffset
                                change.consume()
                            }
                        }
                        val last = latestCards.lastIndex
                        if (last < 0) return@awaitEachGesture
                        val finishedDrag = released && dragged
                        if (!released && !dragged && resume == null) return@awaitEachGesture
                        val velocityCards = if (finishedDrag) -tracker.calculateVelocity().x / spacingPx else 0f
                        val releaseOffset = if (dragged) currentOffset else dragStartOffset
                        val target = CarouselMath.snapTarget(
                            offset = releaseOffset,
                            dragStartOffset = dragStartOffset,
                            velocityCards = velocityCards,
                            spacingPx = spacingPx,
                            density = densityScale,
                            lastIndex = last,
                            dragged = finishedDrag,
                            resumeTarget = resume
                        )
                        val boundary = releaseOffset < 0f || releaseOffset > last.toFloat() ||
                            (releaseOffset <= 0f && velocityCards < 0f) ||
                            (releaseOffset >= last.toFloat() && velocityCards > 0f)
                        settle(target, velocityCards, boundary)
                    }
                }
                .semantics {
                    horizontalScrollAxisRange = ScrollAxisRange(
                        value = { offset.coerceIn(0f, lastIndex.toFloat()) },
                        maxValue = { lastIndex.toFloat() },
                        reverseScrolling = false
                    )
                    scrollBy { x, _ ->
                        if (spacingPx > 0f && lastIndex >= 0) {
                            val target = (offset + x / spacingPx).coerceIn(0f, lastIndex.toFloat())
                            offset = target
                            latestCards.getOrNull(target.roundToInt())?.let { centeredId = it.entry.id }
                            true
                        } else false
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            for (index in cards.indices) {
                val card = cards[index]
                key(card.entry.id) {
                    val shape = remember(card.face.corner) { RoundedCornerShape(card.face.corner.dp) }
                    Box(
                        Modifier.fillMaxWidth(CarouselMath.CARD_WIDTH_FRACTION)
                            .zIndex(-abs(index - offset))
                            .graphicsLayer {
                                val distance = index - offset
                                val visual = CarouselMath.visual(distance)
                                translationX = distance * spacingPx
                                scaleX = visual.scale
                                scaleY = visual.scale
                                alpha = visual.alpha
                                shadowElevation = visual.elevationDp * density
                                this.shape = shape
                                clip = true
                            }
                    ) {
                        CompositionLocalProvider(LocalCardElevation provides 0.dp) { content(card) }
                    }
                }
            }
            }
            Spacer(Modifier.height(6.dp))
            CarouselIndicator(
                count = cards.size,
                active = activeIndex,
                modifier = Modifier.pointerInput(indicatorStepPx) {
                    if (indicatorStepPx <= 0f) return@pointerInput
                    val slopPx = 8.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val tracker = VelocityTracker()
                        tracker.addPointerInputChange(down)
                        var dragged = false
                        var dragStartOffset = offset
                        var totalDx = 0f
                        var currentOffset = offset
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            tracker.addPointerInputChange(change)
                            if (!change.pressed) break
                            val dx = change.positionChange().x
                            if (!dragged) {
                                totalDx += dx
                                if (abs(totalDx) > slopPx) {
                                    dragged = true
                                    dragStartOffset = offset
                                    currentOffset = dragStartOffset
                                    totalDx = 0f
                                    snapJob?.cancel()
                                    snapJob = null
                                    pendingTarget.value = null
                                    phase = CarouselPhase.Dragging
                                    change.consume()
                                }
                            } else {
                                totalDx += dx
                                val last = latestCards.lastIndex
                                currentOffset = CarouselMath.indicatorScrubOffset(
                                    dragStartOffset, totalDx, indicatorStepPx, last
                                )
                                offset = currentOffset
                                latestCards.getOrNull(currentOffset.roundToInt().coerceIn(0, last))?.let {
                                    centeredId = it.entry.id
                                }
                                change.consume()
                            }
                        }
                        if (!dragged) return@awaitEachGesture
                        val last = latestCards.lastIndex
                        if (last <= 0) return@awaitEachGesture
                        val velocityCards = -tracker.calculateVelocity().x / indicatorStepPx
                        val target = CarouselMath.indicatorSnapTarget(currentOffset, velocityCards, last)
                        val boundary = currentOffset <= 0f || currentOffset >= last.toFloat()
                        settle(target, velocityCards, boundary)
                    }
                }
            )
        }
    }
}

@Composable
private fun CarouselIndicator(count: Int, active: Int, modifier: Modifier = Modifier) {
    if (count <= 1) return
    // Keep the dot row bounded: phone-style home screens show a sliding window of dots
    // rather than a growing strip or a page counter.
    val window = CarouselMath.indicatorWindow(count, active)
    val description = stringResource(CardfolioResources.string.carousel_page_status, active + 1, count)
    Box(modifier = modifier.testTag("carousel-indicator"), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clearAndSetSemantics { contentDescription = description },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            window.forEach { index ->
                val width by animateDpAsState(if (index == active) 18.dp else 6.dp, label = "dot-$index")
                Box(
                    Modifier
                        .height(6.dp)
                        .width(width)
                        .clip(CircleShape)
                        .background(
                            if (index == active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                        )
                )
            }
        }
    }
}
