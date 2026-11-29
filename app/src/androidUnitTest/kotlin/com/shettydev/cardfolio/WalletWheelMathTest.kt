package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class WalletWheelMathTest {
    private fun fan(count: Int = 8, position: Float = 0f, width: Float = 1240f) =
        WheelMath.fan(count, position, width * 0.92f)

    @Test fun idleFanUsesNineteenCopiesAndExactTenDegreeGaps() {
        val fan = fan(count = 19)
        val ordered = fan.blades.sortedBy { it.distance }
        assertEquals(19, fan.blades.size)
        assertEquals(19, fan.blades.filter { it.interactive }.map { it.index }.distinct().size)
        assertEquals((-90..90 step 10).map { it.toFloat() }, ordered.map { it.angle })
        assertEquals((-9..9).toList(), ordered.map { it.copyId })
        assertEquals(0, fan.blades.single { it.active }.copyId)
        assertTrue(fan.blades.all { it.alpha == 1f })
        assertEquals(List(18) { 10f }, ordered.map { it.angle }.zipWithNext { earlier, later -> later - earlier })
    }

    @Test fun angleMappingIsLinearMonotonicAndClampedToTheSemicircle() {
        val distances = (-100..100).map { it / 10f }
        val angles = distances.map { WheelMath.angleForDistance(it) }
        assertTrue(angles.all { it in -90f..90f })
        assertTrue(angles.zipWithNext().all { (earlier, later) -> later >= earlier })
        assertEquals(-90f, WheelMath.angleForDistance(-10f), 0f)
        assertEquals(5f, WheelMath.angleForDistance(0.5f), 0f)
        assertEquals(90f, WheelMath.angleForDistance(10f), 0f)
    }

    @Test fun activeCardIsWideAndAllowsIntentionalOuterCropping() {
        val fan = fan(count = 9, width = 1240f)
        assertEquals(1240f * 0.92f, fan.cardWidth, 0.001f)
        val pivotX = 1240f - 16f * 3.5f
        val pivotY = 2353f * 0.44f
        val active = fan.blades.single { it.active }
        assertEquals(0f, active.angle, 0f)
        val activeCenterX = pivotX - fan.cardWidth / 2f
        assertTrue("active center remains inside the viewport", activeCenterX in 0f..1240f)
        assertTrue("active right region remains inside the viewport", pivotX <= 1240f)
        assertTrue("active center remains in the readable middle band", pivotY in 2353f * 0.35f..2353f * 0.55f)
        assertTrue("active card remains horizontally readable", activeCenterX - fan.cardWidth / 2f >= 0f)
        val endpoint = fan.blades.single { it.angle == 90f }
        assertEquals(9f, endpoint.distance, 0f)
    }

    @Test fun alphaIsBoundedAndZeroOnlyAtTheWindowBoundary() {
        val idle = fan(count = 9)
        assertTrue(idle.blades.all { it.alpha == 1f })
        val seam = fan(count = 9, position = 4.49f)
        assertEquals(0.02f, seam.blades.maxBy { it.depth }.alpha, 0.001f)
        assertEquals(1f, seam.blades.sortedByDescending { it.depth }.drop(1).first().alpha, 0.001f)
        assertTrue(seam.blades.all { it.alpha in 0f..1f })
    }

    @Test fun eachLogicalCardHasOneInteractiveCopyAcrossDuplicateWindows() {
        listOf(7, 8, 19, 21).forEach { count ->
            listOf(0f, 0.49f, 0.5f, 3.49f, 3.5f, 3.51f, -0.51f).forEach { position ->
                val fan = fan(count = count, position = position)
                val interactive = fan.blades.filter { it.interactive }
                assertEquals(fan.blades.filter { it.alpha > 0f }.map { it.index }.toSet(), interactive.map { it.index }.toSet())
                assertEquals(interactive.size, interactive.map { it.index }.distinct().size)
                assertEquals(1, interactive.count { it.active })
                assertEquals(position.roundToInt(), interactive.single { it.active }.copyId)
                fan.blades.filter { it.alpha > 0f }.groupBy { it.index }.values.forEach { occurrences ->
                    val chosen = occurrences.single { it.interactive }
                    assertEquals(occurrences.maxOf { it.alpha }, chosen.alpha, 0f)
                    assertEquals(occurrences.filter { it.alpha == chosen.alpha }.minOf { it.depth }, chosen.depth, 0f)
                }
                assertTrue(fan.blades.none { it.alpha == 0f && it.interactive })
            }
        }
        assertEquals(-3, fan(count = 7).blades.single { it.index == 4 && it.interactive }.copyId)
        for (count in listOf(7, 8)) {
            val copies = fan(count = count).blades.filter { it.index == 0 }
            assertEquals(setOf(-count, 0, count), copies.map { it.copyId }.toSet())
            assertEquals(0, copies.single { it.interactive }.copyId)
        }
    }

    @Test fun copyWindowIsContinuousAcrossTheNearestIndexSeam() {
        var previous = fan(count = 8, position = 3.49f).blades.associateBy { it.copyId }
        listOf(3.5f, 3.51f).forEach { position ->
            val current = fan(count = 8, position = position)
            assertEquals(19, current.blades.size)
            assertEquals(8, current.blades.filter { it.interactive }.map { it.index }.distinct().size)
            assertEquals(1, current.blades.count { it.interactive && it.active })
            assertEquals(position.roundToInt(), current.blades.single { it.active }.copyId)
            val byCopy = current.blades.associateBy { it.copyId }
            assertEquals(19, byCopy.size)
            byCopy.forEach { (copyId, blade) ->
                val before = previous[copyId] ?: return@forEach
                assertTrue("distance jump for copy $copyId", abs(blade.distance - before.distance) <= 0.011f)
                assertTrue("angle jump for copy $copyId", abs(blade.angle - before.angle) <= 0.101f)
                assertTrue("alpha jump for copy $copyId", abs(blade.alpha - before.alpha) <= 0.021f)
            }
            previous = byCopy
        }
    }

    @Test fun copyWindowReplacesOnlyTheFadingBoundaryCopy() {
        val before = fan(count = 8, position = 3.49f)
        val after = fan(count = 8, position = 3.51f)
        assertEquals((-6..12).toSet(), before.blades.map { it.copyId }.toSet())
        assertEquals((-5..13).toSet(), after.blades.map { it.copyId }.toSet())
        assertEquals(0.02f, before.blades.single { it.copyId == -6 }.alpha, 0.001f)
        assertEquals(0f, fan(count = 8, position = 3.5f).blades.single { it.copyId == -6 }.alpha, 0f)
        val entering = after.blades.single { it.copyId == 13 }
        assertEquals(0.02f, entering.alpha, 0.001f)
        assertTrue("fully visible copy 5 retains interaction", after.blades.single { it.copyId == 5 }.interactive)
        assertTrue("fading copy 13 is decorative", !entering.interactive)
    }

    @Test fun nearestActiveBladeStaysFirstAtFractionalPositions() {
        listOf(0.49f to 0, 0.51f to 1, 3.49f to 3, 3.51f to 4, 7.49f to 7, 7.51f to 0).forEach { (position, index) ->
            val fan = fan(position = position)
            assertEquals(index, fan.blades.first().index)
            assertEquals(position.roundToInt(), fan.blades.single { it.active }.copyId)
            assertTrue(fan.blades.drop(1).zipWithNext().all { (earlier, later) -> earlier.depth <= later.depth })
        }
    }

    @Test fun discreteOrderingMatchesLiveMotionAcrossSeamsAndWraps() {
        for (count in 7..20) {
            for (tick in -count * 40..count * 40) {
                val position = tick / 40f
                val live = fan(count, position).blades
                val ordered = fan(count, WheelMath.orderSample(position)).blades
                assertEquals("draw order at $position with $count cards", live.map { it.copyId }, ordered.map { it.copyId })
                assertEquals("touch owners at $position with $count cards",
                    live.filter { it.interactive }.map { it.copyId }, ordered.filter { it.interactive }.map { it.copyId })
            }
        }
    }

    @Test fun signedDistanceStillUsesShortestCircularPath() {
        assertEquals(-1f, WheelMath.signedDistance(7, 0f, 8), 0f)
        assertEquals(1f, WheelMath.signedDistance(1, 0f, 8), 0f)
        assertEquals(-4f, WheelMath.signedDistance(0, 4f, 8), 0f)
    }
}
