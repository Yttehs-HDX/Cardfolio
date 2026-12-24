package com.shettydev.cardfolio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

class WalletCarouselInteractionTest {
    @get:Rule val compose = createComposeRule()
    private fun cards(count: Int) = (0 until count).map {
        val id = "page-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
    }

    private fun centeredId(candidates: List<DisplayCard>): String {
        val center = compose.onNodeWithTag("pager").fetchSemanticsNode().boundsInRoot.center.x
        val visible = candidates.mapNotNull { card ->
            val nodes = compose.onAllNodes(hasTestTag(card.entry.id)).fetchSemanticsNodes()
            nodes.singleOrNull()?.let { card.entry.id to abs(it.boundsInRoot.center.x - center) }
        }
        val nearest = visible.minByOrNull { it.second } ?: error("Pager has no visible card")
        assertTrue("settled page is centered, distance=${nearest.second}", nearest.second < 5f)
        return nearest.first
    }

    @Test fun fastAlternatingFlingEndsOnVisibleSnappedCard() {
        val cards = cards(8)
        var clicks = 0
        compose.setContent {
            WalletCarousel(cards, Modifier.testTag("pager")) { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id).clickable { clicks++ }) { Text(card.entry.name) }
            }
        }
        compose.onNodeWithTag("pager").performTouchInput {
            swipe(percentOffset(.78f, .5f), percentOffset(.22f, .5f), durationMillis = 90)
            swipe(percentOffset(.78f, .5f), percentOffset(.22f, .5f), durationMillis = 90)
            swipe(percentOffset(.22f, .5f), percentOffset(.78f, .5f), durationMillis = 90)
            swipe(percentOffset(.78f, .5f), percentOffset(.22f, .5f), durationMillis = 90)
        }
        compose.mainClock.advanceTimeBy(1500)
        compose.onNodeWithTag(centeredId(cards)).assertIsDisplayed()
        compose.runOnIdle { assertEquals("flings must not click a card", 0, clicks) }
    }

    @Test fun insertionAndRemovalBeforeCurrentPageRetainCardIdentity() {
        val all = cards(7)
        var displayed by mutableStateOf(all.drop(1))
        compose.setContent {
            WalletCarousel(displayed, Modifier.testTag("pager")) { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        repeat(2) {
            compose.onNodeWithTag("pager").performTouchInput {
                swipe(percentOffset(.75f, .5f), percentOffset(.25f, .5f), durationMillis = 180)
            }
            compose.mainClock.advanceTimeBy(1000)
        }
        val selected = centeredId(displayed)
        compose.runOnIdle { displayed = all }
        compose.waitForIdle()
        assertEquals(selected, centeredId(displayed))
        compose.runOnIdle { displayed = displayed.drop(1) }
        compose.waitForIdle()
        assertEquals(selected, centeredId(displayed))
        compose.runOnIdle { displayed = displayed.filterNot { it.entry.id == selected } }
        compose.waitForIdle()
        assertTrue(centeredId(displayed) in displayed.map { it.entry.id })
    }

    @Test fun draggingPageIndicatorScrubsBetweenCards() {
        val cards = cards(5)
        compose.setContent {
            WalletCarousel(cards, Modifier.testTag("pager")) { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        val indicator = compose.onNodeWithTag("carousel-indicator")
        val dragPx = with(compose.density) { 36.dp.toPx() }
        indicator.performTouchInput {
            swipe(center, Offset(center.x - dragPx, center.y), durationMillis = 600)
        }
        compose.mainClock.advanceTimeBy(1000)
        assertEquals("page-1", centeredId(cards))
        indicator.performTouchInput {
            swipe(center, Offset(center.x + dragPx, center.y), durationMillis = 600)
        }
        compose.mainClock.advanceTimeBy(1000)
        assertEquals("page-0", centeredId(cards))
    }

    @Test fun refreshWhileFingerIsDownSettlesOnExistingCard() {
        val all = cards(8)
        var displayed by mutableStateOf(all)
        compose.setContent {
            WalletCarousel(displayed, Modifier.testTag("pager")) { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        compose.onNodeWithTag("pager").performTouchInput { down(percentOffset(.72f, .5f)) }
        compose.runOnIdle { displayed = displayed.drop(1) }
        compose.onNodeWithTag("pager").performTouchInput { moveTo(percentOffset(.25f, .5f)); up() }
        compose.mainClock.advanceTimeBy(1500)
        assertTrue(centeredId(displayed) in displayed.map { it.entry.id })
    }
}
