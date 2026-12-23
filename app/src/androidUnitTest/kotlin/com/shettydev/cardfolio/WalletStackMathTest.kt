package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Test

class WalletStackMathTest {
    @Test fun frontCardSitsAtRest() {
        assertEquals(StackVisual(0f, 1f, 2f), StackMath.visual(0f, pagePx = 200f, peekPx = 50f))
    }

    @Test fun cardsBehindPeekAboveTheFrontAtFullWidth() {
        assertEquals(StackVisual(-50f, 1f, 1.5f), StackMath.visual(1f, pagePx = 200f, peekPx = 50f))
        assertEquals(StackVisual(-100f, 1f, 1f), StackMath.visual(2f, pagePx = 200f, peekPx = 50f))
        assertEquals(StackVisual(-150f, 1f, .5f), StackMath.visual(3f, pagePx = 200f, peekPx = 50f))
        assertEquals(StackVisual(-200f, 1f, 0f), StackMath.visual(4f, pagePx = 200f, peekPx = 50f))
    }

    @Test fun passedCardsSlideDownAndFadeOut() {
        assertEquals(StackVisual(200f, 0f, 1f), StackMath.visual(-1f, pagePx = 200f, peekPx = 50f))
        assertEquals(StackVisual(400f, 0f, 0f), StackMath.visual(-2f, pagePx = 200f, peekPx = 50f))
        assertEquals(StackVisual(600f, 0f, 0f), StackMath.visual(-3f, pagePx = 200f, peekPx = 50f))
    }

    @Test fun followScrollIsZeroWhenThePileFits() {
        assertEquals(0f, StackMath.followScroll(0f, 19, 8f, 29.4f, 239f, 900f), .001f)
        assertEquals(0f, StackMath.followScroll(5f, 19, 8f, 29.4f, 239f, 900f), .001f)
    }

    @Test fun followScrollKeepsTheForegroundCardVisible() {
        assertEquals(420f, StackMath.followScroll(0f, 29, 8f, 28f, 200f, 600f), .001f)
        assertEquals(140f, StackMath.followScroll(10f, 29, 8f, 28f, 200f, 600f), .001f)
        assertEquals(0f, StackMath.followScroll(15f, 29, 8f, 28f, 200f, 600f), .001f)
        assertEquals(0f, StackMath.followScroll(0f, 0, 8f, 28f, 200f, 600f), .001f)
        assertEquals(0f, StackMath.followScroll(0f, 29, 8f, 28f, 200f, 0f), .001f)
    }

    @Test fun peekShrinksOnlyWhenTheWholeStackWouldNotFit() {
        assertEquals(50f, StackMath.fittedPeekPx(900f, 8f, 200f, 5, 50f, 28f), .001f)
        assertEquals(173f, StackMath.fittedPeekPx(900f, 8f, 200f, 5, 200f, 28f), .001f)
        assertEquals(28f, StackMath.fittedPeekPx(300f, 8f, 200f, 5, 50f, 28f), .001f)
        assertEquals(50f, StackMath.fittedPeekPx(900f, 8f, 200f, 1, 50f, 28f), .001f)
        assertEquals(50f, StackMath.fittedPeekPx(0f, 8f, 200f, 5, 50f, 28f), .001f)
    }

    @Test fun slowReleaseRoundsToTheNearestCard() {
        assertEquals(0, StackMath.snapTarget(0.4f, anchor = 0, velocityCards = 0f, lastIndex = 9))
        assertEquals(1, StackMath.snapTarget(0.6f, anchor = 0, velocityCards = 0f, lastIndex = 9))
        assertEquals(9, StackMath.snapTarget(12f, anchor = 0, velocityCards = 0f, lastIndex = 9))
    }

    @Test fun flickCarriesOneCardPastTheAnchorWithoutDoubleAdvancing() {
        assertEquals(1, StackMath.snapTarget(0.1f, anchor = 0, velocityCards = 3f, lastIndex = 9))
        assertEquals(1, StackMath.snapTarget(1f, anchor = 0, velocityCards = 4f, lastIndex = 9))
        assertEquals(0, StackMath.snapTarget(0.9f, anchor = 1, velocityCards = -4f, lastIndex = 9))
    }

    @Test fun longDragThenFlickKeepsTheDistanceAlreadyTravelled() {
        assertEquals(3, StackMath.snapTarget(3.2f, anchor = 0, velocityCards = 5f, lastIndex = 9))
        assertEquals(2, StackMath.snapTarget(2.4f, anchor = 0, velocityCards = 0f, lastIndex = 9))
    }

    @Test fun snapTargetClampsToAvailableCards() {
        assertEquals(0, StackMath.snapTarget(-0.2f, anchor = 0, velocityCards = -3f, lastIndex = 2))
        assertEquals(2, StackMath.snapTarget(2.3f, anchor = 2, velocityCards = 3f, lastIndex = 2))
        assertEquals(0, StackMath.snapTarget(0f, anchor = 0, velocityCards = 0f, lastIndex = -1))
    }
}
