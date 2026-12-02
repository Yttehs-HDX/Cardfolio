package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Test

class CropGeometryTest {
    @Test fun initialCropAllowsPanningOnlyAlongOverflow() {
        val geometry = cropGeometry(imageRatio = 3f, viewportRatio = 1.5f, fit = "Crop")
        val moved = transformCrop(CropTransform(), 1f, 1f, 1f, geometry = geometry)
        assertEquals(.5f, moved.x, .0001f)
        assertEquals(0f, moved.y, .0001f)
        val placement = cropAxisPlacement(moved.x, moved.zoom, geometry.width)
        assertEquals(0f, placement.layerOffset, .0001f)
        assertEquals(-1f, placement.alignmentBias, .0001f)
    }

    @Test fun portraitImageMovesVertically() {
        val geometry = cropGeometry(imageRatio = .75f, viewportRatio = 1.5f, fit = "Crop")
        val moved = transformCrop(CropTransform(), 1f, -.2f, -.25f, geometry = geometry)
        assertEquals(0f, moved.x, .0001f)
        assertEquals(-.25f, moved.y, .0001f)
        assertEquals(.5f, cropAxisPlacement(moved.y, 1f, geometry.height).alignmentBias, .0001f)
    }

    @Test fun oldZoomOffsetsKeepTheirPreviousLayerPlacement() {
        val placement = cropAxisPlacement(.3f, 2f, 2f)
        assertEquals(.3f, placement.layerOffset, .0001f)
        assertEquals(0f, placement.alignmentBias, .0001f)
    }

    @Test fun fitAndInvalidImageGeometryStayCenteredAtInitialZoom() {
        val fit = cropGeometry(3f, 1.5f, "Fit")
        assertEquals(CropGeometry(), fit)
        assertEquals(CropGeometry(), cropGeometry(Float.NaN, 1.5f, "Crop"))
        assertEquals(CropTransform(), transformCrop(CropTransform(), 1f, .4f, .4f, geometry = fit))
    }
}
