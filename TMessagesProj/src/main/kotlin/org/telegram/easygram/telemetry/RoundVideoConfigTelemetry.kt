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
import io.github.webarmour.videomessagerecorder.camera.ExposureMode
import io.github.webarmour.videomessagerecorder.camera.FocusSetting
import io.github.webarmour.videomessagerecorder.camera.RecordingConfig
import io.github.webarmour.videomessagerecorder.camera.VideoQuality
import org.telegram.easygram.roundvideo.RoundVideoPreferences
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Zero-PII snapshot of every effective video-message setting for a round-video session.
 *
 * Designed to pinpoint which exact user setting triggers failures, lags, drops, size-cap stops,
 * or OEM camera/encoder bugs:
 * - Emits a dedicated Firebase Analytics event (`round_video_config`, <= 25 params) where every
 *   primary setting (including GL oversampling/filter/sharpening, AVC encoder controls, and audio
 *   source/channels/NS/AGC) is paired with `outcome` and `anomaly`.
 * - Computes `cfg_diff` (only overrides vs Easygram defaults, `"default"`, or `"auto"`), which is
 *   also attached to `round_video_session`, Crashlytics keys, and non-fatal summaries.
 * - Populates 5 structured Crashlytics custom keys (`rv_cfg_diff`, `rv_cfg_video`, `rv_cfg_enc_aud`,
 *   `rv_cfg_light`, `rv_cfg_isp`) at session start so even fatal native/Java crashes include the
 *   complete active configuration.
 */
