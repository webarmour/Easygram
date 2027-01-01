/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo.ui

import android.content.SharedPreferences
import io.github.webarmour.videomessagerecorder.camera.RecordingConfig
import org.telegram.easygram.roundvideo.RoundVideoCameraScope
import org.telegram.easygram.roundvideo.RoundVideoCameraSupportQuery
import org.telegram.easygram.roundvideo.RoundVideoDeviceTier
import org.telegram.easygram.roundvideo.RoundVideoPreferenceSanitizer
import org.telegram.easygram.roundvideo.RoundVideoPreferences
import org.telegram.easygram.roundvideo.SizeLimitRiskAssessment
import org.telegram.easygram.roundvideo.SizeLimitRiskLevel
import org.telegram.easygram.roundvideo.SizeLimitSensitiveSetting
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
import org.telegram.easygram.roundvideo.RoundVideoPreferences.PREVIEW_30_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REAR_GL_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RECORDING_START_DELAY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RIGHT_VERTICAL_CONTROLS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SHADING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TAP_TO_FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TONEMAP
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TORCH_ENABLED
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_BITRATE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_QP_MAX
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ZOOM
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import java.util.Locale
import kotlin.math.min

internal interface RoundVideoStringResolver {
    fun getString(resId: Int): String
    fun formatString(resId: Int, vararg args: Any): String
}

internal object LocaleControllerStringResolver : RoundVideoStringResolver {
    override fun getString(resId: Int): String = LocaleController.getString(resId)
    override fun formatString(resId: Int, vararg args: Any): String = LocaleController.formatString(resId, *args)
}

/**
 * Pure formatting, description lookup, row-editability, checkbox-state, and choice-persistence logic
 * for [EasygramRoundVideoSettingsActivity]. Isolated so it can be thoroughly unit-tested on the JVM.
 */
internal object RoundVideoSettingsFormatter {

    val QUALITIES: Array<String> = arrayOf(
        "COMPACT",
        "DEFAULT_TELEGRAM",
        "MEDIUM",
        "HIGH",
        "MAX",
    )

    val QUALITY_LABELS: Array<String> = arrayOf(
        "320 × 320",
        "384 × 384",
        "400 × 400",
        "480 × 480",
        "640 × 640",
    )

    fun descriptionResFor(key: String?): Int = when (key) {
        LIVE_PREVIEW -> R.string.RVDescLivePreview
        MODE -> R.string.RVDescMode
        REMEMBER_LAST_CAMERA -> R.string.RVDescRememberCamera
        RIGHT_VERTICAL_CONTROLS -> R.string.RVDescRightVerticalControls
        PREVIEW_30_FPS -> R.string.RVDescPreview30Fps
        ENABLE_CONCURRENT_PREWARM -> R.string.RVDescEnableConcurrentPrewarm
        CONCURRENT_PREWARM_FPS -> R.string.RVDescConcurrentPrewarmFps
        QUALITY -> R.string.RVDescQuality
        FPS -> R.string.RVDescFps
        BITRATE -> R.string.RVDescBitrate
        MAX_DURATION -> R.string.RVDescDuration
        LOW_LIGHT_BOOST -> R.string.RVDescLowLight
        HOLD_FPS -> R.string.RVDescHoldFps
        AE_PRIORITY -> R.string.RVDescAePriority
        EXPOSURE_MODE -> R.string.RVDescExposureMode
        AE_LOCK -> R.string.RVDescAeLock
        AWB_LOCK -> R.string.RVDescAwbLock
        FACE_AWARE_METERING -> R.string.RVDescFaceAwareMetering
        FACE_AWARE_EXPOSURE -> R.string.RVDescFaceAwareExposure
        EXPOSURE_STEPS -> R.string.RVDescExposureSteps
        AWB -> R.string.RVDescAwb
        FOCUS -> R.string.RVDescFocus
        MANUAL_ISO -> R.string.RVDescIso
        MANUAL_EXPOSURE_US -> R.string.RVDescShutter
        MANUAL_FOCUS_DISTANCE -> R.string.RVDescFocusDistance
        ANTIBANDING -> R.string.RVDescAntibanding
        ZOOM -> R.string.RVDescZoom
        REAR_GL_ZOOM -> R.string.RVDescRearGlZoom
        NOISE -> R.string.RVDescNoise
        STABILIZATION -> R.string.RVDescStabilization
        OPTICAL_STABILIZATION -> R.string.RVDescOpticalStabilization
        EDGE -> R.string.RVDescEdge
        COLOR_CORRECTION -> R.string.RVDescColorCorrection
        TONEMAP -> R.string.RVDescTonemap
        HOT_PIXEL -> R.string.RVDescHotPixel
        SHADING -> R.string.RVDescShading
        DISTORTION -> R.string.RVDescDistortion
        ABERRATION -> R.string.RVDescAberration
        COLOR_TEMPERATURE -> R.string.RVDescColorTemperature
        OVERSAMPLE_SOURCE -> R.string.RVDescOversampleSource
        DOWNSCALE_FILTER -> R.string.RVDescDownscaleFilter
        GL_SHARPENING -> R.string.RVDescGlSharpening
        I_FRAME_INTERVAL -> R.string.RVDescIFrameInterval
        VIDEO_BITRATE_MODE -> R.string.RVDescVideoBitrateMode
        ENCODER_MAX_COMPLEXITY -> R.string.RVDescEncoderMaxComplexity
        ENCODER_OPERATING_RATE -> R.string.RVDescEncoderOperatingRate
        VIDEO_QP_MAX -> R.string.RVDescVideoQpMax
        AUDIO_SOURCE -> R.string.RVDescAudioSource
        AUDIO_CHANNELS -> R.string.RVDescAudioChannels
        AUDIO_BITRATE -> R.string.RVDescAudioBitrate
        AUDIO_NOISE_SUPPRESSOR -> R.string.RVDescAudioNoiseSuppressor
        AUDIO_AUTO_GAIN_CONTROL -> R.string.RVDescAudioAutoGainControl
        PORTRAIT_BOKEH -> R.string.RVDescPortraitBokeh
        INSTANT_ZOOM -> R.string.RVDescInstantZoom
        TORCH_ENABLED -> R.string.RVDescTorchEnabled
        TAP_TO_FOCUS -> R.string.RVDescTapToFocus
        RECORDING_START_DELAY -> R.string.RVDescStartDelay
        else -> 0
    }

