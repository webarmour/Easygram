/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicWidgetColorsTest {

    @Test
    fun colorToHsl_andHslRoundTrip_matchStandardValues() {
        val hsl = FloatArray(3)

        // Pure red
        MusicWidgetColors.colorToHsl(0xFFFF0000.toInt(), hsl)
        assertEquals(0f, hsl[0], 0.5f)
        assertEquals(1f, hsl[1], 0.01f)
        assertEquals(0.5f, hsl[2], 0.01f)
        assertEquals(0xFFFF0000.toInt(), MusicWidgetColors.hsl(hsl[0], hsl[1], hsl[2]))

        // Pure green
        MusicWidgetColors.colorToHsl(0xFF00FF00.toInt(), hsl)
        assertEquals(120f, hsl[0], 0.5f)
        assertEquals(1f, hsl[1], 0.01f)
        assertEquals(0.5f, hsl[2], 0.01f)
        assertEquals(0xFF00FF00.toInt(), MusicWidgetColors.hsl(hsl[0], hsl[1], hsl[2]))

        // Pure blue
        MusicWidgetColors.colorToHsl(0xFF0000FF.toInt(), hsl)
        assertEquals(240f, hsl[0], 0.5f)
        assertEquals(1f, hsl[1], 0.01f)
        assertEquals(0.5f, hsl[2], 0.01f)
        assertEquals(0xFF0000FF.toInt(), MusicWidgetColors.hsl(hsl[0], hsl[1], hsl[2]))

        // Hue wrapping (negative & > 360)
        assertEquals(
            MusicWidgetColors.hsl(20f, 0.6f, 0.5f),
            MusicWidgetColors.hsl(380f, 0.6f, 0.5f),
        )
        assertEquals(
            MusicWidgetColors.hsl(340f, 0.6f, 0.5f),
            MusicWidgetColors.hsl(-20f, 0.6f, 0.5f),
        )
    }

    @Test
    fun fromSeed_nightAndDayPalettesHaveExpectedContrastAndAlpha() {
        val seed = MusicWidgetColors.DEFAULT_SEED_COLOR
        val night = MusicWidgetColors.fromSeed(seed, night = true)
        val day = MusicWidgetColors.fromSeed(seed, night = false)

        // Night: dark surface, light text, dark onAccent, translucent rim 0x70
        val nightSurfaceHsl = FloatArray(3)
        val nightTextHsl = FloatArray(3)
        MusicWidgetColors.colorToHsl(night.surface, nightSurfaceHsl)
        MusicWidgetColors.colorToHsl(night.text, nightTextHsl)
        assertTrue(nightSurfaceHsl[2] < 0.2f)
        assertTrue(nightTextHsl[2] > 0.9f)
        assertEquals(0x70, (night.discRim ushr 24) and 0xFF)
        assertEquals(night.onAccent, night.labelInk)
        assertEquals(0x14ffffff, night.discGroove)
        assertEquals(0x2effffff, night.discSheen)

        // Day: light surface, dark text, white onAccent & labelInk, translucent rim 0x55
        val daySurfaceHsl = FloatArray(3)
        val dayTextHsl = FloatArray(3)
        MusicWidgetColors.colorToHsl(day.surface, daySurfaceHsl)
        MusicWidgetColors.colorToHsl(day.text, dayTextHsl)
        assertTrue(daySurfaceHsl[2] > 0.9f)
        assertTrue(dayTextHsl[2] < 0.2f)
        assertEquals(0xFFFFFFFF.toInt(), day.onAccent)
        assertEquals(0xFFFFFFFF.toInt(), day.labelInk)
        assertEquals(0x55, (day.discRim ushr 24) and 0xFF)
        assertEquals(0x18ffffff, day.discGroove)
        assertEquals(0x38ffffff, day.discSheen)

        // Label gradient shifts hue by +38 deg so start and end colors differ for chromatic seeds.
        assertNotEquals(night.accent, night.labelTo)
        assertNotEquals(day.accent, day.labelTo)
    }

    @Test
    fun fromSeed_monochromeSeedsStayNeutral() {
        val bwSeeds = intArrayOf(
            0xFF000000.toInt(), // pure black (L < 0.06)
            0xFFFFFFFF.toInt(), // pure white (L > 0.96)
            0xFF808080.toInt(), // neutral grey (S < 0.12)
        )
        val accentHsl = FloatArray(3)
        val surfaceHsl = FloatArray(3)
        for (seed in bwSeeds) {
            val palette = MusicWidgetColors.fromSeed(seed, night = true)
            MusicWidgetColors.colorToHsl(palette.accent, accentHsl)
            MusicWidgetColors.colorToHsl(palette.surface, surfaceHsl)
            assertTrue("Expected low accent saturation for grey seed", accentHsl[1] <= 0.08f)
            assertTrue("Expected low surface saturation for grey seed", surfaceHsl[1] <= 0.06f)
        }
    }

    @Test
    fun selectPaletteSeed_prefersVibrantUnlessTinyComparedToDominant() {
        val vibrant = 0xFFE91E63.toInt()
        val dominant = 0xFF212121.toInt()

        // Vibrant has >= dominant/6 population -> keep vibrant.
        assertEquals(vibrant, MusicWidgetColors.selectPaletteSeed(vibrant, 100, dominant, 600))
        // Vibrant has < dominant/6 population -> fall back to dominant.
        assertEquals(dominant, MusicWidgetColors.selectPaletteSeed(vibrant, 99, dominant, 600))
        // Vibrant missing -> fall back to dominant.
        assertEquals(dominant, MusicWidgetColors.selectPaletteSeed(null, 0, dominant, 600))
        // Dominant missing -> keep vibrant.
        assertEquals(vibrant, MusicWidgetColors.selectPaletteSeed(vibrant, 10, null, 0))
        // Both missing -> 0.
        assertEquals(0, MusicWidgetColors.selectPaletteSeed(null, 0, null, 0))
    }

    @Test
    fun rendererLayoutHelpers_clampAndComputeExactDimensions() {
        assertTrue(MusicWidgetRenderer.isCompactLayout(0))
        assertTrue(MusicWidgetRenderer.isCompactLayout(199))
        assertFalse(MusicWidgetRenderer.isCompactLayout(200))

        // Width fallback to 300dp when <= 0
        assertEquals(276, MusicWidgetRenderer.computeWaveWidthDp(0, compact = true))
        assertEquals(268, MusicWidgetRenderer.computeWaveWidthDp(0, compact = false))
        // Clamped to [120, 600]
        assertEquals(120, MusicWidgetRenderer.computeWaveWidthDp(80, compact = true))
        assertEquals(600, MusicWidgetRenderer.computeWaveWidthDp(800, compact = false))

        // Cover size px
        assertEquals(160, MusicWidgetRenderer.computeCoverSizePx(compact = true, heightDp = 150))
        assertEquals(264, MusicWidgetRenderer.computeCoverSizePx(compact = false, heightDp = 250))
        assertEquals(600, MusicWidgetRenderer.computeCoverSizePx(compact = false, heightDp = 600))

        // Seek zone centers
        assertEquals(0.5f / 24f, MusicWidgetRenderer.computeSeekProgress(0, 24), 0.0001f)
        assertEquals(23.5f / 24f, MusicWidgetRenderer.computeSeekProgress(23, 24), 0.0001f)
    }
}
