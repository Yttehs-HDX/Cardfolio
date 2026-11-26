package com.shettydev.cardfolio

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.abs

class WalletWheelTest {
    @get:Rule val compose = createComposeRule()

    private fun cards(count: Int = 8) = (0 until count).map {
        val id = "wheel-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
    }

    private fun content(): @Composable (DisplayCard) -> Unit = { card ->
        Box(
            Modifier.fillMaxWidth().aspectRatio(BankCardAspectRatio).testTag(card.entry.id)
                .background(if (card.entry.id == "wheel-0") Color(0xFF2F6FED) else Color(0xFFE5484D))
                .clickable { },
        )
    }

    private fun accessibilityWheel() =
        compose.onNode(hasContentDescription("卡片沿右侧中心呈半圆展开；上下滑动旋转", substring = true))

    @Test fun cardsFanUpAndLeftAndKeepTheFirstCardOnTop() {
        val cards = cards()
        compose.setContent { MaterialTheme { WalletWheel(cards(7), Modifier.testTag("wheel"), content()) } }
        compose.waitForIdle()
        val root = compose.onNodeWithTag("wheel").fetchSemanticsNode().boundsInRoot
        val first = compose.onNodeWithTag("wheel-0").fetchSemanticsNode().boundsInRoot
        val second = compose.onNodeWithTag("wheel-1").fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithTag("wheel-4").fetchSemanticsNode().boundsInRoot

        assertTrue("foreground is on the right", first.center.x > root.center.x)
        assertTrue("foreground is below the middle", first.center.y > root.center.y)
        assertTrue("fan reaches the left half", last.left < root.left + root.width * .35f)
        assertTrue("fan reaches the upper half", last.top < root.top + root.height * .5f)
    }

    @Test fun tappingAnExposedCardBringsItToTheForeground() {
        val cards = cards(4)
        compose.setContent { MaterialTheme { WalletWheel(cards, Modifier.testTag("wheel"), content()) } }
        val foreground = compose.onNodeWithTag("wheel-0").fetchSemanticsNode().boundsInRoot
        val exposed = compose.onNodeWithTag("wheel-1").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("wheel").performTouchInput {
            click(Offset(exposed.left + 20f, foreground.top + 20f))
        }
        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 2 张，共 4 张；上下滑动旋转")
        )
    }

    @Test fun draggingKeepsTheWheelWithinTheCardBounds() {
        val cards = cards()
        compose.setContent { MaterialTheme { WalletWheel(cards, Modifier.testTag("wheel"), content()) } }
        compose.onNodeWithTag("wheel").performTouchInput {
            down(center)
            moveBy(Offset(0f, -height * 1.5f))
            up()
        }
        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转")
        )
        compose.onNodeWithTag("wheel").performTouchInput {
            down(center)
            moveBy(Offset(0f, height * 1.5f))
            up()
        }
        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 1 张，共 8 张；上下滑动旋转")
        )
    }

    @Test fun swipeRotatesTheFanAndTapOpensTheForegroundCard() {
        val cards = cards()
        val opened = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                WalletWheel(cards, Modifier.testTag("wheel")) { card ->
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(BankCardAspectRatio).testTag(card.entry.id)
                            .clickable { opened += card.entry.id },
                    )
                }
            }
        }
        val wheel = compose.onNodeWithTag("wheel")
        wheel.performTouchInput { swipe(center, center + Offset(0f, -100f), durationMillis = 180) }
        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 2 张，共 8 张；上下滑动旋转")
        )
        compose.onNodeWithTag("wheel-1").performClick()
        compose.runOnIdle { assertEquals(listOf("wheel-1"), opened) }
    }

    @Test fun accessibilityScrollAndCustomActionsRotateWithoutChangingOrder() {
        val cards = cards()
        compose.setContent { MaterialTheme { WalletWheel(cards, Modifier.testTag("wheel"), content()) } }
        val wheel = accessibilityWheel()
        val next = wheel.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "下一张卡片" }
        compose.runOnIdle { next.action() }
        compose.mainClock.advanceTimeBy(1000)
        wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 2 张，共 8 张；上下滑动旋转"))
        val scroll = wheel.fetchSemanticsNode().config[SemanticsActions.ScrollBy]
        compose.runOnIdle { scroll.action!!.invoke(0f, 168f) }
        compose.mainClock.advanceTimeBy(1000)
        wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 1 张，共 8 张；上下滑动旋转"))
        compose.runOnIdle { assertEquals((0 until 8).map { "wheel-$it" }, cards.map { it.entry.id }) }
    }

    @Test fun narrowLayoutKeepsEveryRenderedCardInsideTheViewport() {
        val cards = cards()
        compose.setContent { MaterialTheme { WalletWheel(cards, Modifier.testTag("wheel"), content()) } }
        val root = compose.onNodeWithTag("wheel").fetchSemanticsNode().boundsInRoot
        compose.onAllNodes((0..6).map { hasTestTag("wheel-$it") }.reduce { acc, matcher -> acc or matcher })
            .fetchSemanticsNodes().forEach { card ->
                assertTrue("left=${card.boundsInRoot.left} root=$root", card.boundsInRoot.left >= root.left - 2f)
                assertTrue("right=${card.boundsInRoot.right} root=$root", card.boundsInRoot.right <= root.right + 2f)
                assertTrue("top=${card.boundsInRoot.top} root=$root", card.boundsInRoot.top >= root.top - 2f)
                assertTrue("bottom=${card.boundsInRoot.bottom} root=$root", card.boundsInRoot.bottom <= root.bottom + 2f)
            }
    }

    @Test fun framesRenderTheRightCenteredFanAndPersistScreenshots() {
        compose.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                MaterialTheme { WalletWheel(cards(4), Modifier.testTag("wheel"), content()) }
            }
        }
        val wheel = compose.onNodeWithTag("wheel")
        val initial = wheel.captureToImage().asAndroidBitmap()
        save(initial, "wheel-idle.png")
        val foreground = compose.onNodeWithTag("wheel-0").fetchSemanticsNode().boundsInRoot
        val blue = Color(0xFF2F6FED).toArgb()
        assertTrue("foreground renders its own card color", colorDistance(initial.getPixel(foreground.center.x.toInt(), foreground.center.y.toInt()), blue) < 40f)

        val next = accessibilityWheel().fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .single { it.label == "下一张卡片" }
        compose.runOnIdle { next.action() }
        compose.mainClock.advanceTimeBy(1000)
        compose.onAllNodes((0..3).map { hasTestTag("wheel-$it") }.reduce { acc, matcher -> acc or matcher })
            .assertCountEquals(4)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 2 张，共 4 张；上下滑动旋转")
        )
        val rotated = wheel.captureToImage().asAndroidBitmap()
        save(rotated, "wheel-rotated.png")
        assertTrue("rotation changes the rendered fan", !initial.sameAs(rotated))
    }

    private fun save(bitmap: Bitmap, name: String) {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        File(cache, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun colorDistance(expected: Int, actual: Int): Float {
        var squared = 0.0
        for (channel in 0..2) {
            val shift = 16 - channel * 8
            val delta = abs(((expected shr shift) and 0xFF) - ((actual shr shift) and 0xFF)).toDouble()
            squared += delta * delta
        }
        return kotlin.math.sqrt(squared).toFloat()
    }
}
