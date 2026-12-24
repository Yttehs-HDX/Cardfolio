package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletCarouselMathTest {
    private fun snap(
        offset: Float,
        dragStartOffset: Float = 0f,
        velocity: Float = 0f,
        lastIndex: Int = 9,
        dragged: Boolean = true,
        resumeTarget: Int? = null,
        spacingPx: Float = 1f,
        density: Float = 1f
    ) = CarouselMath.snapTarget(
        offset, dragStartOffset, velocity, spacingPx, density, lastIndex, dragged, resumeTarget
    )

    @Test fun visualShrinksAndFadesAroundCenteredCard() {
        assertEquals(CardVisual(1f, 1f, 8f), CarouselMath.visual(0f))
        assertEquals(CardVisual(.95f, .94f, 2f), CarouselMath.visual(1f))
        assertEquals(CardVisual(.95f, .94f, 2f), CarouselMath.visual(-1f))
        assertEquals(CardVisual(.9f, .88f, 0f), CarouselMath.visual(2f))
    }

    @Test fun visualStopsAtFloorForDistantCards() {
        assertEquals(CardVisual(.85f, .82f, 0f), CarouselMath.visual(3f))
        assertEquals(CardVisual(.85f, .8f, 0f), CarouselMath.visual(40f))
        assertEquals(CardVisual(.85f, .8f, 0f), CarouselMath.visual(-40f))
    }

    @Test fun sideCardsOverlapBehindTheCenteredCard() {
        assertTrue(CarouselMath.CARD_SPACING_FRACTION < CarouselMath.CARD_WIDTH_FRACTION)
    }

    @Test fun overscrollDampsToAQuarterAndCapsAtEighteenDp() {
        assertEquals(2.5f, CarouselMath.resistedOverscroll(10f, 18f), .0001f)
        assertEquals(17.75f, CarouselMath.resistedOverscroll(71f, 18f), .0001f)
        assertEquals(18f, CarouselMath.resistedOverscroll(72f, 18f), .0001f)
        assertEquals(18f, CarouselMath.resistedOverscroll(400f, 18f), .0001f)
        assertEquals(0f, CarouselMath.resistedOverscroll(0f, 18f), .0001f)
    }

    @Test fun indicatorWindowKeepsSevenDotsAroundTheActiveCard() {
        assertEquals(0 until 3, CarouselMath.indicatorWindow(3, 1))
        assertEquals(0 until 7, CarouselMath.indicatorWindow(12, 0))
        assertEquals(0 until 7, CarouselMath.indicatorWindow(12, 3))
        assertEquals(2 until 9, CarouselMath.indicatorWindow(12, 5))
        assertEquals(5 until 12, CarouselMath.indicatorWindow(12, 11))
        assertEquals(IntRange.EMPTY, CarouselMath.indicatorWindow(0, 0))
    }

    @Test fun slowForwardDragUsesOffsetWindow() {
        assertEquals(0, snap(.27f))
        assertEquals(1, snap(.28f))
        assertEquals(1, snap(1.27f))
        assertEquals(1, snap(1.28f))
    }

    @Test fun slowBackwardDragUsesOffsetWindow() {
        assertEquals(1, snap(.73f, dragStartOffset = 1f))
        assertEquals(0, snap(.72f, dragStartOffset = 1f))
    }

    @Test fun velocityMovesAtMostOneCard() {
        assertEquals(1, snap(.2f, velocity = 551f))
        assertEquals(1, snap(.2f, velocity = 1501f))
        assertEquals(0, snap(.2f, velocity = -551f))
    }

    @Test fun thresholdSpeedsUseTheLowerBand() {
        assertEquals(0, snap(.2f, velocity = 550f))
        assertEquals(1, snap(.2f, velocity = 1500f))
    }

    @Test fun velocityBandsConvertSpacingAndDensityToPhysicalSpeed() {
        assertEquals(1, snap(.2f, velocity = 4f, spacingPx = 840f, density = 2f))
        assertEquals(1, snap(.2f, velocity = 3f, spacingPx = 840f, density = 2f))
        assertEquals(0, snap(.2f, velocity = 1f, spacingPx = 840f, density = 2f))
    }

    @Test fun flingCannotCrossMoreThanOneCardFromDragStart() {
        assertEquals(1, snap(1f, dragStartOffset = 0f, velocity = 1501f))
        assertEquals(1, snap(1.5f, dragStartOffset = 0f, velocity = 1501f))
        assertEquals(2, snap(2.5f, dragStartOffset = 1f, velocity = 1501f))
        assertEquals(4, snap(4f, dragStartOffset = 5f, velocity = -1501f))
        assertEquals(2, snap(1.5f, dragStartOffset = 3f, velocity = -1501f))
    }

    @Test fun slowDirectionFollowsDragDelta() {
        assertEquals(1, snap(.6f, dragStartOffset = .2f))
        assertEquals(0, snap(.6f, dragStartOffset = 1f))
    }

    @Test fun zeroDeltaRoundsCurrentOffset() {
        assertEquals(1, snap(.6f, dragStartOffset = .6f))
        assertEquals(0, snap(.4f, dragStartOffset = .4f))
    }

    @Test fun targetClampsToExistingCards() {
        assertEquals(1, snap(12f))
        assertEquals(9, snap(12f, dragStartOffset = 9f))
        assertEquals(0, snap(.2f, velocity = 1501f, lastIndex = 0))
        assertEquals(0, snap(.1f, dragStartOffset = 1f, velocity = -1501f))
    }

    @Test fun tapResumesInterruptedSettleOrRoundsCurrentOffset() {
        assertEquals(3, snap(2.4f, dragged = false, resumeTarget = 3))
        assertEquals(2, snap(2.4f, dragged = false))
        assertEquals(0, snap(2.4f, dragged = false, resumeTarget = -4))
        assertEquals(5, snap(2.4f, dragged = false, lastIndex = 5, resumeTarget = 9))
    }

    @Test fun indicatorScrubMapsHorizontalDragToCardsAndClamps() {
        assertEquals(0f, CarouselMath.indicatorScrubOffset(0f, 0f, 24f, 9))
        assertEquals(1f, CarouselMath.indicatorScrubOffset(0f, -24f, 24f, 9))
        assertEquals(2.5f, CarouselMath.indicatorScrubOffset(2f, -12f, 24f, 9), .0001f)
        assertEquals(9f, CarouselMath.indicatorScrubOffset(0f, -2400f, 24f, 9))
        assertEquals(0f, CarouselMath.indicatorScrubOffset(5f, 2400f, 24f, 9))
        assertEquals(5f, CarouselMath.indicatorScrubOffset(5f, 10f, 0f, 9))
        assertEquals(0f, CarouselMath.indicatorScrubOffset(0f, -10f, 24f, -1))
    }

    @Test fun indicatorReleaseSnapsAndCarriesFlingVelocity() {
        assertEquals(2, CarouselMath.indicatorSnapTarget(2.4f, 0f, 9))
        assertEquals(4, CarouselMath.indicatorSnapTarget(2.4f, 20f, 9))
        assertEquals(0, CarouselMath.indicatorSnapTarget(.2f, -20f, 9))
        assertEquals(9, CarouselMath.indicatorSnapTarget(9.4f, 20f, 9))
        assertEquals(0, CarouselMath.indicatorSnapTarget(2.4f, 20f, 0))
    }
}
