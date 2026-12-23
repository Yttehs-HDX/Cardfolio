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

    private fun cardTopFromStackTop(id: String): Float =
        compose.onNodeWithTag(id).fetchSemanticsNode().boundsInRoot.top - stackTop()

    @Test fun firstCardIsForegroundAtTheBottomAndLaterCardsShowTheirTopsAbove() {
        val count = 5
        val cards = cards(count)
        compose.setContent {
            WalletStack(cards, Modifier.fillMaxSize().testTag("stack"), content = content(count))
        }
        compose.waitForIdle()
        val pageHeight = pageHeightPx()
        val peek = peekPx()
        val inset = insetPx()
        val frontTop = inset + (count - 1) * peek
        assertEquals(frontTop.toFloat(), cardTopFromStackTop("card-0"), 1f)
        assertEquals((frontTop - peek).toFloat(), cardTopFromStackTop("card-1"), 1f)
        assertEquals((frontTop - 2 * peek).toFloat(), cardTopFromStackTop("card-2"), 1f)

        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val x = image.width / 2
        assertEquals(Color.Blue, image[x, inset + 2 * peek + peek / 2])
        assertEquals(Color.Green, image[x, inset + 3 * peek + peek / 2])
        assertEquals(Color.Red, image[x, frontTop + pageHeight / 2])
    }

    @Test fun swipeDownAdvancesExactlyOneCardAndSwipeUpReturns() {
        val count = 5
        val cards = cards(count)
        compose.setContent {
            WalletStack(cards, Modifier.fillMaxSize().testTag("stack"), content = content(count))
        }
        compose.waitForIdle()
        val page = pageHeightPx()
        val swipeDistance = page * StackMath.DRAG_SCALE
        val peek = peekPx()
        val inset = insetPx()
        compose.onNodeWithTag("stack").performTouchInput {
            swipe(center, center + Offset(0f, swipeDistance), durationMillis = 250)
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val frontTop = inset + (count - 2) * peek
        assertEquals(Color.Green, image[image.width / 2, frontTop + page / 2])
        assertEquals(Color.Blue, image[image.width / 2, inset + 2 * peek + peek / 2])

        compose.onNodeWithTag("stack").performTouchInput {
            swipe(center, center + Offset(0f, -swipeDistance), durationMillis = 250)
        }
        compose.waitForIdle()
        val returned = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(Color.Red, returned[returned.width / 2, inset + (count - 1) * peek + page / 2])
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
        val target = (dragDistance / (page * StackMath.DRAG_SCALE)).roundToInt().coerceIn(0, cards.lastIndex)
        compose.onNodeWithTag("stack").performTouchInput {
            down(Offset(center.x, 40f))
            moveBy(Offset(0f, height - 80f))
            up()
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val frontTop = inset + (cards.lastIndex - target) * peek
        assertEquals(colors[target % colors.size], image[image.width / 2, frontTop + page / 2])
        if (target < cards.lastIndex) {
            assertEquals(colors[(target + 1) % colors.size], image[image.width / 2, frontTop - peek / 2])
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
            click(Offset(center.x, inset + 2.5f * peek))
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(Color.Green, image[image.width / 2, inset + 2 * peek + pageHeight / 2])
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
