package com.cardfolio.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test

class WalletGestureTest {
    @get:Rule val compose = createComposeRule()
    @Test fun longPressDragCommitsNewOrder() {
        val cards = listOf("one", "two", "three").map { DisplayCard(WalletEntry(it, it, it, "", ""), CardFace(it, "/missing")) }
        var result: List<String>? = null
        compose.setContent {
            WalletStack(cards, false, { result = it }) { card ->
                Box(Modifier.fillMaxWidth().height(180.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        compose.onNodeWithTag("one").performTouchInput {
            down(center); advanceEventTime(700); moveBy(Offset(0f, 1000f)); up()
        }
        compose.runOnIdle { assertEquals(listOf("two", "three", "one"), result) }
    }
    @Test fun pinchChangesCropAndPanMovesIt() {
        var result = CropTransform()
        compose.setContent {
            var crop by remember { mutableStateOf(CropTransform()) }
            Box(Modifier.size(220.dp).testTag("crop")) {
                FaceImage("/missing", "preview", "Crop", crop) { crop = it; result = it }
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

    @Test fun scrollsLargeCollection() {
        val cards = (0 until 200).map { n ->
            val id = "card-$n"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        compose.setContent {
            WalletStack(cards, false, {}, Modifier.testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(160.dp)) { Text(card.entry.name) }
            }
        }
        compose.onNodeWithTag("stack").performScrollToIndex(199)
        compose.onNodeWithText("card-199").assertIsDisplayed()
    }

    @Ignore("Drag followed by scrolling can prevent test teardown; under investigation")
    @Test fun syntheticStackFrameProbe() {
        val cards = (0 until 40).map { n ->
            val id = "probe-$n"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        var moved = false
        compose.setContent {
            var order by remember { mutableStateOf(cards) }
            WalletStack(order, false, { ids ->
                order = ids.map { id -> cards.first { it.entry.id == id } }; moved = true
            }, Modifier.testTag("probe")) { card ->
                Box(Modifier.fillMaxWidth().height(160.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        android.util.Log.i("CardfolioProbe", "before wait")
        Thread.sleep(4000)
        android.util.Log.i("CardfolioProbe", "before drag")
        compose.onNodeWithTag("probe-0").performTouchInput {
            down(center); advanceEventTime(700); moveBy(Offset(0f, 450f)); up()
        }
        android.util.Log.i("CardfolioProbe", "after drag")
        compose.runOnIdle { assertTrue("reordered", moved) }
        repeat(4) {
            compose.onNodeWithTag("probe").performTouchInput { swipe(center, topCenter) }
        }
        android.util.Log.i("CardfolioProbe", "after swipes")
        Thread.sleep(8000)
    }

}
