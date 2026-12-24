package com.shettydev.cardfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class WalletGridScrollbarTest {
    @get:Rule val compose = createComposeRule()

    private fun cards(count: Int) = (0 until count).map {
        val id = "touch-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
    }

    @Test fun draggableScrollbarMovesThroughTheGrid() {
        val cards = cards(80)
        compose.setContent {
            MaterialTheme {
                WalletGrid(cards, Modifier.fillMaxSize().testTag("wallet")) { card ->
                    Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id))
                }
            }
        }
        val bar = compose.onNodeWithTag("grid-scrollbar")
        bar.assertIsDisplayed()
        bar.performTouchInput {
            swipe(Offset(center.x, height * .08f), Offset(center.x, height - 1f), durationMillis = 300)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("touch-79").assertIsDisplayed()
        compose.onNodeWithTag("touch-0").assertDoesNotExist()
        bar.performTouchInput {
            swipe(Offset(center.x, height * .08f), Offset(center.x, 1f), durationMillis = 300)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("touch-0").assertIsDisplayed()
    }

    @Test fun scrollbarIsHiddenWhenContentFits() {
        val cards = cards(2)
        compose.setContent {
            MaterialTheme {
                WalletGrid(cards, Modifier.fillMaxSize().testTag("wallet")) { card ->
                    Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id))
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("grid-scrollbar").assertDoesNotExist()
    }
}
