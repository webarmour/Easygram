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
import org.telegram.easygram.roundvideo.RoundVideoCameraSupportQuery
import org.telegram.easygram.roundvideo.RoundVideoPreferences
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ABERRATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AE_LOCK
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AE_PRIORITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ANTIBANDING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AWB
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AWB_LOCK
import org.telegram.easygram.roundvideo.RoundVideoPreferences.BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLOR_CORRECTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLOR_TEMPERATURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.CONCURRENT_PREWARM_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DISTORTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EDGE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_STEPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FACE_AWARE_EXPOSURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FACE_AWARE_METERING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.HOLD_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.HOT_PIXEL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.LOW_LIGHT_BOOST
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_EXPOSURE_US
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_FOCUS_DISTANCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_ISO
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MAX_DURATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.NOISE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.OPTICAL_STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REAR_GL_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RECORDING_START_DELAY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SHADING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TONEMAP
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
        MODE -> R.string.RVDescMode
        REMEMBER_LAST_CAMERA -> R.string.RVDescRememberCamera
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
        AUDIO_BITRATE -> R.string.RVDescAudioBitrate
        RECORDING_START_DELAY -> R.string.RVDescStartDelay
        else -> 0
    }

    fun enumLabelResFor(value: String?): Int = when (value) {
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
        "CCT" -> R.string.RVColorTemperature
        else -> 0
    }

    fun readableEnum(
        value: String?,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
    ): String {
        val resId = enumLabelResFor(value)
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
    ): String {
        val base = if (isThirtySecondProfile) {
            strings.getString(R.string.RVDurationCapInfo)
        } else {
            strings.getString(R.string.RVDurationDefaultInfo)
        }
        return base + strings.getString(R.string.RVDurationSizeInfo)
    }

    fun checkFallbackFor(key: String?): Boolean {
        if (FACE_AWARE_EXPOSURE == key) return false
        return HOLD_FPS == key || FACE_AWARE_METERING == key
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
        if (isActionRow || MODE == key) return true
        if (isAutomatic) return false
        if (REMEMBER_LAST_CAMERA == key) {
            return support != null && support.hasMultipleCameras()
        }
        if (MAX_DURATION == key) return true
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
            val fallback = HOLD_FPS == key || FACE_AWARE_METERING == key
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
            REMEMBER_LAST_CAMERA -> prefs.getBoolean(REMEMBER_LAST_CAMERA, false)
            else -> false
        }
    }

    /** AUTO shows the shared preferred profile; actual capture may use device fallbacks. */
    fun formatAutomaticValue(
        key: String?,
        automaticConfig: RecordingConfig,
        startDelayMs: Long,
        maxDurationSec: Int,
        strings: RoundVideoStringResolver = LocaleControllerStringResolver,
        locale: Locale = Locale.getDefault(),
    ): String = when (key) {
        MODE -> strings.getString(R.string.RVAutomatic)
        QUALITY -> formatAutomaticQuality(automaticConfig.outputSize.width, automaticConfig.outputSize.height)
        FPS -> "${automaticConfig.frameRate} FPS"
        CONCURRENT_PREWARM_FPS -> "${automaticConfig.concurrentPrewarmFps} FPS"
        BITRATE -> bitrateLabel(automaticConfig.videoBitrate / 1_000_000f, strings, locale)
        AE_PRIORITY -> readableEnum(automaticConfig.aePriority.name, strings)
        EXPOSURE_MODE -> readableEnum(automaticConfig.exposureMode.name, strings)
        MANUAL_ISO -> "ISO ${automaticConfig.manualIso}"
        MANUAL_EXPOSURE_US -> strings.formatString(R.string.RVMicroseconds, automaticConfig.manualExposureTimeUs)
        MANUAL_FOCUS_DISTANCE -> dioptersLabel(automaticConfig.manualFocusDistance, strings, locale)
        EXPOSURE_STEPS -> strings.formatString(R.string.RVSteps, automaticConfig.exposureCompensationSteps)
        AWB -> readableEnum(automaticConfig.awb.name, strings)
        FOCUS -> readableEnum(automaticConfig.focus.name, strings)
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
        MODE -> if (p.getBoolean(MODE, true)) {
            strings.getString(R.string.RVManualSettings)
        } else {
            strings.getString(R.string.RVAutomatic)
        }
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
        MANUAL_EXPOSURE_US -> strings.formatString(R.string.RVMicroseconds, p.getInt(MANUAL_EXPOSURE_US, 10000))
        MANUAL_FOCUS_DISTANCE -> dioptersLabel(
            java.lang.Float.intBitsToFloat(p.getInt(MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(0f))),
            strings,
            locale,
        )
        EXPOSURE_STEPS -> strings.formatString(R.string.RVSteps, p.getInt(EXPOSURE_STEPS, -4))
        AWB -> readableEnum(p.getString(AWB, "AUTO"), strings)
        FOCUS -> readableEnum(p.getString(FOCUS, "CONTINUOUS_VIDEO"), strings)
        ANTIBANDING -> readableEnum(p.getString(ANTIBANDING, "AUTO"), strings)
        ZOOM -> zoomLabel(
            java.lang.Float.intBitsToFloat(p.getInt(ZOOM, java.lang.Float.floatToIntBits(0.8f))),
            strings,
            locale,
        )
        NOISE -> readableEnum(p.getString(NOISE, "OFF"), strings)
        STABILIZATION -> readableEnum(p.getString(STABILIZATION, "OEM_DEFAULT"), strings)
        OPTICAL_STABILIZATION -> readableEnum(p.getString(OPTICAL_STABILIZATION, "ON"), strings)
        EDGE -> readableEnum(p.getString(EDGE, "HIGH_QUALITY"), strings)
        COLOR_CORRECTION -> readableEnum(p.getString(COLOR_CORRECTION, "HIGH_QUALITY"), strings)
        TONEMAP -> readableEnum(p.getString(TONEMAP, "HIGH_QUALITY"), strings)
        HOT_PIXEL -> readableEnum(p.getString(HOT_PIXEL, "FAST"), strings)
        SHADING -> readableEnum(p.getString(SHADING, "FAST"), strings)
        DISTORTION -> readableEnum(p.getString(DISTORTION, "FAST"), strings)
        ABERRATION -> readableEnum(p.getString(ABERRATION, "FAST"), strings)
        COLOR_TEMPERATURE -> "${p.getInt(COLOR_TEMPERATURE, 5000)} K"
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
    ): Pair<Array<String>, Array<String>> {
        require(labels.size == values.size) { "Unequal choices" }
        val availableLabels = ArrayList<String>(labels.size)
        val availableValues = ArrayList<String>(values.size)
        for (i in values.indices) {
            if (support == null || support.optionAvailable(key, values[i])) {
                availableLabels.add(labels[i])
                availableValues.add(values[i])
            }
        }
        return availableLabels.toTypedArray() to availableValues.toTypedArray()
    }

    fun saveChoice(prefs: SharedPreferences, key: String, selected: String) {
        val edit = prefs.edit()
        when (key) {
            MODE -> edit.putBoolean(key, selected.toBoolean())
            FPS, CONCURRENT_PREWARM_FPS, BITRATE, MAX_DURATION, EXPOSURE_STEPS,
            MANUAL_ISO, MANUAL_EXPOSURE_US, COLOR_TEMPERATURE, AUDIO_BITRATE,
            -> edit.putInt(key, selected.toInt())
            ZOOM, MANUAL_FOCUS_DISTANCE -> edit.putInt(key, java.lang.Float.floatToIntBits(selected.toFloat()))
            else -> edit.putString(key, selected)
        }
        edit.apply()
    }
}
