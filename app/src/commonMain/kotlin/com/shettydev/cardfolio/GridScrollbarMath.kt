package com.shettydev.cardfolio

import kotlin.math.roundToInt

internal data class GridScrollbarMetrics(
    val visible: Boolean,
    val progress: Float,
    val thumbFraction: Float,
    val maxFirstRow: Int = 0,
)

internal object GridScrollbarMath {
    val Hidden = GridScrollbarMetrics(visible = false, progress = 0f, thumbFraction = 1f)

    fun metrics(totalRows: Int, visibleRows: Int, firstRow: Int, firstRowOffsetFraction: Float): GridScrollbarMetrics {
        if (totalRows <= 0 || visibleRows <= 0) return Hidden
        val maxFirstRow = totalRows - visibleRows
        if (maxFirstRow <= 0) return Hidden
        val progress = ((firstRow + firstRowOffsetFraction) / maxFirstRow).coerceIn(0f, 1f)
        val thumbFraction = (visibleRows.toFloat() / totalRows).coerceIn(0f, 1f)
        return GridScrollbarMetrics(
            visible = true,
            progress = progress,
            thumbFraction = thumbFraction,
            maxFirstRow = maxFirstRow,
        )
    }

    fun thumbHeightPx(trackHeightPx: Float, thumbFraction: Float, minThumbPx: Float): Float {
        if (trackHeightPx <= 0f) return 0f
        val minThumb = minThumbPx.coerceIn(0f, trackHeightPx)
        return (trackHeightPx * thumbFraction.coerceIn(0f, 1f)).coerceAtLeast(minThumb).coerceAtMost(trackHeightPx)
    }

    fun thumbTopPx(trackHeightPx: Float, thumbHeightPx: Float, progress: Float): Float {
        val travel = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
        return travel * progress.coerceIn(0f, 1f)
    }

    fun dragProgress(touchY: Float, grabOffsetPx: Float, trackHeightPx: Float, thumbHeightPx: Float): Float {
        val travel = trackHeightPx - thumbHeightPx
        if (travel <= 0f) return 0f
        return ((touchY - grabOffsetPx) / travel).coerceIn(0f, 1f)
    }

    fun targetRow(progress: Float, maxFirstRow: Int): Int {
        if (maxFirstRow <= 0) return 0
        return (progress.coerceIn(0f, 1f) * maxFirstRow).roundToInt().coerceIn(0, maxFirstRow)
    }

    fun targetItemIndex(row: Int, columns: Int, itemCount: Int): Int {
        if (itemCount <= 0) return 0
        return (row * columns.coerceAtLeast(1)).coerceIn(0, itemCount - 1)
    }
}
