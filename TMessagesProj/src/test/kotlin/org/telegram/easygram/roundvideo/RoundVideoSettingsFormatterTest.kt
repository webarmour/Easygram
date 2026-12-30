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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ABERRATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AE_LOCK
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AE_PRIORITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ANTIBANDING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_CHANNELS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_SOURCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AWB
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AWB_LOCK
import org.telegram.easygram.roundvideo.RoundVideoPreferences.BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLOR_CORRECTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLOR_TEMPERATURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.CONCURRENT_PREWARM_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DISTORTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DOWNSCALE_FILTER
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EDGE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ENCODER_MAX_COMPLEXITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ENCODER_OPERATING_RATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_STEPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FACE_AWARE_EXPOSURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FACE_AWARE_METERING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.GL_SHARPENING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.HOLD_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.HOT_PIXEL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.INSTANT_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.I_FRAME_INTERVAL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.LIVE_PREVIEW
import org.telegram.easygram.roundvideo.RoundVideoPreferences.LOW_LIGHT_BOOST
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_EXPOSURE_US
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_FOCUS_DISTANCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_ISO
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MAX_DURATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.NOISE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.OPTICAL_STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.OVERSAMPLE_SOURCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.PORTRAIT_BOKEH
import org.telegram.easygram.roundvideo.RoundVideoPreferences.QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REAR_GL_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RECORDING_START_DELAY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.PREVIEW_30_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RIGHT_VERTICAL_CONTROLS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SHADING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TAP_TO_FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TONEMAP
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TORCH_ENABLED
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_BITRATE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_QP_MAX
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ZOOM
import org.telegram.easygram.roundvideo.ui.RoundVideoSettingRowKind
import org.telegram.easygram.roundvideo.ui.RoundVideoSettingsFormatter
import org.telegram.easygram.roundvideo.ui.RoundVideoSettingsSchema
import org.telegram.easygram.roundvideo.ui.RoundVideoStringResolver
import org.telegram.easygram.roundvideo.ui.RoundVideoValueClickAction
import org.telegram.messenger.R
import java.util.Locale

class RoundVideoSettingsFormatterTest {

    private val strings = FakeStringResolver()

    @Test
    fun descriptionResFor_mapsAllKnownKeysAndReturnsZeroForUnknown() {
        val allKeys = listOf(
            LIVE_PREVIEW, MODE, REMEMBER_LAST_CAMERA, RIGHT_VERTICAL_CONTROLS, PREVIEW_30_FPS, ENABLE_CONCURRENT_PREWARM, CONCURRENT_PREWARM_FPS,
            QUALITY, FPS, BITRATE, MAX_DURATION, LOW_LIGHT_BOOST, HOLD_FPS, AE_PRIORITY,
            EXPOSURE_MODE, AE_LOCK, AWB_LOCK, FACE_AWARE_METERING, FACE_AWARE_EXPOSURE,
            EXPOSURE_STEPS, AWB, FOCUS, MANUAL_ISO, MANUAL_EXPOSURE_US, MANUAL_FOCUS_DISTANCE,
            ANTIBANDING, ZOOM, REAR_GL_ZOOM, NOISE, STABILIZATION, OPTICAL_STABILIZATION,
            EDGE, COLOR_CORRECTION, TONEMAP, HOT_PIXEL, SHADING, DISTORTION, ABERRATION,
            COLOR_TEMPERATURE, OVERSAMPLE_SOURCE, DOWNSCALE_FILTER, GL_SHARPENING,
            I_FRAME_INTERVAL, VIDEO_BITRATE_MODE, ENCODER_MAX_COMPLEXITY, ENCODER_OPERATING_RATE,
            VIDEO_QP_MAX, AUDIO_SOURCE, AUDIO_CHANNELS, AUDIO_BITRATE, AUDIO_NOISE_SUPPRESSOR,
            AUDIO_AUTO_GAIN_CONTROL, PORTRAIT_BOKEH, INSTANT_ZOOM, TORCH_ENABLED, TAP_TO_FOCUS,
            RECORDING_START_DELAY,
        )
        for (key in allKeys) {
            assertNotEquals("Expected non-zero description res for $key", 0, RoundVideoSettingsFormatter.descriptionResFor(key))
        }
        assertEquals(0, RoundVideoSettingsFormatter.descriptionResFor(null))
        assertEquals(0, RoundVideoSettingsFormatter.descriptionResFor("unknown_key"))
    }

