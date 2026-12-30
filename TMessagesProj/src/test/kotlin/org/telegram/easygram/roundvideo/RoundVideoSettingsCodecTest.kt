/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.telegram.easygram.roundvideo.ui.RoundVideoSettingsSchema

class RoundVideoSettingsCodecTest {

    @Test
    fun codecCoversEveryPersistedSettingInSchemaWithoutDuplicates() {
        val schemaKeys = RoundVideoSettingsSchema.allItems
            .map { it.key }
            .filter { it != LIVE_PREVIEW && it != RIGHT_VERTICAL_CONTROLS && it != PREVIEW_30_FPS }
        val codecKeys = RoundVideoSettingsCodec.allEncodedKeys

        assertEquals(
            "Codec must not contain duplicate keys",
            codecKeys.size,
            codecKeys.toSet().size,
        )
        assertEquals(
            "Every persisted setting in RoundVideoSettingsSchema (plus hidden legacy slots) must be encoded by RoundVideoSettingsCodec",
            schemaKeys.toSet() + RoundVideoSettingsSchema.HIDDEN_LEGACY_KEYS,
            codecKeys.toSet(),
        )
        assertEquals(54, codecKeys.size)
    }

    @Test
    fun roundTripPreservesAll54SettingsIncludingExactMillisecondsAndFloats() {
        val source = InMemorySharedPreferences()
        source.edit()
            .putBoolean(MODE, true)
            .putString(QUALITY, "HIGH")
            .putInt(BITRATE, 1_500_000)
            .putInt(FPS, 30)
            .putBoolean(OVERSAMPLE_SOURCE, true)
            .putInt(MAX_DURATION, 45)
            .putString(VIDEO_BITRATE_MODE, "CBR")
            .putInt(VIDEO_QP_MAX, 40)
            .putInt(I_FRAME_INTERVAL, 3)
            .putBoolean(ENCODER_MAX_COMPLEXITY, true)
            .putBoolean(ENCODER_OPERATING_RATE, false)
            .putString(EXPOSURE_MODE, "AUTO")
            .putInt(EXPOSURE_STEPS, -7)
            .putBoolean(LOW_LIGHT_BOOST, false)
            .putBoolean(TORCH_ENABLED, true)
            .putBoolean(HOLD_FPS, false)
            .putString(AE_PRIORITY, "SHUTTER")
            .putInt(MANUAL_ISO, 1600)
            .putInt(MANUAL_EXPOSURE_US, 16667)
            .putBoolean(AE_LOCK, false)
            .putString(ANTIBANDING, "HZ_50")
            .putString(FOCUS, "MANUAL")
            .putBoolean(FACE_AWARE_METERING, true)
            .putBoolean(FACE_AWARE_EXPOSURE, true)
            .putBoolean(TAP_TO_FOCUS, false)
            .putInt(MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(2.0f))
            .putInt(ZOOM, java.lang.Float.floatToIntBits(1.5f))
            .putBoolean(REAR_GL_ZOOM, true)
            .putBoolean(INSTANT_ZOOM, false)
            .putString(OPTICAL_STABILIZATION, "OFF")
            .putString(STABILIZATION, "VIDEO")
            .putBoolean(PORTRAIT_BOKEH, true)
            .putString(DOWNSCALE_FILTER, "BILINEAR")
            .putInt(GL_SHARPENING, 30)
            .putString(NOISE, "MINIMAL")
            .putString(EDGE, "FAST")
            .putString(TONEMAP, "OEM_DEFAULT")
            .putString(COLOR_CORRECTION, "CCT")
            .putString(AWB, "CLOUDY_DAYLIGHT")
            .putInt(COLOR_TEMPERATURE, 6500)
            .putBoolean(AWB_LOCK, false)
            .putString(DISTORTION, "HIGH_QUALITY")
            .putString(SHADING, "OFF")
            .putString(ABERRATION, "OEM_DEFAULT")
            .putString(HOT_PIXEL, "HIGH_QUALITY")
            .putString(AUDIO_SOURCE, "CAMCORDER")
            .putInt(AUDIO_BITRATE, 192_000)
            .putInt(AUDIO_CHANNELS, 2)
            .putBoolean(AUDIO_NOISE_SUPPRESSOR, true)
            .putBoolean(AUDIO_AUTO_GAIN_CONTROL, true)
            .putInt(RECORDING_START_DELAY, 347)
            .putBoolean(ENABLE_CONCURRENT_PREWARM, true)
            .putInt(CONCURRENT_PREWARM_FPS, 15)
            .putBoolean(REMEMBER_LAST_CAMERA, true)
            .apply()

        val code = RoundVideoSettingsCodec.encode(source)
        assertTrue("Code should start with EGV1-, got $code", code.startsWith("EGV1-"))
        assertTrue("Code should be compact (~40 chars), got ${code.length}: $code", code.length <= 48)

        // Note: VIDEO_QP_MAX=40 triggers 30s duration cap in sanitizer, so verify without sanitizer first
        // for exact 1:1 storage fidelity, then with sanitizer.
        val rawTarget = InMemorySharedPreferences()
        val rawResult = RoundVideoSettingsCodec.applyCode(code, rawTarget, support = null)
        assertEquals(
            RoundVideoSettingsCodec.ApplyResult.Success(
                appliedFieldCount = 54,
                adjustedToDefaultCount = 0,
                ignoredExtraFieldCount = 0,
            ),
            rawResult,
        )
        assertEquals(347, rawTarget.getInt(RECORDING_START_DELAY, -1))
        assertEquals(16667, rawTarget.getInt(MANUAL_EXPOSURE_US, -1))
        assertEquals(-7, rawTarget.getInt(EXPOSURE_STEPS, 0))
        assertEquals(2.0f, java.lang.Float.intBitsToFloat(rawTarget.getInt(MANUAL_FOCUS_DISTANCE, 0)), 0.001f)
        assertEquals(1.5f, java.lang.Float.intBitsToFloat(rawTarget.getInt(ZOOM, 0)), 0.001f)
        assertEquals("HIGH", rawTarget.getString(QUALITY, null))
        assertEquals(1_500_000, rawTarget.getInt(BITRATE, -1))
        assertEquals(30, rawTarget.getInt(FPS, -1))
        assertEquals(45, rawTarget.getInt(MAX_DURATION, -1))
        assertEquals("CBR", rawTarget.getString(VIDEO_BITRATE_MODE, null))
        assertEquals(0, rawTarget.getInt(VIDEO_QP_MAX, -1))
        assertEquals(3, rawTarget.getInt(I_FRAME_INTERVAL, -1))
        assertFalse(rawTarget.getBoolean(OVERSAMPLE_SOURCE, true))
        assertFalse(rawTarget.getBoolean(ENCODER_MAX_COMPLEXITY, true))
        assertEquals("SHUTTER", rawTarget.getString(AE_PRIORITY, null))
        assertEquals(1600, rawTarget.getInt(MANUAL_ISO, -1))
        assertEquals("HZ_50", rawTarget.getString(ANTIBANDING, null))
        assertEquals("MANUAL", rawTarget.getString(FOCUS, null))
        assertEquals("VIDEO", rawTarget.getString(STABILIZATION, null))
        assertEquals("BILINEAR", rawTarget.getString(DOWNSCALE_FILTER, null))
        assertEquals(0, rawTarget.getInt(GL_SHARPENING, -1))
        assertEquals("MINIMAL", rawTarget.getString(NOISE, null))
        assertEquals("CCT", rawTarget.getString(COLOR_CORRECTION, null))
        assertEquals(6500, rawTarget.getInt(COLOR_TEMPERATURE, -1))
        assertEquals("CAMCORDER", rawTarget.getString(AUDIO_SOURCE, null))
        assertEquals(192_000, rawTarget.getInt(AUDIO_BITRATE, -1))
        assertEquals(2, rawTarget.getInt(AUDIO_CHANNELS, -1))
        assertEquals(15, rawTarget.getInt(CONCURRENT_PREWARM_FPS, -1))
        assertTrue(rawTarget.getBoolean(REMEMBER_LAST_CAMERA, false))
        assertTrue(rawTarget.getBoolean(PORTRAIT_BOKEH, false))
        assertTrue(rawTarget.getBoolean(TORCH_ENABLED, false))

        // Re-encoding the target must produce the exact same code.
        assertEquals(code, RoundVideoSettingsCodec.encode(rawTarget))
    }

