/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.content.SharedPreferences
import io.github.webarmour.videomessagerecorder.RecordingMode
import io.github.webarmour.videomessagerecorder.camera.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class RoundVideoPreferenceSanitizerTest {

    @Test
    fun seedMissingDefaults_writesExpectedKeysAndPreservesUserChoices() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putBoolean(RoundVideoPreferences.MODE, false)
            .putInt(RoundVideoPreferences.FPS, 24)
            .putString(RoundVideoPreferences.QUALITY, "HIGH")
            .apply()

        RoundVideoPreferences.seedMissingDefaults(prefs)

        // Existing user choices are preserved.
        assertFalse(prefs.getBoolean(RoundVideoPreferences.MODE, true))
        assertEquals(24, prefs.getInt(RoundVideoPreferences.FPS, -1))
        assertEquals("HIGH", prefs.getString(RoundVideoPreferences.QUALITY, null))

        // Missing defaults are seeded with exact expected values & storage types.
        assertTrue(prefs.getBoolean("easygram_native_defaults_initialized_v1", false))
        assertTrue(prefs.getBoolean(RoundVideoPreferences.RECORDER, false))
        assertEquals(2_000_000, prefs.getInt(RoundVideoPreferences.BITRATE, -1))
        assertTrue(prefs.getBoolean(RoundVideoPreferences.HOLD_FPS, false))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.LOW_LIGHT_BOOST, true))
        assertEquals("OFF", prefs.getString(RoundVideoPreferences.AE_PRIORITY, null))
        assertEquals(-4, prefs.getInt(RoundVideoPreferences.EXPOSURE_STEPS, 0))
        assertEquals("AUTO", prefs.getString(RoundVideoPreferences.AWB, null))
        assertEquals("CONTINUOUS_VIDEO", prefs.getString(RoundVideoPreferences.FOCUS, null))
        assertEquals("HZ_60", prefs.getString(RoundVideoPreferences.ANTIBANDING, null))
        assertEquals(
            0.8f,
            java.lang.Float.intBitsToFloat(prefs.getInt(RoundVideoPreferences.ZOOM, 0)),
            0.0001f,
        )
        assertFalse(prefs.getBoolean(RoundVideoPreferences.REAR_GL_ZOOM, true))
        assertEquals("OFF", prefs.getString(RoundVideoPreferences.NOISE, null))
        assertEquals("OEM_DEFAULT", prefs.getString(RoundVideoPreferences.STABILIZATION, null))
        assertEquals("OFF", prefs.getString(RoundVideoPreferences.OPTICAL_STABILIZATION, null))
        assertEquals("HIGH_QUALITY", prefs.getString(RoundVideoPreferences.EDGE, null))
        assertEquals("HIGH_QUALITY", prefs.getString(RoundVideoPreferences.COLOR_CORRECTION, null))
        assertEquals("HIGH_QUALITY", prefs.getString(RoundVideoPreferences.TONEMAP, null))
        assertEquals(128_000, prefs.getInt(RoundVideoPreferences.AUDIO_BITRATE, -1))
        assertEquals(200, prefs.getInt(RoundVideoPreferences.RECORDING_START_DELAY, -1))
        assertEquals(60, prefs.getInt(RoundVideoPreferences.MAX_DURATION, -1))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM, true))
        assertEquals(30, prefs.getInt(RoundVideoPreferences.CONCURRENT_PREWARM_FPS, -1))
        assertTrue(prefs.getBoolean(RoundVideoPreferences.FACE_AWARE_METERING, false))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.FACE_AWARE_EXPOSURE, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.OVERSAMPLE_SOURCE, true))
        assertEquals("BILINEAR", prefs.getString(RoundVideoPreferences.DOWNSCALE_FILTER, null))
        assertEquals(0, prefs.getInt(RoundVideoPreferences.GL_SHARPENING, -1))
        assertEquals(1, prefs.getInt(RoundVideoPreferences.I_FRAME_INTERVAL, -1))
        assertEquals("VBR", prefs.getString(RoundVideoPreferences.VIDEO_BITRATE_MODE, null))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.ENCODER_MAX_COMPLEXITY, true))
        assertTrue(prefs.getBoolean(RoundVideoPreferences.ENCODER_OPERATING_RATE, false))
        assertEquals(0, prefs.getInt(RoundVideoPreferences.VIDEO_QP_MAX, -1))
        assertEquals("MIC", prefs.getString(RoundVideoPreferences.AUDIO_SOURCE, null))
        assertEquals(1, prefs.getInt(RoundVideoPreferences.AUDIO_CHANNELS, -1))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.PORTRAIT_BOKEH, true))
        assertTrue(prefs.getBoolean(RoundVideoPreferences.INSTANT_ZOOM, false))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.TORCH_ENABLED, true))
        assertTrue(prefs.getBoolean(RoundVideoPreferences.TAP_TO_FOCUS, false))
    }

    @Test
    fun normalizeLegacyQuality_mapsLegacyNamesAndKeepsModernNames() {
        assertEquals("DEFAULT_TELEGRAM", RoundVideoPreferenceSanitizer.normalizeLegacyQuality("TELEGRAM"))
        assertEquals("MEDIUM", RoundVideoPreferenceSanitizer.normalizeLegacyQuality("IPHONE_LIKE"))
        assertEquals("MAX", RoundVideoPreferenceSanitizer.normalizeLegacyQuality("TELEGRAM_NOTE_MAX"))
        assertEquals("MAX", RoundVideoPreferenceSanitizer.normalizeLegacyQuality("QHD"))
        assertEquals("HIGH", RoundVideoPreferenceSanitizer.normalizeLegacyQuality("HIGH"))
        assertEquals("COMPACT", RoundVideoPreferenceSanitizer.normalizeLegacyQuality("COMPACT"))
        assertNull(RoundVideoPreferenceSanitizer.normalizeLegacyQuality(null))
    }

    @Test
    fun resolveVideoQuality_andCapForTelegramRoundVideo() {
        assertEquals(VideoQuality.TELEGRAM, RoundVideoPreferences.resolveVideoQuality("DEFAULT_TELEGRAM"))
        assertEquals(VideoQuality.IPHONE_LIKE, RoundVideoPreferences.resolveVideoQuality("MEDIUM"))
        assertEquals(VideoQuality.TELEGRAM_NOTE_MAX, RoundVideoPreferences.resolveVideoQuality("MAX"))
        assertEquals(VideoQuality.COMPACT, RoundVideoPreferences.resolveVideoQuality("COMPACT"))
        assertEquals(VideoQuality.TELEGRAM_NOTE_MAX, RoundVideoPreferences.resolveVideoQuality("UNKNOWN_VALUE"))
        assertEquals(VideoQuality.TELEGRAM_NOTE_MAX, RoundVideoPreferences.resolveVideoQuality(null))

        assertEquals(
            VideoQuality.TELEGRAM_NOTE_MAX,
            RoundVideoPreferences.capQualityForTelegramRoundVideo(VideoQuality.TELEGRAM_NOTE_MAX, 640, 640),
        )
        assertEquals(
            VideoQuality.TELEGRAM_NOTE_MAX,
            RoundVideoPreferences.capQualityForTelegramRoundVideo(VideoQuality.TELEGRAM_NOTE_MAX, 1280, 1280),
        )
        assertEquals(
            VideoQuality.FULL_HD,
            RoundVideoPreferences.capQualityForTelegramRoundVideo(VideoQuality.TELEGRAM_NOTE_MAX, 1440, 1440),
        )
        assertEquals(
            VideoQuality.FULL_HD,
            RoundVideoPreferences.capQualityForTelegramRoundVideo(VideoQuality.TELEGRAM_NOTE_MAX, 1280, 1281),
        )
    }

    @Test
    fun profileLimitsAndClamping_followExactProductRules() {
        // Automatic mode is always capped to 30s and 200ms start delay.
        assertTrue(RoundVideoPreferences.isThirtySecondProfile(isAutomatic = true, quality = "COMPACT", bitrate = 500_000))
        assertEquals(30, RoundVideoPreferences.clampRecordingDurationSeconds(isAutomatic = true, configured = 60, maxAllowed = 60))
        assertEquals(200L, RoundVideoPreferences.clampRecordingStartDelayMs(isAutomatic = true, saved = 0))

        // Manual >= 2 Mbps (any resolution), CQ mode, or QP max -> 30s profile.
        assertTrue(RoundVideoPreferences.isThirtySecondProfile(false, "MAX", 2_000_000))
        assertTrue(RoundVideoPreferences.isThirtySecondProfile(false, "TELEGRAM_NOTE_MAX", 3_000_000))
        assertTrue(RoundVideoPreferences.isThirtySecondProfile(false, "HIGH", 2_000_000))
        assertTrue(RoundVideoPreferences.isThirtySecondProfile(false, "MAX", 1_000_000, videoBitrateMode = "CQ"))
        assertTrue(RoundVideoPreferences.isThirtySecondProfile(false, "MAX", 1_000_000, videoQpMax = 36))
        // Lower bitrate without CQ or QP max -> not 30s profile.
        assertFalse(RoundVideoPreferences.isThirtySecondProfile(false, "MAX", 1_500_000))
        assertFalse(RoundVideoPreferences.isThirtySecondProfile(false, "MAX", 1_000_000))

        // Bitrate-tiered max duration: 2 Mbps / CQ / QP -> 30s, 1.5 Mbps -> 45s, <= 1 Mbps -> 60s.
        val durPrefs = InMemorySharedPreferences()
        durPrefs.edit().putBoolean(RoundVideoPreferences.MODE, true).putInt(RoundVideoPreferences.BITRATE, 2_000_000).apply()
        assertEquals(30, RoundVideoPreferences.maxAllowedDurationSeconds(durPrefs))
        durPrefs.edit().putInt(RoundVideoPreferences.BITRATE, 1_500_000).apply()
        assertEquals(45, RoundVideoPreferences.maxAllowedDurationSeconds(durPrefs))
        durPrefs.edit().putInt(RoundVideoPreferences.BITRATE, 1_000_000).apply()
        assertEquals(60, RoundVideoPreferences.maxAllowedDurationSeconds(durPrefs))
        durPrefs.edit().putString(RoundVideoPreferences.VIDEO_BITRATE_MODE, "CQ").apply()
        assertEquals(30, RoundVideoPreferences.maxAllowedDurationSeconds(durPrefs))
        // Stale hidden VIDEO_QP_MAX in prefs is ignored (forced to 0), so 1 Mbps VBR keeps 60s cap.
        durPrefs.edit().putString(RoundVideoPreferences.VIDEO_BITRATE_MODE, "VBR").putInt(RoundVideoPreferences.VIDEO_QP_MAX, 36).apply()
        assertEquals(60, RoundVideoPreferences.maxAllowedDurationSeconds(durPrefs))

        // Clamping checks.
        assertEquals(1, RoundVideoPreferences.clampRecordingDurationSeconds(false, 0, 60))
        assertEquals(1, RoundVideoPreferences.clampRecordingDurationSeconds(false, -10, 30))
        assertEquals(30, RoundVideoPreferences.clampRecordingDurationSeconds(false, 60, 30))
        assertEquals(45, RoundVideoPreferences.clampRecordingDurationSeconds(false, 45, 60))

        assertEquals(0L, RoundVideoPreferences.clampRecordingStartDelayMs(false, -50))
        assertEquals(0L, RoundVideoPreferences.clampRecordingStartDelayMs(false, 0))
        assertEquals(750L, RoundVideoPreferences.clampRecordingStartDelayMs(false, 750))
        assertEquals(2000L, RoundVideoPreferences.clampRecordingStartDelayMs(false, 9999))

        assertEquals(500_000, RoundVideoPreferences.clampBitrate(100_000))
        assertEquals(1_500_000, RoundVideoPreferences.clampBitrate(1_500_000))
        assertEquals(2_000_000, RoundVideoPreferences.clampBitrate(5_000_000))
    }

    @Test
    fun formatFloatOptions_useLocaleUsDotSeparator() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale("ru", "RU"))
            assertEquals("0", RoundVideoPreferenceSanitizer.formatFocusDistanceOption(0f))
            assertEquals("0.5", RoundVideoPreferenceSanitizer.formatFocusDistanceOption(0.5f))
            assertEquals("1", RoundVideoPreferenceSanitizer.formatFocusDistanceOption(1.0f))
            assertEquals("10", RoundVideoPreferenceSanitizer.formatFocusDistanceOption(10.0f))

            assertEquals("0.8", RoundVideoPreferenceSanitizer.formatZoomOption(0.8f))
            assertEquals("1.0", RoundVideoPreferenceSanitizer.formatZoomOption(1.0f))
            assertEquals("2.0", RoundVideoPreferenceSanitizer.formatZoomOption(2.0f))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun nearestSupportedInt_selectsCurrentOrClosestCandidateOrFallback() {
        val support = FakeCameraSupportQuery(
            supportedOptions = mapOf(
                RoundVideoPreferences.MANUAL_ISO to setOf("200", "800"),
            ),
        )
        // Current supported -> unchanged
        assertEquals(
            200,
            RoundVideoPreferenceSanitizer.nearestSupportedInt(
                support,
                RoundVideoPreferences.MANUAL_ISO,
                200,
                400,
                intArrayOf(100, 200, 400, 800),
            ),
        )
        // 500 is equidistant (300) to 200 and 800; strict `<` keeps earlier candidate (200)
        assertEquals(
            200,
            RoundVideoPreferenceSanitizer.nearestSupportedInt(
                support,
                RoundVideoPreferences.MANUAL_ISO,
                500,
                400,
                intArrayOf(100, 200, 400, 800),
            ),
        )
        // 600 is closer to 800
        assertEquals(
            800,
            RoundVideoPreferenceSanitizer.nearestSupportedInt(
                support,
                RoundVideoPreferences.MANUAL_ISO,
                600,
                400,
                intArrayOf(100, 200, 400, 800),
            ),
        )
        // No candidates supported -> fallback
        assertEquals(
            400,
            RoundVideoPreferenceSanitizer.nearestSupportedInt(
                FakeCameraSupportQuery(),
                RoundVideoPreferences.MANUAL_ISO,
                600,
                400,
                intArrayOf(100, 200, 400, 800),
            ),
        )
    }

    @Test
    fun sanitizeMode_handlesUnavailableRowAndUnsupportedCurrent() {
        val unavailableWithOff = FakeCameraSupportQuery(
            unavailableRows = setOf(RoundVideoPreferences.DISTORTION),
            supportedOptions = mapOf(RoundVideoPreferences.DISTORTION to setOf("OFF")),
        )
        assertEquals(
            "OFF",
            RoundVideoPreferenceSanitizer.sanitizeMode(
                unavailableWithOff,
                RoundVideoPreferences.DISTORTION,
                "HIGH_QUALITY",
                "OFF",
                "FAST",
                "HIGH_QUALITY",
            ),
        )

        val unavailableWithoutInactive = FakeCameraSupportQuery(
            unavailableRows = setOf(RoundVideoPreferences.DISTORTION),
            supportedOptions = mapOf(RoundVideoPreferences.DISTORTION to emptySet()),
        )
        assertEquals(
            "OEM_DEFAULT",
            RoundVideoPreferenceSanitizer.sanitizeMode(
                unavailableWithoutInactive,
                RoundVideoPreferences.DISTORTION,
                "HIGH_QUALITY",
                "OFF",
                "FAST",
            ),
        )

        val availableLimited = FakeCameraSupportQuery(
            supportedOptions = mapOf(RoundVideoPreferences.NOISE to setOf("FAST", "OEM_DEFAULT")),
        )
        assertEquals(
            "FAST",
            RoundVideoPreferenceSanitizer.sanitizeMode(
                availableLimited,
                RoundVideoPreferences.NOISE,
                "HIGH_QUALITY",
                "OFF",
                "OFF",
                "MINIMAL",
                "FAST",
                "HIGH_QUALITY",
            ),
        )
    }

    @Test
    fun sanitizePreferences_migratesLegacyPrefsAndClampsUnsupportedHardwareOptions() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putBoolean(RoundVideoPreferences.MODE, true)
            .putString(RoundVideoPreferences.QUALITY, "QHD")
            .putInt(RoundVideoPreferences.BITRATE, 2_000_000)
            .putInt(RoundVideoPreferences.FPS, 60)
            .putBoolean(RoundVideoPreferences.HOLD_FPS, true)
            .putBoolean(RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM, true)
            .putBoolean(RoundVideoPreferences.REMEMBER_LAST_CAMERA, true)
            .putString(RoundVideoPreferences.CONCURRENT_PREWARM_FPS, "15") // legacy String storage
            .putInt(RoundVideoPreferences.ZOOM, java.lang.Float.floatToIntBits(0.8f))
            .putInt(RoundVideoPreferences.MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(5f))
            .putBoolean(RoundVideoPreferences.REAR_GL_ZOOM, true)
            .putInt(RoundVideoPreferences.MAX_DURATION, 60)
            .apply()

        val support = FakeCameraSupportQuery(
            supportedOptions = mapOf(
                RoundVideoPreferences.QUALITY to setOf("MAX", "HIGH"),
                RoundVideoPreferences.FPS to setOf("30", "24"),
                RoundVideoPreferences.CONCURRENT_PREWARM_FPS to setOf("15", "30"),
                RoundVideoPreferences.ZOOM to setOf("1.0", "1.5"),
                RoundVideoPreferences.MANUAL_FOCUS_DISTANCE to setOf("0", "1"),
                RoundVideoPreferences.DISTORTION to setOf("OFF"),
                RoundVideoPreferences.HOT_PIXEL to setOf("OEM_DEFAULT"),
            ),
            unavailableRows = setOf(
                RoundVideoPreferences.REAR_GL_ZOOM,
                RoundVideoPreferences.DISTORTION,
                RoundVideoPreferences.HOT_PIXEL,
            ),
            canHoldFpsPredicate = { false },
            prewarmAvailable = false,
            multipleCameras = false,
        )

        RoundVideoPreferenceSanitizer.sanitizePreferences(prefs, support)

        assertEquals("MAX", prefs.getString(RoundVideoPreferences.QUALITY, null))
        assertEquals(30, prefs.getInt(RoundVideoPreferences.FPS, -1))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.HOLD_FPS, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.REMEMBER_LAST_CAMERA, true))
        assertEquals(15, prefs.getInt(RoundVideoPreferences.CONCURRENT_PREWARM_FPS, -1))
        assertEquals(
            1.0f,
            java.lang.Float.intBitsToFloat(prefs.getInt(RoundVideoPreferences.ZOOM, 0)),
            0.0001f,
        )
        assertEquals(
            0f,
            java.lang.Float.intBitsToFloat(prefs.getInt(RoundVideoPreferences.MANUAL_FOCUS_DISTANCE, -1)),
            0.0001f,
        )
        assertFalse(prefs.getBoolean(RoundVideoPreferences.REAR_GL_ZOOM, true))
        assertEquals("OFF", prefs.getString(RoundVideoPreferences.DISTORTION, null))
        assertEquals("OEM_DEFAULT", prefs.getString(RoundVideoPreferences.HOT_PIXEL, null))
        // MAX + 2 Mbps triggers 30s cap on MAX_DURATION.
        assertEquals(30, prefs.getInt(RoundVideoPreferences.MAX_DURATION, -1))
    }

    @Test
    fun sanitizePreferences_enforcesExposureAndFaceDependencyChains() {
        // 1. Manual exposure disables lowLight, aePriority, aeLock, faceExposure.
        val manualPrefs = InMemorySharedPreferences()
        manualPrefs.edit()
            .putString(RoundVideoPreferences.EXPOSURE_MODE, "MANUAL")
            .putInt(RoundVideoPreferences.FPS, 30)
            .putBoolean(RoundVideoPreferences.LOW_LIGHT_BOOST, true)
            .putString(RoundVideoPreferences.AE_PRIORITY, "ISO")
            .putBoolean(RoundVideoPreferences.AE_LOCK, true)
            .putBoolean(RoundVideoPreferences.FACE_AWARE_METERING, true)
            .putBoolean(RoundVideoPreferences.FACE_AWARE_EXPOSURE, true)
            .putString(RoundVideoPreferences.COLOR_CORRECTION, "CCT")
            .putBoolean(RoundVideoPreferences.AWB_LOCK, true)
            .apply()

        val allSupported = FakeCameraSupportQuery(defaultOptionAvailable = true)
        RoundVideoPreferenceSanitizer.sanitizePreferences(manualPrefs, allSupported)

        assertFalse(manualPrefs.getBoolean(RoundVideoPreferences.LOW_LIGHT_BOOST, true))
        assertEquals("OFF", manualPrefs.getString(RoundVideoPreferences.AE_PRIORITY, null))
        assertFalse(manualPrefs.getBoolean(RoundVideoPreferences.AE_LOCK, true))
        assertTrue(manualPrefs.getBoolean(RoundVideoPreferences.FACE_AWARE_METERING, false))
        assertFalse(manualPrefs.getBoolean(RoundVideoPreferences.FACE_AWARE_EXPOSURE, true))
        assertFalse(manualPrefs.getBoolean(RoundVideoPreferences.AWB_LOCK, true))

        // 2. Auto exposure + 30fps + lowLight disables aePriority; aeLock disables faceExposure.
        val autoPrefs = InMemorySharedPreferences()
        autoPrefs.edit()
            .putString(RoundVideoPreferences.EXPOSURE_MODE, "AUTO")
            .putInt(RoundVideoPreferences.FPS, 30)
            .putBoolean(RoundVideoPreferences.LOW_LIGHT_BOOST, true)
            .putString(RoundVideoPreferences.AE_PRIORITY, "SHUTTER")
            .putBoolean(RoundVideoPreferences.AE_LOCK, true)
            .putBoolean(RoundVideoPreferences.FACE_AWARE_METERING, true)
            .putBoolean(RoundVideoPreferences.FACE_AWARE_EXPOSURE, true)
            .apply()

        RoundVideoPreferenceSanitizer.sanitizePreferences(autoPrefs, allSupported)

        assertTrue(autoPrefs.getBoolean(RoundVideoPreferences.LOW_LIGHT_BOOST, false))
        assertEquals("OFF", autoPrefs.getString(RoundVideoPreferences.AE_PRIORITY, null))
        assertTrue(autoPrefs.getBoolean(RoundVideoPreferences.AE_LOCK, false))
        assertFalse(autoPrefs.getBoolean(RoundVideoPreferences.FACE_AWARE_EXPOSURE, true))

        // 3. Unavailable face metering disables both faceMetering and faceExposure.
        val noFacePrefs = InMemorySharedPreferences()
        noFacePrefs.edit()
            .putBoolean(RoundVideoPreferences.FACE_AWARE_METERING, true)
            .putBoolean(RoundVideoPreferences.FACE_AWARE_EXPOSURE, true)
            .apply()
        val noFaceSupport = FakeCameraSupportQuery(
            defaultOptionAvailable = true,
            faceMeteringAvailable = false,
            faceExposureAvailable = true,
        )
        RoundVideoPreferenceSanitizer.sanitizePreferences(noFacePrefs, noFaceSupport)

        assertFalse(noFacePrefs.getBoolean(RoundVideoPreferences.FACE_AWARE_METERING, true))
        assertFalse(noFacePrefs.getBoolean(RoundVideoPreferences.FACE_AWARE_EXPOSURE, true))
    }

    @Test
    fun sanitizePreferences_clampsDurationByBitrateRegardlessOfResolution() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putBoolean(RoundVideoPreferences.MODE, true)
            .putString(RoundVideoPreferences.QUALITY, "MAX")
            .putInt(RoundVideoPreferences.BITRATE, 2_000_000)
            .putInt(RoundVideoPreferences.MAX_DURATION, 60)
            .apply()

        val support = FakeCameraSupportQuery(
            defaultOptionAvailable = true,
            supportedOptions = mapOf(RoundVideoPreferences.QUALITY to setOf("HIGH", "MEDIUM")),
        )

        RoundVideoPreferenceSanitizer.sanitizePreferences(prefs, support)

        assertEquals("HIGH", prefs.getString(RoundVideoPreferences.QUALITY, null))
        assertEquals(30, prefs.getInt(RoundVideoPreferences.MAX_DURATION, -1))

        prefs.edit()
            .putInt(RoundVideoPreferences.BITRATE, 1_500_000)
            .putInt(RoundVideoPreferences.MAX_DURATION, 60)
            .apply()
        RoundVideoPreferenceSanitizer.sanitizePreferences(prefs, support)
        assertEquals(45, prefs.getInt(RoundVideoPreferences.MAX_DURATION, -1))

        prefs.edit()
            .putInt(RoundVideoPreferences.BITRATE, 1_000_000)
            .putInt(RoundVideoPreferences.MAX_DURATION, 60)
            .apply()
        RoundVideoPreferenceSanitizer.sanitizePreferences(prefs, support)
        assertEquals(60, prefs.getInt(RoundVideoPreferences.MAX_DURATION, -1))
    }

    @Test
    fun sanitizePreferences_enforcesOversampleEncoderAndAudioFallbacks() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putString(RoundVideoPreferences.QUALITY, "MAX")
            .putInt(RoundVideoPreferences.FPS, 60)
            .putBoolean(RoundVideoPreferences.OVERSAMPLE_SOURCE, true)
            .putString(RoundVideoPreferences.DOWNSCALE_FILTER, "INVALID")
            .putInt(RoundVideoPreferences.GL_SHARPENING, 33)
            .putInt(RoundVideoPreferences.I_FRAME_INTERVAL, 4)
            .putString(RoundVideoPreferences.VIDEO_BITRATE_MODE, "CQ")
            .putBoolean(RoundVideoPreferences.ENCODER_MAX_COMPLEXITY, true)
            .putInt(RoundVideoPreferences.VIDEO_QP_MAX, 32)
            .putString(RoundVideoPreferences.AUDIO_SOURCE, "UNPROCESSED")
            .putInt(RoundVideoPreferences.AUDIO_CHANNELS, 2)
            .putBoolean(RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR, true)
            .putBoolean(RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL, true)
            .apply()

        val restrictedSupport = FakeCameraSupportQuery(
            defaultOptionAvailable = true,
            supportedOptions = mapOf(
                RoundVideoPreferences.VIDEO_BITRATE_MODE to setOf("VBR", "CBR"),
                RoundVideoPreferences.AUDIO_SOURCE to setOf("MIC", "CAMCORDER"),
                RoundVideoPreferences.AUDIO_CHANNELS to setOf("1"),
            ),
            unavailableRows = setOf(
                RoundVideoPreferences.ENCODER_MAX_COMPLEXITY,
                RoundVideoPreferences.VIDEO_QP_MAX,
                RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR,
                RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL,
            ),
            canOversamplePredicate = { _, fps -> fps <= 30 },
        )

        RoundVideoPreferenceSanitizer.sanitizePreferences(prefs, restrictedSupport)

        assertFalse(prefs.getBoolean(RoundVideoPreferences.OVERSAMPLE_SOURCE, true))
        assertEquals("BILINEAR", prefs.getString(RoundVideoPreferences.DOWNSCALE_FILTER, null))
        assertEquals(30, prefs.getInt(RoundVideoPreferences.GL_SHARPENING, -1))
        assertEquals(3, prefs.getInt(RoundVideoPreferences.I_FRAME_INTERVAL, -1))
        assertEquals("VBR", prefs.getString(RoundVideoPreferences.VIDEO_BITRATE_MODE, null))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.ENCODER_MAX_COMPLEXITY, true))
        assertEquals(0, prefs.getInt(RoundVideoPreferences.VIDEO_QP_MAX, -1))
        assertEquals("MIC", prefs.getString(RoundVideoPreferences.AUDIO_SOURCE, null))
        assertEquals(1, prefs.getInt(RoundVideoPreferences.AUDIO_CHANNELS, -1))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL, true))

        // UNPROCESSED audio disables NS & AGC even when hardware supports them; CQ disables QP max.
        val crossPrefs = InMemorySharedPreferences()
        crossPrefs.edit()
            .putString(RoundVideoPreferences.VIDEO_BITRATE_MODE, "CQ")
            .putInt(RoundVideoPreferences.VIDEO_QP_MAX, 32)
            .putString(RoundVideoPreferences.AUDIO_SOURCE, "UNPROCESSED")
            .putBoolean(RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR, true)
            .putBoolean(RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL, true)
            .apply()

        RoundVideoPreferenceSanitizer.sanitizePreferences(
            crossPrefs,
            FakeCameraSupportQuery(defaultOptionAvailable = true),
        )

        assertEquals(0, crossPrefs.getInt(RoundVideoPreferences.VIDEO_QP_MAX, -1))
        assertFalse(crossPrefs.getBoolean(RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR, true))
        assertFalse(crossPrefs.getBoolean(RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL, true))

        // Legacy aggressive QP=28 migrates cleanly to the nearest safe preset (36).
        val legacyQpPrefs = InMemorySharedPreferences()
        legacyQpPrefs.edit()
            .putString(RoundVideoPreferences.VIDEO_BITRATE_MODE, "VBR")
            .putInt(RoundVideoPreferences.VIDEO_QP_MAX, 28)
            .apply()
        val safeQpSupport = FakeCameraSupportQuery(
            defaultOptionAvailable = true,
            supportedOptions = mapOf(
                RoundVideoPreferences.VIDEO_QP_MAX to setOf("0", "36", "40", "44"),
            ),
        )
        RoundVideoPreferenceSanitizer.sanitizePreferences(legacyQpPrefs, safeQpSupport)
        assertEquals(36, legacyQpPrefs.getInt(RoundVideoPreferences.VIDEO_QP_MAX, -1))
    }

    @Test
    fun sanitizePreferences_enforcesCamera2BokehInstantZoomTorchAndTapFocusFallbacks() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putString(RoundVideoPreferences.QUALITY, "MAX")
            .putInt(RoundVideoPreferences.FPS, 60)
            .putString(RoundVideoPreferences.FOCUS, "CONTINUOUS_VIDEO")
            .putBoolean(RoundVideoPreferences.PORTRAIT_BOKEH, true)
            .putBoolean(RoundVideoPreferences.INSTANT_ZOOM, true)
            .putBoolean(RoundVideoPreferences.TORCH_ENABLED, true)
            .putBoolean(RoundVideoPreferences.TAP_TO_FOCUS, true)
            .apply()

        val restricted = FakeCameraSupportQuery(
            defaultOptionAvailable = true,
            unavailableRows = setOf(
                RoundVideoPreferences.INSTANT_ZOOM,
                RoundVideoPreferences.TORCH_ENABLED,
                RoundVideoPreferences.TAP_TO_FOCUS,
            ),
            canPortraitBokehPredicate = { _, fps -> fps <= 30 },
        )
        RoundVideoPreferenceSanitizer.sanitizePreferences(prefs, restricted)

        assertFalse(prefs.getBoolean(RoundVideoPreferences.PORTRAIT_BOKEH, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.INSTANT_ZOOM, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.TORCH_ENABLED, true))
        assertFalse(prefs.getBoolean(RoundVideoPreferences.TAP_TO_FOCUS, true))

        // Manual focus disables tap-to-focus even when hardware supports it; 30fps allows bokeh.
        val manualFocusPrefs = InMemorySharedPreferences()
        manualFocusPrefs.edit()
            .putInt(RoundVideoPreferences.FPS, 30)
            .putString(RoundVideoPreferences.FOCUS, "MANUAL")
            .putBoolean(RoundVideoPreferences.PORTRAIT_BOKEH, true)
            .putBoolean(RoundVideoPreferences.TAP_TO_FOCUS, true)
            .apply()
        val bokehAt30Support = FakeCameraSupportQuery(
            defaultOptionAvailable = true,
            canPortraitBokehPredicate = { _, fps -> fps <= 30 },
        )
        RoundVideoPreferenceSanitizer.sanitizePreferences(manualFocusPrefs, bokehAt30Support)

        assertTrue(manualFocusPrefs.getBoolean(RoundVideoPreferences.PORTRAIT_BOKEH, false))
        assertFalse(manualFocusPrefs.getBoolean(RoundVideoPreferences.TAP_TO_FOCUS, true))
    }

    @Test
    fun resolveRecordingModeCached_cachesAcrossSessionsAndInvalidatesOnlyOnConfigChanges() {
        val prefs = InMemorySharedPreferences()
        RoundVideoPreferences.seedMissingDefaults(prefs)

        var queryCalls = 0
        val countingSupport = object : RoundVideoCameraSupportQuery {
            private val delegate = FakeCameraSupportQuery(defaultOptionAvailable = true)
            override fun optionAvailable(key: String, value: String): Boolean {
                queryCalls++
                return delegate.optionAvailable(key, value)
            }
            override fun rowAvailable(key: String): Boolean {
                queryCalls++
                return delegate.rowAvailable(key)
            }
            override fun firstSupported(key: String, fallback: String, vararg candidates: String): String =
                delegate.firstSupported(key, fallback, *candidates)
            override fun canHoldFps(fps: Int): Boolean = delegate.canHoldFps(fps)
            override fun canOversampleSource(quality: String?, fps: Int): Boolean =
                delegate.canOversampleSource(quality, fps)
            override fun canPortraitBokeh(quality: String?, fps: Int): Boolean =
                delegate.canPortraitBokeh(quality, fps)
            override fun isPrewarmAvailable(): Boolean = delegate.isPrewarmAvailable()
            override fun hasMultipleCameras(): Boolean = delegate.hasMultipleCameras()
            override fun isFaceMeteringAvailable(): Boolean = delegate.isFaceMeteringAvailable()
            override fun isFaceExposureAvailable(): Boolean = delegate.isFaceExposureAvailable()
        }

        val first = RoundVideoPreferences.resolveRecordingModeCached(prefs, countingSupport)
        assertTrue(first is RecordingMode.Custom)
        assertEquals(60, (first as RecordingMode.Custom).config.frameRate)
        assertTrue(RoundVideoPreferences.isRecordingModeCached())
        val callsAfterFirst = queryCalls
        assertTrue(callsAfterFirst > 0)

        // Repeated recording sessions hit the cache without re-running sanitizer/capability queries.
        val second = RoundVideoPreferences.resolveRecordingModeCached(prefs, countingSupport)
        assertSame(first, second)
        assertEquals(callsAfterFirst, queryCalls)

        // Runtime camera-role persistence and UI-only prefs must NOT evict the RecordingMode cache.
        prefs.edit()
            .putBoolean(RoundVideoPreferences.LAST_CAMERA_REAR, true)
            .putBoolean(RoundVideoPreferences.RIGHT_VERTICAL_CONTROLS, true)
            .putString(RoundVideoPreferences.SIZE_RISK_DISMISSED_FINGERPRINT, "fp_1")
            .putStringSet(RoundVideoPreferences.COLLAPSED_SECTIONS, mutableSetOf("section_0"))
            .apply()
        assertTrue(RoundVideoPreferences.isRecordingModeCached())
        val afterRuntimeWrites = RoundVideoPreferences.resolveRecordingModeCached(prefs, countingSupport)
        assertSame(first, afterRuntimeWrites)
        assertEquals(callsAfterFirst, queryCalls)

        // Changing a recording preference invalidates immediately via OnSharedPreferenceChangeListener.
        prefs.edit().putInt(RoundVideoPreferences.FPS, 30).apply()
        assertFalse(RoundVideoPreferences.isRecordingModeCached())
        val updatedFps = RoundVideoPreferences.resolveRecordingModeCached(prefs, countingSupport)
        assertNotSame(first, updatedFps)
        assertEquals(30, (updatedFps as RecordingMode.Custom).config.frameRate)
        assertFalse(updatedFps.config.preview30FpsDuringRecording)

        // Toggling preview_30_fps invalidates and updates the resolved config.
        prefs.edit().putBoolean(RoundVideoPreferences.PREVIEW_30_FPS, true).apply()
        assertFalse(RoundVideoPreferences.isRecordingModeCached())
        val with30Preview = RoundVideoPreferences.resolveRecordingModeCached(prefs, countingSupport) as RecordingMode.Custom
        assertTrue(with30Preview.config.preview30FpsDuringRecording)

        // Selecting a preset invalidates and switches to the preset config.
        RoundVideoPresets.selectPreset(prefs, RoundVideoDeviceTier.BUDGET)
        assertFalse(RoundVideoPreferences.isRecordingModeCached())
        val budgetPreset = RoundVideoPreferences.resolveRecordingModeCached(prefs, countingSupport) as RecordingMode.Custom
        assertEquals(VideoQuality.HIGH, budgetPreset.config.quality)
        assertTrue(budgetPreset.config.preview30FpsDuringRecording)

        // Switching to Automatic mode invalidates and returns RecordingMode.Auto.
        prefs.edit().putBoolean(RoundVideoPreferences.MODE, false).remove(RoundVideoPreferences.SELECTED_PRESET).apply()
        assertFalse(RoundVideoPreferences.isRecordingModeCached())
        assertSame(RecordingMode.Auto, RoundVideoPreferences.resolveRecordingModeCached(prefs, countingSupport))

        // Full reset via clear() (null key notification) invalidates the cache cleanly.
        assertTrue(RoundVideoPreferences.isRecordingModeCached())
        prefs.edit().clear().apply()
        assertFalse(RoundVideoPreferences.isRecordingModeCached())
    }

    private class FakeCameraSupportQuery(
        private val supportedOptions: Map<String, Set<String>> = emptyMap(),
        private val unavailableRows: Set<String> = emptySet(),
        private val defaultOptionAvailable: Boolean = false,
        private val canHoldFpsPredicate: (Int) -> Boolean = { true },
        private val canOversamplePredicate: (String?, Int) -> Boolean = { _, _ -> true },
        private val canPortraitBokehPredicate: (String?, Int) -> Boolean = { _, _ -> true },
        private val prewarmAvailable: Boolean = true,
        private val multipleCameras: Boolean = true,
        private val faceMeteringAvailable: Boolean = true,
        private val faceExposureAvailable: Boolean = true,
    ) : RoundVideoCameraSupportQuery {
        override fun optionAvailable(key: String, value: String): Boolean {
            val allowed = supportedOptions[key] ?: return defaultOptionAvailable
            return allowed.contains(value)
        }

        override fun rowAvailable(key: String): Boolean = !unavailableRows.contains(key)

        override fun firstSupported(key: String, fallback: String, vararg candidates: String): String {
            for (candidate in candidates) {
                if (optionAvailable(key, candidate)) return candidate
            }
            return fallback
        }

        override fun canHoldFps(fps: Int): Boolean = canHoldFpsPredicate(fps)
        override fun canOversampleSource(quality: String?, fps: Int): Boolean = canOversamplePredicate(quality, fps)
        override fun canPortraitBokeh(quality: String?, fps: Int): Boolean = canPortraitBokehPredicate(quality, fps)
        override fun isPrewarmAvailable(): Boolean = prewarmAvailable
        override fun hasMultipleCameras(): Boolean = multipleCameras
        override fun isFaceMeteringAvailable(): Boolean = faceMeteringAvailable
        override fun isFaceExposureAvailable(): Boolean = faceExposureAvailable
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()
        private val listeners = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String, defValue: String?): String? =
            if (data.containsKey(key)) data[key] as String? else defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            if (data.containsKey(key)) data[key] as MutableSet<String>? else defValues
        override fun getInt(key: String, defValue: Int): Int =
            if (data.containsKey(key)) data[key] as Int else defValue
        override fun getLong(key: String, defValue: Long): Long =
            if (data.containsKey(key)) data[key] as Long else defValue
        override fun getFloat(key: String, defValue: Float): Float =
            if (data.containsKey(key)) data[key] as Float else defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            if (data.containsKey(key)) data[key] as Boolean else defValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.add(listener)
        }
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.remove(listener)
        }

        private inner class EditorImpl : SharedPreferences.Editor {
            private val updates = LinkedHashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { updates[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = apply { updates[key] = values }
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { updates[key] = value }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { updates[key] = value }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { updates[key] = value }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply { updates[key] = value }
            override fun remove(key: String): SharedPreferences.Editor = apply { removals.add(key) }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                val changedKeys = ArrayList<String?>()
                if (clearAll) {
                    data.clear()
                    changedKeys.add(null)
                }
                for (key in removals) {
                    if (data.containsKey(key)) {
                        data.remove(key)
                        changedKeys.add(key)
                    }
                }
                for ((key, value) in updates) {
                    val hadKey = data.containsKey(key)
                    val oldVal = data[key]
                    if (!hadKey || oldVal != value) {
                        data[key] = value
                        changedKeys.add(key)
                    }
                }
                if (changedKeys.isNotEmpty() && listeners.isNotEmpty()) {
                    val snapshot = listeners.toList()
                    for (changedKey in changedKeys) {
                        for (listener in snapshot) {
                            listener.onSharedPreferenceChanged(this@InMemorySharedPreferences, changedKey)
                        }
                    }
                }
            }
        }
    }
}
