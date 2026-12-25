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
        val first = top(0)
        assertEquals(with(compose.density) { WalletTopFadeHeight.toPx() }, first - stackTop, 1f)
        assertEquals(with(compose.density) { 56.dp.toPx() }, top(1) - first, 1f)
        assertEquals(with(compose.density) { 56.dp.toPx() }, top(2) - top(1), 1f)
        val middle = top(1)
        stack.performTouchInput { click(percentOffset(.5f, .23f)) }
        assertEquals(middle, top(1), 1f)
        assertEquals(with(compose.density) { 212.dp.toPx() }, top(2) - middle, 1f)
        stack.performTouchInput { click(percentOffset(.5f, .07f)) }
        assertEquals(with(compose.density) { 212.dp.toPx() }, top(1) - first, 1f)
        assertEquals(with(compose.density) { 56.dp.toPx() }, top(2) - top(1), 1f)
        compose.runOnIdle { assertEquals(emptyList<String>(), opened) }
        stack.performTouchInput { click(percentOffset(.5f, .3f)) }
        compose.runOnIdle { assertEquals(listOf("card-0"), opened) }
    }

    @Test fun expandingNearTheBottomScrollsTheFullFaceIntoView() {
        show(30)
        val stack = compose.onNodeWithTag("stack")
        val stackTop = stack.fetchSemanticsNode().boundsInRoot.top
        val bandCenter = compose.onNodeWithTag("card-6").fetchSemanticsNode().boundsInRoot.top - stackTop +
            with(compose.density) { 28.dp.toPx() }
        val heightPx = with(compose.density) { 500.dp.toPx() }
        stack.performTouchInput { click(percentOffset(.5f, bandCenter / heightPx)) }
        compose.onNodeWithTag("card-6").assertIsDisplayed().assertHeightIsEqualTo(200.dp)
        val face = compose.onNodeWithTag("card-6").fetchSemanticsNode().boundsInRoot
        assertEquals(with(compose.density) { 200.dp.toPx() }, face.height, 1f)
    }

    @Test fun frontCardSelectsBeforeOpeningWhileAnotherCardIsSelected() {
        val opened = mutableListOf<String>()
        show(3) { opened.add(it) }
        val stack = compose.onNodeWithTag("stack")
        stack.performTouchInput { click(percentOffset(.5f, .23f)) }
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        stack.performTouchInput { click(percentOffset(.5f, .7f)) }
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        stack.performTouchInput { click(percentOffset(.5f, .5f)) }
        compose.runOnIdle { assertEquals(listOf("card-2"), opened) }
    }

    @Test fun longStackStartsAtTopWithLastCardInFront() {
        val opened = mutableListOf<String>()
        show(30) { opened.add(it) }
        val stack = compose.onNodeWithTag("stack")
        fun top(id: Int) = compose.onNodeWithTag("card-$id").fetchSemanticsNode().boundsInRoot.top
        val stackTop = stack.fetchSemanticsNode().boundsInRoot.top
        assertEquals(with(compose.density) { WalletTopFadeHeight.toPx() }, top(0) - stackTop, 1f)
        assertEquals(with(compose.density) { 56.dp.toPx() }, top(1) - top(0), 1f)
        compose.onNodeWithTag("card-29").assertDoesNotExist()
        stack.performTouchInput { swipeUp() }
        compose.onNodeWithTag("card-0").assertDoesNotExist()
        stack.performScrollToIndex(29)
        val above = top(28)
        val last = top(29)
        assertEquals(with(compose.density) { 56.dp.toPx() }, last - above, 1f)
        compose.onNodeWithTag("card-29").assertIsDisplayed().assertHeightIsEqualTo(200.dp)
        compose.onNodeWithTag("card-29").performClick()
        compose.runOnIdle { assertEquals(listOf("card-29"), opened) }
    }
}