    fun formatRowDescription(
        key: String?,
        isAutomatic: Boolean,
        prefs: SharedPreferences,
        support: RoundVideoCameraSupportQuery?,
        automaticConfig: RecordingConfig,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String {
        val resId = descriptionResFor(key)
        if (resId == 0 || key == null) return ""
        val base = strings.getString(resId)
        val quality = if (isAutomatic) {
            null
        } else {
            prefs.getString(QUALITY, RoundVideoPreferences.DEFAULT_QUALITY)
        }
        val fps = if (isAutomatic) {
            automaticConfig.frameRate
        } else {
            prefs.getInt(FPS, RoundVideoPreferences.DEFAULT_FPS)
        }
        val selectedValue = if (isAutomatic) {
            automaticOptionValueFor(key, automaticConfig)
        } else {
            storedOptionValueFor(key, prefs)
        }
        return when (support?.rowCameraScope(key, quality, fps, selectedValue)) {
            RoundVideoCameraScope.REAR_ONLY -> "$base\n${strings.getString(R.string.RVScopeRearOnly)}"
            RoundVideoCameraScope.FRONT_ONLY -> "$base\n${strings.getString(R.string.RVScopeFrontOnly)}"
            else -> base
        }
    }

    private fun automaticOptionValueFor(key: String, config: RecordingConfig): String? = when (key) {
        EXPOSURE_MODE -> config.exposureMode.name
        EXPOSURE_STEPS -> config.exposureCompensationSteps.toString()
        AE_PRIORITY -> config.aePriority.name
        MANUAL_ISO -> config.manualIso.toString()
        MANUAL_EXPOSURE_US -> config.manualExposureTimeUs.toString()
        ANTIBANDING -> config.antibanding.name
        FOCUS -> config.focus.name
        MANUAL_FOCUS_DISTANCE -> RoundVideoPreferenceSanitizer.formatFocusDistanceOption(config.manualFocusDistance)
        ZOOM -> RoundVideoPreferenceSanitizer.formatZoomOption(config.zoomRatio)
        OPTICAL_STABILIZATION -> config.opticalStabilization.name
        STABILIZATION -> config.stabilization.name
        NOISE -> config.noiseReduction.name
        EDGE -> config.edgeEnhancement.name
        TONEMAP -> config.tonemap.name
        COLOR_CORRECTION -> config.colorCorrection.name
        AWB -> config.awb.name
        COLOR_TEMPERATURE -> config.colorTemperatureKelvin.toString()
        DISTORTION -> config.distortionCorrection.name
        SHADING -> config.lensShading.name
        ABERRATION -> config.aberrationCorrection.name
        HOT_PIXEL -> config.hotPixelCorrection.name
        else -> null
    }

    private fun storedOptionValueFor(key: String, prefs: SharedPreferences): String? = when (key) {
        EXPOSURE_MODE -> prefs.getString(EXPOSURE_MODE, "AUTO")
        EXPOSURE_STEPS -> prefs.getInt(EXPOSURE_STEPS, RoundVideoPreferences.DEFAULT_EXPOSURE_STEPS).toString()
        AE_PRIORITY -> prefs.getString(AE_PRIORITY, RoundVideoPreferences.DEFAULT_AE_PRIORITY.name)
        MANUAL_ISO -> prefs.getInt(MANUAL_ISO, 400).toString()
        MANUAL_EXPOSURE_US -> prefs.getInt(MANUAL_EXPOSURE_US, 10_000).toString()
        ANTIBANDING -> prefs.getString(ANTIBANDING, RoundVideoPreferences.DEFAULT_ANTIBANDING.name)
        FOCUS -> prefs.getString(FOCUS, RoundVideoPreferences.DEFAULT_FOCUS.name)
        MANUAL_FOCUS_DISTANCE -> RoundVideoPreferenceSanitizer.formatFocusDistanceOption(
            java.lang.Float.intBitsToFloat(prefs.getInt(MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(0f))),
        )
        ZOOM -> RoundVideoPreferenceSanitizer.formatZoomOption(
            java.lang.Float.intBitsToFloat(
                prefs.getInt(ZOOM, java.lang.Float.floatToIntBits(RoundVideoPreferences.DEFAULT_ZOOM)),
            ),
        )
        OPTICAL_STABILIZATION -> prefs.getString(OPTICAL_STABILIZATION, RoundVideoPreferences.DEFAULT_OPTICAL_STABILIZATION.name)
        STABILIZATION -> prefs.getString(STABILIZATION, RoundVideoPreferences.DEFAULT_STABILIZATION.name)
        NOISE -> prefs.getString(NOISE, RoundVideoPreferences.DEFAULT_NOISE.name)
        EDGE -> prefs.getString(EDGE, RoundVideoPreferences.DEFAULT_EDGE.name)
        TONEMAP -> prefs.getString(TONEMAP, RoundVideoPreferences.DEFAULT_TONEMAP.name)
        COLOR_CORRECTION -> prefs.getString(COLOR_CORRECTION, RoundVideoPreferences.DEFAULT_COLOR_CORRECTION.name)
        AWB -> prefs.getString(AWB, RoundVideoPreferences.DEFAULT_AWB.name)
        COLOR_TEMPERATURE -> prefs.getInt(COLOR_TEMPERATURE, 5000).toString()
        DISTORTION -> prefs.getString(DISTORTION, "FAST")
        SHADING -> prefs.getString(SHADING, "FAST")
        ABERRATION -> prefs.getString(ABERRATION, "FAST")
        HOT_PIXEL -> prefs.getString(HOT_PIXEL, "FAST")
        else -> null
    }

    @JvmOverloads
    fun enumLabelResFor(value: String?, key: String? = null): Int {
        if (key == FOCUS && value == "AUTO") {
            return R.string.RVFocusSingleShot
        }
        return when (value) {
            "OEM_DEFAULT" -> R.string.RVOemDefault
            "OFF" -> R.string.RVOff
            "ON" -> R.string.RVOn
            "AUTO" -> R.string.RVAutomatic
            "FAST" -> R.string.RVFast
            "HIGH_QUALITY" -> R.string.RVHighQuality
            "MINIMAL" -> R.string.RVMinimal
            "CONTINUOUS_VIDEO" -> R.string.RVContinuousFocus
            "MANUAL" -> R.string.RVManual
            "VIDEO" -> R.string.RVForVideo
            "PREVIEW" -> R.string.RVForPreview
            "ISO" -> R.string.RVIsoPriority
            "SHUTTER" -> R.string.RVShutterPriority
            "HZ_50" -> R.string.RV50Hz
            "HZ_60" -> R.string.RV60Hz
            "DAYLIGHT" -> R.string.RVDaylight
            "CLOUDY_DAYLIGHT" -> R.string.RVCloudy
            "INCANDESCENT" -> R.string.RVIncandescent
            "FLUORESCENT" -> R.string.RVFluorescent
            "WARM_FLUORESCENT" -> R.string.RVWarmFluorescent
            "TWILIGHT" -> R.string.RVTwilight
            "SHADE" -> R.string.RVShade
            "CCT" -> R.string.RVColorCorrectionCct
            "BILINEAR" -> R.string.RVDownscaleBilinear
            "SUPERSAMPLED" -> R.string.RVDownscaleSupersampled
            "VBR" -> R.string.RVBitrateModeVbr
            "CBR" -> R.string.RVBitrateModeCbr
            "CQ" -> R.string.RVBitrateModeCq
            "MIC" -> R.string.RVAudioSourceMic
            "CAMCORDER" -> R.string.RVAudioSourceCamcorder
            "VOICE_RECOGNITION" -> R.string.RVAudioSourceVoiceRecognition
            "VOICE_COMMUNICATION" -> R.string.RVAudioSourceVoiceCommunication
            "UNPROCESSED" -> R.string.RVAudioSourceUnprocessed
            else -> 0
        }
    }

    @JvmOverloads
    fun readableEnum(
        value: String?,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
        key: String? = null,
    ): String {
        val resId = enumLabelResFor(value, key)
        return if (resId != 0) {
            strings.getString(resId)
        } else {
            (value ?: "").lowercase(Locale.ROOT).replace('_', ' ')
        }
    }

    fun qualityLabelFor(rawQuality: String?): String {
        // Display legacy selections from older Easygram versions as the new labels.
        val normalized = when (rawQuality) {
            "TELEGRAM" -> "DEFAULT_TELEGRAM"
            "IPHONE_LIKE" -> "MEDIUM"
            "TELEGRAM_NOTE_MAX", "QHD" -> "MAX"
            else -> rawQuality
        }
        for (i in QUALITIES.indices) {
            if (QUALITIES[i] == normalized) return QUALITY_LABELS[i]
        }
        return "640 × 640"
    }

    fun formatAutomaticQuality(width: Int, height: Int): String = "$width × $height"

    fun decimal(value: Float, locale: Locale = Locale.getDefault()): String =
        String.format(locale, "%.1f", value)

    fun secondsLabels(
        vararg seconds: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): Array<String> = Array(seconds.size) { strings.formatString(R.string.RVSeconds, seconds[it]) }

    fun bitrateLabel(
        mbps: Float,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
        locale: Locale = Locale.getDefault(),
    ): String = strings.formatString(R.string.RVMbps, decimal(mbps, locale))

    fun audioBitrateLabel(
        kbps: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String = strings.formatString(R.string.RVKbps, kbps)

    fun fractionLabel(
        denominator: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String = strings.formatString(R.string.RVShutterFraction, denominator)

    fun exposureTimeLabel(
        exposureUs: Long,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String {
        val denominator = when (exposureUs) {
            1_000L -> 1000
            2_000L -> 500
            4_000L -> 250
            8_000L -> 125
            10_000L -> 100
            16_666L, 16_667L -> 60
            33_333L, 33_334L -> 30
            else -> if (exposureUs in 1L..1_000_000L && 1_000_000L % exposureUs == 0L) {
                (1_000_000L / exposureUs).toInt()
            } else {
                0
            }
        }
        return if (denominator > 0) {
            fractionLabel(denominator, strings)
        } else {
            strings.formatString(R.string.RVMicroseconds, exposureUs)
        }
    }

    fun dioptersLabel(
        value: Float,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
        locale: Locale = Locale.getDefault(),
    ): String = strings.formatString(R.string.RVDiopters, decimal(value, locale))

    fun zoomLabel(
        value: Float,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
        locale: Locale = Locale.getDefault(),
    ): String = strings.formatString(R.string.RVZoomValue, decimal(value, locale))

    fun formatDurationLimitInfo(
        isThirtySecondProfile: Boolean,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String = formatDurationLimitInfo(
        maxAllowedSeconds = if (isThirtySecondProfile) 30 else 60,
        strings = strings,
    )

    fun formatDurationLimitInfo(
        maxAllowedSeconds: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String {
        val base = when {
            maxAllowedSeconds <= 30 -> strings.getString(R.string.RVDurationCapInfo)
            maxAllowedSeconds <= 45 -> strings.getString(R.string.RVDurationCap45Info)
            else -> strings.getString(R.string.RVDurationDefaultInfo)
        }
        return base + strings.getString(R.string.RVDurationSizeInfo)
    }

    fun formatVideoQualityGroupNote(
        maxAllowedSeconds: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String {
        val groupSummary = strings.getString(R.string.RVGroupNoteVideoQuality)
        val limitInfo = formatDurationLimitInfo(maxAllowedSeconds, strings)
        return "$groupSummary\n\n$limitInfo"
    }

    fun formatSizeLimitRiskTitle(
        assessment: SizeLimitRiskAssessment,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String = when (assessment.level) {
        SizeLimitRiskLevel.HIGH -> strings.getString(R.string.RVSizeRiskTitleHigh)
        SizeLimitRiskLevel.MODERATE -> strings.getString(R.string.RVSizeRiskTitleModerate)
        SizeLimitRiskLevel.NONE -> ""
    }

    fun formatSizeLimitSensitiveSetting(
        setting: SizeLimitSensitiveSetting,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String = when (setting) {
        SizeLimitSensitiveSetting.BITRATE_MODE -> strings.getString(R.string.RVSizeRiskSettingBitrateMode)
        SizeLimitSensitiveSetting.VIDEO_QP_MAX -> strings.getString(R.string.RVSizeRiskSettingQpMax)
        SizeLimitSensitiveSetting.GL_SHARPENING -> strings.getString(R.string.RVSizeRiskSettingGlSharpening)
        SizeLimitSensitiveSetting.NOISE_REDUCTION -> strings.getString(R.string.RVSizeRiskSettingNoise)
        SizeLimitSensitiveSetting.EDGE_ENHANCEMENT -> strings.getString(R.string.RVSizeRiskSettingEdge)
        SizeLimitSensitiveSetting.VIDEO_BITRATE -> strings.getString(R.string.RVSizeRiskSettingBitrate)
        SizeLimitSensitiveSetting.FPS -> strings.getString(R.string.RVSizeRiskSettingFps)
        SizeLimitSensitiveSetting.QUALITY -> strings.getString(R.string.RVSizeRiskSettingQuality)
        SizeLimitSensitiveSetting.MANUAL_ISO -> strings.getString(R.string.RVSizeRiskSettingIso)
        SizeLimitSensitiveSetting.I_FRAME_INTERVAL -> strings.getString(R.string.RVSizeRiskSettingIFrame)
        SizeLimitSensitiveSetting.AUDIO_BITRATE -> strings.getString(R.string.RVSizeRiskSettingAudioBitrate)
        SizeLimitSensitiveSetting.MAX_DURATION -> strings.getString(R.string.RVSizeRiskSettingDuration)
    }

    fun formatSizeLimitRiskBody(
        assessment: SizeLimitRiskAssessment,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String {
        if (!assessment.hasWarning) return ""
        val items = assessment.sensitiveSettings.joinToString(", ") { setting ->
            formatSizeLimitSensitiveSetting(setting, strings)
        }
        return strings.formatString(R.string.RVSizeRiskBody, items)
    }

    fun sharpeningLabel(
        percent: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String = if (percent <= 0) {
        strings.getString(R.string.RVOff)
    } else {
        strings.formatString(R.string.RVPercent, percent)
    }

    fun qpMaxLabel(
        qp: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String = if (qp <= 0) {
        strings.getString(R.string.RVAutomatic)
    } else {
        strings.formatString(R.string.RVQpLimit, qp)
    }

    fun audioChannelsLabel(
        channels: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String = if (channels >= 2) {
        strings.getString(R.string.RVAudioStereo)
    } else {
        strings.getString(R.string.RVAudioMono)
    }

    fun checkFallbackFor(key: String?): Boolean {
        if (FACE_AWARE_EXPOSURE == key) return false
        return HOLD_FPS == key ||
            FACE_AWARE_METERING == key ||
            ENCODER_OPERATING_RATE == key ||
            INSTANT_ZOOM == key ||
            TAP_TO_FOCUS == key
    }

    fun isRowEditable(
        sdkInt: Int,
        isActionRow: Boolean,
        key: String?,
        isAutomatic: Boolean,
        prefs: SharedPreferences,
        support: RoundVideoCameraSupportQuery?,
    ): Boolean {
        if (sdkInt < 28) return false
        if (LIVE_PREVIEW == key) {
            return support != null && support.rowAvailable(LIVE_PREVIEW)
        }
        if (isActionRow || MODE == key || RIGHT_VERTICAL_CONTROLS == key) return true
        if (REMEMBER_LAST_CAMERA == key) {
            return support != null && support.hasMultipleCameras()
        }
        if (isAutomatic) return false
        if (MAX_DURATION == key || PREVIEW_30_FPS == key) return true
        if (ENABLE_CONCURRENT_PREWARM == key) {
            return support != null && support.isPrewarmAvailable()
        }
        if (CONCURRENT_PREWARM_FPS == key) {
            return support != null && support.rowAvailable(CONCURRENT_PREWARM_FPS) &&
                prefs.getBoolean(ENABLE_CONCURRENT_PREWARM, false)
        }
        val currentFps = prefs.getInt(FPS, 30)
        if (HOLD_FPS == key) {
            return support != null && support.canHoldFps(currentFps)
        }
        if (OVERSAMPLE_SOURCE == key) {
            val currentQuality = prefs.getString(QUALITY, RoundVideoPreferences.DEFAULT_QUALITY)
            return support != null && support.canOversampleSource(currentQuality, currentFps)
        }
        if (PORTRAIT_BOKEH == key) {
            if (sdkInt < 30) return false
            val currentQuality = prefs.getString(QUALITY, RoundVideoPreferences.DEFAULT_QUALITY)
            return support != null && support.canPortraitBokeh(currentQuality, currentFps)
        }
        if (INSTANT_ZOOM == key && sdkInt < 34) return false
        if (TAP_TO_FOCUS == key && "MANUAL" == prefs.getString(FOCUS, "CONTINUOUS_VIDEO")) return false
        if (VIDEO_QP_MAX == key) {
            if (sdkInt < 31) return false
            val bitrateMode = prefs.getString(VIDEO_BITRATE_MODE, RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name)
            if ("CQ" == bitrateMode) return false
        }
        if (AUDIO_NOISE_SUPPRESSOR == key || AUDIO_AUTO_GAIN_CONTROL == key) {
            val audioSource = prefs.getString(AUDIO_SOURCE, RoundVideoPreferences.DEFAULT_AUDIO_SOURCE.name)
            if ("UNPROCESSED" == audioSource) return false
        }
        val manualExposure = "MANUAL" == prefs.getString(EXPOSURE_MODE, "AUTO")
        if (manualExposure && (
                EXPOSURE_STEPS == key || AE_PRIORITY == key ||
                    AE_LOCK == key || LOW_LIGHT_BOOST == key ||
                    FACE_AWARE_EXPOSURE == key
                )
        ) {
            return false
        }
        if (LOW_LIGHT_BOOST == key && currentFps > 30) return false
        if (AE_PRIORITY == key && prefs.getBoolean(LOW_LIGHT_BOOST, false)) return false
        val priority = prefs.getString(AE_PRIORITY, "OFF")
        if (MANUAL_ISO == key && !manualExposure && "ISO" != priority) return false
        if (MANUAL_EXPOSURE_US == key && !manualExposure && "SHUTTER" != priority) return false
        val colorCorrection = prefs.getString(COLOR_CORRECTION, "HIGH_QUALITY")
        if ((AWB == key || AWB_LOCK == key) && "CCT" == colorCorrection) return false
        if (MANUAL_FOCUS_DISTANCE == key && "MANUAL" != prefs.getString(FOCUS, "CONTINUOUS_VIDEO")) return false
        if (COLOR_TEMPERATURE == key && "CCT" != colorCorrection) return false
        // AE-by-face only has any effect while AF-by-face (the master face-detection switch) is
        // also on and AE is not locked.
        if (FACE_AWARE_EXPOSURE == key && (
                !prefs.getBoolean(FACE_AWARE_METERING, RoundVideoPreferences.DEFAULT_FACE_AWARE_METERING) ||
                    prefs.getBoolean(AE_LOCK, false)
                )
        ) {
            return false
        }
        return support != null && key != null && support.rowAvailable(key)
    }

    fun isRowChecked(
        key: String?,
        isAutomatic: Boolean,
        prefs: SharedPreferences,
        support: RoundVideoCameraSupportQuery?,
        automaticConfig: RecordingConfig,
    ): Boolean {
        if (!isAutomatic) {
            if (ENABLE_CONCURRENT_PREWARM == key && (support == null || !support.isPrewarmAvailable())) {
                return false
            }
            if (FACE_AWARE_METERING == key && (support == null || !support.isFaceMeteringAvailable())) {
                return false
            }
            if (FACE_AWARE_EXPOSURE == key && (
                    support == null || !support.isFaceExposureAvailable() ||
                        !prefs.getBoolean(FACE_AWARE_METERING, RoundVideoPreferences.DEFAULT_FACE_AWARE_METERING)
                    )
            ) {
                return false
            }
            if (HOLD_FPS == key && (support == null || !support.canHoldFps(prefs.getInt(FPS, 30)))) {
                return false
            }
            if (OVERSAMPLE_SOURCE == key && (
                    support == null || !support.canOversampleSource(
                        prefs.getString(QUALITY, RoundVideoPreferences.DEFAULT_QUALITY),
                        prefs.getInt(FPS, 30),
                    )
                    )
            ) {
                return false
            }
            if (ENCODER_MAX_COMPLEXITY == key && (support == null || !support.rowAvailable(ENCODER_MAX_COMPLEXITY))) {
                return false
            }
            if ((AUDIO_NOISE_SUPPRESSOR == key || AUDIO_AUTO_GAIN_CONTROL == key) && (
                    support == null || !support.rowAvailable(key) ||
                        "UNPROCESSED" == prefs.getString(AUDIO_SOURCE, RoundVideoPreferences.DEFAULT_AUDIO_SOURCE.name)
                    )
            ) {
                return false
            }
            if (LOW_LIGHT_BOOST == key && (
                    support == null || !support.optionAvailable(LOW_LIGHT_BOOST, "true") ||
                        prefs.getInt(FPS, 30) > 30
                    )
            ) {
                return false
            }
            if ((AE_LOCK == key || AWB_LOCK == key) && (support == null || !support.optionAvailable(key, "true"))) {
                return false
            }
            if (REAR_GL_ZOOM == key && (support == null || !support.rowAvailable(REAR_GL_ZOOM))) {
                return false
            }
            if (PORTRAIT_BOKEH == key && (
                    support == null || !support.canPortraitBokeh(
                        prefs.getString(QUALITY, RoundVideoPreferences.DEFAULT_QUALITY),
                        prefs.getInt(FPS, 30),
                    )
                    )
            ) {
                return false
            }
            if ((INSTANT_ZOOM == key || TORCH_ENABLED == key) && (support == null || !support.rowAvailable(key))) {
                return false
            }
            if (TAP_TO_FOCUS == key && (
                    support == null || !support.rowAvailable(TAP_TO_FOCUS) ||
                        "MANUAL" == prefs.getString(FOCUS, "CONTINUOUS_VIDEO")
                    )
            ) {
                return false
            }
            val fallback = checkFallbackFor(key)
            return prefs.getBoolean(key, fallback)
        }
        return when (key) {
            HOLD_FPS -> automaticConfig.holdFpsInLowLight
            LOW_LIGHT_BOOST -> automaticConfig.lowLightBoost
            AE_LOCK -> automaticConfig.aeLock
            AWB_LOCK -> automaticConfig.awbLock
            ENABLE_CONCURRENT_PREWARM -> automaticConfig.enableConcurrentPrewarm
            FACE_AWARE_METERING -> automaticConfig.faceAwareMetering
            FACE_AWARE_EXPOSURE -> automaticConfig.faceAwareExposure
            OVERSAMPLE_SOURCE -> automaticConfig.oversampleSource
            ENCODER_MAX_COMPLEXITY -> automaticConfig.encoderMaxComplexity
            ENCODER_OPERATING_RATE -> automaticConfig.encoderOperatingRate
            AUDIO_NOISE_SUPPRESSOR -> automaticConfig.audioNoiseSuppressor
            AUDIO_AUTO_GAIN_CONTROL -> automaticConfig.audioAutoGainControl
            PORTRAIT_BOKEH -> automaticConfig.portraitBokeh
            INSTANT_ZOOM -> automaticConfig.instantZoom
            TORCH_ENABLED -> automaticConfig.torchEnabled
            TAP_TO_FOCUS -> automaticConfig.tapToFocusEnabled
            REAR_GL_ZOOM -> automaticConfig.enableRearGlZoom
            REMEMBER_LAST_CAMERA -> prefs.getBoolean(REMEMBER_LAST_CAMERA, false)
            RIGHT_VERTICAL_CONTROLS -> prefs.getBoolean(RIGHT_VERTICAL_CONTROLS, RoundVideoPreferences.DEFAULT_RIGHT_VERTICAL_CONTROLS)
            PREVIEW_30_FPS -> prefs.getBoolean(PREVIEW_30_FPS, RoundVideoPreferences.DEFAULT_PREVIEW_30_FPS)
            else -> false
        }
    }

    /** AUTO shows the shared preferred profile; actual capture may use device fallbacks. */
    @JvmOverloads
    fun formatAutomaticValue(
        key: String?,
        automaticConfig: RecordingConfig,
        startDelayMs: Long,
        maxDurationSec: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
        locale: Locale = Locale.getDefault(),
        activePreset: RoundVideoDeviceTier? = null,
    ): String = when (key) {
        MODE -> if (activePreset != null) {
            strings.getString(presetLabelRes(activePreset))
        } else {
            strings.getString(R.string.RVAutomatic)
        }
        QUALITY -> formatAutomaticQuality(automaticConfig.outputSize.width, automaticConfig.outputSize.height)
        FPS -> "${automaticConfig.frameRate} FPS"
        CONCURRENT_PREWARM_FPS -> "${automaticConfig.concurrentPrewarmFps} FPS"
        BITRATE -> bitrateLabel(automaticConfig.videoBitrate / 1_000_000f, strings, locale)
        AE_PRIORITY -> readableEnum(automaticConfig.aePriority.name, strings)
        EXPOSURE_MODE -> readableEnum(automaticConfig.exposureMode.name, strings)
        MANUAL_ISO -> "ISO ${automaticConfig.manualIso}"
        MANUAL_EXPOSURE_US -> exposureTimeLabel(automaticConfig.manualExposureTimeUs, strings)
        MANUAL_FOCUS_DISTANCE -> dioptersLabel(automaticConfig.manualFocusDistance, strings, locale)
        EXPOSURE_STEPS -> strings.formatString(R.string.RVSteps, automaticConfig.exposureCompensationSteps)
        AWB -> readableEnum(automaticConfig.awb.name, strings, AWB)
        FOCUS -> readableEnum(automaticConfig.focus.name, strings, FOCUS)
        ANTIBANDING -> readableEnum(automaticConfig.antibanding.name, strings)
        ZOOM -> zoomLabel(automaticConfig.zoomRatio, strings, locale)
        NOISE -> readableEnum(automaticConfig.noiseReduction.name, strings)
        STABILIZATION -> readableEnum(automaticConfig.stabilization.name, strings)
        OPTICAL_STABILIZATION -> readableEnum(automaticConfig.opticalStabilization.name, strings)
        EDGE -> readableEnum(automaticConfig.edgeEnhancement.name, strings)
        COLOR_CORRECTION -> readableEnum(automaticConfig.colorCorrection.name, strings)
        TONEMAP -> readableEnum(automaticConfig.tonemap.name, strings)
        HOT_PIXEL -> readableEnum(automaticConfig.hotPixelCorrection.name, strings)
        SHADING -> readableEnum(automaticConfig.lensShading.name, strings)
        DISTORTION -> readableEnum(automaticConfig.distortionCorrection.name, strings)
        ABERRATION -> readableEnum(automaticConfig.aberrationCorrection.name, strings)
        COLOR_TEMPERATURE -> "${automaticConfig.colorTemperatureKelvin} K"
        DOWNSCALE_FILTER -> readableEnum(automaticConfig.downscaleFilter.name, strings)
        GL_SHARPENING -> sharpeningLabel((automaticConfig.glSharpening * 100f).toInt(), strings)
        I_FRAME_INTERVAL -> strings.formatString(R.string.RVSeconds, automaticConfig.iFrameIntervalSeconds)
        VIDEO_BITRATE_MODE -> readableEnum(automaticConfig.videoBitrateMode.name, strings)
        VIDEO_QP_MAX -> qpMaxLabel(automaticConfig.videoQpMax, strings)
        AUDIO_SOURCE -> readableEnum(automaticConfig.audioSource.name, strings)
        AUDIO_CHANNELS -> audioChannelsLabel(automaticConfig.audioChannels, strings)
        AUDIO_BITRATE -> audioBitrateLabel(automaticConfig.audioBitrate / 1000, strings)
        RECORDING_START_DELAY -> strings.formatString(R.string.RVMilliseconds, startDelayMs)
        MAX_DURATION -> strings.formatString(R.string.RVSeconds, maxDurationSec)
        else -> ""
    }

    fun formatManualValue(
        key: String?,
        p: SharedPreferences,
        startDelayMs: Long,
        maxDurationSec: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
        locale: Locale = Locale.getDefault(),
    ): String = when (key) {
        MODE -> formatModeValue(p, strings)
        QUALITY -> qualityLabelFor(p.getString(QUALITY, "MAX"))
        FPS -> "${p.getInt(FPS, 60)} FPS"
        CONCURRENT_PREWARM_FPS -> {
            var fps = 30
            try {
                fps = p.getInt(CONCURRENT_PREWARM_FPS, 30)
            } catch (_: Exception) {
                try {
                    fps = p.getString(CONCURRENT_PREWARM_FPS, "30")?.toInt() ?: 30
                } catch (_: Exception) {
                }
                p.edit().putInt(CONCURRENT_PREWARM_FPS, fps).apply()
            }
            "$fps FPS"
        }
        BITRATE -> {
            val bps = min(2_000_000, p.getInt(BITRATE, 2_000_000))
            bitrateLabel(bps / 1_000_000f, strings, locale)
        }
        AE_PRIORITY -> readableEnum(p.getString(AE_PRIORITY, "OFF"), strings)
        EXPOSURE_MODE -> readableEnum(p.getString(EXPOSURE_MODE, "AUTO"), strings)
        AE_LOCK -> if (p.getBoolean(AE_LOCK, false)) strings.getString(R.string.RVOn) else strings.getString(R.string.RVOff)
        AWB_LOCK -> if (p.getBoolean(AWB_LOCK, false)) strings.getString(R.string.RVOn) else strings.getString(R.string.RVOff)
        MANUAL_ISO -> "ISO ${p.getInt(MANUAL_ISO, 400)}"
        MANUAL_EXPOSURE_US -> exposureTimeLabel(p.getInt(MANUAL_EXPOSURE_US, 10000).toLong(), strings)
        MANUAL_FOCUS_DISTANCE -> dioptersLabel(
            java.lang.Float.intBitsToFloat(p.getInt(MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(0f))),
            strings,
            locale,
        )
        EXPOSURE_STEPS -> strings.formatString(R.string.RVSteps, p.getInt(EXPOSURE_STEPS, -4))
        AWB -> readableEnum(p.getString(AWB, "AUTO"), strings, AWB)
        FOCUS -> readableEnum(p.getString(FOCUS, "CONTINUOUS_VIDEO"), strings, FOCUS)
        ANTIBANDING -> readableEnum(p.getString(ANTIBANDING, "AUTO"), strings, ANTIBANDING)
        ZOOM -> zoomLabel(
            java.lang.Float.intBitsToFloat(p.getInt(ZOOM, java.lang.Float.floatToIntBits(0.8f))),
            strings,
            locale,
        )
        NOISE -> readableEnum(p.getString(NOISE, "OFF"), strings, NOISE)
        STABILIZATION -> readableEnum(p.getString(STABILIZATION, "OEM_DEFAULT"), strings, STABILIZATION)
        OPTICAL_STABILIZATION -> readableEnum(
            p.getString(OPTICAL_STABILIZATION, RoundVideoPreferences.DEFAULT_OPTICAL_STABILIZATION.name),
            strings,
            OPTICAL_STABILIZATION,
        )
        EDGE -> readableEnum(p.getString(EDGE, "HIGH_QUALITY"), strings)
        COLOR_CORRECTION -> readableEnum(p.getString(COLOR_CORRECTION, "HIGH_QUALITY"), strings)
        TONEMAP -> readableEnum(p.getString(TONEMAP, "HIGH_QUALITY"), strings)
        HOT_PIXEL -> readableEnum(p.getString(HOT_PIXEL, "FAST"), strings)
        SHADING -> readableEnum(p.getString(SHADING, "FAST"), strings)
        DISTORTION -> readableEnum(p.getString(DISTORTION, "FAST"), strings)
        ABERRATION -> readableEnum(p.getString(ABERRATION, "FAST"), strings)
        COLOR_TEMPERATURE -> "${p.getInt(COLOR_TEMPERATURE, 5000)} K"
        DOWNSCALE_FILTER -> readableEnum(
            p.getString(DOWNSCALE_FILTER, RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER.name),
            strings,
        )
        GL_SHARPENING -> sharpeningLabel(
            p.getInt(GL_SHARPENING, RoundVideoPreferences.DEFAULT_GL_SHARPENING),
            strings,
        )
        I_FRAME_INTERVAL -> strings.formatString(
            R.string.RVSeconds,
            p.getInt(I_FRAME_INTERVAL, RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL),
        )
        VIDEO_BITRATE_MODE -> readableEnum(
            p.getString(VIDEO_BITRATE_MODE, RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name),
            strings,
        )
        VIDEO_QP_MAX -> qpMaxLabel(
            p.getInt(VIDEO_QP_MAX, RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX),
            strings,
        )
        AUDIO_SOURCE -> readableEnum(
            p.getString(AUDIO_SOURCE, RoundVideoPreferences.DEFAULT_AUDIO_SOURCE.name),
            strings,
        )
        AUDIO_CHANNELS -> audioChannelsLabel(
            p.getInt(AUDIO_CHANNELS, RoundVideoPreferences.DEFAULT_AUDIO_CHANNELS),
            strings,
        )
        AUDIO_BITRATE -> audioBitrateLabel(p.getInt(AUDIO_BITRATE, 128_000) / 1000, strings)
        RECORDING_START_DELAY -> strings.formatString(R.string.RVMilliseconds, startDelayMs)
        MAX_DURATION -> strings.formatString(R.string.RVSeconds, maxDurationSec)
        else -> ""
    }

    fun filterAvailableChoices(
        key: String,
        labels: Array<String>,
        values: Array<String>,
        support: RoundVideoCameraSupportQuery?,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): Pair<Array<String>, Array<String>> {
        require(labels.size == values.size) { "Unequal choices" }
        val availableLabels = ArrayList<String>(labels.size)
        val availableValues = ArrayList<String>(values.size)
        for (i in values.indices) {
            if (support == null || support.optionAvailable(key, values[i])) {
                val baseLabel = labels[i]
                val displayLabel = when (support?.optionCameraScope(key, values[i])) {
                    RoundVideoCameraScope.REAR_ONLY -> strings.formatString(R.string.RVChoiceRearOnly, baseLabel)
                    RoundVideoCameraScope.FRONT_ONLY -> strings.formatString(R.string.RVChoiceFrontOnly, baseLabel)
                    else -> baseLabel
                }
                availableLabels.add(displayLabel)
                availableValues.add(values[i])
            }
        }
        return availableLabels.toTypedArray() to availableValues.toTypedArray()
    }

    fun formatModeValue(
        p: SharedPreferences,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String {
        if (!p.getBoolean(MODE, true)) {
            return strings.getString(R.string.RVAutomatic)
        }
        return when (RoundVideoDeviceTier.fromStorageValue(p.getString(RoundVideoPreferences.SELECTED_PRESET, null))) {
            RoundVideoDeviceTier.FLAGSHIP -> strings.getString(R.string.RVPresetFlagship)
            RoundVideoDeviceTier.MIDRANGE -> strings.getString(R.string.RVPresetMidrange)
            RoundVideoDeviceTier.BUDGET -> strings.getString(R.string.RVPresetBudget)
            null -> strings.getString(R.string.RVManualSettings)
        }
    }

    fun presetLabelRes(tier: RoundVideoDeviceTier): Int = when (tier) {
        RoundVideoDeviceTier.FLAGSHIP -> R.string.RVPresetFlagship
        RoundVideoDeviceTier.MIDRANGE -> R.string.RVPresetMidrange
        RoundVideoDeviceTier.BUDGET -> R.string.RVPresetBudget
    }

    fun saveChoice(prefs: SharedPreferences, key: String, selected: String) {
        val edit = prefs.edit()
        when (key) {
            MODE -> {
                edit.putBoolean(key, selected.toBoolean())
                edit.remove(RoundVideoPreferences.SELECTED_PRESET)
            }
            FPS, CONCURRENT_PREWARM_FPS, BITRATE, MAX_DURATION, EXPOSURE_STEPS,
            MANUAL_ISO, MANUAL_EXPOSURE_US, COLOR_TEMPERATURE, AUDIO_BITRATE,
            GL_SHARPENING, I_FRAME_INTERVAL, VIDEO_QP_MAX, AUDIO_CHANNELS,
            -> {
                edit.putInt(key, selected.toInt())
                edit.remove(RoundVideoPreferences.SELECTED_PRESET)
            }
            ZOOM, MANUAL_FOCUS_DISTANCE -> {
                edit.putInt(key, java.lang.Float.floatToIntBits(selected.toFloat()))
                edit.remove(RoundVideoPreferences.SELECTED_PRESET)
            }
            else -> {
                edit.putString(key, selected)
                edit.remove(RoundVideoPreferences.SELECTED_PRESET)
            }
        }
        edit.apply()
        RoundVideoPreferences.invalidateRecordingModeCache()
    }

    fun selectedChoiceIndex(
        key: String,
        values: Array<String>,
        prefs: SharedPreferences,
        maxDurationSec: Int = RoundVideoPreferences.DEFAULT_MAX_DURATION_SECONDS,
    ): Int {
        if (values.isEmpty()) return -1
        if (key == ZOOM || key == MANUAL_FOCUS_DISTANCE) {
            val defaultFloat = if (key == ZOOM) RoundVideoPreferences.DEFAULT_ZOOM else 0f
            val storedFloat = java.lang.Float.intBitsToFloat(
                prefs.getInt(key, java.lang.Float.floatToIntBits(defaultFloat)),
            )
            return values.indexOfFirst { candidate ->
                val parsed = candidate.toFloatOrNull()
                parsed != null && kotlin.math.abs(parsed - storedFloat) < 0.01f
            }
        }
        val current = when (key) {
            MODE -> prefs.getBoolean(MODE, RoundVideoPreferences.DEFAULT_MANUAL_MODE).toString()
            QUALITY -> when (val raw = prefs.getString(QUALITY, RoundVideoPreferences.DEFAULT_QUALITY)) {
                "TELEGRAM" -> "DEFAULT_TELEGRAM"
                "IPHONE_LIKE" -> "MEDIUM"
                "TELEGRAM_NOTE_MAX", "QHD" -> "MAX"
                else -> raw ?: RoundVideoPreferences.DEFAULT_QUALITY
            }
            FPS -> prefs.getInt(FPS, RoundVideoPreferences.DEFAULT_FPS).toString()
            CONCURRENT_PREWARM_FPS -> {
                try {
                    prefs.getInt(CONCURRENT_PREWARM_FPS, RoundVideoPreferences.DEFAULT_CONCURRENT_PREWARM_FPS).toString()
                } catch (_: Exception) {
                    prefs.getString(CONCURRENT_PREWARM_FPS, RoundVideoPreferences.DEFAULT_CONCURRENT_PREWARM_FPS.toString())
                        ?: RoundVideoPreferences.DEFAULT_CONCURRENT_PREWARM_FPS.toString()
                }
            }
            BITRATE -> min(RoundVideoPreferences.MAX_BITRATE, prefs.getInt(BITRATE, RoundVideoPreferences.DEFAULT_BITRATE)).toString()
            MAX_DURATION -> maxDurationSec.toString()
            EXPOSURE_STEPS -> prefs.getInt(EXPOSURE_STEPS, RoundVideoPreferences.DEFAULT_EXPOSURE_STEPS).toString()
            MANUAL_ISO -> prefs.getInt(MANUAL_ISO, 400).toString()
            MANUAL_EXPOSURE_US -> prefs.getInt(MANUAL_EXPOSURE_US, 10_000).toString()
            COLOR_TEMPERATURE -> prefs.getInt(COLOR_TEMPERATURE, 5000).toString()
            GL_SHARPENING -> prefs.getInt(GL_SHARPENING, RoundVideoPreferences.DEFAULT_GL_SHARPENING).toString()
            I_FRAME_INTERVAL -> prefs.getInt(I_FRAME_INTERVAL, RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL).toString()
            VIDEO_QP_MAX -> prefs.getInt(VIDEO_QP_MAX, RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX).toString()
            AUDIO_CHANNELS -> prefs.getInt(AUDIO_CHANNELS, RoundVideoPreferences.DEFAULT_AUDIO_CHANNELS).toString()
            AUDIO_BITRATE -> prefs.getInt(AUDIO_BITRATE, RoundVideoPreferences.DEFAULT_AUDIO_BITRATE).toString()
            AE_PRIORITY -> prefs.getString(AE_PRIORITY, RoundVideoPreferences.DEFAULT_AE_PRIORITY.name)
            EXPOSURE_MODE -> prefs.getString(EXPOSURE_MODE, "AUTO")
            AWB -> prefs.getString(AWB, RoundVideoPreferences.DEFAULT_AWB.name)
            FOCUS -> prefs.getString(FOCUS, RoundVideoPreferences.DEFAULT_FOCUS.name)
            ANTIBANDING -> prefs.getString(ANTIBANDING, RoundVideoPreferences.DEFAULT_ANTIBANDING.name)
            NOISE -> prefs.getString(NOISE, RoundVideoPreferences.DEFAULT_NOISE.name)
            STABILIZATION -> prefs.getString(STABILIZATION, RoundVideoPreferences.DEFAULT_STABILIZATION.name)
            OPTICAL_STABILIZATION -> prefs.getString(OPTICAL_STABILIZATION, RoundVideoPreferences.DEFAULT_OPTICAL_STABILIZATION.name)
            EDGE -> prefs.getString(EDGE, RoundVideoPreferences.DEFAULT_EDGE.name)
            COLOR_CORRECTION -> prefs.getString(COLOR_CORRECTION, RoundVideoPreferences.DEFAULT_COLOR_CORRECTION.name)
            TONEMAP -> prefs.getString(TONEMAP, RoundVideoPreferences.DEFAULT_TONEMAP.name)
            HOT_PIXEL -> prefs.getString(HOT_PIXEL, "FAST")
            SHADING -> prefs.getString(SHADING, "FAST")
            DISTORTION -> prefs.getString(DISTORTION, "FAST")
            ABERRATION -> prefs.getString(ABERRATION, "FAST")
            DOWNSCALE_FILTER -> prefs.getString(DOWNSCALE_FILTER, RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER.name)
            VIDEO_BITRATE_MODE -> prefs.getString(VIDEO_BITRATE_MODE, RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name)
            AUDIO_SOURCE -> prefs.getString(AUDIO_SOURCE, RoundVideoPreferences.DEFAULT_AUDIO_SOURCE.name)
            else -> prefs.getString(key, null)
        }
        return values.indexOfFirst { it == current }
    }
}
