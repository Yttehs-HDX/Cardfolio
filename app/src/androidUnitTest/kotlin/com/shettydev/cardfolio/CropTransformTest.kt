package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Test

class CropTransformTest {
    @Test fun clampsZoomAndTranslation() {
        assertEquals(CropTransform(4f, 1.5f, -1.5f), transformCrop(CropTransform(), 9f, 8f, -8f))
        assertEquals(CropTransform(), transformCrop(CropTransform(2f, .5f, -.5f), .1f, 0f, 0f))
    }
}
