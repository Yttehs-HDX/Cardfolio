package com.shettydev.cardfolio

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
    const val INDICATOR_STEP_DP = 24f
    const val INDICATOR_FLING_PROJECTION_SECONDS = 0.10f

    private const val SLOW_DP_PER_SECOND = 550f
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

    /**
     * Visible dot range for the carousel indicator. Phones keep a fixed-width strip of dots
     * and slide the window around the active page instead of printing a page counter.
     */
    fun indicatorWindow(count: Int, active: Int, maxDots: Int = 7): IntRange {
        if (count <= 0) return IntRange.EMPTY
        val visible = min(count, maxDots)
        val safeActive = active.coerceIn(0, count - 1)
        val start = if (count <= maxDots) 0 else (safeActive - visible / 2).coerceIn(0, count - visible)
        return start until start + visible
    }

    fun indicatorScrubOffset(startOffset: Float, dragDxPx: Float, stepPx: Float, lastIndex: Int): Float {
        if (lastIndex < 0) return 0f
        if (stepPx <= 0f) return startOffset.coerceIn(0f, lastIndex.toFloat())
        return (startOffset - dragDxPx / stepPx).coerceIn(0f, lastIndex.toFloat())
    }

    fun indicatorSnapTarget(offset: Float, velocityCards: Float, lastIndex: Int): Int {
        if (lastIndex <= 0) return 0
        val projected = offset + velocityCards * INDICATOR_FLING_PROJECTION_SECONDS
        return projected.roundToInt().coerceIn(0, lastIndex)
    }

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
        val anchor = dragStartOffset.roundToInt().coerceIn(0, lastIndex)
        val speedDp = if (spacingPx > 0f && density > 0f) abs(velocityCards) * spacingPx / density else 0f
        val forward = velocityCards > 0f
        val velocityTarget = if (speedDp > SLOW_DP_PER_SECOND) {
            if (forward) anchor + 1 else anchor - 1
        } else null
        val target = velocityTarget ?: run {
            val delta = offset - dragStartOffset
            when {
                delta > 0f -> floor(offset + SNAP_WINDOW).toInt()
                delta < 0f -> ceil(offset - SNAP_WINDOW).toInt()
                else -> offset.roundToInt()
            }
        }
        // A single gesture may only advance to the adjacent card.
        return target.coerceIn(max(0, anchor - 1), min(lastIndex, anchor + 1))
    }
}
