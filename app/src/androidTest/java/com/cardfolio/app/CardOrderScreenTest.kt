package com.cardfolio.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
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
        compose.onAllNodesWithTag("drag-handle-a", useUnmergedTree = true).onFirst().performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(Offset(0f, with(compose.density) { 80.dp.toPx() }))
            up()
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(listOf("b", "a", "c"), committed) }
        compose.onNodeWithText("顺序已保存").assertIsDisplayed()
    }
}
