package com.cardfolio.app

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class CarouselPhase { Idle, Dragging, Snapping, BoundaryResistance }

internal data class CardVisual(val scale: Float, val alpha: Float, val elevationDp: Float)

internal object CarouselMath {
    const val CARD_WIDTH_FRACTION = 0.93f
    const val CARD_SPACING_FRACTION = 0.82f
    const val SWITCH_FRACTION = 0.28f
    const val BOUNDARY_FACTOR = 0.25f
    const val MAX_BOUNDARY_DP = 18f

    private const val SLOW_DP_PER_SECOND = 550f
    private const val FAST_DP_PER_SECOND = 1500f
    private const val SNAP_WINDOW = 0.72f

    fun visual(distance: Float): CardVisual {
        val magnitude = abs(distance)
        return CardVisual(
            scale = max(0.85f, 1f - 0.05f * magnitude),
            alpha = max(0.8f, 1f - 0.06f * magnitude),
            elevationDp = max(0f, 8f - 6f * magnitude)
        )
    }

    fun resistedOverscroll(overflowPx: Float, maxPx: Float): Float = min(overflowPx * BOUNDARY_FACTOR, maxPx)

    fun snapTarget(
        offset: Float,
        dragStartOffset: Float,
        velocityCards: Float,
        spacingPx: Float,
        density: Float,
        lastIndex: Int,
        dragged: Boolean,
        resumeTarget: Int?
    ): Int {
        if (lastIndex < 0) return 0
        if (!dragged) return (resumeTarget ?: offset.roundToInt()).coerceIn(0, lastIndex)
        val speedDp = if (spacingPx > 0f && density > 0f) abs(velocityCards) * spacingPx / density else 0f
        val forward = velocityCards > 0f
        val velocityTarget = when {
            speedDp > FAST_DP_PER_SECOND ->
                if (forward) floor(offset).toInt() + 2 else ceil(offset).toInt() - 2
            speedDp > SLOW_DP_PER_SECOND ->
                if (forward) floor(offset).toInt() + 1 else ceil(offset).toInt() - 1
            else -> null
        }
        if (velocityTarget != null) {
            val anchor = dragStartOffset.roundToInt()
            return velocityTarget.coerceIn(max(0, anchor - 2), min(lastIndex, anchor + 2))
        }
        val delta = offset - dragStartOffset
        val slowTarget = when {
            delta > 0f -> floor(offset + SNAP_WINDOW).toInt()
            delta < 0f -> ceil(offset - SNAP_WINDOW).toInt()
            else -> offset.roundToInt()
        }
        return slowTarget.coerceIn(0, lastIndex)
    }
}
