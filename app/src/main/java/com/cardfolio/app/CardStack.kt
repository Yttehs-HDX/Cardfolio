package com.cardfolio.app

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints

/** Total height of a stack: the front card plus one peek slot for every card behind it. */
internal fun stackContentHeight(frontHeightPx: Int, peekPx: Int, count: Int): Int =
    if (count <= 0) 0 else frontHeightPx + (count - 1) * peekPx

/**
 * Lays a card out in its stack slot. The front card owns its full height; every other card
 * reports only [peekPx] so the list scrolls by band, while its content stays bottom-aligned
 * and extends up behind the earlier cards.
 */
internal fun Modifier.cardStackSlot(
    index: Int,
    peekPx: Int,
    onCardHeight: (Int) -> Unit,
): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(maxHeight = Constraints.Infinity))
    onCardHeight(placeable.height)
    val slot = if (index == 0) placeable.height else peekPx
    layout(placeable.width, slot) {
        placeable.place(0, slot - placeable.height)
    }
}