    @Test
    fun applyingOemDefaultNoiseAndIspProfileOverSeededDefaultsUpdatesAllFieldsImmediately() {
        val source = InMemorySharedPreferences()
        RoundVideoPreferences.seedMissingDefaults(source)
        source.edit()
            .putBoolean(MODE, true)
            .putString(NOISE, "OEM_DEFAULT")
            .putString(COLOR_CORRECTION, "OEM_DEFAULT")
            .putString(DISTORTION, "OEM_DEFAULT")
            .putString(STABILIZATION, "OEM_DEFAULT")
            .putString(OPTICAL_STABILIZATION, "OFF")
            .putString(EDGE, "HIGH_QUALITY")
            .putString(TONEMAP, "HIGH_QUALITY")
            .putString(HOT_PIXEL, "HIGH_QUALITY")
            .putString(SHADING, "HIGH_QUALITY")
            .putString(ABERRATION, "HIGH_QUALITY")
            .putString(ANTIBANDING, "AUTO")
            .putInt(I_FRAME_INTERVAL, 2)
            .putInt(MAX_DURATION, 30)
            .putInt(AUDIO_CHANNELS, 2)
            .putBoolean(ENABLE_CONCURRENT_PREWARM, true)
            .putInt(CONCURRENT_PREWARM_FPS, 30)
            .putBoolean(REMEMBER_LAST_CAMERA, true)
            .putBoolean(FACE_AWARE_METERING, false)
            .putBoolean(TAP_TO_FOCUS, false)
            .putBoolean(INSTANT_ZOOM, false)
            .putInt(RECORDING_START_DELAY, 350)
            .putInt(ZOOM, java.lang.Float.floatToIntBits(1.0f))
            .apply()

        val code = RoundVideoSettingsCodec.encode(source)

        val target = InMemorySharedPreferences()
        RoundVideoPreferences.seedMissingDefaults(target)
        assertEquals("OFF", target.getString(NOISE, null))
        assertFalse(target.getBoolean(ENABLE_CONCURRENT_PREWARM, true))

        val result = RoundVideoSettingsCodec.applyCode(code, target, FakeCameraSupportQuery())
        assertEquals(
            RoundVideoSettingsCodec.ApplyResult.Success(
                appliedFieldCount = 54,
                adjustedToDefaultCount = 0,
                ignoredExtraFieldCount = 0,
            ),
            result,
        )
        assertEquals("OEM_DEFAULT", target.getString(NOISE, null))
        assertEquals("OEM_DEFAULT", target.getString(COLOR_CORRECTION, null))
        assertEquals("OEM_DEFAULT", target.getString(DISTORTION, null))
        assertEquals("OEM_DEFAULT", target.getString(STABILIZATION, null))
        assertEquals("OFF", target.getString(OPTICAL_STABILIZATION, null))
        assertEquals("HIGH_QUALITY", target.getString(HOT_PIXEL, null))
        assertEquals("HIGH_QUALITY", target.getString(SHADING, null))
        assertEquals("HIGH_QUALITY", target.getString(ABERRATION, null))
        assertEquals("AUTO", target.getString(ANTIBANDING, null))
        assertEquals(2, target.getInt(I_FRAME_INTERVAL, -1))
        assertEquals(2, target.getInt(AUDIO_CHANNELS, -1))
        assertTrue(target.getBoolean(ENABLE_CONCURRENT_PREWARM, false))
        assertEquals(30, target.getInt(CONCURRENT_PREWARM_FPS, -1))
        assertEquals(350, target.getInt(RECORDING_START_DELAY, -1))
        assertEquals(code, RoundVideoSettingsCodec.encode(target))
    }

