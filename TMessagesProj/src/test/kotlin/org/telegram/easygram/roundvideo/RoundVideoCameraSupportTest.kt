/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundVideoCameraSupportTest {

    @Test
    fun focalLengthScore_prefersWide26mmEquivalentRearLens() {
        // 36mm equivalent: focal * 36 / sensorSide
        // Wide ~26mm (e.g. 5.2mm on 7.2mm sensor -> 26.0mm equiv -> score 0)
        val wideScore = RoundVideoCameraSupport.focalLengthScore(7.2f, 5.4f, floatArrayOf(5.2f))
        // Ultrawide ~13mm (2.6mm on 7.2mm sensor -> score 13)
        val ultraWideScore = RoundVideoCameraSupport.focalLengthScore(7.2f, 5.4f, floatArrayOf(2.6f))
        // Telephoto ~78mm (15.6mm on 7.2mm sensor -> score 52)
        val teleScore = RoundVideoCameraSupport.focalLengthScore(7.2f, 5.4f, floatArrayOf(15.6f))

        assertEquals(0f, wideScore, 1e-4f)
        assertTrue(wideScore < ultraWideScore)
        assertTrue(ultraWideScore < teleScore)

        assertEquals(Float.POSITIVE_INFINITY, RoundVideoCameraSupport.focalLengthScore(0f, 0f, floatArrayOf(5f)), 0f)
        assertEquals(Float.POSITIVE_INFINITY, RoundVideoCameraSupport.focalLengthScore(7.2f, 5.4f, null), 0f)
    }

    @Test
    fun qualityMinSideAndPerCameraFeatures_matchSpecification() {
        assertEquals(320, RoundVideoCameraSupport.qualityMinSidePx("COMPACT"))
        assertEquals(384, RoundVideoCameraSupport.qualityMinSidePx("DEFAULT_TELEGRAM"))
        assertEquals(384, RoundVideoCameraSupport.qualityMinSidePx("TELEGRAM"))
        assertEquals(400, RoundVideoCameraSupport.qualityMinSidePx("MEDIUM"))
        assertEquals(400, RoundVideoCameraSupport.qualityMinSidePx("IPHONE_LIKE"))
        assertEquals(480, RoundVideoCameraSupport.qualityMinSidePx("HIGH"))
        assertEquals(640, RoundVideoCameraSupport.qualityMinSidePx("MAX"))
        assertEquals(640, RoundVideoCameraSupport.qualityMinSidePx("TELEGRAM_NOTE_MAX"))
        assertEquals(-1, RoundVideoCameraSupport.qualityMinSidePx("UNKNOWN"))

        // Per-camera Camera2 features use OR (at least one camera supports the feature/option).
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("optical_stabilization"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("stabilization"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("oversample_source"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("low_light_boost"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("face_aware_metering"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("face_aware_exposure"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("ae_priority"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("exposure_mode"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("exposure_steps"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("ae_lock"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("awb_lock"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("focus"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("manual_iso"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("manual_exposure_us"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("manual_focus_distance"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("noise"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("edge"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("tonemap"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("color_correction"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("color_temperature_kelvin"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("awb"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("distortion"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("shading"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("aberration"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("hot_pixel"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("antibanding"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("portrait_bokeh"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("instant_zoom"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("torch_enabled"))
        assertTrue(RoundVideoCameraSupport.isPerCameraFeature("tap_to_focus"))

        // Core stream/prewarm timing and initial zoom settings stay AND (both cameras must support them),
        // and device-global software/encoder/audio keys are not per-camera.
        assertFalse(RoundVideoCameraSupport.isPerCameraFeature("quality"))
        assertFalse(RoundVideoCameraSupport.isPerCameraFeature("fps"))
        assertFalse(RoundVideoCameraSupport.isPerCameraFeature("hold_fps"))
        assertFalse(RoundVideoCameraSupport.isPerCameraFeature("concurrent_prewarm_fps"))
        assertFalse(RoundVideoCameraSupport.isPerCameraFeature("zoom"))
        assertFalse(RoundVideoCameraSupport.isPerCameraFeature("downscale_filter"))
        assertFalse(RoundVideoCameraSupport.isPerCameraFeature("video_bitrate_mode"))
        assertFalse(RoundVideoCameraSupport.isPerCameraFeature("audio_source"))
    }

    @Test
    fun combineCameraScope_classifiesSingleAndDualCameraSupport() {
        assertEquals(
            RoundVideoCameraScope.REAR_ONLY,
            RoundVideoCameraSupport.combineCameraScope(frontSupported = false, rearSupported = true),
        )
        assertEquals(
            RoundVideoCameraScope.FRONT_ONLY,
            RoundVideoCameraSupport.combineCameraScope(frontSupported = true, rearSupported = false),
        )
        assertEquals(
            RoundVideoCameraScope.BOTH,
            RoundVideoCameraSupport.combineCameraScope(frontSupported = true, rearSupported = true),
        )
        assertEquals(
            RoundVideoCameraScope.BOTH,
            RoundVideoCameraSupport.combineCameraScope(frontSupported = false, rearSupported = false),
        )
    }

    @Test
    fun nullableModeAndFpsBounds_handleStandardAndNonStandardRanges() {
        val names = arrayOf("OFF", "FAST", "HIGH_QUALITY")
        val codes = intArrayOf(0, 1, 2)
        assertTrue(RoundVideoCameraSupport.nullableMode("OEM_DEFAULT", intArrayOf(1), names, codes))
        assertFalse(RoundVideoCameraSupport.nullableMode("OEM_DEFAULT", intArrayOf(), names, codes))
        assertFalse(RoundVideoCameraSupport.nullableMode("OEM_DEFAULT", null, names, codes))
        assertTrue(RoundVideoCameraSupport.nullableMode("FAST", intArrayOf(0, 1), names, codes))
        assertFalse(RoundVideoCameraSupport.nullableMode("HIGH_QUALITY", intArrayOf(0, 1), names, codes))

        // Standard upper bounds present: requires exact upper match
        assertTrue(RoundVideoCameraSupport.fpsSupportedByBounds(30, intArrayOf(15, 30), intArrayOf(30, 30)))
        assertFalse(RoundVideoCameraSupport.fpsSupportedByBounds(24, intArrayOf(15, 30), intArrayOf(30, 30)))
        // Non-standard upper bounds only: falls back to contains()
        assertTrue(RoundVideoCameraSupport.fpsSupportedByBounds(24, intArrayOf(10), intArrayOf(45)))

        assertNotNull(RoundVideoCameraSupport.allModes("noise"))
        assertNull(RoundVideoCameraSupport.allModes("software_only_setting"))
    }

    @Test
    fun supportsOversampleFromSizes_checksRateCompatibleLargerShortSide() {
        val widths = intArrayOf(640, 1280, 1920)
        val heights = intArrayOf(480, 720, 1080)
        val durations = longArrayOf(16_666_666L, 16_666_666L, 33_333_333L)

        // At 30fps, 1920x1080 (short=1080) is rate-compatible -> oversampling 640 -> 1080 supported.
        assertTrue(RoundVideoCameraSupport.supportsOversampleFromSizes(640, 30, widths, heights, durations))
        // At 60fps, 1920x1080 has 33.3ms min duration (>16.6ms) -> only 1280x720 is rate-compatible (<1080) -> false.
        assertFalse(RoundVideoCameraSupport.supportsOversampleFromSizes(640, 60, widths, heights, durations))
        // For 320x320 at 60fps, target oversample short side is 640 -> 1280x720 (short=720 > 480) is rate-compatible -> true.
        assertTrue(RoundVideoCameraSupport.supportsOversampleFromSizes(320, 60, widths, heights, durations))
    }

    @Test
    fun supportsBokehFromSizes_checksMaxStreamingSizeAndFrameDuration() {
        val widths = intArrayOf(1280, 1920)
        val heights = intArrayOf(720, 1080)
        val durations = longArrayOf(33_333_333L, 33_333_333L)

        // 1280x720 fits maxStreamingSize 1280x720 at 30fps -> true.
        assertTrue(RoundVideoCameraSupport.supportsBokehFromSizes(640, 30, 1280, 720, widths, heights, durations))
        // At 60fps, min duration 33.3ms exceeds 16.6ms -> false.
        assertFalse(RoundVideoCameraSupport.supportsBokehFromSizes(640, 60, 1280, 720, widths, heights, durations))
        // Max streaming size smaller than all available stream sizes -> false.
        assertFalse(RoundVideoCameraSupport.supportsBokehFromSizes(640, 30, 640, 480, widths, heights, durations))
    }

    @Test
    fun previewBufferSide_capsLargeTextureViewsAt720PxAndPreservesSmallerSizes() {
        assertEquals(720, VideoMessageRecorderAdapter.computePreviewBufferSide(1080, 1080))
        assertEquals(720, VideoMessageRecorderAdapter.computePreviewBufferSide(960, 1280))
        assertEquals(540, VideoMessageRecorderAdapter.computePreviewBufferSide(540, 720))
        assertEquals(1, VideoMessageRecorderAdapter.computePreviewBufferSide(0, -10))
        assertEquals(60, RoundVideoCameraSupport.MAX_CONCURRENT_PREWARM_FPS)
    }
}
