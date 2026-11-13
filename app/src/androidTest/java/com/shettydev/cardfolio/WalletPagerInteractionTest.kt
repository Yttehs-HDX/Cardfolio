package com.shettydev.cardfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import kotlin.math.roundToInt

class WalletPagerInteractionTest {
    @get:Rule val compose = createComposeRule()

    private val colors = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow, Color.Magenta)
    private fun cards(count: Int) = (0 until count).map {
        val id = "card-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing", ratio = 1.586f))
    }

    private fun content(count: Int): @androidx.compose.runtime.Composable (DisplayCard) -> Unit = { card ->
        val index = card.entry.id.substringAfter("card-").toInt()
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.586f).background(colors[index % colors.size])
                .testTag(card.entry.id)
        )
    }

    private fun pageHeightPx(): Int =
        compose.onNodeWithTag("card-0").fetchSemanticsNode().boundsInRoot.height.toInt()

    private fun peekPx(): Int = with(compose.density) { 52.dp.roundToPx() }

    private fun insetPx(): Int = with(compose.density) { WalletTopFadeHeight.roundToPx() }

    private fun stackTop(): Float =
        compose.onNodeWithTag("stack").fetchSemanticsNode().boundsInRoot.top

    @Test fun firstCardIsForegroundAndLaterCardsOnlyShowTheirEdges() {
        val cards = cards(5)
        compose.setContent {
            WalletStack(cards, Modifier.fillMaxSize().testTag("stack"), content = content(5))
        }
        compose.waitForIdle()
        val pageHeight = pageHeightPx()
        val peek = peekPx()
        val inset = insetPx()
        assertEquals(inset.toFloat(), compose.onNodeWithTag("card-0").fetchSemanticsNode().boundsInRoot.top - stackTop(), 1f)
        assertEquals((inset + peek).toFloat(), compose.onNodeWithTag("card-1").fetchSemanticsNode().boundsInRoot.top - stackTop(), 1f)
        assertEquals((inset + 2 * peek).toFloat(), compose.onNodeWithTag("card-2").fetchSemanticsNode().boundsInRoot.top - stackTop(), 1f)

        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val x = image.width / 2
        assertEquals(Color.Red, image[x, inset + pageHeight / 2])
        assertEquals(Color.Green, image[x, inset + pageHeight + peek / 2])
        assertEquals(Color.Blue, image[x, inset + pageHeight + peek + peek / 2])
    }

    @Test fun swipeUpAdvancesExactlyOneCardAndSwipeDownReturns() {
        val cards = cards(5)
        compose.setContent {
            WalletStack(cards, Modifier.fillMaxSize().testTag("stack"), content = content(5))
        }
        compose.waitForIdle()
        val page = pageHeightPx()
        val swipeDistance = page * STACK_DRAG_SCALE
        val peek = peekPx()
        val inset = insetPx()
        compose.onNodeWithTag("stack").performTouchInput {
            swipe(center, center + Offset(0f, -swipeDistance), durationMillis = 250)
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(Color.Green, image[image.width / 2, inset + page / 2])
        assertEquals((inset + peek).toFloat(), compose.onNodeWithTag("card-2").fetchSemanticsNode().boundsInRoot.top - stackTop(), 1f)

        compose.onNodeWithTag("stack").performTouchInput {
            swipe(center, center + Offset(0f, swipeDistance), durationMillis = 250)
        }
        compose.waitForIdle()
        val returned = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(Color.Red, returned[returned.width / 2, inset + page / 2])
    }

    @Test fun oneContinuousDragCanPassSeveralCards() {
        val cards = cards(6)
        compose.setContent {
            WalletStack(cards, Modifier.fillMaxSize().testTag("stack"), content = content(6))
        }
        compose.waitForIdle()
        val page = pageHeightPx()
        val inset = insetPx()
        val peek = peekPx()
        val dragDistance = compose.onNodeWithTag("stack").fetchSemanticsNode().size.height.toFloat() - 80f
        val target = (dragDistance / (page * STACK_DRAG_SCALE)).roundToInt().coerceIn(0, cards.lastIndex)
        compose.onNodeWithTag("stack").performTouchInput {
            down(Offset(center.x, height - 40f))
            moveBy(Offset(0f, -(height - 80f)))
            up()
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(colors[target % colors.size], image[image.width / 2, inset + page / 2])
        if (target < cards.lastIndex) {
            assertEquals((inset + peek).toFloat(), compose.onNodeWithTag("card-${target + 1}").fetchSemanticsNode().boundsInRoot.top - stackTop(), 1f)
        }
    }

    @Test fun tappingAnExposedEdgeSelectsThatCard() {
        val cards = cards(4)
        compose.setContent {
            WalletStack(cards, Modifier.fillMaxSize().testTag("stack"), content = content(4))
        }
        compose.waitForIdle()
        val pageHeight = pageHeightPx()
        val peek = peekPx()
        val inset = insetPx()
        compose.onNodeWithTag("stack").performTouchInput {
            click(Offset(center.x, inset + pageHeight + peek / 2f))
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(Color.Green, image[image.width / 2, inset + pageHeight / 2])
    }

    @Test fun activeCardCanStillBeClicked() {
        val cards = cards(3)
        var clicked = 0
        compose.setContent {
            WalletStack(cards, Modifier.fillMaxSize().testTag("stack")) { card ->
                val index = card.entry.id.substringAfter("card-").toInt()
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1.586f).background(colors[index])
                        .testTag(card.entry.id)
                        .clickable { clicked++ }
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("card-0").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicked) }
    }
}
