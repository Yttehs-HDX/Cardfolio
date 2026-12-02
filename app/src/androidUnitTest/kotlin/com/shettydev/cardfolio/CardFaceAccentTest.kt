package com.shettydev.cardfolio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardFaceAccentTest {
    private fun pixels(color: Int, count: Int = 100) = IntArray(count) { color }

    @Test fun vividMajorityWinsOverMinority() {
        val pixels = IntArray(100) { index -> if (index < 70) 0xFF0000FF.toInt() else 0xFFFF0000.toInt() }
        val seeds = faceColorSeeds(pixels)
        assertEquals(2, seeds.size)
        assertTrue("expected the blue hue first, got ${seeds[0].hue}", seeds[0].hue in 180f..300f)
        assertTrue("expected the red hue second, got ${seeds[1].hue}", seeds[1].hue < 45f || seeds[1].hue > 330f)
    }

    @Test fun threeDistinctColoursAreAllKept() {
        val pixels = IntArray(100) { index ->
            when {
                index < 50 -> 0xFF0000FF.toInt()
                index < 80 -> 0xFFFFD700.toInt()
                else -> 0xFFFF0000.toInt()
            }
        }
        val seeds = faceColorSeeds(pixels)
        assertEquals(3, seeds.size)
        assertEquals(3, seeds.map { (it.hue / 30f).toInt() }.distinct().size)
    }

    @Test fun greyTransparentAndEmptyPixelsHaveNoAccent() {
        assertTrue(faceColorSeeds(pixels(0xFF808080.toInt())).isEmpty())
        assertTrue(faceColorSeeds(pixels(0x00000000)).isEmpty())
        assertTrue(faceColorSeeds(IntArray(0)).isEmpty())
    }

    @Test fun harmonizedAccentMatchesTheRoleLuminance() {
        val role = Color(0xFF3F51B5)
        val accent = harmonizedAccent(FaceColorSeed(200f, 0.8f, 1.0), role, 260f)
        assertEquals(role.luminance(), accent.luminance(), 0.02f)
    }

    @Test fun warmCardHueStaysWarmAfterHarmonizing() {
        val accent = harmonizedAccent(FaceColorSeed(45f, 0.8f, 1.0), Color(0xFF3F51B5), 220f)
        assertTrue("yellow should not turn green, got ${accent.red}/${accent.green}/${accent.blue}", accent.red > accent.blue && accent.green > accent.blue)
    }

    @Test fun backgroundComesFromTheBorderAverage() {
        val width = 10
        val height = 10
        val pixels = IntArray(width * height) { 0xFF336699.toInt() }
        for (y in 2..7) for (x in 2..7) pixels[y * width + x] = 0xFFFF0000.toInt()
        val seed = faceBackgroundSeed(pixels, width, height)!!
        assertTrue("expected the blue border tone, got ${seed.hue}", seed.hue in 180f..240f)
        assertTrue(seed.saturation > 0.3f)
    }

    @Test fun surfaceToneMatchesTheMaterialRole() {
        val role = Color(0xFF141218)
        val surface = materialSurface(FaceColorSeed(120f, 0.6f, 1.0), role, 200f)
        assertEquals(role.luminance(), surface.luminance(), 0.02f)
        assertTrue(surface.green >= surface.red && surface.green >= surface.blue)
    }

    @Test fun lineGradientAlwaysHasAtLeastTwoColors() {
        assertEquals(2, lineGradientColors(listOf(Color.Red), Color.Blue).size)
        assertEquals(3, lineGradientColors(listOf(Color.Red, Color.Green, Color.Blue), Color.Black).size)
        assertEquals(2, lineGradientColors(emptyList(), Color.Black).size)
    }

    @Test fun contentColourPicksTheHigherContrast() {
        val light = Color(0xFF88C0FF)
        val dark = Color(0xFF1A237E)
        assertEquals(Color.Black, contrastContentColor(light))
        assertEquals(Color.White, contrastContentColor(dark))
        assertTrue(contrast(light, Color.Black) > contrast(light, Color.White))
        assertTrue(contrast(dark, Color.White) > contrast(dark, Color.Black))
    }

    private fun contrast(a: Color, b: Color): Float {
        val high = maxOf(a.luminance(), b.luminance())
        val low = minOf(a.luminance(), b.luminance())
        return (high + 0.05f) / (low + 0.05f)
    }
}
