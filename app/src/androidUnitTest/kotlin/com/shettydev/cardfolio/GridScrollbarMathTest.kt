package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GridScrollbarMathTest {
    @Test fun metricsHideWhenContentFitsAndShowThumbForScrollableGrid() {
        assertFalse(GridScrollbarMath.metrics(totalRows = 0, visibleRows = 0, firstRow = 0, firstRowOffsetFraction = 0f).visible)
        assertFalse(GridScrollbarMath.metrics(totalRows = 4, visibleRows = 4, firstRow = 0, firstRowOffsetFraction = 0f).visible)
        assertFalse(GridScrollbarMath.metrics(totalRows = 4, visibleRows = 5, firstRow = 0, firstRowOffsetFraction = 0f).visible)

        val top = GridScrollbarMath.metrics(totalRows = 80, visibleRows = 4, firstRow = 0, firstRowOffsetFraction = 0f)
        assertTrue(top.visible)
        assertEquals(0f, top.progress, .0001f)
        assertEquals(0.05f, top.thumbFraction, .0001f)
        assertEquals(76, top.maxFirstRow)

        val middle = GridScrollbarMath.metrics(totalRows = 80, visibleRows = 4, firstRow = 38, firstRowOffsetFraction = 0f)
        assertEquals(0.5f, middle.progress, .0001f)

        val bottom = GridScrollbarMath.metrics(totalRows = 80, visibleRows = 4, firstRow = 76, firstRowOffsetFraction = 0f)
        assertEquals(1f, bottom.progress, .0001f)
    }

    @Test fun metricsClampProgressWhenOffsetOvershoots() {
        val early = GridScrollbarMath.metrics(totalRows = 10, visibleRows = 3, firstRow = 0, firstRowOffsetFraction = -2f)
        assertEquals(0f, early.progress, .0001f)
        val late = GridScrollbarMath.metrics(totalRows = 10, visibleRows = 3, firstRow = 7, firstRowOffsetFraction = 1.5f)
        assertEquals(1f, late.progress, .0001f)
    }

    @Test fun thumbGeometryTracksProgressAndKeepsMinimumHeight() {
        assertEquals(0f, GridScrollbarMath.thumbHeightPx(0f, .1f, 32f), .0001f)
        assertEquals(32f, GridScrollbarMath.thumbHeightPx(400f, .01f, 32f), .0001f)
        assertEquals(80f, GridScrollbarMath.thumbHeightPx(400f, .2f, 32f), .0001f)
        assertEquals(400f, GridScrollbarMath.thumbHeightPx(400f, 2f, 32f), .0001f)

        assertEquals(0f, GridScrollbarMath.thumbTopPx(400f, 100f, 0f), .0001f)
        assertEquals(150f, GridScrollbarMath.thumbTopPx(400f, 100f, .5f), .0001f)
        assertEquals(300f, GridScrollbarMath.thumbTopPx(400f, 100f, 1f), .0001f)
        assertEquals(0f, GridScrollbarMath.thumbTopPx(100f, 100f, .5f), .0001f)
    }

    @Test fun draggingThumbMapsPointerToProgress() {
        assertEquals(.5f, GridScrollbarMath.dragProgress(touchY = 175f, grabOffsetPx = 25f, trackHeightPx = 400f, thumbHeightPx = 100f), .0001f)
        assertEquals(0f, GridScrollbarMath.dragProgress(0f, 25f, 400f, 100f), .0001f)
        assertEquals(1f, GridScrollbarMath.dragProgress(800f, 25f, 400f, 100f), .0001f)
        assertEquals(0f, GridScrollbarMath.dragProgress(200f, 25f, 100f, 100f), .0001f)
    }

    @Test fun targetRowAndItemClampToTheGrid() {
        assertEquals(0, GridScrollbarMath.targetRow(0f, 76))
        assertEquals(38, GridScrollbarMath.targetRow(.5f, 76))
        assertEquals(76, GridScrollbarMath.targetRow(1f, 76))
        assertEquals(0, GridScrollbarMath.targetRow(.5f, 0))

        assertEquals(0, GridScrollbarMath.targetItemIndex(0, 2, 81))
        assertEquals(40, GridScrollbarMath.targetItemIndex(20, 2, 81))
        assertEquals(80, GridScrollbarMath.targetItemIndex(40, 2, 81))
        assertEquals(80, GridScrollbarMath.targetItemIndex(999, 2, 81))
        assertEquals(0, GridScrollbarMath.targetItemIndex(5, 0, 0))
    }
}
