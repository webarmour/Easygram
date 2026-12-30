/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.content.SharedPreferences
import io.github.webarmour.videomessagerecorder.camera.AudioSourceSetting
import io.github.webarmour.videomessagerecorder.camera.ColorCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.DistortionCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.EdgeSetting
import io.github.webarmour.videomessagerecorder.camera.NoiseReductionSetting
import io.github.webarmour.videomessagerecorder.camera.OpticalStabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.StabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.TonemapSetting
import io.github.webarmour.videomessagerecorder.camera.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.easygram.roundvideo.RoundVideoPreferences.BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_STEPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.NOISE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SELECTED_PRESET
import org.telegram.easygram.roundvideo.ui.RoundVideoSettingsFormatter
import org.telegram.easygram.roundvideo.ui.RoundVideoStringResolver
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig

class RoundVideoPresetsTest {

    private val gib = 1024L * 1024L * 1024L

    @Test
    fun detectDeviceTier_classifiesFlagshipMidrangeAndBudgetAccurately() {
        assertEquals(
            RoundVideoDeviceTier.FLAGSHIP,
            RoundVideoPresets.detectDeviceTier(
                sdkInt = 34,
                mediaPerformanceClass = 34,
                totalRamBytes = 12L * gib,
                telegramPerformanceClass = SharedConfig.PERFORMANCE_CLASS_HIGH,
                supports60Fps = true,
            ),
        )
        assertEquals(
            RoundVideoDeviceTier.FLAGSHIP,
            RoundVideoPresets.detectDeviceTier(
                sdkInt = 33,
                mediaPerformanceClass = 0,
                totalRamBytes = 8L * gib,
                telegramPerformanceClass = SharedConfig.PERFORMANCE_CLASS_HIGH,
                supports60Fps = true,
            ),
        )
        assertEquals(
            RoundVideoDeviceTier.MIDRANGE,
            RoundVideoPresets.detectDeviceTier(
                sdkInt = 34,
                mediaPerformanceClass = 0,
                totalRamBytes = 8L * gib,
                telegramPerformanceClass = SharedConfig.PERFORMANCE_CLASS_HIGH,
                supports60Fps = false,
            ),
        )
        assertEquals(
            RoundVideoDeviceTier.MIDRANGE,
            RoundVideoPresets.detectDeviceTier(
                sdkInt = 33,
                mediaPerformanceClass = 0,
                totalRamBytes = 6L * gib,
                telegramPerformanceClass = SharedConfig.PERFORMANCE_CLASS_HIGH,
                supports60Fps = true,
            ),
        )
        assertEquals(
            RoundVideoDeviceTier.MIDRANGE,
            RoundVideoPresets.detectDeviceTier(
                sdkInt = 33,
                mediaPerformanceClass = 0,
                totalRamBytes = 8L * gib,
                telegramPerformanceClass = SharedConfig.PERFORMANCE_CLASS_AVERAGE,
                supports60Fps = true,
            ),
        )
        assertEquals(
            RoundVideoDeviceTier.BUDGET,
            RoundVideoPresets.detectDeviceTier(
                sdkInt = 33,
                mediaPerformanceClass = 0,
                totalRamBytes = 4L * gib,
                telegramPerformanceClass = SharedConfig.PERFORMANCE_CLASS_HIGH,
                supports60Fps = false,
            ),
        )
        assertEquals(
            RoundVideoDeviceTier.BUDGET,
            RoundVideoPresets.detectDeviceTier(
                sdkInt = 31,
                mediaPerformanceClass = 0,
                totalRamBytes = 6L * gib,
                telegramPerformanceClass = SharedConfig.PERFORMANCE_CLASS_LOW,
                supports60Fps = true,
            ),
        )
    }

