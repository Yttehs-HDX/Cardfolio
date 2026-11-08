package com.cardfolio.app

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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WalletPendingReorderTest {
    @get:Rule val compose = createComposeRule()

    private fun verifyReorderWithConcurrentAddition(grid: Boolean) {
        val all = (0 until 4).map {
            val id = "pending-$it"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        var shown by mutableStateOf(all.take(3))
        var completion: ((Boolean) -> Unit)? = null
        var calls = 0
        compose.setContent {
            val content: @androidx.compose.runtime.Composable (DisplayCard) -> Unit = { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
            val reorder: (List<String>, (Boolean) -> Unit) -> Unit = { _, done -> completion = done; calls++ }
            if (grid) WalletGrid(shown, reorder, Modifier.testTag("wallet"), content = content)
            else WalletStack(shown, reorder, Modifier.testTag("wallet"), content = content)
        }
        if (grid) {
            val from = compose.onNodeWithTag("pending-0").fetchSemanticsNode().boundsInRoot.center
            val to = compose.onNodeWithTag("pending-1").fetchSemanticsNode().boundsInRoot.center
            compose.onNodeWithTag("pending-0").performTouchInput {
                down(center); advanceEventTime(700); moveBy(to - from); up()
            }
        } else {
            compose.onNodeWithTag("wallet").performTouchInput {
                down(Offset(center.x, top + 20f)); advanceEventTime(700); moveTo(Offset(center.x, bottom - 1f)); up()
            }
        }
        compose.runOnIdle { assertEquals(1, calls); shown = listOf(all[1], all[2], all[0], all[3]) }
        compose.waitForIdle()
        compose.runOnIdle { checkNotNull(completion).invoke(true) }
        compose.onNodeWithTag("pending-3").assertIsDisplayed()
        if (grid) {
            val from = compose.onNodeWithTag("pending-1").fetchSemanticsNode().boundsInRoot.center
            val to = compose.onNodeWithTag("pending-2").fetchSemanticsNode().boundsInRoot.center
            compose.onNodeWithTag("pending-1").performTouchInput {
                down(center); advanceEventTime(700); moveBy(to - from); up()
            }
        } else {
            compose.onNodeWithTag("wallet").performTouchInput {
                down(Offset(center.x, top + 20f)); advanceEventTime(700); moveTo(Offset(center.x, bottom - 1f)); up()
            }
        }
        compose.runOnIdle { assertEquals("a later reorder must remain available", 2, calls) }
    }

    private fun verifyImmediateReverse(grid: Boolean) {
        val cards = (0 until 2).map {
            val id = "reverse-$it"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        val requests = mutableListOf<List<String>>()
        compose.setContent {
            val content: @androidx.compose.runtime.Composable (DisplayCard) -> Unit = { card ->
                Box(Modifier.fillMaxWidth().height(140.dp).testTag(card.entry.id)) { Text(card.entry.name) }
            }
            val reorder: (List<String>, (Boolean) -> Unit) -> Unit = { ids, done -> requests.add(ids); done(true) }
            if (grid) WalletGrid(cards, reorder, Modifier.testTag("wallet"), content = content)
            else WalletStack(cards, reorder, Modifier.testTag("wallet"), content = content)
        }
        if (grid) {
            val first = compose.onNodeWithTag("reverse-0").fetchSemanticsNode().boundsInRoot.center
            val second = compose.onNodeWithTag("reverse-1").fetchSemanticsNode().boundsInRoot.center
            compose.onNodeWithTag("reverse-0").performTouchInput { down(center); advanceEventTime(700); moveBy(second - first); up() }
            compose.waitForIdle()
            val from = compose.onNodeWithTag("reverse-0").fetchSemanticsNode().boundsInRoot.center
            val to = compose.onNodeWithTag("reverse-1").fetchSemanticsNode().boundsInRoot.center
            compose.onNodeWithTag("reverse-0").performTouchInput { down(center); advanceEventTime(700); moveBy(to - from); up() }
        } else {
            compose.onNodeWithTag("wallet").performTouchInput {
                down(Offset(center.x, top + 20f)); advanceEventTime(700); moveTo(Offset(center.x, bottom - 1f)); up()
            }
            compose.waitForIdle()
            val wallet = compose.onNodeWithTag("wallet").fetchSemanticsNode().boundsInRoot
            // After the first commit reverse-0 sits behind and only its bottom peek band is exposed.
            val band = compose.onNodeWithTag("reverse-0").fetchSemanticsNode().boundsInRoot
            val from = Offset(band.center.x, band.bottom - with(compose.density) { 26.dp.toPx() }) - wallet.topLeft
            compose.onNodeWithTag("wallet").performTouchInput {
                down(from); advanceEventTime(700); moveTo(Offset(center.x, top + 20f)); up()
            }
        }
        compose.runOnIdle { assertEquals(listOf(listOf("reverse-1", "reverse-0"), listOf("reverse-0", "reverse-1")), requests) }
    }

    @Test fun gridImmediateReverseCommitsBothOrders() = verifyImmediateReverse(true)
    @Test fun stackImmediateReverseCommitsBothOrders() = verifyImmediateReverse(false)

    @Test fun gridAdoptsConcurrentChangeAndCanReorderAgain() = verifyReorderWithConcurrentAddition(true)
    @Test fun stackAdoptsConcurrentChangeAndCanReorderAgain() = verifyReorderWithConcurrentAddition(false)
}
