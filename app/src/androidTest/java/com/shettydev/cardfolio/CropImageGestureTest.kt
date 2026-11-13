package com.shettydev.cardfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CropImageGestureTest {
    @get:Rule val compose = createComposeRule()

    @Test fun panAtInitialZoomMovesTheVisibleImage() {
        val bitmap = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(AndroidColor.RED)
            drawRect(200f, 0f, 400f, 200f, Paint().apply { color = AndroidColor.BLUE })
        }
        var transform = CropTransform()
        compose.setContent {
            var crop by remember { mutableStateOf(CropTransform()) }
            Box(Modifier.size(200.dp).testTag("crop-image")) {
                FaceImage(bitmap, "preview", "Crop", crop) { crop = it; transform = it }
            }
        }
        fun sample(): androidx.compose.ui.graphics.Color {
            val pixels = compose.onNodeWithTag("crop-image").captureToImage().toPixelMap()
            return pixels[pixels.width * 3 / 4, pixels.height / 2]
        }
        compose.waitUntil(5000) { sample().blue > .8f }
        compose.onNodeWithTag("crop-image").performTouchInput {
            swipe(percentOffset(.4f, .5f), percentOffset(.8f, .5f))
        }
        compose.runOnIdle { assertTrue("initial crop moved", transform.zoom == 1f && transform.x > 0f) }
        assertTrue("the visible source area changed", sample().red > .8f)
    }
}
