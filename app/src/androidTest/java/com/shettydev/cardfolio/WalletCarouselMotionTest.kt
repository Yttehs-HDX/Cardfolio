package com.shettydev.cardfolio

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.abs

class WalletCarouselMotionTest {
    @get:Rule val compose = createComposeRule()

    private fun cards(count: Int, prefix: String = "motion") = (0 until count).map {
        val id = "$prefix-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
    }

    private fun content(height: Int = 140): @Composable (DisplayCard) -> Unit = { card ->
        Box(Modifier.fillMaxWidth().height(height.dp).testTag(card.entry.id))
    }

    private fun centeredId(cards: List<DisplayCard>): String {
        val center = compose.onNodeWithTag("carousel").fetchSemanticsNode().boundsInRoot.center.x
        val distances = cards.mapNotNull { card ->
            compose.onAllNodes(hasTestTag(card.entry.id)).fetchSemanticsNodes().firstOrNull()
                ?.let { card.entry.id to abs(it.boundsInRoot.center.x - center) }
        }
        val nearest = distances.minByOrNull { it.second } ?: error("carousel has no visible card")
        assertTrue("settled card is centered, distance=${nearest.second}", nearest.second < 6f)
        return nearest.first
    }

    @Test fun centeredCardStacksSideCardsBehindIt() {
        val cards = cards(6)
        compose.setContent { WalletCarousel(cards, Modifier.testTag("carousel"), content()) }
        val root = compose.onNodeWithTag("carousel").fetchSemanticsNode().boundsInRoot
        val centered = compose.onNodeWithTag("motion-0").fetchSemanticsNode().boundsInRoot
        assertEquals(root.center.x, centered.center.x, 2f)
        assertEquals(root.width * CarouselMath.CARD_WIDTH_FRACTION, centered.width, 2f)
        val side = compose.onNodeWithTag("motion-1").fetchSemanticsNode().boundsInRoot
        assertTrue("side card is tucked behind the centered card", side.left < centered.right)
        assertTrue("side card peeks in at the screen edge", side.right >= root.right - 1f)
        compose.onNodeWithTag("motion-2").assertIsNotDisplayed()
    }

    @Test fun slowShortDragReturnsToCenteredCard() {
        val cards = cards(5)
        compose.setContent { WalletCarousel(cards, Modifier.testTag("carousel"), content()) }
        compose.onNodeWithTag("carousel").performTouchInput {
            down(percentOffset(.75f, .5f))
            advanceEventTime(300)
            moveBy(Offset(-width * .05f, 0f))
            advanceEventTime(300)
            moveBy(Offset(-width * .06f, 0f))
            advanceEventTime(600)
            up()
        }
        compose.mainClock.advanceTimeBy(1000)
        assertEquals("motion-0", centeredId(cards))
    }

    @Test fun dragPastSwitchThresholdAdvancesOneCard() {
        val cards = cards(5)
        compose.setContent { WalletCarousel(cards, Modifier.testTag("carousel"), content()) }
        compose.onNodeWithTag("carousel").performTouchInput {
            down(percentOffset(.8f, .5f))
            advanceEventTime(200)
            moveBy(Offset(-width * .05f, 0f))
            advanceEventTime(400)
            moveBy(Offset(-width * .35f, 0f))
            advanceEventTime(600)
            up()
        }
        compose.mainClock.advanceTimeBy(1500)
        assertEquals("motion-1", centeredId(cards))
    }

    @Test fun fastFlingAdvancesOneCard() {
        val cards = cards(6)
        compose.setContent { WalletCarousel(cards, Modifier.testTag("carousel"), content()) }
        compose.onNodeWithTag("carousel").performTouchInput {
            swipe(percentOffset(.8f, .5f), percentOffset(.2f, .5f), durationMillis = 90)
        }
        compose.mainClock.advanceTimeBy(2000)
        assertEquals("motion-1", centeredId(cards))
    }

