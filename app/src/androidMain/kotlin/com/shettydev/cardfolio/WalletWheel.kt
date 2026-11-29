package com.shettydev.cardfolio

import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val CARD_WIDTH_RATIO = 0.92f

/** A dense radial card fan whose right-edge midpoints share an inset right-middle pivot. */
@Composable
fun WalletWheel(
    cards: List<DisplayCard>,
    modifier: Modifier = Modifier,
    onOpen: (DisplayCard) -> Unit,
    content: @Composable (DisplayCard) -> Unit,
) {
    if (cards.isEmpty()) {
        Box(modifier.fillMaxSize())
        return
    }
    if (cards.size < WheelMath.MIN_CARDS) {
        WalletCarousel(cards, modifier) { card ->
            Box(Modifier.fillMaxWidth().clickable { onOpen(card) }) { content(card) }
        }
        return
    }
    val scope = rememberCoroutineScope()
    // A positive default asks the window for 90 Hz while the Wheel is composed and restores the
    // previous hint on dispose; -PcardfolioWheelFrameRateCap=0 opts out at build time.
    val activity = LocalActivity.current
    DisposableEffect(activity, BuildConfig.WHEEL_FRAME_RATE_CAP) {
        val window = activity?.window
        val cap = BuildConfig.WHEEL_FRAME_RATE_CAP
        if (window == null || cap <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onDispose { }
        } else {
            val previous = window.attributes.preferredRefreshRate
            window.setAttributes(window.attributes.apply { preferredRefreshRate = cap.toFloat() })
            onDispose {
                window.setAttributes(window.attributes.apply { preferredRefreshRate = previous })
            }
        }
    }
    var centerIndex by rememberSaveable { mutableIntStateOf(0) }
    var position by remember { mutableFloatStateOf(centerIndex.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val latestCards by rememberUpdatedState(cards)
    val lastIndex = cards.lastIndex
    val activeIndex by remember(cards) {
        derivedStateOf { ((position.roundToInt() % cards.size) + cards.size) % cards.size }
    }
    val orderPosition by remember { derivedStateOf { WheelMath.orderSample(position) } }
    val density = LocalDensity.current
    val dragScale = with(density) { 56.dp.toPx() }
    val motionScale = Settings.Global.getFloat(LocalContext.current.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    val duration = if (motionScale == 0f) 0 else 220

    fun settle(target: Int) {
        val destination = ((target % cards.size) + cards.size) % cards.size
        val delta = WheelMath.signedDistance(destination, position, cards.size)
        settleJob?.cancel()
        centerIndex = destination
        settleJob = scope.launch {
            if (duration == 0) {
                position += delta
            } else {
                val animation = Animatable(position)
                animation.animateTo(position + delta, tween(duration, easing = FastOutSlowInEasing)) {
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
        modifier.fillMaxSize().clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val viewportWidthPx = constraints.maxWidth.toFloat()
        val viewportHeightPx = constraints.maxHeight.toFloat()
        val verticalInset = minOf(with(density) { 4.dp.toPx() }, viewportHeightPx / 2f)
        val availableHalfHeight = viewportHeightPx / 2f - verticalInset
        // A far corner can become vertical at any point during a drag.
        val reachPerWidth = hypot(1f, 0.5f / BankCardAspectRatio)
        val cardWidth = minOf(viewportWidthPx * CARD_WIDTH_RATIO, availableHalfHeight / reachPerWidth)
        val clearance = minOf(viewportHeightPx / 2f, cardWidth * reachPerWidth + verticalInset)
        val pivotX = viewportWidthPx - with(density) { 16.dp.toPx() }
        val pivotY = (viewportHeightPx * 0.44f).coerceIn(clearance, viewportHeightPx - clearance)
        val latestPivot by rememberUpdatedState(Offset(pivotX, pivotY))
        val fan = remember(cards.size, orderPosition, cardWidth) { WheelMath.fan(cards.size, orderPosition, cardWidth) }
        val latestCardWidth by rememberUpdatedState(cardWidth)
        val latestActiveIndex by rememberUpdatedState(activeIndex)
        val latestOnOpen by rememberUpdatedState(onOpen)
        val openLabel = stringResource(R.string.accessibility_open_card)
        val stateText = stringResource(R.string.layout_wheel_state, activeIndex + 1, cards.size)
        val wheelDescription = stringResource(R.string.layout_wheel_description)
        val nextLabel = stringResource(R.string.layout_wheel_next)
        val previousLabel = stringResource(R.string.layout_wheel_previous)

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(cards.map { it.entry.id }, dragScale) {
                    fun hitAt(point: Offset): WheelMath.Blade? {
                        val (hitPivotX, hitPivotY) = latestPivot
                        val hitWidth = latestCardWidth
                        val hitHalfHeight = hitWidth / BankCardAspectRatio / 2f
                        return WheelMath.fan(latestCards.size, position, hitWidth).blades.firstOrNull { blade ->
                            if (!blade.interactive || blade.alpha <= 0f) return@firstOrNull false
                            val radians = Math.toRadians(blade.angle.toDouble())
                            val dx = point.x - hitPivotX
                            val dy = point.y - hitPivotY
                            val localX = dx * cos(radians) + dy * sin(radians) + hitWidth
                            val localY = -dx * sin(radians) + dy * cos(radians)
                            localX in 0f..hitWidth && localY in -hitHalfHeight..hitHalfHeight
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var total = 0f
                        var moved = false
                        var selectedOnDown = false
                        var startPosition = position
                        val downHit = hitAt(down.position)
                        if (downHit != null && downHit.index != latestActiveIndex) {
                            down.consume()
                            settle(downHit.index)
                            selectedOnDown = true
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (change.isConsumed && !selectedOnDown) break
                            total += change.positionChange().y
                            if (!moved && abs(total) > viewConfiguration.touchSlop) {
                                moved = true
                                dragging = true
                                settleJob?.cancel()
                            }
                            if (moved) {
                                change.consume()
                                position = startPosition + total / dragScale
                            }
                        }
                        if (moved) {
                            dragging = false
                            settle(position.roundToInt())
                        } else if (downHit != null && downHit.index == latestActiveIndex) {
                            latestOnOpen(latestCards[downHit.index])
                        }
                    }
                }
                .semantics {
                    collectionInfo = CollectionInfo(cards.size, 1)
                    verticalScrollAxisRange = ScrollAxisRange(
                        value = { activeIndex.toFloat() },
                        maxValue = { lastIndex.toFloat() },
                        reverseScrolling = false,
                    )
                    scrollBy { _, y ->
                        settle((position + y / dragScale).roundToInt())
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
            fan.blades.forEachIndexed { rank, blade ->
                val card = cards[blade.index]
                val copyId = blade.copyId
                key(copyId) {
                    val corner = card.face.corner.dp
                    val outline = remember(corner) { RoundedCornerShape(corner) }
                    val interaction = if (blade.interactive) {
                        Modifier.semantics(mergeDescendants = true) {
                            selected = blade.active
                            if (blade.active) onClick(label = openLabel) { onOpen(card); true }
                        }
                    } else {
                        Modifier.clearAndSetSemantics { }
                    }
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .offset(
                                x = with(density) { (pivotX - viewportWidthPx / 2f - cardWidth / 2f).toDp() },
                                y = with(density) { (pivotY - viewportHeightPx / 2f).toDp() },
                            )
                            .fillMaxWidth(cardWidth / viewportWidthPx.coerceAtLeast(1f))
                            .graphicsLayer {
                                val distance = copyId - position
                                transformOrigin = TransformOrigin(1f, 0.5f)
                                rotationZ = WheelMath.angleForDistance(distance)
                                alpha = WheelMath.alphaForDistance(distance)
                                shadowElevation = (8f - abs(distance)).coerceAtLeast(0f) * density.density
                                shape = outline
                                clip = true
                            }
                            .zIndex(-rank.toFloat())
                            .testTag("wheel-copy-$copyId")
                            .then(interaction)
                    ) {
                        CompositionLocalProvider(
                            LocalCardElevation provides 0.dp,
                            LocalCardCanShare provides (LocalCardCanShare.current && blade.active),
                        ) {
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
    const val MIN_CARDS = 7
    private const val POSITIONS_PER_SIDE = 9
    private const val RENDERED_SLOTS = 2 * POSITIONS_PER_SIDE + 1
    private const val MAX_ANGLE = 90f
    private const val ANGLE_STEP = MAX_ANGLE / POSITIONS_PER_SIDE
    private const val WINDOW_RADIUS = RENDERED_SLOTS / 2f

    data class Blade(
        val copyId: Int,
        val index: Int,
        val distance: Float,
        val angle: Float,
        val depth: Float,
        val active: Boolean,
        val interactive: Boolean,
        val alpha: Float,
    )
    data class Fan(val cardWidth: Float, val blades: List<Blade>)

    fun signedDistance(index: Int, position: Float, count: Int): Float {
        require(count > 0)
        return ((index - position + count / 2f) % count + count) % count - count / 2f
    }

    // Membership and ordering can change at half steps; exact ties have their own order.
    fun orderSample(position: Float): Float {
        val boundary = floor(position * 2f) * 0.5f
        return if (position == boundary) boundary else boundary + 0.25f
    }

    fun alphaForDistance(distance: Float): Float = ((WINDOW_RADIUS - abs(distance)) / 0.5f).coerceIn(0f, 1f)

    fun fan(count: Int, position: Float, cardWidth: Float): Fan {
        if (count <= 0) return Fan(0f, emptyList())
        val startCopy = ceil(position - WINDOW_RADIUS).toInt()
        val blades = (0 until RENDERED_SLOTS).map { ordinal ->
            val copyId = startCopy + ordinal
            val index = copyId.mod(count)
            val distance = copyId - position
            val depth = abs(distance)
            Blade(
                copyId = copyId,
                index = index,
                distance = distance,
                angle = angleForDistance(distance),
                depth = depth,
                active = copyId == position.roundToInt(),
                interactive = false,
                alpha = alphaForDistance(distance),
            )
        }
        val interactiveCopies = blades.groupBy { it.index }.mapValues { (_, occurrences) ->
            occurrences.minWithOrNull(
                compareByDescending<Blade> { it.alpha }.thenBy { it.depth }.thenBy { it.distance < 0f },
            )!!.copyId
        }
        return Fan(
            cardWidth,
            blades.map { it.copy(interactive = it.alpha > 0f && interactiveCopies[it.index] == it.copyId) }
                .sortedWith(compareBy<Blade> { !it.active }.thenBy { it.depth }),
        )
    }

    fun angleForDistance(distance: Float): Float =
        (distance * ANGLE_STEP).coerceIn(-MAX_ANGLE, MAX_ANGLE)
}
