/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3ExpressiveCoreTest {

    @Test
    fun loaderShapes_areNormalizedAndPositive() {
        assertEquals(7, M3ExpressiveLoader.SHAPES.size)
        for (shape in M3ExpressiveLoader.SHAPES) {
            assertEquals(M3ExpressiveLoader.SAMPLES, shape.size)
            var maxVal = 0f
            var minVal = Float.MAX_VALUE
            for (v in shape) {
                assertTrue("Radius must be finite and positive: $v", v.isFinite() && v > 0f)
                if (v > maxVal) maxVal = v
                if (v < minVal) minVal = v
            }
            assertEquals(1f, maxVal, 1e-5f)
            assertTrue("Shape radius should remain well above 0.4f, min=$minVal", minVal > 0.4f)
        }
    }

    @Test
    fun loaderSpringAndBounce_haveExpectedEndpointsAndOvershoot() {
        assertEquals(0f, M3ExpressiveLoader.springIn(0f), 1e-5f)
        assertEquals(1f, M3ExpressiveLoader.springIn(1f), 1e-5f)
        assertEquals(1f, M3ExpressiveLoader.springIn(1.5f), 1e-5f)
        // Small overshoot around t = 0.7..0.9
        assertTrue(M3ExpressiveLoader.springIn(0.8f) > 1f)

        assertEquals(1f, M3ExpressiveLoader.bounce(0f, 0.2f), 1e-5f)
        assertEquals(1f, M3ExpressiveLoader.bounce(-0.1f, 0.2f), 1e-5f)
        assertEquals(1f, M3ExpressiveLoader.bounce(1f, 0.2f), 1e-5f)
        assertEquals(1f, M3ExpressiveLoader.bounce(1.5f, 0.2f), 1e-5f)
        // First quarter-cycle overshoots above 1, second dips below 1
        assertTrue(M3ExpressiveLoader.bounce(0.2f, 0.2f) > 1f)
        assertTrue(M3ExpressiveLoader.bounce(0.6f, 0.2f) < 1f)
    }

    @Test
    fun growingShape_startsSmallAndShowsProportionalHalfwayProgress() {
        val r0 = M3ExpressiveLoader.growingShapeRadiusFraction(0f)
        val r50 = M3ExpressiveLoader.growingShapeRadiusFraction(0.5f)
        val r100 = M3ExpressiveLoader.growingShapeRadiusFraction(1f)
        val d0 = M3ExpressiveLoader.growingShapeDepthFraction(0f)
        val d50 = M3ExpressiveLoader.growingShapeDepthFraction(0.5f)
        val d100 = M3ExpressiveLoader.growingShapeDepthFraction(1f)

        // Starts well below half-area so initial download looks near empty, while still enclosing the stop glyph
        assertTrue("Initial radius fraction should be compact (< 0.5f), got $r0", r0 < 0.5f)
        assertTrue("Initial inner valley should safely enclose stop glyph (> 0.35f)", r0 - d0 > 0.35f)
        // Monotonic growth to full outer circle with zero scallops at 100%
        assertTrue(r0 < r50 && r50 < r100)
        assertEquals(1f, r100, 1e-5f)
        assertEquals(0f, d100, 1e-5f)
        assertTrue(d0 > d50 && d50 > d100)
        // At 50% download progress, visual mean area should be around ~50% (not nearly full)
        val meanRadius50 = r50 - d50 / 2f
        val area50 = meanRadius50 * meanRadius50
        assertTrue("50% download area should be between 40% and 58%, got $area50", area50 in 0.40f..0.58f)
        // Clamps out-of-range inputs
        assertEquals(r0, M3ExpressiveLoader.growingShapeRadiusFraction(-0.5f), 1e-5f)
        assertEquals(r100, M3ExpressiveLoader.growingShapeRadiusFraction(1.5f), 1e-5f)

        // Stop glyph starts proportionally smaller inside the compact 0% scallop and grows to 1.0 at 100%
        val s0 = M3ExpressiveLoader.growingStopScale(0f)
        val s50 = M3ExpressiveLoader.growingStopScale(0.5f)
        val s100 = M3ExpressiveLoader.growingStopScale(1f)
        assertTrue("Initial stop scale should be visibly smaller (0.5..0.75), got $s0", s0 in 0.5f..0.75f)
        assertTrue(s0 < s50 && s50 < s100)
        assertEquals(1f, s100, 1e-5f)
        assertEquals(s0, M3ExpressiveLoader.growingStopScale(-0.25f), 1e-5f)
        assertEquals(s100, M3ExpressiveLoader.growingStopScale(1.25f), 1e-5f)

        // Stop half-size scales proportionally with container outerRadius (22dp standard vs 11dp mini update bar)
        assertEquals(5f, M3ExpressiveLoader.growingStopHalfSize(22f, 1f), 1e-4f)
        assertEquals(5f * s0, M3ExpressiveLoader.growingStopHalfSize(22f, 0f), 1e-4f)
        assertEquals(
            M3ExpressiveLoader.growingStopHalfSize(22f, 0f) / 2f,
            M3ExpressiveLoader.growingStopHalfSize(11f, 0f),
            1e-4f
        )
        assertEquals(
            M3ExpressiveLoader.growingStopHalfSize(22f, 1f) / 2f,
            M3ExpressiveLoader.growingStopHalfSize(11f, 1f),
            1e-4f
        )
        val miniValley0 = 11f * (r0 - d0)
        val miniStopCorner0 = M3ExpressiveLoader.growingStopHalfSize(11f, 0f) * kotlin.math.sqrt(2f)
        assertTrue("Mini 0% stop square must sit comfortably inside scallop valley", miniStopCorner0 < miniValley0 * 0.6f)
        assertEquals(0f, M3ExpressiveLoader.growingStopHalfSize(0f, 0.5f), 1e-5f)
    }

    @Test
    fun trackAudioHelpersAndRipple_stayBounded() {
        assertEquals(0.12f, M3ExpressiveTrack.audioSpeed(0f, 0f), 1e-5f)
        assertEquals(3.02f, M3ExpressiveTrack.audioSpeed(1f, 1f), 1e-5f)
        assertEquals(0.88f, M3ExpressiveTrack.audioBoost(0f, 0f), 1e-5f)
        assertEquals(1.27f, M3ExpressiveTrack.audioBoost(1f, 1f), 1e-5f)

        // Below bass threshold -> 0
        assertEquals(0f, M3ExpressiveTrack.computeRipple(10f, 30f, 2f, 0.01f, 0.25f), 1e-6f)
        // Above threshold -> stays within [-maxPx * bassTremble, +maxPx * bassTremble]
        val maxPx = 2.5f
        val bass = 0.8f
        val bound = maxPx * bass + 1e-5f
        for (i in -20..40) {
            val r = M3ExpressiveTrack.computeRipple(i * 1.3f, 24f, maxPx, bass, 0.37f)
            assertTrue("Ripple out of bounds: $r", r >= -bound && r <= bound)
        }
    }

    @Test
    fun playPauseSpring_overshootsAndSettlesBothDirections() {
        val spring = M3PlayPauseIcon.SpringState()
        spring.setPause(pause = true, animated = true)
        var maxMorph = 0f
        var steps = 0
        while (spring.step(0.016f) && steps < 200) {
            if (spring.morph > maxMorph) maxMorph = spring.morph
            steps++
        }
        assertTrue("Spring should settle in < 200 frames, took $steps", steps < 200)
        assertTrue("Underdamped spring should overshoot 1.0 slightly, max=$maxMorph", maxMorph > 1.01f)
        assertEquals(1f, spring.morph, 1e-5f)
        assertEquals(0f, spring.velocity, 1e-5f)
        assertFalse(spring.step(0.016f))

        // Reverse to play (0f)
        spring.setPause(pause = false, animated = true)
        var minMorph = 1f
        steps = 0
        while (spring.step(0.016f) && steps < 200) {
            if (spring.morph < minMorph) minMorph = spring.morph
            steps++
        }
        assertTrue(steps < 200)
        assertTrue("Reverse spring should slightly undershoot 0.0, min=$minMorph", minMorph < -0.01f)
        assertEquals(0f, spring.morph, 1e-5f)

        // Non-animated jump sets morph immediately
        spring.setPause(pause = true, animated = false)
        assertEquals(1f, spring.morph, 1e-5f)
        assertFalse(spring.step(0.016f))
    }
}
