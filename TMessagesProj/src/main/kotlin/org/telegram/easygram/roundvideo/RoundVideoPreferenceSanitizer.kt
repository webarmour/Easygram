/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale
import kotlin.math.abs

/** Indicates whether a camera-specific setting/option applies to both cameras or only one. */
enum class RoundVideoCameraScope {
    BOTH,
    REAR_ONLY,
    FRONT_ONLY,
}

/**
 * Capability query abstraction over [RoundVideoCameraSupport] so preference sanitization
 * can be verified exhaustively in JVM unit tests without Camera2 hardware.
 */
internal interface RoundVideoCameraSupportQuery {
    fun optionAvailable(key: String, value: String): Boolean
    fun rowAvailable(key: String): Boolean
    fun firstSupported(key: String, fallback: String, vararg candidates: String): String
    fun canHoldFps(fps: Int): Boolean
    fun canOversampleSource(quality: String?, fps: Int): Boolean
    fun canPortraitBokeh(quality: String?, fps: Int): Boolean
    fun canSupportQualityAtFps(quality: String?, fps: Int): Boolean = true
    fun isPrewarmAvailable(): Boolean
    fun hasMultipleCameras(): Boolean
    fun isFaceMeteringAvailable(): Boolean
    fun isFaceExposureAvailable(): Boolean

    fun optionCameraScope(key: String, value: String): RoundVideoCameraScope = RoundVideoCameraScope.BOTH

    fun rowCameraScope(
        key: String,
        quality: String? = null,
        fps: Int = 30,
        selectedValue: String? = null,
    ): RoundVideoCameraScope = RoundVideoCameraScope.BOTH
}

internal fun RoundVideoCameraSupport.asQuery(): RoundVideoCameraSupportQuery = this

/**
 * Validates all stored round-video preferences against the device's actual Camera2 capabilities,
 * clamping unsupported values into the supported range and disabling unavailable switches.
 */
object RoundVideoPreferenceSanitizer {

    private val EXPOSURE_STEP_CANDIDATES = intArrayOf(-7, -6, -5, -4, -3, -2, -1, 0, 1, 2, 3)
    private val MANUAL_ISO_CANDIDATES = intArrayOf(100, 200, 400, 800, 1600, 3200)
    private val MANUAL_SHUTTER_US_CANDIDATES = intArrayOf(1000, 2000, 4000, 8000, 10000, 16667, 33333)
    private val COLOR_TEMP_KELVIN_CANDIDATES = intArrayOf(2700, 3200, 4000, 5000, 5600, 6500, 7500)
    private val GL_SHARPENING_CANDIDATES = intArrayOf(0, 10, 20, 30, 40, 50, 70, 100)
    private val I_FRAME_INTERVAL_CANDIDATES = intArrayOf(1, 2, 3, 5)
    private val VIDEO_QP_MAX_CANDIDATES = intArrayOf(0, 36, 40, 44)

    @JvmStatic
    fun sanitizePreferences(context: Context?, support: RoundVideoCameraSupport?) {
        if (context == null || support == null) return
        val prefs = context.applicationContext.getSharedPreferences(
            RoundVideoPreferences.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        sanitizePreferences(prefs, support)
    }

    internal fun normalizeLegacyQuality(rawQuality: String?): String? = when (rawQuality) {
        "TELEGRAM" -> "DEFAULT_TELEGRAM"
        "IPHONE_LIKE" -> "MEDIUM"
        "TELEGRAM_NOTE_MAX", "QHD" -> "MAX"
        else -> rawQuality
    }

    internal fun formatFocusDistanceOption(focusDist: Float): String {
        val asInt = focusDist.toInt()
        return if (focusDist == asInt.toFloat()) {
            asInt.toString()
        } else {
            String.format(Locale.US, "%.1f", focusDist)
        }
    }

    internal fun formatZoomOption(zoom: Float): String = String.format(Locale.US, "%.1f", zoom)

    internal fun nearestSupportedInt(
        support: RoundVideoCameraSupportQuery,
        key: String,
        current: Int,
        fallback: Int,
        candidates: IntArray,
    ): Int {
        if (support.optionAvailable(key, current.toString())) return current
        var best: Int? = null
        var bestDiff = Int.MAX_VALUE
        for (candidate in candidates) {
            if (support.optionAvailable(key, candidate.toString())) {
                val diff = abs(candidate - current)
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = candidate
                }
            }
        }
        return best ?: fallback
    }