    @Test fun boundaryDampsDragAndSpringsBack() {
        val cards = cards(4)
        compose.setContent { WalletCarousel(cards, Modifier.testTag("carousel"), content()) }
        compose.onNodeWithTag("carousel").performTouchInput {
            down(percentOffset(.3f, .5f))
            advanceEventTime(150)
            moveBy(Offset(width * .04f, 0f))
            advanceEventTime(400)
            moveBy(Offset(width * .5f, 0f))
        }
        val cap = 18f * InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        val center = compose.onNodeWithTag("carousel").fetchSemanticsNode().boundsInRoot.center.x
        val card = compose.onNodeWithTag("motion-0").fetchSemanticsNode().boundsInRoot.center.x
        val shift = card - center
        assertTrue("damped shift=$shift cap=$cap", shift > 0f && shift <= cap + 2f)
        compose.onNodeWithTag("carousel").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(2000)
        assertEquals("motion-0", centeredId(cards))
    }

    @Test fun interruptedSnapFreezesThenTapResumes() {
        val cards = cards(5)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent { WalletCarousel(cards, Modifier.testTag("carousel"), content()) }
            compose.mainClock.advanceTimeBy(500)
            compose.onNodeWithTag("carousel").performTouchInput {
                down(percentOffset(.8f, .5f))
                advanceEventTime(200)
                moveBy(Offset(-width * .05f, 0f))
                advanceEventTime(400)
                moveBy(Offset(-width * .35f, 0f))
                advanceEventTime(600)
                up()
            }
            compose.mainClock.advanceTimeBy(70)
            compose.onNodeWithTag("carousel").performTouchInput { down(center) }
            val carouselCenter = compose.onNodeWithTag("carousel").fetchSemanticsNode().boundsInRoot.center.x
            val before = compose.onNodeWithTag("motion-1").fetchSemanticsNode().boundsInRoot.center.x
            assertTrue("snap is interrupted off center", abs(before - carouselCenter) > 10f)
            compose.mainClock.advanceTimeBy(2000)
            val after = compose.onNodeWithTag("motion-1").fetchSemanticsNode().boundsInRoot.center.x
            assertEquals(before, after, 2f)
            compose.onNodeWithTag("carousel").performTouchInput { up() }
            compose.mainClock.advanceTimeBy(2000)
            assertEquals("motion-1", centeredId(cards))
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun framesRenderCardColorsAndPersistScreenshots() {
        val blue = Color(0xFF2F6FED)
        val red = Color(0xFFE5484D)
        val cards = listOf(
            DisplayCard(WalletEntry("shot-0", "shot-0", "shot-0", "", ""), CardFace("shot-0", "/missing")),
            DisplayCard(WalletEntry("shot-1", "shot-1", "shot-1", "", ""), CardFace("shot-1", "/missing"))
        )
        compose.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                WalletCarousel(cards, Modifier.testTag("carousel")) { card ->
                    Box(
                        Modifier.fillMaxWidth().height(150.dp)
                            .background(if (card.entry.id == "shot-0") blue else red)
                    )
                }
            }
        }
        val idle = captureCarousel()
        assertColor(blue, idle.getPixel(idle.width / 2, idle.height / 2))
        assertColor(Color.Black, idle.getPixel(2, idle.height / 2))
        save(idle, "carousel-idle.png")

        compose.onNodeWithTag("carousel").performTouchInput {
            swipe(percentOffset(.8f, .5f), percentOffset(.2f, .5f), durationMillis = 120)
        }
        compose.mainClock.advanceTimeBy(2000)
        val settled = captureCarousel()
        assertColor(red, settled.getPixel(settled.width / 2, settled.height / 2))
        assertColor(Color.Black, settled.getPixel(settled.width - 3, settled.height / 2))
        save(settled, "carousel-fling.png")
    }

    private fun captureCarousel(): Bitmap =
        compose.onNodeWithTag("carousel").captureToImage().asAndroidBitmap()

    private fun save(bitmap: Bitmap, name: String) {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        File(cache, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun assertColor(expected: Color, actual: Int, tolerance: Int = 16) {
        val argb = expected.toArgb()
        listOf(16 to "red", 8 to "green", 0 to "blue").forEach { (shift, channel) ->
            val difference = abs(((argb shr shift) and 0xFF) - ((actual shr shift) and 0xFF))
            assertTrue(
                "$channel channel off by $difference: expected ${Integer.toHexString(argb)}, actual ${Integer.toHexString(actual)}",
                difference <= tolerance
            )
        }
    }
}
