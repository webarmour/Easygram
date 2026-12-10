/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import io.github.webarmour.videomessagerecorder.RecordingMode
import io.github.webarmour.videomessagerecorder.camera.AntibandingSetting
import io.github.webarmour.videomessagerecorder.camera.AwbSetting
import io.github.webarmour.videomessagerecorder.camera.ColorCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.EdgeSetting
import io.github.webarmour.videomessagerecorder.camera.ExposureMode
import io.github.webarmour.videomessagerecorder.camera.FocusSetting
import io.github.webarmour.videomessagerecorder.camera.NoiseReductionSetting
import io.github.webarmour.videomessagerecorder.camera.OpticalStabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.RecordingConfig
import io.github.webarmour.videomessagerecorder.camera.StabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.TonemapSetting
import io.github.webarmour.videomessagerecorder.camera.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.easygram.roundvideo.RoundVideoPreferences

class RoundVideoConfigTelemetryTest {

    private fun easygramDefaultConfig(): RecordingConfig {
        val d = RecordingConfig()
        return d.copy(
            quality = VideoQuality.TELEGRAM_NOTE_MAX,
            videoBitrate = RoundVideoPreferences.DEFAULT_BITRATE,
            frameRate = RoundVideoPreferences.DEFAULT_FPS,
            enableConcurrentPrewarm = RoundVideoPreferences.DEFAULT_ENABLE_CONCURRENT_PREWARM,
            concurrentPrewarmFps = RoundVideoPreferences.DEFAULT_CONCURRENT_PREWARM_FPS,
            holdFpsInLowLight = RoundVideoPreferences.DEFAULT_HOLD_FPS,
            lowLightBoost = RoundVideoPreferences.DEFAULT_LOW_LIGHT_BOOST,
            aePriority = RoundVideoPreferences.DEFAULT_AE_PRIORITY,
            antibanding = AntibandingSetting.HZ_60,
            noiseReduction = RoundVideoPreferences.DEFAULT_NOISE,
            colorCorrection = RoundVideoPreferences.DEFAULT_COLOR_CORRECTION,
            stabilization = RoundVideoPreferences.DEFAULT_STABILIZATION,
            opticalStabilization = RoundVideoPreferences.DEFAULT_OPTICAL_STABILIZATION,
            edgeEnhancement = RoundVideoPreferences.DEFAULT_EDGE,
            tonemap = RoundVideoPreferences.DEFAULT_TONEMAP,
            awb = RoundVideoPreferences.DEFAULT_AWB,
            exposureCompensationSteps = RoundVideoPreferences.DEFAULT_EXPOSURE_STEPS,
            focus = RoundVideoPreferences.DEFAULT_FOCUS,
            zoomRatio = RoundVideoPreferences.DEFAULT_ZOOM,
            enableRearGlZoom = false,
            audioBitrate = RoundVideoPreferences.DEFAULT_AUDIO_BITRATE,
            faceAwareMetering = RoundVideoPreferences.DEFAULT_FACE_AWARE_METERING,
            faceAwareExposure = RoundVideoPreferences.DEFAULT_FACE_AWARE_EXPOSURE,
        )
    }

    @Test
    fun easygramDefaults_produceDefaultDiffAndValid25Params() {
        val snap = RoundVideoConfigSnapshot.fromRecordingMode(
            mode = RecordingMode.Custom(easygramDefaultConfig()),
            startDelayMs = RoundVideoPreferences.DEFAULT_RECORDING_START_DELAY_MS.toLong(),
            maxDurationSec = 30,
            rememberLastCamera = false,
        )

        assertEquals("default", snap.cfgDiff)
        assertEquals("custom", snap.mode)
        assertEquals("off", snap.prewarmWire)
        assertEquals("meter", snap.faceMeteringWire)
        assertEquals("0.8", snap.zoomWire)

        val params = snap.buildConfigEventParams(
            outcome = "sent",
            anomaly = "none",
            soc = "SM8650",
        )
        assertEquals(25, params.size)
        assertEquals("default", params["cfg_diff"])
        assertEquals("meter", params["face_metering"])
        assertEquals("oem_default", params["stabilization"])
        assertEquals("on", params["optical_stab"])
        assertEquals("off", params["noise_reduction"])
        for ((k, v) in params) {
            assertTrue("Key too long: $k", k.length <= EasygramTelemetry.MAX_PARAM_KEY_LEN)
            if (v is String) {
                assertTrue("Value too long for $k: ${v.length}", v.length <= EasygramTelemetry.MAX_PARAM_STR_LEN)
            }
        }
    }