    @Test
    fun selectPreset_doesNotOverwriteSavedManualPreferences() {
        val prefs = InMemorySharedPreferences()
        val strings = FakeStringResolver()

        // User configures custom manual settings.
        prefs.edit()
            .putBoolean(MODE, true)
            .putString(QUALITY, "COMPACT")
            .putInt(FPS, 24)
            .putInt(BITRATE, 500_000)
            .putInt(EXPOSURE_STEPS, -6)
            .putString(NOISE, NoiseReductionSetting.HIGH_QUALITY.name)
            .putBoolean(REMEMBER_LAST_CAMERA, true)
            .apply()

        // Switching through all presets must NOT touch any manual preference.
        RoundVideoPresets.selectPreset(prefs, RoundVideoDeviceTier.FLAGSHIP)
        assertEquals(RoundVideoDeviceTier.FLAGSHIP, RoundVideoPresets.activePreset(prefs))
        assertEquals("str:${R.string.RVPresetFlagship}", RoundVideoSettingsFormatter.formatModeValue(prefs, strings))
        assertEquals(
            "str:${R.string.RVPresetFlagship}",
            RoundVideoSettingsFormatter.formatAutomaticValue(
                key = MODE,
                automaticConfig = RoundVideoPresets.presetConfig(RoundVideoDeviceTier.FLAGSHIP),
                startDelayMs = 200L,
                maxDurationSec = 30,
                strings = strings,
                activePreset = RoundVideoDeviceTier.FLAGSHIP,
            ),
        )

        RoundVideoPresets.selectPreset(prefs, RoundVideoDeviceTier.MIDRANGE)
        assertEquals(RoundVideoDeviceTier.MIDRANGE, RoundVideoPresets.activePreset(prefs))
        assertEquals("str:${R.string.RVPresetMidrange}", RoundVideoSettingsFormatter.formatModeValue(prefs, strings))

        RoundVideoPresets.selectPreset(prefs, RoundVideoDeviceTier.BUDGET)
        assertEquals(RoundVideoDeviceTier.BUDGET, RoundVideoPresets.activePreset(prefs))
        assertEquals("str:${R.string.RVPresetBudget}", RoundVideoSettingsFormatter.formatModeValue(prefs, strings))

        // Switch back to Manual: all original manual settings are 100% intact.
        prefs.edit().putBoolean(MODE, true).remove(SELECTED_PRESET).apply()
        assertNull(RoundVideoPresets.activePreset(prefs))
        assertEquals("str:${R.string.RVManualSettings}", RoundVideoSettingsFormatter.formatModeValue(prefs, strings))
        assertEquals("COMPACT", prefs.getString(QUALITY, null))
        assertEquals(24, prefs.getInt(FPS, 0))
        assertEquals(500_000, prefs.getInt(BITRATE, 0))
        assertEquals(-6, prefs.getInt(EXPOSURE_STEPS, 0))
        assertEquals(NoiseReductionSetting.HIGH_QUALITY.name, prefs.getString(NOISE, null))
        assertTrue(prefs.getBoolean(REMEMBER_LAST_CAMERA, false))
    }

    @Test
    fun presetConfigs_matchCuratedTierProfiles() {
        val flagship = RoundVideoPresets.presetConfig(RoundVideoDeviceTier.FLAGSHIP)
        assertEquals(VideoQuality.TELEGRAM_NOTE_MAX, flagship.quality)
        assertEquals(60, flagship.frameRate)
        assertEquals(2_000_000, flagship.videoBitrate)
        assertEquals(NoiseReductionSetting.OFF, flagship.noiseReduction)
        assertEquals(OpticalStabilizationSetting.OFF, flagship.opticalStabilization)
        assertEquals(StabilizationSetting.PREVIEW, flagship.stabilization)
        assertEquals(EdgeSetting.HIGH_QUALITY, flagship.edgeEnhancement)
        assertEquals(TonemapSetting.HIGH_QUALITY, flagship.tonemap)
        assertEquals(ColorCorrectionSetting.HIGH_QUALITY, flagship.colorCorrection)
        assertEquals(DistortionCorrectionSetting.FAST, flagship.distortionCorrection)
        assertEquals(AudioSourceSetting.CAMCORDER, flagship.audioSource)
        assertEquals(192_000, flagship.audioBitrate)
        assertEquals(30, RoundVideoPresets.presetMaxDurationSeconds(RoundVideoDeviceTier.FLAGSHIP))
        assertEquals(200L, RoundVideoPresets.presetStartDelayMs(RoundVideoDeviceTier.FLAGSHIP))

        val midrange = RoundVideoPresets.presetConfig(RoundVideoDeviceTier.MIDRANGE)
        assertEquals(VideoQuality.TELEGRAM_NOTE_MAX, midrange.quality)
        assertEquals(30, midrange.frameRate)
        assertEquals(1_500_000, midrange.videoBitrate)
        assertEquals(NoiseReductionSetting.MINIMAL, midrange.noiseReduction)
        assertEquals(EdgeSetting.FAST, midrange.edgeEnhancement)
        assertEquals(TonemapSetting.HIGH_QUALITY, midrange.tonemap)
        assertEquals(45, RoundVideoPresets.presetMaxDurationSeconds(RoundVideoDeviceTier.MIDRANGE))

        val budget = RoundVideoPresets.presetConfig(RoundVideoDeviceTier.BUDGET)
        assertEquals(VideoQuality.HIGH, budget.quality)
        assertEquals(30, budget.frameRate)
        assertEquals(1_000_000, budget.videoBitrate)
        assertFalse(budget.encoderOperatingRate)
        assertFalse(budget.holdFpsInLowLight)
        assertFalse(budget.faceAwareMetering)
        assertEquals(NoiseReductionSetting.FAST, budget.noiseReduction)
        assertEquals(TonemapSetting.FAST, budget.tonemap)
        assertEquals(96_000, budget.audioBitrate)
        assertEquals(60, RoundVideoPresets.presetMaxDurationSeconds(RoundVideoDeviceTier.BUDGET))
        assertEquals(250L, RoundVideoPresets.presetStartDelayMs(RoundVideoDeviceTier.BUDGET))
    }

    private class FakeStringResolver : RoundVideoStringResolver {
        override fun getString(resId: Int): String = "str:$resId"
        override fun formatString(resId: Int, vararg args: Any): String = "fmt:$resId:${args.contentToString()}"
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
