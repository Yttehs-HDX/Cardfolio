package com.shettydev.cardfolio

/** Pixel range a label can move through, excluding its own size and the card inset. */
internal fun overlayMovableExtent(container: Float, label: Float, inset: Float): Float =
    (container - label - inset * 2f).coerceAtLeast(0f)

/** Maps a 0..1 normalized position to a pixel offset inside [container]. */
internal fun overlayOffset(normalized: Float, container: Float, label: Float, inset: Float): Float =
    inset + normalized.coerceIn(0f, 1f) * overlayMovableExtent(container, label, inset)

/** Applies a pixel drag delta and returns the new clamped 0..1 normalized position. */
internal fun overlayAxisAfterDrag(current: Float, drag: Float, container: Float, label: Float, inset: Float): Float {
    val extent = overlayMovableExtent(container, label, inset)
    if (extent <= 0f) return 0f
    return ((current.coerceIn(0f, 1f) * extent + drag) / extent).coerceIn(0f, 1f)
}
