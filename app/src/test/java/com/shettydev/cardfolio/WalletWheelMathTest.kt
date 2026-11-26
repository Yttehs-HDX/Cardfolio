package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletWheelMathTest {
    @Test fun orderedCardsAdvanceUpAndLeftFromTheRightMiddle() {
        val fan = WheelMath.fit(1080f, 2200f, 1080f, 1080f / BankCardAspectRatio, 48f, 72f, 48f, 168f)
        val cardWidth = 1080f * fan.widthFraction
        val cardHeight = cardWidth / BankCardAspectRatio
        val first = WheelMath.position(0f, 1080f, fan.viewportHeight, cardWidth, cardHeight, 168f, fan.centerX, fan.centerY)
        val second = WheelMath.position(1f, 1080f, fan.viewportHeight, cardWidth, cardHeight, 168f, fan.centerX, fan.centerY)
        val last = WheelMath.position(6f, 1080f, fan.viewportHeight, cardWidth, cardHeight, 168f, fan.centerX, fan.centerY)

        assertEquals(fan.centerY, first.y + cardHeight / 2f, 0.01f)
        assertEquals(1032f - cardWidth, first.x, 0.01f)
        assertTrue("second card moves left", second.x < first.x)
        assertTrue("second card moves up", second.y < first.y)
        assertTrue("fan reaches the left side", last.x < 30f)
        assertTrue("fan ends above the foreground", last.y < first.y - cardHeight)
        assertTrue("foreground stays inside the right edge", first.x + cardWidth <= 1080f)
        assertTrue("foreground stays above the bottom edge", first.y + cardHeight <= 2200f)
    }

    @Test fun narrowScreensStillFitTheForegroundCard() {
        val fan = WheelMath.fit(320f, 480f, 320f, 320f / BankCardAspectRatio, 32f, 24f, 16f, 56f)
        val cardWidth = 320f * fan.widthFraction
        val point = WheelMath.position(0f, 320f, fan.viewportHeight, cardWidth, cardWidth / BankCardAspectRatio, 56f, fan.centerX, fan.centerY)

        assertTrue("card uses most of the available width", fan.widthFraction >= 0.5f)
        assertTrue("card starts inside the viewport", point.x >= 0f)
        assertTrue("card ends inside the viewport", point.x + cardWidth <= 320f)
        assertTrue("card stays below the top", point.y >= 0f)
        assertTrue("card stays above the bottom", point.y + cardWidth / BankCardAspectRatio <= 480f)
    }

    @Test fun fanAnglesStayWithinTheUpperSemicircle() {
        val fan = WheelMath.fit(1080f, 2200f, 1080f, 1080f / BankCardAspectRatio, 48f, 72f, 48f, 168f)
        val cardWidth = 1080f * fan.widthFraction
        val cardHeight = cardWidth / BankCardAspectRatio
        val points = (0..6).map { distance ->
            WheelMath.position(distance.toFloat(), 1080f, fan.viewportHeight, cardWidth, cardHeight, 168f, fan.centerX, fan.centerY)
        }

        assertEquals(0f, points.first().rotation, 0.001f)
        assertEquals(-90f, points.last().rotation, 0.001f)
        assertTrue(points.zipWithNext().all { (earlier, later) -> later.x <= earlier.x && later.y <= earlier.y })
    }
}
