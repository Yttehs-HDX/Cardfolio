package com.shettydev.cardfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WalletStackOverflowTest {
    @get:Rule val compose = createComposeRule()

    private val colors = listOf(
        Color.Red,
        Color.Green,
        Color.Blue,
        Color.Yellow,
        Color.Magenta,
        Color.Cyan,
        Color.DarkGray,
        Color.LightGray,
        Color(0xFF800000),
        Color(0xFF008000),
    )

    private fun cards(count: Int) = (0 until count).map {
        val id = "card-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing", ratio = 1.586f))
    }

    private fun content(): @androidx.compose.runtime.Composable (DisplayCard) -> Unit = { card ->
        val index = card.entry.id.substringAfter("card-").toInt()
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.586f).background(colors[index % colors.size])
                .testTag(card.entry.id)
        )
    }

    private fun px(value: Float): Float = with(compose.density) { value.dp.toPx() }

    @Test fun scrollingBandsRevealsCardsAboveTheForegroundWhileOverflowing() {
        val count = 24
        val cards = cards(count)
        compose.setContent {
            WalletStack(
                cards,
                Modifier.fillMaxWidth().height(500.dp).testTag("stack"),
                content = content(),
            )
        }
        compose.waitForIdle()
        val stack = compose.onNodeWithTag("stack").fetchSemanticsNode()
        val width = stack.boundsInRoot.width
        val height = stack.boundsInRoot.height

        // Overflow keeps card 0 fully visible at the bottom initially.
        val topEdge = px(22f)
        val bottom = (height - px(20f)).toInt()
        val initial = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(Color.Red, initial[width.toInt() / 2, bottom])

        // Dragging down on the exposed bands scrolls the pile to its top.
        compose.onNodeWithTag("stack").performTouchInput {
            down(Offset(center.x, px(30f)))
            moveBy(Offset(0f, px(430f)))
            up()
        }
        compose.waitForIdle()
        val scrolledToTop = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(colors[(count - 1) % colors.size], scrolledToTop[width.toInt() / 2, topEdge.toInt()])

        // Dragging up on the bands scrolls back so the foreground card is visible again.
        compose.onNodeWithTag("stack").performTouchInput {
            down(Offset(center.x, px(460f)))
            moveBy(Offset(0f, -px(430f)))
            up()
        }
        compose.waitForIdle()
        val scrolledBack = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(Color.Red, scrolledBack[width.toInt() / 2, bottom])
    }

    @Test fun draggingTheForegroundCardStillPagesWhenThePileOverflows() {
        val count = 24
        val cards = cards(count)
        compose.setContent {
            WalletStack(
                cards,
                Modifier.fillMaxWidth().height(500.dp).testTag("stack"),
                content = content(),
            )
        }
        compose.waitForIdle()
        val stack = compose.onNodeWithTag("stack").fetchSemanticsNode()
        val width = stack.boundsInRoot.width
        val height = stack.boundsInRoot.height
        val page = compose.onNodeWithTag("card-0").fetchSemanticsNode().boundsInRoot.height

        compose.onNodeWithTag("stack").performTouchInput {
            down(Offset(center.x, px(300f)))
            moveBy(Offset(0f, page * StackMath.DRAG_SCALE))
            up()
        }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("stack").captureToImage().toPixelMap()
        assertEquals(
            Color.Green,
            image[width.toInt() / 2, (height - px(20f)).toInt()],
        )
    }
}