    internal fun sanitizeMode(
        support: RoundVideoCameraSupportQuery,
        key: String,
        current: String?,
        inactiveFallback: String,
        vararg activeFallbacks: String,
    ): String {
        if (!support.rowAvailable(key)) {
            return if (support.optionAvailable(key, inactiveFallback)) inactiveFallback else "OEM_DEFAULT"
        }
        if (current != null && support.optionAvailable(key, current)) {
            return current
        }
        return support.firstSupported(key, "OEM_DEFAULT", *activeFallbacks)
    }

    internal fun sanitizePreferences(
        p: SharedPreferences,
        support: RoundVideoCameraSupportQuery,
    ) {
        val edit = p.edit()

        val rawQuality = p.getString(RoundVideoPreferences.QUALITY, RoundVideoPreferences.DEFAULT_QUALITY)
        var normalizedQuality = normalizeLegacyQuality(rawQuality)
        if (normalizedQuality == null || !support.optionAvailable(RoundVideoPreferences.QUALITY, normalizedQuality)) {
            normalizedQuality = support.firstSupported(
                RoundVideoPreferences.QUALITY,
                "MAX",
                "MAX",
                "HIGH",
                "MEDIUM",
                "DEFAULT_TELEGRAM",
                "COMPACT",
            )
        }
        if (normalizedQuality != rawQuality) {
            edit.putString(RoundVideoPreferences.QUALITY, normalizedQuality)
        }

        var fps = p.getInt(RoundVideoPreferences.FPS, RoundVideoPreferences.DEFAULT_FPS)
        if (!support.optionAvailable(RoundVideoPreferences.FPS, fps.toString())) {
            fps = support.firstSupported(RoundVideoPreferences.FPS, "30", "60", "30", "24").toInt()
            edit.putInt(RoundVideoPreferences.FPS, fps)
        }

        if (!support.canSupportQualityAtFps(normalizedQuality, fps)) {
            val qualityCandidates = arrayOf("MAX", "HIGH", "MEDIUM", "DEFAULT_TELEGRAM", "COMPACT")
            val requestedSide = RoundVideoCameraSupport.qualityMinSidePx(normalizedQuality ?: "MAX")
            val fallbackAtFps = qualityCandidates.firstOrNull { candidate ->
                val side = RoundVideoCameraSupport.qualityMinSidePx(candidate)
                side in 1..maxOf(requestedSide, 640) &&
                    support.optionAvailable(RoundVideoPreferences.QUALITY, candidate) &&
                    support.canSupportQualityAtFps(candidate, fps)
            }
            if (fallbackAtFps != null) {
                normalizedQuality = fallbackAtFps
                if (normalizedQuality != rawQuality) {
                    edit.putString(RoundVideoPreferences.QUALITY, normalizedQuality)
                }
            } else if (fps > 30 && support.optionAvailable(RoundVideoPreferences.FPS, "30") &&
                support.canSupportQualityAtFps(normalizedQuality, 30)
            ) {
                fps = 30
                edit.putInt(RoundVideoPreferences.FPS, fps)
            }
        }

        val holdFps = p.getBoolean(RoundVideoPreferences.HOLD_FPS, RoundVideoPreferences.DEFAULT_HOLD_FPS)
        if (holdFps && !support.canHoldFps(fps)) {
            edit.putBoolean(RoundVideoPreferences.HOLD_FPS, false)
        }

        val oversample = p.getBoolean(
            RoundVideoPreferences.OVERSAMPLE_SOURCE,
            RoundVideoPreferences.DEFAULT_OVERSAMPLE_SOURCE,
        )
        if (oversample && !support.canOversampleSource(normalizedQuality, fps)) {
            edit.putBoolean(RoundVideoPreferences.OVERSAMPLE_SOURCE, false)
        }

        val downscaleFilter = p.getString(
            RoundVideoPreferences.DOWNSCALE_FILTER,
            RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER.name,
        )
        if (downscaleFilter != "BILINEAR" && downscaleFilter != "SUPERSAMPLED") {
            edit.putString(
                RoundVideoPreferences.DOWNSCALE_FILTER,
                RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER.name,
            )
        }

        val glSharpening = p.getInt(
            RoundVideoPreferences.GL_SHARPENING,
            RoundVideoPreferences.DEFAULT_GL_SHARPENING,
        )
        if (!GL_SHARPENING_CANDIDATES.contains(glSharpening)) {
            val clampedSharp = GL_SHARPENING_CANDIDATES.minByOrNull { abs(it - glSharpening) }
                ?: RoundVideoPreferences.DEFAULT_GL_SHARPENING
            edit.putInt(RoundVideoPreferences.GL_SHARPENING, clampedSharp)
        }

        val iFrameInterval = p.getInt(
            RoundVideoPreferences.I_FRAME_INTERVAL,
            RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL,
        )
        if (!I_FRAME_INTERVAL_CANDIDATES.contains(iFrameInterval)) {
            val validIFrame = I_FRAME_INTERVAL_CANDIDATES.minByOrNull { abs(it - iFrameInterval) }
                ?: RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL
            edit.putInt(RoundVideoPreferences.I_FRAME_INTERVAL, validIFrame)
        }

        var videoBitrateMode = p.getString(
            RoundVideoPreferences.VIDEO_BITRATE_MODE,
            RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name,
        )
        if (videoBitrateMode == null || !support.optionAvailable(RoundVideoPreferences.VIDEO_BITRATE_MODE, videoBitrateMode)) {
            videoBitrateMode = support.firstSupported(
                RoundVideoPreferences.VIDEO_BITRATE_MODE,
                RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name,
                "VBR",
                "CBR",
                "CQ",
            )
            edit.putString(RoundVideoPreferences.VIDEO_BITRATE_MODE, videoBitrateMode)
        }

        val maxComplexity = p.getBoolean(
            RoundVideoPreferences.ENCODER_MAX_COMPLEXITY,
            RoundVideoPreferences.DEFAULT_ENCODER_MAX_COMPLEXITY,
        )
        if (maxComplexity && !support.rowAvailable(RoundVideoPreferences.ENCODER_MAX_COMPLEXITY)) {
            edit.putBoolean(RoundVideoPreferences.ENCODER_MAX_COMPLEXITY, false)
        }

        val videoQpMax = p.getInt(
            RoundVideoPreferences.VIDEO_QP_MAX,
            RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX,
        )
        if (videoQpMax != 0 && (
                videoBitrateMode == "CQ" ||
                    !support.rowAvailable(RoundVideoPreferences.VIDEO_QP_MAX) ||
                    !support.optionAvailable(RoundVideoPreferences.VIDEO_QP_MAX, videoQpMax.toString())
                )
        ) {
            val validQp = if (videoBitrateMode == "CQ" || !support.rowAvailable(RoundVideoPreferences.VIDEO_QP_MAX)) {
                0
            } else {
                nearestSupportedInt(
                    support,
                    RoundVideoPreferences.VIDEO_QP_MAX,
                    videoQpMax,
                    0,
                    VIDEO_QP_MAX_CANDIDATES,
                )
            }
            edit.putInt(RoundVideoPreferences.VIDEO_QP_MAX, validQp)
        }

        var audioSource = p.getString(
            RoundVideoPreferences.AUDIO_SOURCE,
            RoundVideoPreferences.DEFAULT_AUDIO_SOURCE.name,
        )
        if (audioSource == null || !support.optionAvailable(RoundVideoPreferences.AUDIO_SOURCE, audioSource)) {
            audioSource = support.firstSupported(
                RoundVideoPreferences.AUDIO_SOURCE,
                RoundVideoPreferences.DEFAULT_AUDIO_SOURCE.name,
                "MIC",
                "CAMCORDER",
                "VOICE_RECOGNITION",
                "VOICE_COMMUNICATION",
                "UNPROCESSED",
            )
            edit.putString(RoundVideoPreferences.AUDIO_SOURCE, audioSource)
        }

        val audioChannels = p.getInt(
            RoundVideoPreferences.AUDIO_CHANNELS,
            RoundVideoPreferences.DEFAULT_AUDIO_CHANNELS,
        )
        if (audioChannels != 1 && (audioChannels != 2 || !support.optionAvailable(RoundVideoPreferences.AUDIO_CHANNELS, "2"))) {
            edit.putInt(RoundVideoPreferences.AUDIO_CHANNELS, 1)
        }

        val audioNs = p.getBoolean(
            RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR,
            RoundVideoPreferences.DEFAULT_AUDIO_NOISE_SUPPRESSOR,
        )
        if (audioNs && (audioSource == "UNPROCESSED" || !support.rowAvailable(RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR))) {
            edit.putBoolean(RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR, false)
        }

        val audioAgc = p.getBoolean(
            RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL,
            RoundVideoPreferences.DEFAULT_AUDIO_AUTO_GAIN_CONTROL,
        )
        if (audioAgc && (audioSource == "UNPROCESSED" || !support.rowAvailable(RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL))) {
            edit.putBoolean(RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL, false)
        }

        val enablePrewarm = p.getBoolean(
            RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM,
            RoundVideoPreferences.DEFAULT_ENABLE_CONCURRENT_PREWARM,
        )
        if (enablePrewarm && !support.isPrewarmAvailable()) {
            edit.putBoolean(RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM, false)
        }

        if (p.getBoolean(RoundVideoPreferences.REMEMBER_LAST_CAMERA, false) && !support.hasMultipleCameras()) {
            edit.putBoolean(RoundVideoPreferences.REMEMBER_LAST_CAMERA, false)
        }

        var prewarmFps = RoundVideoPreferences.DEFAULT_CONCURRENT_PREWARM_FPS
        try {
            prewarmFps = p.getInt(
                RoundVideoPreferences.CONCURRENT_PREWARM_FPS,
                RoundVideoPreferences.DEFAULT_CONCURRENT_PREWARM_FPS,
            )
        } catch (_: Exception) {
            try {
                prewarmFps = p.getString(RoundVideoPreferences.CONCURRENT_PREWARM_FPS, "30")?.toInt()
                    ?: RoundVideoPreferences.DEFAULT_CONCURRENT_PREWARM_FPS
            } catch (_: Exception) {
            }
        }
        if (prewarmFps > RoundVideoCameraSupport.MAX_CONCURRENT_PREWARM_FPS ||
            !support.optionAvailable(RoundVideoPreferences.CONCURRENT_PREWARM_FPS, prewarmFps.toString())
        ) {
            prewarmFps = support.firstSupported(
                RoundVideoPreferences.CONCURRENT_PREWARM_FPS,
                "30",
                "30",
                "15",
                "60",
            ).toInt()
        }
        edit.putInt(RoundVideoPreferences.CONCURRENT_PREWARM_FPS, prewarmFps)

        var exposureMode = p.getString(RoundVideoPreferences.EXPOSURE_MODE, "AUTO")
        if (exposureMode == null || !support.optionAvailable(RoundVideoPreferences.EXPOSURE_MODE, exposureMode)) {
            exposureMode = "AUTO"
            edit.putString(RoundVideoPreferences.EXPOSURE_MODE, exposureMode)
        }
        val manualExposure = exposureMode == "MANUAL"

        var lowLight = p.getBoolean(
            RoundVideoPreferences.LOW_LIGHT_BOOST,
            RoundVideoPreferences.DEFAULT_LOW_LIGHT_BOOST,
        )
        if (lowLight && (manualExposure || fps > 30 || !support.optionAvailable(RoundVideoPreferences.LOW_LIGHT_BOOST, "true"))) {
            lowLight = false
            edit.putBoolean(RoundVideoPreferences.LOW_LIGHT_BOOST, false)
        }

        var aePriority = p.getString(
            RoundVideoPreferences.AE_PRIORITY,
            RoundVideoPreferences.DEFAULT_AE_PRIORITY.name,
        )
        if (aePriority == null || manualExposure || lowLight || !support.optionAvailable(RoundVideoPreferences.AE_PRIORITY, aePriority)) {
            aePriority = "OFF"
            edit.putString(RoundVideoPreferences.AE_PRIORITY, aePriority)
        }

        var aeLock = p.getBoolean(RoundVideoPreferences.AE_LOCK, false)
        if (aeLock && (manualExposure || !support.optionAvailable(RoundVideoPreferences.AE_LOCK, "true"))) {
            aeLock = false
            edit.putBoolean(RoundVideoPreferences.AE_LOCK, false)
        }

        val colorCorrection = sanitizeMode(
            support,
            RoundVideoPreferences.COLOR_CORRECTION,
            p.getString(RoundVideoPreferences.COLOR_CORRECTION, RoundVideoPreferences.DEFAULT_COLOR_CORRECTION.name),
            "OEM_DEFAULT",
            "OEM_DEFAULT",
            "FAST",
            "HIGH_QUALITY",
            "CCT",
        )
        edit.putString(RoundVideoPreferences.COLOR_CORRECTION, colorCorrection)

        val awbLock = p.getBoolean(RoundVideoPreferences.AWB_LOCK, false)
        if (awbLock && (colorCorrection == "CCT" || !support.optionAvailable(RoundVideoPreferences.AWB_LOCK, "true"))) {
            edit.putBoolean(RoundVideoPreferences.AWB_LOCK, false)
        }

        var faceMetering = p.getBoolean(
            RoundVideoPreferences.FACE_AWARE_METERING,
            RoundVideoPreferences.DEFAULT_FACE_AWARE_METERING,
        )
        if (faceMetering && !support.isFaceMeteringAvailable()) {
            faceMetering = false
            edit.putBoolean(RoundVideoPreferences.FACE_AWARE_METERING, false)
        }

        val faceExposure = p.getBoolean(
            RoundVideoPreferences.FACE_AWARE_EXPOSURE,
            RoundVideoPreferences.DEFAULT_FACE_AWARE_EXPOSURE,
        )
        if (faceExposure && (!faceMetering || !support.isFaceExposureAvailable() || manualExposure || aeLock)) {
            edit.putBoolean(RoundVideoPreferences.FACE_AWARE_EXPOSURE, false)
        }

        val steps = p.getInt(RoundVideoPreferences.EXPOSURE_STEPS, RoundVideoPreferences.DEFAULT_EXPOSURE_STEPS)
        val validSteps = nearestSupportedInt(
            support,
            RoundVideoPreferences.EXPOSURE_STEPS,
            steps,
            0,
            EXPOSURE_STEP_CANDIDATES,
        )
        if (validSteps != steps) {
            edit.putInt(RoundVideoPreferences.EXPOSURE_STEPS, validSteps)
        }

        var awb = p.getString(RoundVideoPreferences.AWB, RoundVideoPreferences.DEFAULT_AWB.name)
        if (awb == null || !support.optionAvailable(RoundVideoPreferences.AWB, awb)) {
            awb = support.firstSupported(
                RoundVideoPreferences.AWB,
                "AUTO",
                "AUTO",
                "DAYLIGHT",
                "CLOUDY_DAYLIGHT",
                "INCANDESCENT",
                "FLUORESCENT",
                "WARM_FLUORESCENT",
                "TWILIGHT",
                "SHADE",
            )
            edit.putString(RoundVideoPreferences.AWB, awb)
        }

        var focus = p.getString(RoundVideoPreferences.FOCUS, RoundVideoPreferences.DEFAULT_FOCUS.name)
        if (focus == null || !support.optionAvailable(RoundVideoPreferences.FOCUS, focus)) {
            focus = support.firstSupported(
                RoundVideoPreferences.FOCUS,
                "CONTINUOUS_VIDEO",
                "CONTINUOUS_VIDEO",
                "AUTO",
                "MANUAL",
            )
            edit.putString(RoundVideoPreferences.FOCUS, focus)
        }

        val portraitBokeh = p.getBoolean(
            RoundVideoPreferences.PORTRAIT_BOKEH,
            RoundVideoPreferences.DEFAULT_PORTRAIT_BOKEH,
        )
        if (portraitBokeh && !support.canPortraitBokeh(normalizedQuality, fps)) {
            edit.putBoolean(RoundVideoPreferences.PORTRAIT_BOKEH, false)
        }

        val instantZoom = p.getBoolean(
            RoundVideoPreferences.INSTANT_ZOOM,
            RoundVideoPreferences.DEFAULT_INSTANT_ZOOM,
        )
        if (instantZoom && !support.rowAvailable(RoundVideoPreferences.INSTANT_ZOOM)) {
            edit.putBoolean(RoundVideoPreferences.INSTANT_ZOOM, false)
        }

        val torchEnabled = p.getBoolean(
            RoundVideoPreferences.TORCH_ENABLED,
            RoundVideoPreferences.DEFAULT_TORCH_ENABLED,
        )
        if (torchEnabled && !support.rowAvailable(RoundVideoPreferences.TORCH_ENABLED)) {
            edit.putBoolean(RoundVideoPreferences.TORCH_ENABLED, false)
        }

        val tapToFocus = p.getBoolean(
            RoundVideoPreferences.TAP_TO_FOCUS,
            RoundVideoPreferences.DEFAULT_TAP_TO_FOCUS,
        )
        if (tapToFocus && (focus == "MANUAL" || !support.rowAvailable(RoundVideoPreferences.TAP_TO_FOCUS))) {
            edit.putBoolean(RoundVideoPreferences.TAP_TO_FOCUS, false)
        }

        val iso = p.getInt(RoundVideoPreferences.MANUAL_ISO, 400)
        val validIso = nearestSupportedInt(
            support,
            RoundVideoPreferences.MANUAL_ISO,
            iso,
            400,
            MANUAL_ISO_CANDIDATES,
        )
        if (validIso != iso) {
            edit.putInt(RoundVideoPreferences.MANUAL_ISO, validIso)
        }

        val shutterUs = p.getInt(RoundVideoPreferences.MANUAL_EXPOSURE_US, 10000)
        val validShutterUs = nearestSupportedInt(
            support,
            RoundVideoPreferences.MANUAL_EXPOSURE_US,
            shutterUs,
            10000,
            MANUAL_SHUTTER_US_CANDIDATES,
        )
        if (validShutterUs != shutterUs) {
            edit.putInt(RoundVideoPreferences.MANUAL_EXPOSURE_US, validShutterUs)
        }

        val focusDist = java.lang.Float.intBitsToFloat(
            p.getInt(RoundVideoPreferences.MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(0f)),
        )
        val focusDistStr = formatFocusDistanceOption(focusDist)
        if (!support.optionAvailable(RoundVideoPreferences.MANUAL_FOCUS_DISTANCE, focusDistStr)) {
            val validFocusDist = support.firstSupported(
                RoundVideoPreferences.MANUAL_FOCUS_DISTANCE,
                "0",
                "0",
                "0.5",
                "1",
                "2",
                "5",
                "10",
            ).toFloat()
            edit.putInt(
                RoundVideoPreferences.MANUAL_FOCUS_DISTANCE,
                java.lang.Float.floatToIntBits(validFocusDist),
            )
        }

        var antibanding = p.getString(
            RoundVideoPreferences.ANTIBANDING,
            RoundVideoPreferences.DEFAULT_ANTIBANDING.name,
        )
        if (antibanding == null || !support.optionAvailable(RoundVideoPreferences.ANTIBANDING, antibanding)) {
            antibanding = support.firstSupported(
                RoundVideoPreferences.ANTIBANDING,
                "AUTO",
                "AUTO",
                "HZ_50",
                "HZ_60",
                "OFF",
            )
            edit.putString(RoundVideoPreferences.ANTIBANDING, antibanding)
        }

        val zoom = java.lang.Float.intBitsToFloat(
            p.getInt(
                RoundVideoPreferences.ZOOM,
                java.lang.Float.floatToIntBits(RoundVideoPreferences.DEFAULT_ZOOM),
            ),
        )
        val zoomStr = formatZoomOption(zoom)
        if (!support.optionAvailable(RoundVideoPreferences.ZOOM, zoomStr)) {
            val validZoom = support.firstSupported(
                RoundVideoPreferences.ZOOM,
                "1.0",
                "1.0",
                "0.8",
                "1.2",
                "1.5",
                "2.0",
            ).toFloat()
            edit.putInt(RoundVideoPreferences.ZOOM, java.lang.Float.floatToIntBits(validZoom))
        }

        if (p.getBoolean(RoundVideoPreferences.REAR_GL_ZOOM, false) && !support.rowAvailable(RoundVideoPreferences.REAR_GL_ZOOM)) {
            edit.putBoolean(RoundVideoPreferences.REAR_GL_ZOOM, false)
        }

        edit.putString(
            RoundVideoPreferences.NOISE,
            sanitizeMode(
                support,
                RoundVideoPreferences.NOISE,
                p.getString(RoundVideoPreferences.NOISE, RoundVideoPreferences.DEFAULT_NOISE.name),
                "OFF",
                "OFF",
                "MINIMAL",
                "FAST",
                "HIGH_QUALITY",
                "OEM_DEFAULT",
            ),
        )
        edit.putString(
            RoundVideoPreferences.STABILIZATION,
            sanitizeMode(
                support,
                RoundVideoPreferences.STABILIZATION,
                p.getString(RoundVideoPreferences.STABILIZATION, RoundVideoPreferences.DEFAULT_STABILIZATION.name),
                "OFF",
                "OEM_DEFAULT",
                "VIDEO",
                "PREVIEW",
                "OFF",
            ),
        )
        edit.putString(
            RoundVideoPreferences.OPTICAL_STABILIZATION,
            sanitizeMode(
                support,
                RoundVideoPreferences.OPTICAL_STABILIZATION,
                p.getString(
                    RoundVideoPreferences.OPTICAL_STABILIZATION,
                    RoundVideoPreferences.DEFAULT_OPTICAL_STABILIZATION.name,
                ),
                "OFF",
                "OFF",
                "OEM_DEFAULT",
                "ON",
            ),
        )
        edit.putString(
            RoundVideoPreferences.EDGE,
            sanitizeMode(
                support,
                RoundVideoPreferences.EDGE,
                p.getString(RoundVideoPreferences.EDGE, RoundVideoPreferences.DEFAULT_EDGE.name),
                "OEM_DEFAULT",
                "OEM_DEFAULT",
                "FAST",
                "HIGH_QUALITY",
                "OFF",
            ),
        )
        edit.putString(
            RoundVideoPreferences.TONEMAP,
            sanitizeMode(
                support,
                RoundVideoPreferences.TONEMAP,
                p.getString(RoundVideoPreferences.TONEMAP, RoundVideoPreferences.DEFAULT_TONEMAP.name),
                "OEM_DEFAULT",
                "OEM_DEFAULT",
                "FAST",
                "HIGH_QUALITY",
            ),
        )
        edit.putString(
            RoundVideoPreferences.HOT_PIXEL,
            sanitizeMode(
                support,
                RoundVideoPreferences.HOT_PIXEL,
                p.getString(RoundVideoPreferences.HOT_PIXEL, "OEM_DEFAULT"),
                "OEM_DEFAULT",
                "OEM_DEFAULT",
                "FAST",
                "HIGH_QUALITY",
                "OFF",
            ),
        )
        edit.putString(
            RoundVideoPreferences.SHADING,
            sanitizeMode(
                support,
                RoundVideoPreferences.SHADING,
                p.getString(RoundVideoPreferences.SHADING, "OEM_DEFAULT"),
                "OEM_DEFAULT",
                "OEM_DEFAULT",
                "FAST",
                "HIGH_QUALITY",
                "OFF",
            ),
        )
        edit.putString(
            RoundVideoPreferences.DISTORTION,
            sanitizeMode(
                support,
                RoundVideoPreferences.DISTORTION,
                p.getString(RoundVideoPreferences.DISTORTION, "OEM_DEFAULT"),
                "OFF",
                "OEM_DEFAULT",
                "FAST",
                "HIGH_QUALITY",
                "OFF",
            ),
        )
        edit.putString(
            RoundVideoPreferences.ABERRATION,
            sanitizeMode(
                support,
                RoundVideoPreferences.ABERRATION,
                p.getString(RoundVideoPreferences.ABERRATION, "OEM_DEFAULT"),
                "OEM_DEFAULT",
                "OEM_DEFAULT",
                "FAST",
                "HIGH_QUALITY",
                "OFF",
            ),
        )

        val kelvin = p.getInt(RoundVideoPreferences.COLOR_TEMPERATURE, 5000)
        val validKelvin = nearestSupportedInt(
            support,
            RoundVideoPreferences.COLOR_TEMPERATURE,
            kelvin,
            5000,
            COLOR_TEMP_KELVIN_CANDIDATES,
        )
        if (validKelvin != kelvin) {
            edit.putInt(RoundVideoPreferences.COLOR_TEMPERATURE, validKelvin)
        }

        edit.apply()

        val maxAllowed = RoundVideoPreferences.maxAllowedDurationSeconds(p)
        if (p.getInt(RoundVideoPreferences.MAX_DURATION, RoundVideoPreferences.DEFAULT_MAX_DURATION_SECONDS) > maxAllowed) {
            p.edit().putInt(RoundVideoPreferences.MAX_DURATION, maxAllowed).apply()
        }
        RoundVideoPreferences.invalidateRecordingModeCache()
    }
}
