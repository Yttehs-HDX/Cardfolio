package com.shettydev.cardfolio

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CardOrderScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun cards() = listOf("a", "b", "c").map { id ->
        DisplayCard(WalletEntry(id, "face-$id", "Card $id", "", ""), CardFace("face-$id", ""))
    }

    @Test fun draggingHandleCommitsNewOrder() {
        var committed: List<String>? = null
        compose.setContent {
            MaterialTheme {
                CardOrderScreen(cards(), onBack = {}, onReorder = { ids, done ->
                    committed = ids
                    done(true)
                })
            }
        }
        compose.onAllNodesWithTag("order-thumbnail-a", useUnmergedTree = true).onFirst().assertIsDisplayed()
        compose.onAllNodesWithTag("drag-handle-a", useUnmergedTree = true).onFirst().performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(Offset(0f, with(compose.density) { 80.dp.toPx() }))
            up()
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(listOf("b", "a", "c"), committed) }
    }

    @Test fun longCardNameIsEllipsizedOnOneLine() {
        val longName = "A very long card name that would otherwise wrap across several lines of the ordering row"
        val longCards = listOf(DisplayCard(WalletEntry("a", "face-a", longName, "", ""), CardFace("face-a", "")))
        compose.setContent {
            MaterialTheme {
                CardOrderScreen(longCards, onBack = {}, onReorder = { _, done -> done(true) })
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(longName, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        compose.waitForIdle()
        assertEquals(1, layouts.single().lineCount)
        assertTrue(layouts.single().isLineEllipsized(0))
    }
}
