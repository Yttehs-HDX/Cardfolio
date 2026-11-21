package com.shettydev.cardfolio

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardFaceAccentTest {
    private fun pixels(color: Int, count: Int = 100) = IntArray(count) { color }

    @Test fun vividMajorityWinsOverMinority() {
        val pixels = IntArray(100) { index -> if (index < 70) 0xFF0000FF.toInt() else 0xFFFF0000.toInt() }
        val accent = accentFromPixels(pixels)!!
        assertTrue("expected a blue accent, got red=${accent.red} blue=${accent.blue}", accent.blue > accent.red)
        assertTrue(accent.alpha > 0.99f)
    }

    @Test fun darkColourKeepsItsHueAndIsLiftedForTheDarkBack() {
        val accent = accentFromPixels(pixels(0xFF400000.toInt()))!!
        assertTrue("expected the red hue to survive", accent.red > accent.green && accent.red > accent.blue)
        assertTrue("expected a readable lightness", accent.luminance() > 0.05f)
        assertTrue("expected a readable lightness", accent.luminance() < 0.85f)
    }

    @Test fun the2233BlueBeatsItsYellow() {
        val pixels = IntArray(100) { index -> if (index < 60) 0xFF38C1E1.toInt() else 0xFFEECF6F.toInt() }
        val accent = accentFromPixels(pixels)!!
        assertTrue("expected the blue logo bucket", accent.blue > accent.red)
    }

    @Test fun greyTransparentAndEmptyPixelsHaveNoAccent() {
        assertNull(accentFromPixels(pixels(0xFF808080.toInt())))
        assertNull(accentFromPixels(pixels(0x00000000)))
        assertNull(accentFromPixels(IntArray(0)))
    }
}
