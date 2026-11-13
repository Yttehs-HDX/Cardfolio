package com.shettydev.cardfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class WalletTouchRefinementTest {
    @get:Rule val compose = createComposeRule()
    private fun cards(count: Int) = (0 until count).map {
        val id = "touch-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
    }

    @Test fun gridFastSwipesBrowseWithoutReordering() {
        val cards = cards(80)
        compose.setContent {
            WalletGrid(cards, Modifier.testTag("wallet")) { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
        }
        repeat(4) { compose.onNodeWithTag("wallet").performTouchInput { swipeUp(durationMillis = 120) } }
        compose.onNodeWithTag("touch-0").assertDoesNotExist()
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
