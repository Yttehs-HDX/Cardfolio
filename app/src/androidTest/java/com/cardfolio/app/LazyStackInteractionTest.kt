package com.cardfolio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LazyStackInteractionTest {
    @get:Rule val compose = createComposeRule()

    private fun cards(count: Int) = (0 until count).map {
        val id = "card-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
    }

    private val colors = mapOf("card-0" to Color.Red, "card-1" to Color.Green, "card-2" to Color.Blue)

    private fun itemNode(index: Int) =
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex, index.toFloat())).fetchSemanticsNode()

    @Test fun frontCardIsDrawnOverTheBackCardAndItsBandShowsBelow() {
        val cards = cards(2)
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(200.dp).background(if (card.entry.id == "card-0") Color.Red else Color.Blue))
            }
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val x = image.width / 2
        val y = with(compose.density) { listOf(100.dp, 150.dp, 210.dp, 240.dp).map { it.toPx().toInt() } }
        assertEquals(Color.Red, image[x, y[0]])
        assertEquals(Color.Red, image[x, y[1]])
        assertEquals(Color.Blue, image[x, y[2]])
        assertEquals(Color.Blue, image[x, y[3]])
    }

    @Test fun singleCardFillsTheStack() {
        val cards = cards(1)
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(200.dp).testTag(card.entry.id).background(Color.Red))
            }
        }
        compose.waitForIdle()
        val stack = compose.onNodeWithTag("stack").fetchSemanticsNode()
        val card = itemNode(0)
        assertEquals(with(compose.density) { 200.dp.toPx() }, card.size.height.toFloat(), .5f)
        assertEquals(stack.positionInRoot.y, card.positionInRoot.y, .5f)
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val y = with(compose.density) { 190.dp.toPx().toInt() }
        assertEquals(Color.Red, image[image.width / 2, y])
    }

    @Test fun fiveCardsTileTheirBands() {
        val cards = cards(5)
        val bandColors = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow, Color.Magenta)
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                val index = card.entry.id.substringAfter("card-").toInt()
                Box(Modifier.fillMaxWidth().height(160.dp).testTag(card.entry.id).background(bandColors[index]))
            }
        }
        compose.waitForIdle()
        val stack = compose.onNodeWithTag("stack").fetchSemanticsNode()
        val last = itemNode(4)
        val contentHeight = with(compose.density) { 160.dp.toPx() + 4f * 52.dp.roundToPx() }
        assertEquals(contentHeight, (last.positionInRoot.y - stack.positionInRoot.y) + last.size.height, 1f)
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val x = image.width / 2
        val ys = with(compose.density) { listOf(80.dp, 186.dp, 238.dp, 290.dp, 342.dp).map { it.toPx().toInt() } }
        assertEquals(Color.Red, image[x, ys[0]])
        assertEquals(Color.Green, image[x, ys[1]])
        assertEquals(Color.Blue, image[x, ys[2]])
        assertEquals(Color.Yellow, image[x, ys[3]])
        assertEquals(Color.Magenta, image[x, ys[4]])
    }

    @Test fun tapsReachTheFrontCardAndTheExposedBand() {
        val cards = cards(2)
        var tapped: String? = null
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(200.dp).testTag(card.entry.id).clickable { tapped = card.entry.id })
            }
        }
        compose.onNodeWithTag("stack").performTouchInput { click(Offset(center.x, 100.dp.toPx())) }
        compose.runOnIdle { assertEquals("card-0", tapped) }
        compose.onNodeWithTag("stack").performTouchInput { click(Offset(center.x, 210.dp.toPx())) }
        compose.runOnIdle { assertEquals("card-1", tapped) }
    }

    @Test fun eachSlotIsTheFrontHeightOrOnePeekAndBandsFollowEachOther() {
        val cards = cards(2)
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(200.dp).testTag(card.entry.id))
            }
        }
        compose.waitForIdle()
        val front = itemNode(0)
        val back = itemNode(1)
        val contentHeight = with(compose.density) { 200.dp.toPx() }
        val peek = with(compose.density) { 52.dp.toPx() }
        assertEquals(contentHeight, front.size.height.toFloat(), .5f)
        assertEquals(peek, back.size.height.toFloat(), .5f)
        assertEquals(front.positionInRoot.y + front.size.height, back.positionInRoot.y, .5f)
    }

    @Test fun scrollingToTheLastCardStaysLazyAndDoesNotReorder() {
        val cards = cards(20)
        var composed = 0
        var reorders = 0
        compose.setContent {
            WalletStack(cards, { _, done -> reorders++; done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                remember(card.entry.id) { composed++ }
                Box(Modifier.fillMaxWidth().height(160.dp).testTag(card.entry.id))
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue("the start window composes fewer than all cards", composed < cards.size) }
        compose.onNodeWithTag("stack").performScrollToIndex(19)
        compose.onNodeWithTag("card-19").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, reorders) }
    }

    @Test fun fastSwipesScrollWithoutReordering() {
        val cards = cards(20)
        var reorders = 0
        compose.setContent {
            WalletStack(cards, { _, done -> reorders++; done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(160.dp).testTag(card.entry.id))
            }
        }
        repeat(4) { compose.onNodeWithTag("stack").performTouchInput { swipeUp(durationMillis = 120) } }
        compose.waitForIdle()
        compose.onNodeWithTag("card-0").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, reorders) }
    }

    @Test fun motionlessLongPressReleaseDoesNotClick() {
        val cards = cards(2)
        var clicks = 0
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(200.dp).testTag(card.entry.id).clickable { clicks++ })
            }
        }
        compose.onNodeWithTag("stack").performTouchInput {
            down(Offset(center.x, 50.dp.toPx()))
            advanceEventTime(700)
            up()
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, clicks) }
    }

    @Test fun reorderedFrontCardCoversTheOverlapAndItsBandShowsBelow() {
        val cards = cards(3)
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(160.dp).background(colors.getValue(card.entry.id)))
            }
        }
        compose.onNodeWithTag("stack").performTouchInput {
            down(Offset(center.x, 80.dp.toPx()))
            advanceEventTime(700)
            moveTo(Offset(center.x, 210.dp.toPx()))
            up()
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val x = image.width / 2
        val overlap = with(compose.density) { 100.dp.toPx().toInt() }
        val band = with(compose.density) { 180.dp.toPx().toInt() }
        assertEquals(Color.Green, image[x, overlap])
        assertEquals(Color.Red, image[x, band])
    }

    @Test fun frontCardStaysOnTopWhileScrolling() {
        val cards = cards(40)
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                Box(Modifier.fillMaxWidth().height(200.dp).testTag(card.entry.id).background(colors[card.entry.id] ?: Color.Gray))
            }
        }
        compose.waitForIdle()
        assertFrontOnTopAt(0.dp)
        scrollBy(20.dp)
        assertFrontOnTopAt(20.dp)
        scrollBy(60.dp)
        assertFrontOnTopAt(80.dp)
    }

    @Test fun backCardBandIsTintedByTheFrontCardShadow() {
        val cards = cards(2)
        compose.setContent {
            WalletStack(cards, { _, done -> done(true) }, Modifier.fillMaxSize().testTag("stack")) { card ->
                if (card.entry.id == "card-0") {
                    Surface(Modifier.fillMaxWidth().height(200.dp), color = Color.Red, shape = RoundedCornerShape(28.dp), shadowElevation = 16.dp) {}
                } else {
                    Box(Modifier.fillMaxWidth().height(200.dp).background(Color.Blue))
                }
            }
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val y = with(compose.density) { 204.dp.toPx().toInt() }
        assertNotEquals(Color.Blue, image[image.width / 2, y])
    }

    private fun scrollBy(scroll: Dp) {
        val px = with(compose.density) { scroll.toPx() }
        compose.onNodeWithTag("stack").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        compose.waitForIdle()
    }

    private fun assertFrontOnTopAt(scrolled: Dp) {
        val stack = compose.onNodeWithTag("stack").fetchSemanticsNode()
        val front = compose.onNodeWithTag("card-0").fetchSemanticsNode()
        val expected = -with(compose.density) { scrolled.toPx() }
        assertEquals(expected, front.positionInRoot.y - stack.positionInRoot.y, 1f)
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        val y = with(compose.density) { 65.dp.toPx().toInt() }
        assertEquals(Color.Red, image[image.width / 2, y])
    }
}