internal data class RoundVideoConfigSnapshot(
    val mode: String,
    val quality: String,
    val fps: Int,
    val bitrateKbps: Int,
    val audioBitrateKbps: Int,
    val startDelayMs: Long,
    val maxDurationSec: Int,
    val rememberLastCamera: Boolean,
    val prewarmEnabled: Boolean,
    val prewarmFps: Int,
    val holdFps: Boolean,
    val lowLightBoost: Boolean,
    val faceAwareMetering: Boolean,
    val faceAwareExposure: Boolean,
    val aePriority: String,
    val exposureMode: String,
    val exposureSteps: Int,
    val aeLock: Boolean,
    val awbLock: Boolean,
    val manualIso: Int,
    val manualExposureUs: Long,
    val awb: String,
    val colorTemperatureKelvin: Int,
    val focus: String,
    val manualFocusDistance: Float,
    val antibanding: String,
    val zoomRatio: Float,
    val rearGlZoom: Boolean,
    val noiseReduction: String,
    val stabilization: String,
    val opticalStabilization: String,
    val edge: String,
    val colorCorrection: String,
    val tonemap: String,
    val hotPixel: String,
    val lensShading: String,
    val distortion: String,
    val aberration: String,
    // GL, AVC encoder, and audio pipeline settings
    val oversampleSource: Boolean,
    val downscaleFilter: String,
    val glSharpeningPct: Int,
    val iFrameIntervalSeconds: Int,
    val videoBitrateMode: String,
    val encoderMaxComplexity: Boolean,
    val encoderOperatingRate: Boolean,
    val videoQpMax: Int,
    val audioSource: String,
    val audioChannels: Int,
    val audioNoiseSuppressor: Boolean,
    val audioAutoGainControl: Boolean,
    val portraitBokeh: Boolean = RoundVideoPreferences.DEFAULT_PORTRAIT_BOKEH,
    val instantZoom: Boolean = RoundVideoPreferences.DEFAULT_INSTANT_ZOOM,
    val torchEnabled: Boolean = RoundVideoPreferences.DEFAULT_TORCH_ENABLED,
    val tapToFocusEnabled: Boolean = RoundVideoPreferences.DEFAULT_TAP_TO_FOCUS,
    val cfgDiffFull: String,
) {
    /** Analytics-safe (<= 100 chars) diff against Easygram's default settings. */
    val cfgDiff: String
        get() = EasygramTelemetry.sanitizeStringValue(cfgDiffFull, EasygramTelemetry.MAX_PARAM_STR_LEN)

    val prewarmWire: String
        get() = if (prewarmEnabled) prewarmFps.toString() else "off"

    val faceMeteringWire: String
        get() = when {
            !faceAwareMetering -> "off"
            faceAwareExposure -> "meter_exp"
            else -> "meter"
        }

    val zoomWire: String
        get() {
            val z = formatOneDecimal(zoomRatio)
            return if (rearGlZoom) "${z}_gl" else z
        }

    val expCfgWire: String
        get() = "m=${shortToken(exposureMode)},p=${shortToken(aePriority)},s=$exposureSteps"

    val awbAbWire: String
        get() = "${shortToken(awb)}/${shortToken(antibanding)}"

    val ispQualityWire: String
        get() = "e=${shortToken(edge)},c=${shortToken(colorCorrection)},t=${shortToken(tonemap)}"

    val ispCorrectionWire: String
        get() = "hp=${shortToken(hotPixel)},sh=${shortToken(lensShading)},d=${shortToken(distortion)},ab=${shortToken(aberration)}"

    val glCfgWire: String
        get() = "os=${b(oversampleSource)},ds=${shortToken(downscaleFilter)},sh=$glSharpeningPct"

    val encCfgWire: String
        get() = "if=$iFrameIntervalSeconds,cx=${b(encoderMaxComplexity)},or=${b(encoderOperatingRate)},qp=$videoQpMax"

    val audioCfgWire: String
        get() = "br=$audioBitrateKbps,src=${shortToken(audioSource)},ch=$audioChannels,ns=${b(audioNoiseSuppressor)},agc=${b(audioAutoGainControl)}"

    /** Full Analytics parameter map for `round_video_config` (strictly 25 params). */
    fun buildConfigEventParams(
        outcome: String,
        anomaly: String,
        soc: String,
    ): Map<String, Any> {
        val params = LinkedHashMap<String, Any>(25)
        params["outcome"] = outcome
        params["anomaly"] = anomaly
        params["soc"] = soc
        params["mode"] = mode
        params["quality"] = quality
        params["fps"] = fps
        params["bitrate_kbps"] = bitrateKbps
        params["enc_mode"] = videoBitrateMode
        params["enc_cfg"] = encCfgWire
        params["gl_cfg"] = glCfgWire
        params["audio_cfg"] = audioCfgWire
        params["prewarm"] = prewarmWire
        params["hold_fps"] = holdFps
        params["low_light_boost"] = lowLightBoost
        params["face_metering"] = faceMeteringWire
        params["exp_cfg"] = expCfgWire
        params["awb_ab"] = awbAbWire
        params["focus"] = focus
        params["stabilization"] = stabilization
        params["optical_stab"] = opticalStabilization
        params["noise_reduction"] = noiseReduction
        params["isp_quality"] = ispQualityWire
        params["isp_corr"] = ispCorrectionWire
        params["zoom_cfg"] = zoomWire
        params["cfg_diff"] = cfgDiff
        return params
    }

    /** 5 compact Crashlytics custom keys covering all 50 settings. */
    fun buildCrashlyticsKeys(): Map<String, String> = mapOf(
        "rv_cfg_diff" to EasygramTelemetry.sanitizeStringValue(cfgDiffFull, 240),
        "rv_cfg_video" to formatVideoKey(),
        "rv_cfg_enc_aud" to formatEncAudioKey(),
        "rv_cfg_light" to formatLightKey(),
        "rv_cfg_isp" to formatIspKey(),
    )

    fun applyCrashlyticsKeys() {
        for ((k, v) in buildCrashlyticsKeys()) {
            EasygramTelemetry.setCustomKey(k, v)
        }
    }

    private fun formatVideoKey(): String {
        return "mode=$mode qual=$quality fps=$fps hold=${b(holdFps)}" +
            " br=$bitrateKbps prewarm=$prewarmWire delay=$startDelayMs" +
            " maxd=$maxDurationSec remcam=${b(rememberLastCamera)} $glCfgWire"
    }

    private fun formatEncAudioKey(): String {
        return "bm=$videoBitrateMode $encCfgWire | $audioCfgWire"
    }

    private fun formatLightKey(): String {
        val sb = StringBuilder(140)
        sb.append("llb=").append(b(lowLightBoost))
            .append(" aep=").append(shortToken(aePriority))
            .append(" em=").append(shortToken(exposureMode))
            .append(" exp=").append(exposureSteps)
            .append(" ael=").append(b(aeLock))
            .append(" awbl=").append(b(awbLock))
            .append(" fm=").append(faceMeteringWire)
            .append(" awb=").append(shortToken(awb))
            .append(" foc=").append(shortToken(focus))
            .append(" ab=").append(shortToken(antibanding))
            .append(" z=").append(zoomWire)
            .append(" iz=").append(b(instantZoom))
            .append(" tr=").append(b(torchEnabled))
            .append(" ttf=").append(b(tapToFocusEnabled))
            .append(" bk=").append(b(portraitBokeh))
        if (exposureMode == "manual") {
            sb.append(" iso=").append(manualIso)
                .append(" sh=").append(manualExposureUs)
        }
        if (focus == "manual") {
            sb.append(" fd=").append(formatTwoDecimals(manualFocusDistance))
        }
        if (colorCorrection == "cct" || colorTemperatureKelvin != REC_DEFAULTS.colorTemperatureKelvin) {
            sb.append(" kt=").append(colorTemperatureKelvin)
        }
        return sb.toString()
    }

    private fun formatIspKey(): String {
        return "nr=${shortToken(noiseReduction)}" +
            " stab=${shortToken(stabilization)}" +
            " ois=${shortToken(opticalStabilization)}" +
            " $ispQualityWire $ispCorrectionWire"
    }

    companion object {
        internal const val EVENT_ROUND_VIDEO_CONFIG = "round_video_config"
        private val REC_DEFAULTS = RecordingConfig()

        fun fromRecordingMode(
            mode: RecordingMode,
            startDelayMs: Long,
            maxDurationSec: Int,
            rememberLastCamera: Boolean,
        ): RoundVideoConfigSnapshot {
            val isAuto = mode is RecordingMode.Auto
            val cfg = when (mode) {
                is RecordingMode.Auto -> mode.preferredConfig
                is RecordingMode.Custom -> mode.config
            }
            val glSharpPct = (cfg.glSharpening * 100f).roundToInt().coerceIn(0, 100)
            val diff = buildCfgDiff(
                isAuto = isAuto,
                cfg = cfg,
                glSharpeningPct = glSharpPct,
                startDelayMs = startDelayMs,
                maxDurationSec = maxDurationSec,
                rememberLastCamera = rememberLastCamera,
            )
            return RoundVideoConfigSnapshot(
                mode = if (isAuto) "auto" else "custom",
                quality = cfg.quality.name.lowercase(Locale.US),
                fps = cfg.frameRate,
                bitrateKbps = cfg.videoBitrate / 1000,
                audioBitrateKbps = cfg.audioBitrate / 1000,
                startDelayMs = startDelayMs,
                maxDurationSec = maxDurationSec,
                rememberLastCamera = rememberLastCamera,
                prewarmEnabled = cfg.enableConcurrentPrewarm,
                prewarmFps = cfg.concurrentPrewarmFps,
                holdFps = cfg.holdFpsInLowLight,
                lowLightBoost = cfg.lowLightBoost,
                faceAwareMetering = cfg.faceAwareMetering,
                faceAwareExposure = cfg.faceAwareExposure,
                aePriority = cfg.aePriority.name.lowercase(Locale.US),
                exposureMode = cfg.exposureMode.name.lowercase(Locale.US),
                exposureSteps = cfg.exposureCompensationSteps,
                aeLock = cfg.aeLock,
                awbLock = cfg.awbLock,
                manualIso = cfg.manualIso,
                manualExposureUs = cfg.manualExposureTimeUs,
                awb = cfg.awb.name.lowercase(Locale.US),
                colorTemperatureKelvin = cfg.colorTemperatureKelvin,
                focus = cfg.focus.name.lowercase(Locale.US),
                manualFocusDistance = cfg.manualFocusDistance,
                antibanding = cfg.antibanding.name.lowercase(Locale.US),
                zoomRatio = cfg.zoomRatio,
                rearGlZoom = cfg.enableRearGlZoom,
                noiseReduction = cfg.noiseReduction.name.lowercase(Locale.US),
                stabilization = cfg.stabilization.name.lowercase(Locale.US),
                opticalStabilization = cfg.opticalStabilization.name.lowercase(Locale.US),
                edge = cfg.edgeEnhancement.name.lowercase(Locale.US),
                colorCorrection = cfg.colorCorrection.name.lowercase(Locale.US),
                tonemap = cfg.tonemap.name.lowercase(Locale.US),
                hotPixel = cfg.hotPixelCorrection.name.lowercase(Locale.US),
                lensShading = cfg.lensShading.name.lowercase(Locale.US),
                distortion = cfg.distortionCorrection.name.lowercase(Locale.US),
                aberration = cfg.aberrationCorrection.name.lowercase(Locale.US),
                oversampleSource = cfg.oversampleSource,
                downscaleFilter = cfg.downscaleFilter.name.lowercase(Locale.US),
                glSharpeningPct = glSharpPct,
                iFrameIntervalSeconds = cfg.iFrameIntervalSeconds,
                videoBitrateMode = cfg.videoBitrateMode.name.lowercase(Locale.US),
                encoderMaxComplexity = cfg.encoderMaxComplexity,
                encoderOperatingRate = cfg.encoderOperatingRate,
                videoQpMax = cfg.videoQpMax,
                audioSource = cfg.audioSource.name.lowercase(Locale.US),
                audioChannels = cfg.audioChannels,
                audioNoiseSuppressor = cfg.audioNoiseSuppressor,
                audioAutoGainControl = cfg.audioAutoGainControl,
                portraitBokeh = cfg.portraitBokeh,
                instantZoom = cfg.instantZoom,
                torchEnabled = cfg.torchEnabled,
                tapToFocusEnabled = cfg.tapToFocusEnabled,
                cfgDiffFull = diff,
            )
        }

        internal fun defaultForTest(
            mode: String = "custom",
            quality: String = "telegram_note_max",
            fps: Int = 60,
            holdFps: Boolean = true,
            bitrateKbps: Int = 2000,
            startDelayMs: Long = 200L,
            cfgDiff: String = "default",
        ): RoundVideoConfigSnapshot = RoundVideoConfigSnapshot(
            mode = mode,
            quality = quality,
            fps = fps,
            bitrateKbps = bitrateKbps,
            audioBitrateKbps = 128,
            startDelayMs = startDelayMs,
            maxDurationSec = 30,
            rememberLastCamera = false,
            prewarmEnabled = false,
            prewarmFps = 30,
            holdFps = holdFps,
            lowLightBoost = false,
            faceAwareMetering = true,
            faceAwareExposure = false,
            aePriority = "off",
            exposureMode = "auto",
            exposureSteps = -4,
            aeLock = false,
            awbLock = false,
            manualIso = REC_DEFAULTS.manualIso,
            manualExposureUs = REC_DEFAULTS.manualExposureTimeUs,
            awb = "auto",
            colorTemperatureKelvin = REC_DEFAULTS.colorTemperatureKelvin,
            focus = "continuous_video",
            manualFocusDistance = REC_DEFAULTS.manualFocusDistance,
            antibanding = "hz_60",
            zoomRatio = 0.8f,
            rearGlZoom = false,
            noiseReduction = "off",
            stabilization = "oem_default",
            opticalStabilization = "off",
            edge = "high_quality",
            colorCorrection = "high_quality",
            tonemap = "high_quality",
            hotPixel = REC_DEFAULTS.hotPixelCorrection.name.lowercase(Locale.US),
            lensShading = REC_DEFAULTS.lensShading.name.lowercase(Locale.US),
            distortion = REC_DEFAULTS.distortionCorrection.name.lowercase(Locale.US),
            aberration = REC_DEFAULTS.aberrationCorrection.name.lowercase(Locale.US),
            oversampleSource = RoundVideoPreferences.DEFAULT_OVERSAMPLE_SOURCE,
            downscaleFilter = RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER.name.lowercase(Locale.US),
            glSharpeningPct = RoundVideoPreferences.DEFAULT_GL_SHARPENING,
            iFrameIntervalSeconds = RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL,
            videoBitrateMode = RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name.lowercase(Locale.US),
            encoderMaxComplexity = RoundVideoPreferences.DEFAULT_ENCODER_MAX_COMPLEXITY,
            encoderOperatingRate = RoundVideoPreferences.DEFAULT_ENCODER_OPERATING_RATE,
            videoQpMax = RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX,
            audioSource = RoundVideoPreferences.DEFAULT_AUDIO_SOURCE.name.lowercase(Locale.US),
            audioChannels = RoundVideoPreferences.DEFAULT_AUDIO_CHANNELS,
            audioNoiseSuppressor = RoundVideoPreferences.DEFAULT_AUDIO_NOISE_SUPPRESSOR,
            audioAutoGainControl = RoundVideoPreferences.DEFAULT_AUDIO_AUTO_GAIN_CONTROL,
            cfgDiffFull = cfgDiff,
        )

        internal fun buildCfgDiff(
            isAuto: Boolean,
            cfg: RecordingConfig,
            glSharpeningPct: Int,
            startDelayMs: Long,
            maxDurationSec: Int,
            rememberLastCamera: Boolean,
        ): String {
            if (isAuto) {
                return if (rememberLastCamera) "auto,remcam=1" else "auto"
            }
            val d = REC_DEFAULTS
            val diffs = ArrayList<String>(8)
            if (cfg.quality != VideoQuality.TELEGRAM_NOTE_MAX) {
                diffs.add("q=${shortToken(cfg.quality.name)}")
            }
            if (cfg.frameRate != RoundVideoPreferences.DEFAULT_FPS) {
                diffs.add("fps=${cfg.frameRate}")
            }
            if (cfg.videoBitrate != RoundVideoPreferences.DEFAULT_BITRATE) {
                diffs.add("br=${cfg.videoBitrate / 1000}")
            }
            if (cfg.oversampleSource != RoundVideoPreferences.DEFAULT_OVERSAMPLE_SOURCE) {
                diffs.add("os=${b(cfg.oversampleSource)}")
            }
            if (cfg.downscaleFilter != RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER) {
                diffs.add("ds=${shortToken(cfg.downscaleFilter.name)}")
            }
            if (glSharpeningPct != RoundVideoPreferences.DEFAULT_GL_SHARPENING) {
                diffs.add("sh=$glSharpeningPct")
            }
            if (cfg.iFrameIntervalSeconds != RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL) {
                diffs.add("if=${cfg.iFrameIntervalSeconds}")
            }
            if (cfg.videoBitrateMode != RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE) {
                diffs.add("bm=${shortToken(cfg.videoBitrateMode.name)}")
            }
            if (cfg.encoderMaxComplexity != RoundVideoPreferences.DEFAULT_ENCODER_MAX_COMPLEXITY) {
                diffs.add("cx=${b(cfg.encoderMaxComplexity)}")
            }
            if (cfg.encoderOperatingRate != RoundVideoPreferences.DEFAULT_ENCODER_OPERATING_RATE) {
                diffs.add("or=${b(cfg.encoderOperatingRate)}")
            }
            if (cfg.videoQpMax != RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX) {
                diffs.add("qp=${cfg.videoQpMax}")
            }
            if (cfg.audioBitrate != RoundVideoPreferences.DEFAULT_AUDIO_BITRATE) {
                diffs.add("abr=${cfg.audioBitrate / 1000}")
            }
            if (cfg.audioSource != RoundVideoPreferences.DEFAULT_AUDIO_SOURCE) {
                diffs.add("asrc=${shortToken(cfg.audioSource.name)}")
            }
            if (cfg.audioChannels != RoundVideoPreferences.DEFAULT_AUDIO_CHANNELS) {
                diffs.add("ach=${cfg.audioChannels}")
            }
            if (cfg.audioNoiseSuppressor != RoundVideoPreferences.DEFAULT_AUDIO_NOISE_SUPPRESSOR) {
                diffs.add("ans=${b(cfg.audioNoiseSuppressor)}")
            }
            if (cfg.audioAutoGainControl != RoundVideoPreferences.DEFAULT_AUDIO_AUTO_GAIN_CONTROL) {
                diffs.add("aagc=${b(cfg.audioAutoGainControl)}")
            }
            if (cfg.enableConcurrentPrewarm != RoundVideoPreferences.DEFAULT_ENABLE_CONCURRENT_PREWARM) {
                diffs.add("pw=${cfg.concurrentPrewarmFps}")
            }
            if (cfg.holdFpsInLowLight != RoundVideoPreferences.DEFAULT_HOLD_FPS) {
                diffs.add("hold=${b(cfg.holdFpsInLowLight)}")
            }
            if (cfg.lowLightBoost != RoundVideoPreferences.DEFAULT_LOW_LIGHT_BOOST) {
                diffs.add("llb=${b(cfg.lowLightBoost)}")
            }
            if (cfg.faceAwareMetering != RoundVideoPreferences.DEFAULT_FACE_AWARE_METERING) {
                diffs.add("fmet=${b(cfg.faceAwareMetering)}")
            }
            if (cfg.faceAwareExposure != RoundVideoPreferences.DEFAULT_FACE_AWARE_EXPOSURE) {
                diffs.add("fexp=${b(cfg.faceAwareExposure)}")
            }
            if (cfg.aePriority != RoundVideoPreferences.DEFAULT_AE_PRIORITY) {
                diffs.add("aep=${shortToken(cfg.aePriority.name)}")
            }
            if (cfg.exposureMode != d.exposureMode) {
                diffs.add("em=${shortToken(cfg.exposureMode.name)}")
                if (cfg.exposureMode == ExposureMode.MANUAL) {
                    diffs.add("iso=${cfg.manualIso}")
                    diffs.add("shut=${cfg.manualExposureTimeUs}")
                }
            }
            if (cfg.exposureCompensationSteps != RoundVideoPreferences.DEFAULT_EXPOSURE_STEPS) {
                diffs.add("exp=${cfg.exposureCompensationSteps}")
            }
            if (cfg.aeLock != d.aeLock) {
                diffs.add("ael=${b(cfg.aeLock)}")
            }
            if (cfg.awbLock != d.awbLock) {
                diffs.add("awbl=${b(cfg.awbLock)}")
            }
            if (cfg.awb != RoundVideoPreferences.DEFAULT_AWB) {
                diffs.add("awb=${shortToken(cfg.awb.name)}")
            }
            if (cfg.colorTemperatureKelvin != d.colorTemperatureKelvin) {
                diffs.add("kt=${cfg.colorTemperatureKelvin}")
            }
            if (cfg.focus != RoundVideoPreferences.DEFAULT_FOCUS) {
                diffs.add("foc=${shortToken(cfg.focus.name)}")
                if (cfg.focus == FocusSetting.MANUAL) {
                    diffs.add("fd=${formatTwoDecimals(cfg.manualFocusDistance)}")
                }
            }
            if (cfg.antibanding != AntibandingSetting.HZ_60) {
                diffs.add("ab=${shortToken(cfg.antibanding.name)}")
            }
            if (abs(cfg.zoomRatio - RoundVideoPreferences.DEFAULT_ZOOM) > 0.01f) {
                diffs.add("z=${formatOneDecimal(cfg.zoomRatio)}")
            }
            if (cfg.enableRearGlZoom) {
                diffs.add("glz=1")
            }
            if (cfg.portraitBokeh != RoundVideoPreferences.DEFAULT_PORTRAIT_BOKEH) {
                diffs.add("bokeh=${b(cfg.portraitBokeh)}")
            }
            if (cfg.instantZoom != RoundVideoPreferences.DEFAULT_INSTANT_ZOOM) {
                diffs.add("iz=${b(cfg.instantZoom)}")
            }
            if (cfg.torchEnabled != RoundVideoPreferences.DEFAULT_TORCH_ENABLED) {
                diffs.add("torch=${b(cfg.torchEnabled)}")
            }
            if (cfg.tapToFocusEnabled != RoundVideoPreferences.DEFAULT_TAP_TO_FOCUS) {
                diffs.add("ttf=${b(cfg.tapToFocusEnabled)}")
            }
            if (cfg.noiseReduction != RoundVideoPreferences.DEFAULT_NOISE) {
                diffs.add("nr=${shortToken(cfg.noiseReduction.name)}")
            }
            if (cfg.stabilization != RoundVideoPreferences.DEFAULT_STABILIZATION) {
                diffs.add("stab=${shortToken(cfg.stabilization.name)}")
            }
            if (cfg.opticalStabilization != RoundVideoPreferences.DEFAULT_OPTICAL_STABILIZATION) {
                diffs.add("ois=${shortToken(cfg.opticalStabilization.name)}")
            }
            if (cfg.edgeEnhancement != RoundVideoPreferences.DEFAULT_EDGE) {
                diffs.add("edge=${shortToken(cfg.edgeEnhancement.name)}")
            }
            if (cfg.colorCorrection != RoundVideoPreferences.DEFAULT_COLOR_CORRECTION) {
                diffs.add("cc=${shortToken(cfg.colorCorrection.name)}")
            }
            if (cfg.tonemap != RoundVideoPreferences.DEFAULT_TONEMAP) {
                diffs.add("tm=${shortToken(cfg.tonemap.name)}")
            }
            if (cfg.hotPixelCorrection != d.hotPixelCorrection) {
                diffs.add("hp=${shortToken(cfg.hotPixelCorrection.name)}")
            }
            if (cfg.lensShading != d.lensShading) {
                diffs.add("shd=${shortToken(cfg.lensShading.name)}")
            }
            if (cfg.distortionCorrection != d.distortionCorrection) {
                diffs.add("dist=${shortToken(cfg.distortionCorrection.name)}")
            }
            if (cfg.aberrationCorrection != d.aberrationCorrection) {
                diffs.add("abrr=${shortToken(cfg.aberrationCorrection.name)}")
            }
            if (startDelayMs != RoundVideoPreferences.DEFAULT_RECORDING_START_DELAY_MS.toLong()) {
                diffs.add("delay=$startDelayMs")
            }
            val expectedDefaultMax = when {
                RoundVideoPreferences.isThirtySecondProfile(
                    isAutomatic = false,
                    quality = cfg.quality.name,
                    bitrate = cfg.videoBitrate,
                    videoBitrateMode = cfg.videoBitrateMode.name,
                    videoQpMax = cfg.videoQpMax,
                ) -> 30
                cfg.videoBitrate >= 1_500_000 -> 45
                else -> 60
            }
            if (maxDurationSec != expectedDefaultMax) {
                diffs.add("maxd=$maxDurationSec")
            }
            if (rememberLastCamera) {
                diffs.add("remcam=1")
            }
            return if (diffs.isEmpty()) "default" else diffs.joinToString(",")
        }

        internal fun shortToken(raw: String): String = when (raw.uppercase(Locale.US)) {
            "OEM_DEFAULT" -> "oem"
            "HIGH_QUALITY" -> "hq"
            "MINIMAL" -> "min"
            "FAST" -> "fast"
            "OFF" -> "off"
            "ON" -> "on"
            "AUTO" -> "auto"
            "MANUAL" -> "man"
            "CONTINUOUS_VIDEO" -> "cv"
            "VIDEO" -> "vid"
            "PREVIEW" -> "prv"
            "HZ_50" -> "50hz"
            "HZ_60" -> "60hz"
            "TELEGRAM_NOTE_MAX" -> "max"
            "IPHONE_LIKE" -> "med"
            "TELEGRAM" -> "tg"
            "COMPACT" -> "cmp"
            "HIGH" -> "high"
            "FULL_HD" -> "fhd"
            "CLOUDY_DAYLIGHT" -> "cloudy"
            "WARM_FLUORESCENT" -> "wfluor"
            "FLUORESCENT" -> "fluor"
            "INCANDESCENT" -> "incand"
            "BILINEAR" -> "bl"
            "SUPERSAMPLED" -> "ss"
            "VBR" -> "vbr"
            "CBR" -> "cbr"
            "CQ" -> "cq"
            "MIC" -> "mic"
            "CAMCORDER" -> "cam"
            "VOICE_RECOGNITION" -> "vrec"
            "VOICE_COMMUNICATION" -> "vcom"
            "UNPROCESSED" -> "unp"
            else -> raw.lowercase(Locale.US)
        }

        private fun b(value: Boolean): String = if (value) "1" else "0"

        private fun formatOneDecimal(value: Float): String =
            String.format(Locale.US, "%.1f", value)

        private fun formatTwoDecimals(value: Float): String =
            String.format(Locale.US, "%.2f", value)
    }
}
