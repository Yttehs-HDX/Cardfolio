package com.shettydev.cardfolio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WalletStackOverflowTest {
    @get:Rule val compose = createComposeRule()

    private fun show(count: Int, open: (String) -> Unit = {}) {
        val cards = List(count) {
            val id = "card-$it"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        compose.setContent {
            WalletStack(
                cards,
                Modifier.fillMaxWidth().height(500.dp).testTag("stack"),
                onOpen = { open(it.entry.id) },
            ) { card, activate ->
                Box(Modifier.fillMaxWidth().height(200.dp).testTag(card.entry.id).clickable(onClick = activate))
            }
        }
    }

    @Test fun firstTapMakesRoomAndOnlyTheSecondTapOpensDetails() {
        val opened = mutableListOf<String>()
        show(3) { opened.add(it) }
        val stack = compose.onNodeWithTag("stack")
        fun top(id: Int) = compose.onNodeWithTag("card-$id").fetchSemanticsNode().boundsInRoot.top
        val stackTop = stack.fetchSemanticsNode().boundsInRoot.top
        val front = top(0)
        assertEquals(with(compose.density) { WalletTopFadeHeight.toPx() }, front - stackTop, 1f)
        val second = top(1)
        assertEquals(with(compose.density) { 200.dp.toPx() }, second - front, 1f)
        assertEquals(with(compose.density) { 56.dp.toPx() }, top(2) - second, 1f)
        stack.performTouchInput { click(percentOffset(.5f, .52f)) }
        assertEquals(second, top(1), 1f)
        assertEquals(with(compose.density) { 212.dp.toPx() }, top(2) - second, 1f)
        compose.runOnIdle { assertEquals(emptyList<String>(), opened) }
        stack.performTouchInput { click(percentOffset(.5f, .6f)) }
        compose.runOnIdle { assertEquals(listOf("card-1"), opened) }
    }

    @Test fun expandingNearTheBottomScrollsTheFullFaceIntoView() {
        show(30)
        compose.onNodeWithTag("card-4").performClick()
        compose.onNodeWithTag("card-4").assertIsDisplayed().assertHeightIsEqualTo(200.dp)
        val face = compose.onNodeWithTag("card-4").fetchSemanticsNode().boundsInRoot
        assertEquals(with(compose.density) { 200.dp.toPx() }, face.height, 1f)
    }

    @Test fun frontCardSelectsBeforeOpeningWhileAnotherCardIsSelected() {
        val opened = mutableListOf<String>()
        show(3) { opened.add(it) }
        val stack = compose.onNodeWithTag("stack")
        stack.performTouchInput { click(percentOffset(.5f, .52f)) }
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        stack.performTouchInput { click(percentOffset(.5f, .2f)) }
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        val front = compose.onNodeWithTag("card-0").fetchSemanticsNode().boundsInRoot.top
        val next = compose.onNodeWithTag("card-1").fetchSemanticsNode().boundsInRoot.top
        assertEquals(with(compose.density) { 212.dp.toPx() }, next - front, 1f)
        stack.performTouchInput { click(percentOffset(.5f, .25f)) }
        compose.runOnIdle { assertEquals(listOf("card-0"), opened) }
    }

    @Test fun longStackStartsWithTheFirstCardFullyVisibleAndReadyToOpen() {
        val opened = mutableListOf<String>()
        show(30) { opened.add(it) }
        val stack = compose.onNodeWithTag("stack")
        val stackTop = stack.fetchSemanticsNode().boundsInRoot.top
        val front = compose.onNodeWithTag("card-0").fetchSemanticsNode().boundsInRoot
        assertEquals(with(compose.density) { 200.dp.toPx() }, front.height, 1f)
        assertEquals(with(compose.density) { WalletTopFadeHeight.toPx() }, front.top - stackTop, 1f)
        val second = compose.onNodeWithTag("card-1").fetchSemanticsNode().boundsInRoot.top
        assertEquals(with(compose.density) { 200.dp.toPx() }, second - front.top, 1f)
        compose.onNodeWithTag("card-29").assertDoesNotExist()
        compose.onNodeWithTag("card-0").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("card-0"), opened) }
        stack.performTouchInput { swipeUp() }
        compose.onNodeWithTag("card-0").assertDoesNotExist()
        stack.performScrollToIndex(29)
        val above = compose.onNodeWithTag("card-28").fetchSemanticsNode().boundsInRoot.top
        val last = compose.onNodeWithTag("card-29").fetchSemanticsNode().boundsInRoot.top
        assertEquals(with(compose.density) { 56.dp.toPx() }, last - above, 1f)
        compose.onNodeWithTag("card-0").assertDoesNotExist()
        stack.performTouchInput { swipeDown() }
        compose.onNodeWithTag("card-29").assertDoesNotExist()
    }
}