    @Test
    fun qualityLabelFor_mapsModernLegacyAndFallbackValues() {
        assertEquals("320 × 320", RoundVideoSettingsFormatter.qualityLabelFor("COMPACT"))
        assertEquals("384 × 384", RoundVideoSettingsFormatter.qualityLabelFor("DEFAULT_TELEGRAM"))
        assertEquals("400 × 400", RoundVideoSettingsFormatter.qualityLabelFor("MEDIUM"))
        assertEquals("480 × 480", RoundVideoSettingsFormatter.qualityLabelFor("HIGH"))
        assertEquals("640 × 640", RoundVideoSettingsFormatter.qualityLabelFor("MAX"))

        // Legacy names from older Easygram versions
        assertEquals("384 × 384", RoundVideoSettingsFormatter.qualityLabelFor("TELEGRAM"))
        assertEquals("400 × 400", RoundVideoSettingsFormatter.qualityLabelFor("IPHONE_LIKE"))
        assertEquals("640 × 640", RoundVideoSettingsFormatter.qualityLabelFor("TELEGRAM_NOTE_MAX"))
        assertEquals("640 × 640", RoundVideoSettingsFormatter.qualityLabelFor("QHD"))

        // Fallback
        assertEquals("640 × 640", RoundVideoSettingsFormatter.qualityLabelFor(null))
        assertEquals("640 × 640", RoundVideoSettingsFormatter.qualityLabelFor("SOMETHING_ELSE"))
        assertEquals("640 × 640", RoundVideoSettingsFormatter.formatAutomaticQuality(640, 640))
    }

    @Test
    fun readableEnum_usesStringResourceOrReadableLowercaseFallback() {
        assertEquals("str:${R.string.RVOemDefault}", RoundVideoSettingsFormatter.readableEnum("OEM_DEFAULT", strings))
        assertEquals("str:${R.string.RVHighQuality}", RoundVideoSettingsFormatter.readableEnum("HIGH_QUALITY", strings))
        assertEquals("str:${R.string.RVForVideo}", RoundVideoSettingsFormatter.readableEnum("VIDEO", strings))
        assertEquals("str:${R.string.RVForPreview}", RoundVideoSettingsFormatter.readableEnum("PREVIEW", strings))
        assertEquals("str:${R.string.RVAutomatic}", RoundVideoSettingsFormatter.readableEnum("AUTO", strings))
        assertEquals("str:${R.string.RVFocusSingleShot}", RoundVideoSettingsFormatter.readableEnum("AUTO", strings, FOCUS))
        assertEquals("str:${R.string.RVColorCorrectionCct}", RoundVideoSettingsFormatter.readableEnum("CCT", strings))
        assertEquals("str:${R.string.RV50Hz}", RoundVideoSettingsFormatter.readableEnum("HZ_50", strings))
        assertEquals("str:${R.string.RV60Hz}", RoundVideoSettingsFormatter.readableEnum("HZ_60", strings))
        assertEquals("custom mode", RoundVideoSettingsFormatter.readableEnum("CUSTOM_MODE", strings))
        assertEquals("", RoundVideoSettingsFormatter.readableEnum(null, strings))
    }

