package com.shettydev.cardfolio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class StackVisual(
    val translationY: Float,
    val alpha: Float,
    val elevationDp: Float,
)

internal object StackMath {
    const val DRAG_SCALE = 0.75f
    const val SNAP_DAMPING = 0.9f
    const val SNAP_STIFFNESS = 500f
    const val MAX_SETTLE_VELOCITY = 6f
    const val FLICK_CARDS_PER_SECOND = 1.5f

    private const val PASSED_ALPHA_STEP = 1f
    private const val FRONT_ELEVATION_DP = 2f
    private const val BEHIND_ELEVATION_STEP_DP = 0.5f
    private const val PASSED_ELEVATION_STEP_DP = 1f

    /**
     * Visual state for a card at [distance] = index - position, relative to the foreground
     * card's top edge. 0 is the foreground slot, positive sits behind it above, negative has
     * already been passed and exits below. Cards keep their full width: depth comes only from
     * vertical stacking, opacity and a light shadow, like Apple Wallet.
     */
    fun visual(distance: Float, pagePx: Float, peekPx: Float): StackVisual =
        if (distance >= 0f) {
            StackVisual(
                translationY = if (distance == 0f) 0f else -distance * peekPx,
                alpha = 1f,
                elevationDp = max(0f, FRONT_ELEVATION_DP - BEHIND_ELEVATION_STEP_DP * distance),
            )
        } else {
            val passed = -distance
            StackVisual(
                translationY = passed * pagePx,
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
     * Maximum scroll offset needed to keep the foreground card fully visible at the bottom of
     * the viewport. Positive only when the pile is taller than [viewportHeightPx] at [position].
     */
    fun followScroll(
        position: Float,
        lastIndex: Int,
        topInsetPx: Float,
        peekPx: Float,
        pagePx: Float,
        viewportHeightPx: Float,
    ): Float {
        if (lastIndex <= 0 || viewportHeightPx <= 0f || pagePx <= 0f) return 0f
        val pileBottom = topInsetPx + (lastIndex - position) * peekPx + pagePx
        return max(0f, pileBottom - viewportHeightPx)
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
