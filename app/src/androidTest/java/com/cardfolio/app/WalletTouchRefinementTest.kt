package com.cardfolio.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class WalletTouchRefinementTest {
    @get:Rule val compose = createComposeRule()
    private fun cards(count: Int) = (0 until count).map {
        val id = "touch-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
    }

    @Test fun gridLongPressDragReordersAndCancellationRollsBack() {
        val cards = cards(8)
        var committed: List<String>? = null
        compose.setContent {
            var shown by remember { mutableStateOf(cards) }
            WalletGrid(shown, { ids, done ->
                committed = ids
                shown = ids.map { id -> cards.first { it.entry.id == id } }
                done(true)
            }, Modifier.testTag("grid")) { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        val first = compose.onNodeWithTag("touch-0").fetchSemanticsNode().boundsInRoot.center
        val second = compose.onNodeWithTag("touch-1").fetchSemanticsNode().boundsInRoot.center
        compose.onNodeWithTag("touch-0").performTouchInput {
            down(center); advanceEventTime(700); moveBy(Offset(second.x - first.x, second.y - first.y)); cancel()
        }
        compose.runOnIdle { assertNull(committed) }
        compose.onNodeWithTag("touch-0").performTouchInput {
            down(center); advanceEventTime(700); moveBy(Offset(second.x - first.x, second.y - first.y)); up()
        }
        compose.runOnIdle { assertEquals(listOf("touch-1", "touch-0") + (2 until 8).map { "touch-$it" }, committed) }
    }

    @Test fun gridAndStackFastSwipesBrowseWithoutReordering() {
        val cards = cards(80)
        var commits = 0
        var grid by mutableStateOf(true)
        compose.setContent {
            val item: @Composable (DisplayCard) -> Unit = { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
            if (grid) WalletGrid(cards, { _, done -> commits++; done(true) }, Modifier.testTag("wallet"), content = item)
            else WalletStack(cards, false, { _, done -> commits++; done(true) }, Modifier.testTag("wallet"), content = item)
        }
        repeat(4) { compose.onNodeWithTag("wallet").performTouchInput { swipeUp(durationMillis = 120) } }
        compose.onNodeWithTag("touch-0").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, commits); grid = false }
        repeat(4) { compose.onNodeWithTag("wallet").performTouchInput { swipeUp(durationMillis = 120) } }
        compose.onNodeWithTag("touch-0").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, commits) }
    }

    @Test fun gridDragPreviewStaysVisibleDuringEdgeScroll() {
        val cards = cards(80)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                WalletGrid(cards, { _, done -> done(true) }, Modifier.testTag("grid")) { card ->
                    Box(Modifier.fillMaxWidth().height(140.dp)) { Text(card.entry.name) }
                }
            }
            compose.mainClock.advanceTimeBy(1000)
            compose.onNodeWithTag("grid").performTouchInput {
                down(Offset(width * .25f, top + 20f)); advanceEventTime(700)
                moveTo(Offset(width * .25f, bottom - 10f))
            }
            compose.mainClock.advanceTimeBy(2500)
            compose.onNodeWithTag("grid-drag-preview").assertIsDisplayed()
            compose.onNodeWithTag("grid").performTouchInput { cancel() }
            compose.mainClock.advanceTimeBy(1000)
            compose.onNodeWithTag("grid-drag-preview").assertDoesNotExist()
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun balanceOverlayDoesNotBlockStackScroll() {
        val cards = cards(40)
        var commits = 0
        compose.setContent {
            WalletStack(cards, false, { _, done -> commits++; done(true) }, Modifier.testTag("wallet")) { card ->
                CardFaceView(card, Modifier.fillMaxWidth(), balance = CardBalance("Synthetic account", null, false))
            }
        }
        compose.onAllNodesWithText("Synthetic account")[0].performTouchInput {
            swipe(start = center, end = center + Offset(0f, -800f), durationMillis = 250)
        }
        repeat(2) { compose.onNodeWithTag("wallet").performTouchInput { swipeUp(durationMillis = 120) } }
        compose.runOnIdle { assertEquals(0, commits) }
        compose.onNodeWithContentDescription("touch-0").assertDoesNotExist()
    }

    @Test fun carouselSwipesSnapToOtherCards() {
        val cards = cards(5)
        compose.setContent {
            WalletCarousel(cards, Modifier.testTag("pager")) { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        compose.onNodeWithTag("pager").performTouchInput { swipe(start = percentOffset(.75f, .5f), end = percentOffset(.25f, .5f), durationMillis = 180) }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithTag("touch-1").assertIsDisplayed()
        compose.onNodeWithTag("pager").performTouchInput { swipe(start = percentOffset(.75f, .5f), end = percentOffset(.25f, .5f), durationMillis = 180) }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithTag("touch-2").assertIsDisplayed()
    }
}