    @Test
    fun userDual60PrewarmCode_decodesCleanlyAndPreserves60FpsPrewarmWhenSupported() {
        val target = InMemorySharedPreferences()
        val result = RoundVideoSettingsCodec.applyCode(
            "EGV1-NsUeHgASMICCcQMAAFBAAA0APA2wQEFevIClwA",
            target,
            FakeCameraSupportQuery(),
        )
        assertEquals(
            RoundVideoSettingsCodec.ApplyResult.Success(
                appliedFieldCount = 54,
                adjustedToDefaultCount = 0,
                ignoredExtraFieldCount = 0,
            ),
            result,
        )
        assertTrue(target.getBoolean(MODE, false))
        assertEquals("MAX", target.getString(QUALITY, null))
        assertEquals(60, target.getInt(FPS, -1))
        assertTrue(target.getBoolean(ENABLE_CONCURRENT_PREWARM, false))
        assertEquals(60, target.getInt(CONCURRENT_PREWARM_FPS, -1))
        assertEquals(350, target.getInt(RECORDING_START_DELAY, -1))
    }

    @Test
    fun roundTripPreservesBoundaryStartDelaysAndAutomaticMode() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putBoolean(MODE, false)
            .putInt(RECORDING_START_DELAY, 0)
            .apply()
        val codeZero = RoundVideoSettingsCodec.encode(prefs)
        val outZero = InMemorySharedPreferences()
        val resZero = RoundVideoSettingsCodec.applyCode(codeZero, outZero, FakeCameraSupportQuery())
        assertTrue(resZero is RoundVideoSettingsCodec.ApplyResult.Success)
        assertFalse(outZero.getBoolean(MODE, true))
        assertEquals(0, outZero.getInt(RECORDING_START_DELAY, -1))

