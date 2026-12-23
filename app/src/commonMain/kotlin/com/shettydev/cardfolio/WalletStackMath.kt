package com.shettydev.cardfolio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class StackVisual(
    val translationY: Float,
    val scale: Float,
    val alpha: Float,
    val elevationDp: Float,
)

internal object StackMath {
    const val DRAG_SCALE = 0.75f
    const val SNAP_DAMPING = 0.9f
    const val SNAP_STIFFNESS = 500f
    const val MAX_SETTLE_VELOCITY = 6f
    const val FLICK_CARDS_PER_SECOND = 1.5f

    private const val BEHIND_SCALE_STEP = 0.05f
    private const val BEHIND_SCALE_FLOOR = 0.88f
    private const val PASSED_SCALE_STEP = 0.04f
    private const val PASSED_ALPHA_STEP = 0.5f
    private const val FRONT_ELEVATION_DP = 8f
    private const val BEHIND_ELEVATION_STEP_DP = 3f
    private const val PASSED_ELEVATION_STEP_DP = 2f

    /**
     * Visual state for a card at [distance] = index - position. 0 is the foreground slot,
     * positive sits behind it in the stack, negative has already been swiped past.
     */
    fun visual(distance: Float, pagePx: Float, peekPx: Float): StackVisual =
        if (distance >= 0f) {
            StackVisual(
                translationY = distance * peekPx,
                scale = max(BEHIND_SCALE_FLOOR, 1f - BEHIND_SCALE_STEP * distance),
                alpha = 1f,
                elevationDp = max(0f, FRONT_ELEVATION_DP - BEHIND_ELEVATION_STEP_DP * distance),
            )
        } else {
            val passed = -distance
            StackVisual(
                translationY = -passed * pagePx,
                scale = max(BEHIND_SCALE_FLOOR, 1f - PASSED_SCALE_STEP * passed),
                alpha = max(0f, 1f - PASSED_ALPHA_STEP * passed),
                elevationDp = max(0f, FRONT_ELEVATION_DP - PASSED_ELEVATION_STEP_DP * passed),
            )
        }

    fun fittedPeekPx(
        viewportHeightPx: Float,
        topInsetPx: Float,
        pageHeightPx: Float,
        cardCount: Int,
        peekPx: Float,
        minPeekPx: Float,
    ): Float {
        if (cardCount <= 1 || viewportHeightPx <= 0f || pageHeightPx <= 0f) return peekPx
        return ((viewportHeightPx - topInsetPx - pageHeightPx) / (cardCount - 1)).coerceIn(minPeekPx, peekPx)
    }

    /**
     * Card to settle on after a drag. A flick carries at least one card past the card the
     * gesture started on, but never skips past the direction the finger already travelled.
     */
    fun snapTarget(position: Float, anchor: Int, velocityCards: Float, lastIndex: Int): Int {
        if (lastIndex < 0) return 0
        val safeAnchor = anchor.coerceIn(0, lastIndex)
        val rounded = position.roundToInt()
        val target = if (abs(velocityCards) >= FLICK_CARDS_PER_SECOND) {
            if (velocityCards > 0f) max(rounded, safeAnchor + 1) else min(rounded, safeAnchor - 1)
        } else {
            rounded
        }
        return target.coerceIn(0, lastIndex)
    }
}
