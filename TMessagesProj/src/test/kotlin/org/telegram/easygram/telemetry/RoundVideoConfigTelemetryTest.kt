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
import io.github.webarmour.videomessagerecorder.camera.AudioSourceSetting
import io.github.webarmour.videomessagerecorder.camera.AwbSetting
import io.github.webarmour.videomessagerecorder.camera.ColorCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.DownscaleFilterSetting
import io.github.webarmour.videomessagerecorder.camera.EdgeSetting
import io.github.webarmour.videomessagerecorder.camera.ExposureMode
import io.github.webarmour.videomessagerecorder.camera.FocusSetting
import io.github.webarmour.videomessagerecorder.camera.NoiseReductionSetting
import io.github.webarmour.videomessagerecorder.camera.OpticalStabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.RecordingConfig
import io.github.webarmour.videomessagerecorder.camera.StabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.TonemapSetting
import io.github.webarmour.videomessagerecorder.camera.VideoBitrateModeSetting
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
            iFrameIntervalSeconds = RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL,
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
            oversampleSource = RoundVideoPreferences.DEFAULT_OVERSAMPLE_SOURCE,
            downscaleFilter = RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER,
            glSharpening = RoundVideoPreferences.DEFAULT_GL_SHARPENING / 100f,
            videoBitrateMode = RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE,
            encoderMaxComplexity = RoundVideoPreferences.DEFAULT_ENCODER_MAX_COMPLEXITY,
            encoderOperatingRate = RoundVideoPreferences.DEFAULT_ENCODER_OPERATING_RATE,
            videoQpMax = RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX,
            audioSource = RoundVideoPreferences.DEFAULT_AUDIO_SOURCE,
            audioChannels = RoundVideoPreferences.DEFAULT_AUDIO_CHANNELS,
            audioNoiseSuppressor = RoundVideoPreferences.DEFAULT_AUDIO_NOISE_SUPPRESSOR,
            audioAutoGainControl = RoundVideoPreferences.DEFAULT_AUDIO_AUTO_GAIN_CONTROL,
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
        assertEquals("os=0,ds=bl,sh=0", snap.glCfgWire)
        assertEquals("if=1,cx=0,or=1,qp=0", snap.encCfgWire)
        assertEquals("br=128,src=mic,ch=1,ns=0,agc=0", snap.audioCfgWire)

        val params = snap.buildConfigEventParams(
            outcome = "sent",
            anomaly = "none",
            soc = "SM8650",
        )
        assertEquals(25, params.size)
        assertEquals("default", params["cfg_diff"])
        assertEquals("vbr", params["enc_mode"])
        assertEquals("if=1,cx=0,or=1,qp=0", params["enc_cfg"])
        assertEquals("os=0,ds=bl,sh=0", params["gl_cfg"])
        assertEquals("br=128,src=mic,ch=1,ns=0,agc=0", params["audio_cfg"])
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
    fun customOverrides_captureNewGlEncoderAudioAndLegacySettings() {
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
            // New GL / AVC encoder / Audio settings
            oversampleSource = true,
            downscaleFilter = DownscaleFilterSetting.SUPERSAMPLED,
            glSharpening = 0.4f,
            iFrameIntervalSeconds = 2,
            videoBitrateMode = VideoBitrateModeSetting.CBR,
            encoderMaxComplexity = true,
            encoderOperatingRate = false,
            videoQpMax = 40,
            audioBitrate = 96_000,
            audioSource = AudioSourceSetting.CAMCORDER,
            audioChannels = 2,
            audioNoiseSuppressor = true,
            audioAutoGainControl = true,
        )

        val snap = RoundVideoConfigSnapshot.fromRecordingMode(
            mode = RecordingMode.Custom(modified),
            startDelayMs = 0L,
            maxDurationSec = 45,
            rememberLastCamera = true,
        )

        val diff = snap.cfgDiffFull
        assertTrue(diff.contains("fps=30"))
        assertTrue(diff.contains("os=1"))
        assertTrue(diff.contains("ds=ss"))
        assertTrue(diff.contains("sh=40"))
        assertTrue(diff.contains("if=2"))
        assertTrue(diff.contains("bm=cbr"))
        assertTrue(diff.contains("cx=1"))
        assertTrue(diff.contains("or=0"))
        assertTrue(diff.contains("qp=40"))
        assertTrue(diff.contains("abr=96"))
        assertTrue(diff.contains("asrc=cam"))
        assertTrue(diff.contains("ach=2"))
        assertTrue(diff.contains("ans=1"))
        assertTrue(diff.contains("aagc=1"))
        assertTrue(diff.contains("pw=30"))
        assertTrue(diff.contains("llb=1"))
        assertTrue(diff.contains("fexp=1"))
        assertTrue(diff.contains("stab=prv"))
        assertTrue(diff.contains("ois=off"))
        assertTrue(diff.contains("nr=hq"))
        assertTrue(diff.contains("em=man"))
        assertTrue(diff.contains("iso=800"))
        assertTrue(diff.contains("shut=16000"))
        assertTrue(diff.contains("foc=man"))
        assertTrue(diff.contains("fd=2.50"))
        assertTrue(diff.contains("awb=daylight"))
        assertTrue(diff.contains("cc=cct"))
        assertTrue(diff.contains("kt=4500"))
        assertTrue(diff.contains("z=1.2"))
        assertTrue(diff.contains("glz=1"))
        assertTrue(diff.contains("delay=0"))
        assertTrue(diff.contains("remcam=1"))

        assertTrue(snap.cfgDiff.length <= EasygramTelemetry.MAX_PARAM_STR_LEN)

        val params = snap.buildConfigEventParams("sent_size_cap", "none", "MT6897")
        assertEquals("cbr", params["enc_mode"])
        assertEquals("if=2,cx=1,or=0,qp=40", params["enc_cfg"])
        assertEquals("os=1,ds=ss,sh=40", params["gl_cfg"])
        assertEquals("br=96,src=cam,ch=2,ns=1,agc=1", params["audio_cfg"])
        assertEquals("30", params["prewarm"])
        assertEquals("meter_exp", params["face_metering"])
        assertEquals("1.2_gl", params["zoom_cfg"])
        assertEquals("preview", params["stabilization"])
        assertEquals("off", params["optical_stab"])
        assertEquals("high_quality", params["noise_reduction"])

        val keys = snap.buildCrashlyticsKeys()
        assertEquals(5, keys.size)
        assertTrue(keys.getValue("rv_cfg_video").contains("os=1,ds=ss,sh=40"))
        assertTrue(keys.getValue("rv_cfg_enc_aud").contains("bm=cbr if=2,cx=1,or=0,qp=40"))
        assertTrue(keys.getValue("rv_cfg_enc_aud").contains("br=96,src=cam,ch=2,ns=1,agc=1"))
        assertTrue(keys.getValue("rv_cfg_light").contains("iso=800"))
        assertTrue(keys.getValue("rv_cfg_light").contains("kt=4500"))
        assertTrue(keys.getValue("rv_cfg_isp").contains("stab=prv"))
    }
}