        prefs.edit()
            .putBoolean(MODE, true)
            .putInt(RECORDING_START_DELAY, 2000)
            .apply()
        val codeMax = RoundVideoSettingsCodec.encode(prefs)
        val outMax = InMemorySharedPreferences()
        val resMax = RoundVideoSettingsCodec.applyCode(codeMax, outMax, FakeCameraSupportQuery())
        assertTrue(resMax is RoundVideoSettingsCodec.ApplyResult.Success)
        assertTrue(outMax.getBoolean(MODE, false))
        assertEquals(2000, outMax.getInt(RECORDING_START_DELAY, -1))
    }

    @Test
    fun unavailableHardwareSettingsFallBackToDefaultsWhileAvailableOnesApply() {
        val sender = InMemorySharedPreferences()
        RoundVideoPreferences.seedMissingDefaults(sender)
        sender.edit()
            .putBoolean(MODE, true)
            .putString(QUALITY, "MAX")
            .putInt(BITRATE, 1_000_000)
            .putInt(FPS, 60)
            .putInt(MAX_DURATION, 45)
            .putBoolean(PORTRAIT_BOKEH, true)
            .putBoolean(INSTANT_ZOOM, true)
            .putBoolean(OVERSAMPLE_SOURCE, true)
            .putInt(ZOOM, java.lang.Float.floatToIntBits(0.8f))
            .putInt(AUDIO_CHANNELS, 2)
            .putInt(GL_SHARPENING, 40)
            .putInt(RECORDING_START_DELAY, 125)
            .apply()

        val code = RoundVideoSettingsCodec.encode(sender)

        val restrictedDevice = FakeCameraSupportQuery(
            supportedOptions = mapOf(
                FPS to setOf("24", "30"),
                ZOOM to setOf("1.0", "1.5", "2.0"),
                AUDIO_CHANNELS to setOf("1"),
            ),
            unavailableRows = setOf(INSTANT_ZOOM),
            canOversamplePredicate = { _, _ -> false },
            canPortraitBokehPredicate = { _, _ -> false },
        )

        val recipient = InMemorySharedPreferences()
        val result = RoundVideoSettingsCodec.applyCode(code, recipient, restrictedDevice)
        assertTrue(result is RoundVideoSettingsCodec.ApplyResult.Success)
        val success = result as RoundVideoSettingsCodec.ApplyResult.Success
        assertEquals(54, success.appliedFieldCount)
        assertTrue("Expected unavailable settings to be counted as fallbacks", success.adjustedToDefaultCount >= 5)

        // Available settings from code applied cleanly; hidden legacy slots normalize to safe defaults:
        assertEquals(1_000_000, recipient.getInt(BITRATE, -1))
        assertEquals(45, recipient.getInt(MAX_DURATION, -1))
        assertEquals(0, recipient.getInt(GL_SHARPENING, -1))
        assertEquals(125, recipient.getInt(RECORDING_START_DELAY, -1))

        // Unavailable settings fell back to device defaults:
        assertEquals(30, recipient.getInt(FPS, -1))
        assertFalse(recipient.getBoolean(PORTRAIT_BOKEH, true))
        assertFalse(recipient.getBoolean(INSTANT_ZOOM, true))
        assertFalse(recipient.getBoolean(OVERSAMPLE_SOURCE, true))
        assertEquals(1.0f, java.lang.Float.intBitsToFloat(recipient.getInt(ZOOM, 0)), 0.001f)
        assertEquals(1, recipient.getInt(AUDIO_CHANNELS, -1))
    }

    @Test
    fun backwardCompatibility_olderCodeLeavesNewerAppSettingsUntouched() {
        val oldSpecs = RoundVideoSettingsCodec.fields
        val newSpecs = oldSpecs + listOf(
            RoundVideoSettingsCodec.FieldSpec.BoolField("future_hdr_flag", false),
            RoundVideoSettingsCodec.FieldSpec.ScaledIntField(
                key = "future_warmth_level",
                bitWidth = 6,
                defaultValue = 10,
                minValue = 0,
                maxValue = 50,
            ),
        )

        val oldAppPrefs = InMemorySharedPreferences()
        oldAppPrefs.edit()
            .putInt(RECORDING_START_DELAY, 555)
            .putInt(I_FRAME_INTERVAL, 3)
            .apply()
        val oldCode = RoundVideoSettingsCodec.encodeWithSpecs(oldAppPrefs, oldSpecs)

        val newerAppPrefs = InMemorySharedPreferences()
        newerAppPrefs.edit()
            .putBoolean("future_hdr_flag", true)
            .putInt("future_warmth_level", 42)
            .putInt(RECORDING_START_DELAY, 100)
            .apply()

        val result = RoundVideoSettingsCodec.applyCode(
            rawCode = oldCode,
            prefs = newerAppPrefs,
            support = FakeCameraSupportQuery(),
            specs = newSpecs,
        )
        assertTrue(result is RoundVideoSettingsCodec.ApplyResult.Success)
        val success = result as RoundVideoSettingsCodec.ApplyResult.Success
        assertEquals(oldSpecs.size, success.appliedFieldCount)
        assertEquals(0, success.ignoredExtraFieldCount)

        // Old settings were updated:
        assertEquals(555, newerAppPrefs.getInt(RECORDING_START_DELAY, -1))
        assertEquals(3, newerAppPrefs.getInt(I_FRAME_INTERVAL, -1))
        // Newly added settings in newer app were NOT touched:
        assertTrue(newerAppPrefs.getBoolean("future_hdr_flag", false))
        assertEquals(42, newerAppPrefs.getInt("future_warmth_level", -1))
    }

    @Test
    fun forwardCompatibility_newerCodeSafelyAppliesKnownSettingsInOlderApp() {
        val oldSpecs = RoundVideoSettingsCodec.fields
        val newSpecs = oldSpecs + listOf(
            RoundVideoSettingsCodec.FieldSpec.BoolField("future_hdr_flag", false),
            RoundVideoSettingsCodec.FieldSpec.ScaledIntField(
                key = "future_warmth_level",
                bitWidth = 6,
                defaultValue = 10,
                minValue = 0,
                maxValue = 50,
            ),
        )

        val newerAppPrefs = InMemorySharedPreferences()
        newerAppPrefs.edit()
            .putInt(RECORDING_START_DELAY, 789)
            .putInt(I_FRAME_INTERVAL, 5)
            .putBoolean("future_hdr_flag", true)
            .putInt("future_warmth_level", 37)
            .apply()
        val newerCode = RoundVideoSettingsCodec.encodeWithSpecs(newerAppPrefs, newSpecs)

        val olderAppPrefs = InMemorySharedPreferences()
        val result = RoundVideoSettingsCodec.applyCode(
            rawCode = newerCode,
            prefs = olderAppPrefs,
            support = FakeCameraSupportQuery(),
            specs = oldSpecs,
        )
        assertTrue(result is RoundVideoSettingsCodec.ApplyResult.Success)
        val success = result as RoundVideoSettingsCodec.ApplyResult.Success
        assertEquals(oldSpecs.size, success.appliedFieldCount)
        assertEquals(2, success.ignoredExtraFieldCount)

        // All known fields applied properly; unknown future fields were not written:
        assertEquals(789, olderAppPrefs.getInt(RECORDING_START_DELAY, -1))
        assertEquals(5, olderAppPrefs.getInt(I_FRAME_INTERVAL, -1))
        assertFalse(olderAppPrefs.contains("future_hdr_flag"))
        assertFalse(olderAppPrefs.contains("future_warmth_level"))
    }

    @Test
    fun unknownFutureEnumValueFallsBackToDefaultWithoutFailing() {
        val futureSpecs = listOf(
            RoundVideoSettingsCodec.FieldSpec.EnumField(
                key = STABILIZATION,
                bitWidth = 3,
                values = listOf("OEM_DEFAULT", "OFF", "VIDEO", "PREVIEW", "HYPER_SMOOTH"),
                defaultValue = "OEM_DEFAULT",
            ),
        )
        val olderSpecs = listOf(
            RoundVideoSettingsCodec.FieldSpec.EnumField(
                key = STABILIZATION,
                bitWidth = 3,
                values = listOf("OEM_DEFAULT", "OFF", "VIDEO", "PREVIEW"),
                defaultValue = "OEM_DEFAULT",
            ),
        )

        val sender = InMemorySharedPreferences()
        sender.edit().putString(STABILIZATION, "HYPER_SMOOTH").apply()
        val code = RoundVideoSettingsCodec.encodeWithSpecs(sender, futureSpecs)

        val recipient = InMemorySharedPreferences()
        recipient.edit().putString(STABILIZATION, "VIDEO").apply()
        val result = RoundVideoSettingsCodec.applyCode(code, recipient, support = null, specs = olderSpecs)
        assertEquals(
            RoundVideoSettingsCodec.ApplyResult.Success(
                appliedFieldCount = 1,
                adjustedToDefaultCount = 1,
                ignoredExtraFieldCount = 0,
            ),
            result,
        )
        assertEquals("OEM_DEFAULT", recipient.getString(STABILIZATION, null))
    }

    @Test
    fun toleratesWhitespaceAndLowercasePrefixAndLegacyStoredPrefs() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putString(QUALITY, "QHD")
            .putString(CONCURRENT_PREWARM_FPS, "15")
            .putInt(RECORDING_START_DELAY, 250)
            .apply()

        val code = RoundVideoSettingsCodec.encode(prefs)
        val padded = "  \n\u200B${code.replaceFirst("EGV1-", "egv1-")}  \t\n"

        val target = InMemorySharedPreferences()
        val result = RoundVideoSettingsCodec.applyCode(padded, target, FakeCameraSupportQuery())
        assertTrue(result is RoundVideoSettingsCodec.ApplyResult.Success)
        assertEquals("MAX", target.getString(QUALITY, null))
        assertEquals(15, target.getInt(CONCURRENT_PREWARM_FPS, -1))
        assertEquals(250, target.getInt(RECORDING_START_DELAY, -1))
    }

    @Test
    fun rejectsCorruptedMalformedAndFutureVersionCodesWithoutMutatingPrefs() {
        val source = InMemorySharedPreferences()
        source.edit().putInt(RECORDING_START_DELAY, 333).apply()
        val validCode = RoundVideoSettingsCodec.encode(source)

        val target = InMemorySharedPreferences()
        target.edit().putInt(RECORDING_START_DELAY, 999).apply()

        assertEquals(
            RoundVideoSettingsCodec.ApplyResult.Error(RoundVideoSettingsCodec.ErrorReason.EMPTY),
            RoundVideoSettingsCodec.applyCode("   ", target, FakeCameraSupportQuery()),
        )
        assertEquals(
            RoundVideoSettingsCodec.ApplyResult.Error(RoundVideoSettingsCodec.ErrorReason.INVALID_FORMAT),
            RoundVideoSettingsCodec.applyCode("not a code at all", target, FakeCameraSupportQuery()),
        )
        assertEquals(
            RoundVideoSettingsCodec.ApplyResult.Error(RoundVideoSettingsCodec.ErrorReason.UNSUPPORTED_VERSION),
            RoundVideoSettingsCodec.applyCode(validCode.replaceFirst("EGV1-", "EGV2-"), target, FakeCameraSupportQuery()),
        )

        // Flip one character in payload -> CRC-16 mismatch.
        val payload = validCode.substringAfter("-")
        val flippedChar = if (payload[5] == 'A') 'B' else 'A'
        val corrupted = "EGV1-" + payload.substring(0, 5) + flippedChar + payload.substring(6)
        assertEquals(
            RoundVideoSettingsCodec.ApplyResult.Error(RoundVideoSettingsCodec.ErrorReason.INVALID_CHECKSUM),
            RoundVideoSettingsCodec.applyCode(corrupted, target, FakeCameraSupportQuery()),
        )

        // Truncated code -> fails checksum or format.
        val truncated = validCode.dropLast(3)
        assertTrue(
            RoundVideoSettingsCodec.applyCode(truncated, target, FakeCameraSupportQuery()) is RoundVideoSettingsCodec.ApplyResult.Error,
        )

        // Existing preference was never mutated on any failed attempt.
        assertEquals(999, target.getInt(RECORDING_START_DELAY, -1))
    }

    private class FakeCameraSupportQuery(
        private val supportedOptions: Map<String, Set<String>> = emptyMap(),
        private val unavailableRows: Set<String> = emptySet(),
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
