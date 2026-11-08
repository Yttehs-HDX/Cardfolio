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
import org.junit.Rule
import org.junit.Test

class WalletGestureTest {
    @get:Rule val compose = createComposeRule()
    @Test fun longPressDragCommitsNewOrder() {
        val cards = listOf("one", "two", "three").map { DisplayCard(WalletEntry(it, it, it, "", ""), CardFace(it, "/missing")) }
        var result: List<String>? = null
        compose.setContent {
            WalletStack(cards, { ids, done -> result = ids; done(true) }, Modifier.testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(180.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        compose.onNodeWithTag("stack").performTouchInput {
            down(Offset(center.x, top + 20f)); advanceEventTime(700); moveTo(Offset(center.x, bottom - 1f)); up()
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
        var composed = 0
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.testTag("stack")) { card ->
                remember(card.entry.id) { composed++ }
                Box(Modifier.fillMaxWidth().height(160.dp)) { Text(card.entry.name) }
            }
        }
        compose.onNodeWithTag("stack").performScrollToIndex(199)
        compose.onNodeWithText("card-199").assertIsDisplayed()
        compose.runOnIdle { assertTrue("lazy window stays well below 200 cards", composed < 60) }
    }

    @Test fun syntheticStackFrameProbe() {
        val cards = (0 until 40).map { n ->
            val id = "probe-$n"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        var moves = 0
        compose.setContent {
            var order by remember { mutableStateOf(cards) }
            WalletStack(order, { ids, done ->
                order = ids.map { id -> cards.first { it.entry.id == id } }; moves++; done(true)
            }, Modifier.testTag("probe")) { card ->
                Box(Modifier.fillMaxWidth().height(160.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        listOf(1f, -1f, 1f).forEach { direction ->
            compose.onNodeWithTag("probe").performScrollToNode(hasTestTag("probe-0"))
            compose.onNodeWithTag("probe-0").performTouchInput {
                down(percentOffset(.5f, .84f)); advanceEventTime(700); moveBy(Offset(0f, height * 3f * direction)); up()
            }
            compose.waitForIdle()
        }
        compose.runOnIdle { assertEquals("each drag commits", 3, moves) }
        repeat(4) {
            compose.onNodeWithTag("probe").performTouchInput { swipe(center, topCenter) }
        }
        compose.waitForIdle()
    }

    @Test fun canceledDragDoesNotCommitOrder() {
        val cards = listOf("one", "two", "three").map { DisplayCard(WalletEntry(it, it, it, "", ""), CardFace(it, "/missing")) }
        var committed = false
        compose.setContent {
            WalletStack(cards, { _, done -> committed = true; done(true) }) { card ->
                Box(Modifier.fillMaxWidth().height(180.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        compose.onNodeWithTag("one").performTouchInput {
            down(percentOffset(.5f, .08f)); advanceEventTime(700); moveBy(Offset(0f, 350f)); cancel()
        }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue("canceled drag must not commit", !committed) }
    }

    @Test fun canceledDragPreviewRollsBackBeforeDisappearing() {
        val cards = listOf("one", "two", "three").map { DisplayCard(WalletEntry(it, it, it, "", ""), CardFace(it, "/missing")) }
        var committed = false
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                WalletStack(cards, { _, done -> committed = true; done(true) }, Modifier.testTag("stack")) { card ->
                    Box(Modifier.fillMaxWidth().height(180.dp).testTag(card.entry.id)) { Text(card.entry.name) }
                }
            }
            compose.mainClock.advanceTimeBy(1000)
            compose.onNodeWithTag("stack").performTouchInput {
                down(Offset(center.x, top + 20f)); advanceEventTime(700); moveBy(Offset(0f, 350f)); cancel()
            }
            compose.onNodeWithTag("stack-drag-preview").assertExists()
            var lastY = Float.NaN
            var frames = 0
            while (frames < 300) {
                compose.mainClock.advanceTimeBy(16)
                frames++
                val preview = compose.onAllNodesWithTag("stack-drag-preview").fetchSemanticsNodes()
                if (preview.isEmpty()) break
                lastY = preview.first().positionInRoot.y
            }
            val peek = with(compose.density) { 52.dp.toPx() }
            assertTrue("canceled preview lands at the restored front slot, last y=$lastY", lastY < peek)
            compose.onNodeWithTag("stack-drag-preview").assertDoesNotExist()
            compose.runOnIdle { assertTrue("canceled drag must not commit", !committed) }
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun holdingDraggedCardAtEdgeScrollsAndCommits() {
        val cards = (0 until 40).map { n ->
            val id = "edge-$n"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        var result: List<String>? = null
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                WalletStack(cards, { ids, done -> result = ids; done(true) }, Modifier.testTag("edge-stack")) { card ->
                    Box(Modifier.fillMaxWidth().height(160.dp)) { Text(card.entry.name) }
                }
            }
            compose.mainClock.advanceTimeBy(1000)
            compose.onNodeWithTag("edge-stack").performTouchInput {
                down(Offset(center.x, top + 20f)); advanceEventTime(700); moveTo(Offset(center.x, bottom - 10f))
            }
            compose.mainClock.advanceTimeBy(2500)
            compose.onNodeWithTag("edge-stack").performTouchInput { up() }
            compose.mainClock.advanceTimeBy(1500)
            compose.runOnIdle { assertTrue("auto-scroll moved beyond initial viewport", (result?.indexOf("edge-0") ?: -1) >= 8) }
        } finally { compose.mainClock.autoAdvance = true }
    }

}
