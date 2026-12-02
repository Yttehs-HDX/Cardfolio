package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Test

class CardOverlayLayoutTest {
    @Test fun movableExtentExcludesTheLabelAndBothInsets() {
        assertEquals(222f, overlayMovableExtent(300f, 50f, 14f), 0f)
        assertEquals(0f, overlayMovableExtent(10f, 50f, 14f), 0f)
    }

    @Test fun normalizedPositionMapsToTheMovableArea() {
        assertEquals(14f, overlayOffset(0f, 300f, 50f, 14f), 0f)
        assertEquals(236f, overlayOffset(1f, 300f, 50f, 14f), 0f)
        assertEquals(125f, overlayOffset(.5f, 300f, 50f, 14f), 0f)
        assertEquals(14f, overlayOffset(-1f, 300f, 50f, 14f), 0f)
        assertEquals(236f, overlayOffset(2f, 300f, 50f, 14f), 0f)
    }

    @Test fun dragAdvancesByThePixelDeltaOverTheMovableExtent() {
        assertEquals(100f / 222f, overlayAxisAfterDrag(0f, 100f, 300f, 50f, 14f), 0.0001f)
        assertEquals(1f, overlayAxisAfterDrag(.5f, 1000f, 300f, 50f, 14f), 0f)
        assertEquals(0f, overlayAxisAfterDrag(.5f, -1000f, 300f, 50f, 14f), 0f)
    }

    @Test fun dragWithoutRoomStaysAtZero() {
        assertEquals(0f, overlayAxisAfterDrag(.75f, 25f, 10f, 50f, 14f), 0f)
    }
}