    @Test
    fun autoMode_marksDiffAsAuto() {
        val snap = RoundVideoConfigSnapshot.fromRecordingMode(
            mode = RecordingMode.Auto,
            startDelayMs = 200L,
            maxDurationSec = 30,
            rememberLastCamera = true,
        )

        assertEquals("auto", snap.mode)
        assertEquals("auto,remcam=1", snap.cfgDiff)
    }

    @Test
    fun customOverrides_captureEveryProblematicSettingInDiffAndCrashlyticsKeys() {
        val modified = easygramDefaultConfig().copy(
            frameRate = 30,
            enableConcurrentPrewarm = true,
            concurrentPrewarmFps = 30,
            lowLightBoost = true,
            faceAwareMetering = true,
            faceAwareExposure = true,
            stabilization = StabilizationSetting.PREVIEW,
            opticalStabilization = OpticalStabilizationSetting.OFF,
            noiseReduction = NoiseReductionSetting.HIGH_QUALITY,
            edgeEnhancement = EdgeSetting.OFF,
            tonemap = TonemapSetting.FAST,
            exposureMode = ExposureMode.MANUAL,
            manualIso = 800,
            manualExposureTimeUs = 16_000L,
            focus = FocusSetting.MANUAL,
            manualFocusDistance = 2.5f,
            awb = AwbSetting.DAYLIGHT,
            colorCorrection = ColorCorrectionSetting.CCT,
            colorTemperatureKelvin = 4500,
            enableRearGlZoom = true,
            zoomRatio = 1.2f,
            audioBitrate = 96_000,
        )

        val snap = RoundVideoConfigSnapshot.fromRecordingMode(
            mode = RecordingMode.Custom(modified),
            startDelayMs = 0L,
            maxDurationSec = 45,
            rememberLastCamera = true,
        )

        val diff = snap.cfgDiffFull
        assertTrue(diff.contains("fps=30"))
        assertTrue(diff.contains("pw=30"))
        assertTrue(diff.contains("llb=1"))
        assertTrue(diff.contains("fexp=1"))
        assertTrue(diff.contains("stab=prv"))
        assertTrue(diff.contains("ois=off"))
        assertTrue(diff.contains("nr=hq"))
        assertTrue(diff.contains("edge=off"))
        assertTrue(diff.contains("tm=fast"))
        assertTrue(diff.contains("em=man"))
        assertTrue(diff.contains("iso=800"))
        assertTrue(diff.contains("sh=16000"))
        assertTrue(diff.contains("foc=man"))
        assertTrue(diff.contains("fd=2.50"))
        assertTrue(diff.contains("awb=daylight"))
        assertTrue(diff.contains("cc=cct"))
        assertTrue(diff.contains("kt=4500"))
        assertTrue(diff.contains("z=1.2"))
        assertTrue(diff.contains("glz=1"))
        assertTrue(diff.contains("abr=96"))
        assertTrue(diff.contains("delay=0"))
        assertTrue(diff.contains("remcam=1"))

        // Analytics cfg_diff stays within Firebase's 100-char limit.
        assertTrue(snap.cfgDiff.length <= EasygramTelemetry.MAX_PARAM_STR_LEN)

        val params = snap.buildConfigEventParams("error_runtime", "none", "MT6897")
        assertEquals("30", params["prewarm"])
        assertEquals("meter_exp", params["face_metering"])
        assertEquals("1.2_gl", params["zoom_cfg"])
        assertEquals("preview", params["stabilization"])
        assertEquals("off", params["optical_stab"])
        assertEquals("high_quality", params["noise_reduction"])
        assertEquals(96, params["audio_kbps"])

        val keys = snap.buildCrashlyticsKeys()
        assertEquals(4, keys.size)
        assertTrue(keys.getValue("rv_cfg_video").contains("prewarm=30"))
        assertTrue(keys.getValue("rv_cfg_video").contains("delay=0"))
        assertTrue(keys.getValue("rv_cfg_light").contains("iso=800"))
        assertTrue(keys.getValue("rv_cfg_light").contains("kt=4500"))
        assertTrue(keys.getValue("rv_cfg_light").contains("fd=2.50"))
        assertTrue(keys.getValue("rv_cfg_isp").contains("stab=prv"))
        assertTrue(keys.getValue("rv_cfg_isp").contains("nr=hq"))
    }
}