    @Test
    fun isRowEditable_respectsApiLevelModeAndDependencyRules() {
        val prefs = InMemorySharedPreferences()
        val allSupported = FakeCameraSupportQuery()

        // API < 28 disables every row, even MODE, LIVE_PREVIEW, and ACTION.
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(27, true, "reset", false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(27, false, MODE, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(27, false, LIVE_PREVIEW, false, prefs, allSupported))

        // API >= 28 in AUTO mode: ACTION, MODE, and LIVE_PREVIEW (when camera available) remain editable.
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, true, "reset", true, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, MODE, true, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, LIVE_PREVIEW, true, prefs, allSupported))
        assertFalse(
            RoundVideoSettingsFormatter.isRowEditable(
                28,
                false,
                LIVE_PREVIEW,
                true,
                prefs,
                FakeCameraSupportQuery(unavailableRows = setOf(LIVE_PREVIEW)),
            ),
        )
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, QUALITY, true, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, MAX_DURATION, true, prefs, allSupported))

        // Manual mode: MAX_DURATION always editable even if support is null.
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, MAX_DURATION, false, prefs, null))

        // Prewarm FPS requires ENABLE_CONCURRENT_PREWARM == true.
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, CONCURRENT_PREWARM_FPS, false, prefs, allSupported))
        prefs.edit().putBoolean(ENABLE_CONCURRENT_PREWARM, true).apply()
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, CONCURRENT_PREWARM_FPS, false, prefs, allSupported))

        // MANUAL exposure disables exposure steps, AE priority, AE lock, low light, face exposure; enables ISO & shutter.
        prefs.edit().putString(EXPOSURE_MODE, "MANUAL").putInt(FPS, 30).apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, EXPOSURE_STEPS, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, AE_PRIORITY, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, AE_LOCK, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, LOW_LIGHT_BOOST, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, FACE_AWARE_EXPOSURE, false, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, MANUAL_ISO, false, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, MANUAL_EXPOSURE_US, false, prefs, allSupported))

        // AUTO exposure: FPS > 30 disables LOW_LIGHT_BOOST; LOW_LIGHT_BOOST disables AE_PRIORITY.
        prefs.edit().putString(EXPOSURE_MODE, "AUTO").putInt(FPS, 60).apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, LOW_LIGHT_BOOST, false, prefs, allSupported))
        prefs.edit().putInt(FPS, 30).putBoolean(LOW_LIGHT_BOOST, true).apply()
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, LOW_LIGHT_BOOST, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, AE_PRIORITY, false, prefs, allSupported))

        // AE_PRIORITY gates MANUAL_ISO and MANUAL_EXPOSURE_US in AUTO mode.
        prefs.edit().putBoolean(LOW_LIGHT_BOOST, false).putString(AE_PRIORITY, "ISO").apply()
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, MANUAL_ISO, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, MANUAL_EXPOSURE_US, false, prefs, allSupported))
        prefs.edit().putString(AE_PRIORITY, "SHUTTER").apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, MANUAL_ISO, false, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, MANUAL_EXPOSURE_US, false, prefs, allSupported))

        // COLOR_CORRECTION == CCT disables AWB & AWB_LOCK and enables COLOR_TEMPERATURE.
        prefs.edit().putString(COLOR_CORRECTION, "CCT").apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, AWB, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, AWB_LOCK, false, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, COLOR_TEMPERATURE, false, prefs, allSupported))
        prefs.edit().putString(COLOR_CORRECTION, "HIGH_QUALITY").apply()
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, AWB, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, COLOR_TEMPERATURE, false, prefs, allSupported))

        // MANUAL_FOCUS_DISTANCE requires FOCUS == MANUAL.
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, MANUAL_FOCUS_DISTANCE, false, prefs, allSupported))
        prefs.edit().putString(FOCUS, "MANUAL").apply()
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, MANUAL_FOCUS_DISTANCE, false, prefs, allSupported))

        // FACE_AWARE_EXPOSURE requires FACE_AWARE_METERING == true AND AE_LOCK == false.
        prefs.edit().putBoolean(FACE_AWARE_METERING, true).putBoolean(AE_LOCK, false).apply()
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, FACE_AWARE_EXPOSURE, false, prefs, allSupported))
        prefs.edit().putBoolean(AE_LOCK, true).apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, FACE_AWARE_EXPOSURE, false, prefs, allSupported))
        prefs.edit().putBoolean(AE_LOCK, false).putBoolean(FACE_AWARE_METERING, false).apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, FACE_AWARE_EXPOSURE, false, prefs, allSupported))

        // VIDEO_QP_MAX requires API 31+ and bitrate mode != CQ.
        prefs.edit().putString(VIDEO_BITRATE_MODE, "VBR").apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(30, false, VIDEO_QP_MAX, false, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(31, false, VIDEO_QP_MAX, false, prefs, allSupported))
        prefs.edit().putString(VIDEO_BITRATE_MODE, "CQ").apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(31, false, VIDEO_QP_MAX, false, prefs, allSupported))

        // AUDIO_NOISE_SUPPRESSOR and AUDIO_AUTO_GAIN_CONTROL are disabled when AUDIO_SOURCE == UNPROCESSED.
        prefs.edit().putString(AUDIO_SOURCE, "MIC").apply()
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, AUDIO_NOISE_SUPPRESSOR, false, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, AUDIO_AUTO_GAIN_CONTROL, false, prefs, allSupported))
        prefs.edit().putString(AUDIO_SOURCE, "UNPROCESSED").apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, AUDIO_NOISE_SUPPRESSOR, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, AUDIO_AUTO_GAIN_CONTROL, false, prefs, allSupported))

        // PORTRAIT_BOKEH requires API 30+, INSTANT_ZOOM requires API 34+, TAP_TO_FOCUS disabled in MANUAL focus.
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(29, false, PORTRAIT_BOKEH, false, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(30, false, PORTRAIT_BOKEH, false, prefs, allSupported))
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(33, false, INSTANT_ZOOM, false, prefs, allSupported))
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(34, false, INSTANT_ZOOM, false, prefs, allSupported))
        prefs.edit().putString(FOCUS, "CONTINUOUS_VIDEO").apply()
        assertTrue(RoundVideoSettingsFormatter.isRowEditable(28, false, TAP_TO_FOCUS, false, prefs, allSupported))
        prefs.edit().putString(FOCUS, "MANUAL").apply()
        assertFalse(RoundVideoSettingsFormatter.isRowEditable(28, false, TAP_TO_FOCUS, false, prefs, allSupported))
    }

    @Test
    fun isRowChecked_enforcesHardwareAvailabilityAndAutoConfig() {
        val prefs = InMemorySharedPreferences()
        val autoConfig = RecordingMode.Auto.preferredConfig
        val allSupported = FakeCameraSupportQuery()

        // Manual defaults: HOLD_FPS, FACE_AWARE_METERING and ENCODER_OPERATING_RATE default to true; others false.
        assertTrue(RoundVideoSettingsFormatter.isRowChecked(HOLD_FPS, false, prefs, allSupported, autoConfig))
        assertTrue(RoundVideoSettingsFormatter.isRowChecked(FACE_AWARE_METERING, false, prefs, allSupported, autoConfig))
        assertTrue(RoundVideoSettingsFormatter.isRowChecked(ENCODER_OPERATING_RATE, false, prefs, allSupported, autoConfig))
        assertTrue(RoundVideoSettingsFormatter.isRowChecked(INSTANT_ZOOM, false, prefs, allSupported, autoConfig))
        assertTrue(RoundVideoSettingsFormatter.isRowChecked(TAP_TO_FOCUS, false, prefs, allSupported, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(FACE_AWARE_EXPOSURE, false, prefs, allSupported, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(LOW_LIGHT_BOOST, false, prefs, allSupported, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(OVERSAMPLE_SOURCE, false, prefs, allSupported, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(PORTRAIT_BOKEH, false, prefs, allSupported, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(TORCH_ENABLED, false, prefs, allSupported, autoConfig))

        // Hardware restrictions override stored true values.
        prefs.edit()
            .putInt(FPS, 60)
            .putBoolean(LOW_LIGHT_BOOST, true)
            .putBoolean(FACE_AWARE_METERING, false)
            .putBoolean(FACE_AWARE_EXPOSURE, true)
            .putBoolean(ENABLE_CONCURRENT_PREWARM, true)
            .putBoolean(REAR_GL_ZOOM, true)
            .putBoolean(REMEMBER_LAST_CAMERA, true)
            .apply()
        val restricted = FakeCameraSupportQuery(
            prewarmAvailable = false,
            unavailableRows = setOf(REAR_GL_ZOOM),
            canHoldFpsPredicate = { it <= 30 },
        )
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(LOW_LIGHT_BOOST, false, prefs, restricted, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(FACE_AWARE_EXPOSURE, false, prefs, restricted, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(ENABLE_CONCURRENT_PREWARM, false, prefs, restricted, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(REAR_GL_ZOOM, false, prefs, restricted, autoConfig))
        assertFalse(RoundVideoSettingsFormatter.isRowChecked(HOLD_FPS, false, prefs, restricted, autoConfig))

        // Automatic mode reads from automaticConfig, except REMEMBER_LAST_CAMERA which comes from prefs.
        assertEquals(
            autoConfig.holdFpsInLowLight,
            RoundVideoSettingsFormatter.isRowChecked(HOLD_FPS, true, prefs, restricted, autoConfig),
        )
        assertTrue(RoundVideoSettingsFormatter.isRowChecked(REMEMBER_LAST_CAMERA, true, prefs, restricted, autoConfig))
    }

    @Test
    fun formatManualValue_migratesLegacyPrewarmFpsClampsBitrateAndFormatsUnits() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putBoolean(MODE, true)
            .putString(QUALITY, "QHD")
            .putInt(FPS, 60)
            .putString(CONCURRENT_PREWARM_FPS, "15") // legacy String stored in prefs
            .putInt(BITRATE, 4_000_000) // above 2 Mbps cap
            .putInt(ZOOM, java.lang.Float.floatToIntBits(1.5f))
            .putInt(MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(2.5f))
            .putInt(AUDIO_BITRATE, 128_000)
            .putInt(COLOR_TEMPERATURE, 5600)
            .apply()

        assertEquals("str:${R.string.RVManualSettings}", RoundVideoSettingsFormatter.formatManualValue(MODE, prefs, 200L, 30, strings, Locale.US))
        assertEquals("640 × 640", RoundVideoSettingsFormatter.formatManualValue(QUALITY, prefs, 200L, 30, strings, Locale.US))
        assertEquals("60 FPS", RoundVideoSettingsFormatter.formatManualValue(FPS, prefs, 200L, 30, strings, Locale.US))
        assertEquals("15 FPS", RoundVideoSettingsFormatter.formatManualValue(CONCURRENT_PREWARM_FPS, prefs, 200L, 30, strings, Locale.US))
        // Legacy string was migrated back to Int in SharedPreferences.
        assertEquals(15, prefs.getInt(CONCURRENT_PREWARM_FPS, -1))
        assertEquals("fmt:${R.string.RVMbps}:[2.0]", RoundVideoSettingsFormatter.formatManualValue(BITRATE, prefs, 200L, 30, strings, Locale.US))
        assertEquals("fmt:${R.string.RVZoomValue}:[1.5]", RoundVideoSettingsFormatter.formatManualValue(ZOOM, prefs, 200L, 30, strings, Locale.US))
        assertEquals("fmt:${R.string.RVDiopters}:[2.5]", RoundVideoSettingsFormatter.formatManualValue(MANUAL_FOCUS_DISTANCE, prefs, 200L, 30, strings, Locale.US))
        assertEquals("fmt:${R.string.RVKbps}:[128]", RoundVideoSettingsFormatter.formatManualValue(AUDIO_BITRATE, prefs, 200L, 30, strings, Locale.US))
        assertEquals("5600 K", RoundVideoSettingsFormatter.formatManualValue(COLOR_TEMPERATURE, prefs, 200L, 30, strings, Locale.US))
        assertEquals("fmt:${R.string.RVShutterFraction}:[100]", RoundVideoSettingsFormatter.formatManualValue(MANUAL_EXPOSURE_US, prefs, 200L, 30, strings, Locale.US))
        prefs.edit().putInt(MANUAL_EXPOSURE_US, 16_667).apply()
        assertEquals("fmt:${R.string.RVShutterFraction}:[60]", RoundVideoSettingsFormatter.formatManualValue(MANUAL_EXPOSURE_US, prefs, 200L, 30, strings, Locale.US))
        assertEquals("str:${R.string.RVOff}", RoundVideoSettingsFormatter.formatManualValue(OPTICAL_STABILIZATION, prefs, 200L, 30, strings, Locale.US))
        assertEquals("fmt:${R.string.RVMilliseconds}:[200]", RoundVideoSettingsFormatter.formatManualValue(RECORDING_START_DELAY, prefs, 200L, 30, strings, Locale.US))
        assertEquals("fmt:${R.string.RVSeconds}:[30]", RoundVideoSettingsFormatter.formatManualValue(MAX_DURATION, prefs, 200L, 30, strings, Locale.US))
    }

    @Test
    fun formatAutomaticValue_andDurationLimitInfo() {
        val autoConfig = RecordingMode.Auto.preferredConfig
        assertEquals("str:${R.string.RVAutomatic}", RoundVideoSettingsFormatter.formatAutomaticValue(MODE, autoConfig, 200L, 30, strings, Locale.US))
        assertEquals("${autoConfig.frameRate} FPS", RoundVideoSettingsFormatter.formatAutomaticValue(FPS, autoConfig, 200L, 30, strings, Locale.US))
        assertEquals("ISO ${autoConfig.manualIso}", RoundVideoSettingsFormatter.formatAutomaticValue(MANUAL_ISO, autoConfig, 200L, 30, strings, Locale.US))
        assertEquals("${autoConfig.colorTemperatureKelvin} K", RoundVideoSettingsFormatter.formatAutomaticValue(COLOR_TEMPERATURE, autoConfig, 200L, 30, strings, Locale.US))
        assertEquals("fmt:${R.string.RVMilliseconds}:[200]", RoundVideoSettingsFormatter.formatAutomaticValue(RECORDING_START_DELAY, autoConfig, 200L, 30, strings, Locale.US))
        assertEquals("fmt:${R.string.RVSeconds}:[30]", RoundVideoSettingsFormatter.formatAutomaticValue(MAX_DURATION, autoConfig, 200L, 30, strings, Locale.US))

        assertEquals(
            "str:${R.string.RVDurationCapInfo}str:${R.string.RVDurationSizeInfo}",
            RoundVideoSettingsFormatter.formatDurationLimitInfo(true, strings),
        )
        assertEquals(
            "str:${R.string.RVDurationCap45Info}str:${R.string.RVDurationSizeInfo}",
            RoundVideoSettingsFormatter.formatDurationLimitInfo(45, strings),
        )
        assertEquals(
            "str:${R.string.RVDurationDefaultInfo}str:${R.string.RVDurationSizeInfo}",
            RoundVideoSettingsFormatter.formatDurationLimitInfo(false, strings),
        )
    }

    @Test
    fun filterAvailableChoices_andSaveChoice_persistExactStorageTypes() {
        val support = FakeCameraSupportQuery(
            supportedOptions = mapOf(FPS to setOf("24", "60")),
        )
        val (labels, values) = RoundVideoSettingsFormatter.filterAvailableChoices(
            FPS,
            arrayOf("24 FPS", "30 FPS", "60 FPS"),
            arrayOf("24", "30", "60"),
            support,
        )
        assertArrayEquals(arrayOf("24 FPS", "60 FPS"), labels)
        assertArrayEquals(arrayOf("24", "60"), values)

        val prefs = InMemorySharedPreferences()
        RoundVideoSettingsFormatter.saveChoice(prefs, MODE, "false")
        RoundVideoSettingsFormatter.saveChoice(prefs, FPS, "60")
        RoundVideoSettingsFormatter.saveChoice(prefs, ZOOM, "1.2")
        RoundVideoSettingsFormatter.saveChoice(prefs, MANUAL_FOCUS_DISTANCE, "0.5")
        RoundVideoSettingsFormatter.saveChoice(prefs, AWB, "DAYLIGHT")

        assertFalse(prefs.getBoolean(MODE, true))
        assertEquals(60, prefs.getInt(FPS, -1))
        assertEquals(1.2f, java.lang.Float.intBitsToFloat(prefs.getInt(ZOOM, 0)), 0.0001f)
        assertEquals(0.5f, java.lang.Float.intBitsToFloat(prefs.getInt(MANUAL_FOCUS_DISTANCE, 0)), 0.0001f)
        assertEquals("DAYLIGHT", prefs.getString(AWB, null))

        assertEquals(0, RoundVideoSettingsFormatter.selectedChoiceIndex(MODE, arrayOf("false", "true"), prefs))
        assertEquals(2, RoundVideoSettingsFormatter.selectedChoiceIndex(FPS, arrayOf("24", "30", "60"), prefs))
        assertEquals(2, RoundVideoSettingsFormatter.selectedChoiceIndex(ZOOM, arrayOf("0.8", "1.0", "1.2", "1.5"), prefs))
        assertEquals(1, RoundVideoSettingsFormatter.selectedChoiceIndex(MANUAL_FOCUS_DISTANCE, arrayOf("0", "0.5", "1"), prefs))
        assertEquals(1, RoundVideoSettingsFormatter.selectedChoiceIndex(AWB, arrayOf("AUTO", "DAYLIGHT"), prefs))
        prefs.edit().putString(QUALITY, "TELEGRAM_NOTE_MAX").apply()
        assertEquals(4, RoundVideoSettingsFormatter.selectedChoiceIndex(QUALITY, RoundVideoSettingsFormatter.QUALITIES, prefs))
    }

    @Test
    fun settingsSchema_everyGroupHasHeaderAndNoteAndAll55KeysAreUniqueWithMatchingListeners() {
        val sections = RoundVideoSettingsSchema.sections
        assertEquals(9, sections.size)

        for (section in sections) {
            assertNotEquals("Section header must be non-zero", 0, section.headerResId)
            assertNotEquals("Section explanation note must be non-zero", 0, section.noteResId)
            assertTrue("Section must contain at least one setting", section.items.isNotEmpty())
        }

        val items = RoundVideoSettingsSchema.allItems
        assertEquals(52, items.size)

        val seenKeys = HashSet<String>()
        val seenValueActions = HashSet<RoundVideoValueClickAction>()
        val prefs = InMemorySharedPreferences()
        val allSupported = FakeCameraSupportQuery()
        val autoConfig = RecordingMode.Auto.preferredConfig

        for (item in items) {
            assertTrue("Duplicate setting key in schema: ${item.key}", seenKeys.add(item.key))
            assertNotEquals("Missing title res for ${item.key}", 0, item.titleResId)
            assertNotEquals(
                "Missing description res for ${item.key}",
                0,
                RoundVideoSettingsFormatter.descriptionResFor(item.key),
            )

            when (item.kind) {
                RoundVideoSettingRowKind.VALUE -> {
                    val action = RoundVideoSettingsSchema.valueClickActionFor(item.key)
                    assertTrue("Missing click action for VALUE row ${item.key}", action != null)
                    assertTrue(
                        "Duplicate click action $action for VALUE row ${item.key}",
                        seenValueActions.add(action!!),
                    )
                    val manualText = RoundVideoSettingsFormatter.formatManualValue(
                        item.key,
                        prefs,
                        200L,
                        30,
                        strings,
                        Locale.US,
                    )
                    val autoText = if (item.key == QUALITY) {
                        // android.util.Size.getWidth()/getHeight() is not mocked in plain JVM unit tests.
                        RoundVideoSettingsFormatter.formatAutomaticQuality(640, 640)
                    } else {
                        RoundVideoSettingsFormatter.formatAutomaticValue(
                            item.key,
                            autoConfig,
                            200L,
                            30,
                            strings,
                            Locale.US,
                        )
                    }
                    assertTrue("Manual value formatter returned empty for ${item.key}", manualText.isNotEmpty())
                    assertTrue("Automatic value formatter returned empty for ${item.key}", autoText.isNotEmpty())
                }
                RoundVideoSettingRowKind.CHECK -> {
                    assertEquals(
                        "CHECK row ${item.key} must not map to a VALUE click action",
                        null,
                        RoundVideoSettingsSchema.valueClickActionFor(item.key),
                    )
                    if (item.key != LIVE_PREVIEW) {
                        val togglePrefs = InMemorySharedPreferences().apply {
                            // Ensure dependent switches (e.g. FACE_AWARE_EXPOSURE) have prerequisites met.
                            edit().putBoolean(FACE_AWARE_METERING, true).apply()
                        }
                        val fallback = RoundVideoSettingsFormatter.checkFallbackFor(item.key)
                        val initial = RoundVideoSettingsFormatter.isRowChecked(
                            item.key,
                            false,
                            togglePrefs,
                            allSupported,
                            autoConfig,
                        )
                        assertEquals("Initial checked state mismatch for ${item.key}", fallback, initial)
                        togglePrefs.edit().putBoolean(item.key, !initial).apply()
                        val toggled = RoundVideoSettingsFormatter.isRowChecked(
                            item.key,
                            false,
                            togglePrefs,
                            allSupported,
                            autoConfig,
                        )
                        assertEquals("Toggling ${item.key} did not flip checked state", !initial, toggled)
                    }
                }
            }
        }

        // Bijection check: every active RoundVideoValueClickAction enum constant is bound to a VALUE row.
        val hiddenValueActions = RoundVideoSettingsSchema.HIDDEN_LEGACY_KEYS
            .mapNotNull { RoundVideoSettingsSchema.valueClickActionFor(it) }
            .toSet()
        assertEquals(
            "Every visible RoundVideoValueClickAction must be bound to exactly one VALUE row",
            RoundVideoValueClickAction.values().toSet() - hiddenValueActions,
            seenValueActions,
        )

        // Verify combined Video Quality group note includes both the group summary and duration cap.
        assertEquals(
            "str:${R.string.RVGroupNoteVideoQuality}\n\nstr:${R.string.RVDurationCapInfo}str:${R.string.RVDurationSizeInfo}",
            RoundVideoSettingsFormatter.formatVideoQualityGroupNote(30, strings),
        )
    }

    @Test
    fun cameraScopeAnnotations_appearInRowDescriptionAndChoiceLabelsOnlyForSingleCamera() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putString(OPTICAL_STABILIZATION, "ON")
            .putString(STABILIZATION, "VIDEO")
            .apply()
        val autoConfig = RecordingMode.Auto.preferredConfig
        val support = FakeCameraSupportQuery(
            optionScopes = mapOf(
                (STABILIZATION to "PREVIEW") to RoundVideoCameraScope.REAR_ONLY,
                (STABILIZATION to "VIDEO") to RoundVideoCameraScope.BOTH,
                (STABILIZATION to "OFF") to RoundVideoCameraScope.FRONT_ONLY,
            ),
            rowScopes = mapOf(
                OPTICAL_STABILIZATION to RoundVideoCameraScope.REAR_ONLY,
                OVERSAMPLE_SOURCE to RoundVideoCameraScope.FRONT_ONLY,
                STABILIZATION to RoundVideoCameraScope.BOTH,
            ),
        )

        // Row descriptions append scope line only when single-camera.
        assertEquals(
            "str:${R.string.RVDescOpticalStabilization}\nstr:${R.string.RVScopeRearOnly}",
            RoundVideoSettingsFormatter.formatRowDescription(OPTICAL_STABILIZATION, false, prefs, support, autoConfig, strings),
        )
        assertEquals(
            "str:${R.string.RVDescOversampleSource}\nstr:${R.string.RVScopeFrontOnly}",
            RoundVideoSettingsFormatter.formatRowDescription(OVERSAMPLE_SOURCE, false, prefs, support, autoConfig, strings),
        )
        assertEquals(
            "str:${R.string.RVDescStabilization}",
            RoundVideoSettingsFormatter.formatRowDescription(STABILIZATION, false, prefs, support, autoConfig, strings),
        )

        // Picker choice labels tag only single-camera options.
        val (labels, values) = RoundVideoSettingsFormatter.filterAvailableChoices(
            STABILIZATION,
            arrayOf("Preview", "Video", "Off"),
            arrayOf("PREVIEW", "VIDEO", "OFF"),
            support,
            strings,
        )
        assertArrayEquals(
            arrayOf(
                "fmt:${R.string.RVChoiceRearOnly}:[Preview]",
                "Video",
                "fmt:${R.string.RVChoiceFrontOnly}:[Off]",
            ),
            labels,
        )
        assertArrayEquals(arrayOf("PREVIEW", "VIDEO", "OFF"), values)
    }

    private class FakeStringResolver : RoundVideoStringResolver {
        override fun getString(resId: Int): String = "str:$resId"
        override fun formatString(resId: Int, vararg args: Any): String = "fmt:$resId:${args.contentToString()}"
    }

    private class FakeCameraSupportQuery(
        private val supportedOptions: Map<String, Set<String>> = emptyMap(),
        private val unavailableRows: Set<String> = emptySet(),
        private val optionScopes: Map<Pair<String, String>, RoundVideoCameraScope> = emptyMap(),
        private val rowScopes: Map<String, RoundVideoCameraScope> = emptyMap(),
        private val canHoldFpsPredicate: (Int) -> Boolean = { true },
        private val canOversamplePredicate: (String?, Int) -> Boolean = { _, _ -> true },
        private val canPortraitBokehPredicate: (String?, Int) -> Boolean = { _, _ -> true },
        private val prewarmAvailable: Boolean = true,
        private val multipleCameras: Boolean = true,
        private val faceMeteringAvailable: Boolean = true,
        private val faceExposureAvailable: Boolean = true,
    ) : RoundVideoCameraSupportQuery {
        override fun optionAvailable(key: String, value: String): Boolean {
            val allowed = supportedOptions[key] ?: return true
            return allowed.contains(value)
        }

        override fun rowAvailable(key: String): Boolean = !unavailableRows.contains(key)

        override fun optionCameraScope(key: String, value: String): RoundVideoCameraScope =
            optionScopes[key to value] ?: RoundVideoCameraScope.BOTH

        override fun rowCameraScope(
            key: String,
            quality: String?,
            fps: Int,
            selectedValue: String?,
        ): RoundVideoCameraScope = rowScopes[key] ?: RoundVideoCameraScope.BOTH

        override fun firstSupported(key: String, fallback: String, vararg candidates: String): String =
            candidates.firstOrNull { optionAvailable(key, it) } ?: fallback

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
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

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
                if (clearAll) data.clear()
                for (key in removals) data.remove(key)
                data.putAll(updates)
            }
        }
    }
}
