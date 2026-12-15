package com.shettydev.cardfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import okio.Path.Companion.toPath
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WalletGestureTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pinchChangesCropAndPanMovesIt() {
        var result = CropTransform()
        compose.setContent {
            var crop by remember { mutableStateOf(CropTransform()) }
            Box(Modifier.size(220.dp).testTag("crop")) {
                FaceImage("/missing".toPath(), "preview", "Crop", crop) { crop = it; result = it }
            }
        }
        compose.onNodeWithTag("crop").performTouchInput {
            down(0, percentOffset(.4f, .5f)); down(1, percentOffset(.6f, .5f))
            updatePointerTo(0, percentOffset(.2f, .5f)); updatePointerTo(1, percentOffset(.8f, .5f)); move()
            up(1); up(0)
        }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue("pinch zoomed", result.zoom > 1f) }
        compose.onNodeWithTag("crop").performTouchInput { swipe(center, center + Offset(80f, 0f)) }
        compose.runOnIdle { assertTrue("pan moved image", result.x > 0f) }
    }
}
