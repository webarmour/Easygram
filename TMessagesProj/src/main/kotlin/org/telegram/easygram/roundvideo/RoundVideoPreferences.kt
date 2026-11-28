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
import android.os.Build
import android.util.Log
import io.github.webarmour.videomessagerecorder.RecordingMode
import io.github.webarmour.videomessagerecorder.camera.AberrationCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.AePrioritySetting
import io.github.webarmour.videomessagerecorder.camera.AntibandingSetting
import io.github.webarmour.videomessagerecorder.camera.AwbSetting
import io.github.webarmour.videomessagerecorder.camera.ColorCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.DistortionCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.EdgeSetting
import io.github.webarmour.videomessagerecorder.camera.ExposureMode
import io.github.webarmour.videomessagerecorder.camera.FocusSetting
import io.github.webarmour.videomessagerecorder.camera.HotPixelSetting
import io.github.webarmour.videomessagerecorder.camera.NoiseReductionSetting
import io.github.webarmour.videomessagerecorder.camera.OpticalStabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.RecordingConfig
import io.github.webarmour.videomessagerecorder.camera.ShadingSetting
import io.github.webarmour.videomessagerecorder.camera.StabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.TonemapSetting
import io.github.webarmour.videomessagerecorder.camera.VideoQuality
import org.telegram.ui.Components.RoundVideoCameraSupport
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Camera2-based AAR recorder preferences, scoped to video notes.
 * Preserves the exact SharedPreferences file, keys, types, and defaults used across Easygram.
 */
object RoundVideoPreferences {
    const val PREFS_NAME = "round_video_custom_recorder"
    private const val KEY_DEFAULTS_INITIALIZED = "easygram_native_defaults_initialized_v1"

    const val RECORDER = "recorder"
    const val REMEMBER_LAST_CAMERA = "remember_last_camera"
    const val LAST_CAMERA_REAR = "last_camera_rear"
    const val MODE = "mode"
    const val QUALITY = "quality"
    const val FPS = "fps"
    const val BITRATE = "bitrate"
    const val NOISE = "noise"
    const val STABILIZATION = "stabilization"
    const val EDGE = "edge"
    const val HOLD_FPS = "hold_fps"
    const val LOW_LIGHT_BOOST = "low_light_boost"
    const val AE_PRIORITY = "ae_priority"
    const val EXPOSURE_STEPS = "exposure_steps"
    const val AWB = "awb"
    const val FOCUS = "focus"
    const val ANTIBANDING = "antibanding"
    const val OPTICAL_STABILIZATION = "optical_stabilization"
    const val COLOR_CORRECTION = "color_correction"
    const val TONEMAP = "tonemap"
    const val ZOOM = "zoom"
    const val REAR_GL_ZOOM = "rear_gl_zoom"
    const val AUDIO_BITRATE = "audio_bitrate"
    const val HOT_PIXEL = "hot_pixel"
    const val SHADING = "shading"
    const val DISTORTION = "distortion"
    const val ABERRATION = "aberration"
    const val EXPOSURE_MODE = "exposure_mode"
    const val MANUAL_ISO = "manual_iso"
    const val MANUAL_EXPOSURE_US = "manual_exposure_us"
    const val MANUAL_FOCUS_DISTANCE = "manual_focus_distance"
    const val AE_LOCK = "ae_lock"
    const val AWB_LOCK = "awb_lock"
    const val COLOR_TEMPERATURE = "color_temperature_kelvin"

    // CUSTOM_RECORDER_CONFIGURABLE_START_DELAY_V1
    const val RECORDING_START_DELAY = "recording_start_delay_ms"
    const val MAX_DURATION = "max_duration_seconds"
    const val ENABLE_CONCURRENT_PREWARM = "enable_concurrent_prewarm"
    const val CONCURRENT_PREWARM_FPS = "concurrent_prewarm_fps"
    const val FACE_AWARE_METERING = "face_aware_metering"
    const val FACE_AWARE_EXPOSURE = "face_aware_exposure"

    const val DEFAULT_MAX_DURATION_SECONDS = 60
    const val DEFAULT_RECORDING_START_DELAY_MS = 200
    const val MAX_RECORDING_START_DELAY_MS = 2000
    const val MIN_BITRATE = 500_000
    const val MAX_BITRATE = 2_000_000
    const val DEFAULT_BITRATE = 2_000_000
    const val DEFAULT_ENABLE_CONCURRENT_PREWARM = false
    const val DEFAULT_CONCURRENT_PREWARM_FPS = 30
    const val DEFAULT_FACE_AWARE_METERING = true
    const val DEFAULT_FACE_AWARE_EXPOSURE = false

    // Defaults for new Easygram installs (existing SharedPreferences always take precedence).
    // Resetting CustomRecorder options also returns to these defaults.
    const val DEFAULT_RECORDER = true
    const val DEFAULT_MANUAL_MODE = true
    const val DEFAULT_QUALITY = "MAX" // 640 x 640
    const val DEFAULT_FPS = 60
    const val DEFAULT_LOW_LIGHT_BOOST = false
    const val DEFAULT_HOLD_FPS = true
    const val DEFAULT_EXPOSURE_STEPS = -4
    const val DEFAULT_ZOOM = 0.8f
    const val DEFAULT_AUDIO_BITRATE = 128_000
    private const val DEFAULT_INITIAL_ANTIBANDING = "HZ_60"

    @JvmField val DEFAULT_AE_PRIORITY: AePrioritySetting = AePrioritySetting.OFF
    @JvmField val DEFAULT_AWB: AwbSetting = AwbSetting.AUTO
    @JvmField val DEFAULT_FOCUS: FocusSetting = FocusSetting.CONTINUOUS_VIDEO
    @JvmField val DEFAULT_ANTIBANDING: AntibandingSetting = AntibandingSetting.AUTO
    @JvmField val DEFAULT_NOISE: NoiseReductionSetting = NoiseReductionSetting.OFF
    @JvmField val DEFAULT_STABILIZATION: StabilizationSetting = StabilizationSetting.OEM_DEFAULT
    @JvmField val DEFAULT_OPTICAL_STABILIZATION: OpticalStabilizationSetting = OpticalStabilizationSetting.ON
    @JvmField val DEFAULT_EDGE: EdgeSetting = EdgeSetting.HIGH_QUALITY
    @JvmField val DEFAULT_COLOR_CORRECTION: ColorCorrectionSetting = ColorCorrectionSetting.HIGH_QUALITY
    @JvmField val DEFAULT_TONEMAP: TonemapSetting = TonemapSetting.HIGH_QUALITY

    @JvmStatic
    fun isAutomatic(context: Context): Boolean = !prefs(context).getBoolean(MODE, DEFAULT_MANUAL_MODE)

    @JvmStatic
    fun rememberLastCamera(context: Context): Boolean = prefs(context).getBoolean(REMEMBER_LAST_CAMERA, false)

    @JvmStatic
    fun lastCameraWasRear(context: Context): Boolean = prefs(context).getBoolean(LAST_CAMERA_REAR, false)

    @JvmStatic
    fun setLastCameraWasRear(context: Context, rear: Boolean) {
        prefs(context).edit().putBoolean(LAST_CAMERA_REAR, rear).apply()
    }

    @JvmStatic
    fun sanitizePreferences(context: Context?, support: RoundVideoCameraSupport?) {
        RoundVideoPreferenceSanitizer.sanitizePreferences(context, support)
    }

    /**
     * CustomRecorder is the only selectable video-note recorder on Android 9+.
     * Android 8 and older use the existing legacy path (AAR minSdk is 28).
     */
    @JvmStatic
    fun useCustomRecorder(context: Context?): Boolean = Build.VERSION.SDK_INT >= 28

    /**
     * Delay from camera-ready AND first preview frame to actual AAR recording start.
     * 0 ms disables the additional timer but retains the ready/first-frame gate.
     * Applies to the next recording; never affects Telegram's Camera2 path.
     */
    @JvmStatic
    fun recordingStartDelayMs(context: Context): Long {
        if (isAutomatic(context)) return DEFAULT_RECORDING_START_DELAY_MS.toLong()
        val saved = prefs(context).getInt(RECORDING_START_DELAY, DEFAULT_RECORDING_START_DELAY_MS)
        return clampRecordingStartDelayMs(false, saved)
    }

    /**
     * A conservative 30s cap for the heaviest selectable Easygram profile.
     * This is a product safeguard, not an official Telegram size guarantee.
     */
    @JvmStatic
    fun isThirtySecondProfile(context: Context): Boolean = isThirtySecondProfile(prefs(context))

    @JvmStatic
    fun maxAllowedDurationSeconds(context: Context): Int = maxAllowedDurationSeconds(prefs(context))

    /** Always clamp persisted values: old preferences cannot bypass new limits. */
    @JvmStatic
    fun maxRecordingDurationSeconds(context: Context): Int {
        if (isAutomatic(context)) return 30
        val configured = prefs(context).getInt(MAX_DURATION, DEFAULT_MAX_DURATION_SECONDS)
        return clampRecordingDurationSeconds(false, configured, maxAllowedDurationSeconds(context))
    }

    @JvmStatic
    fun recordingMode(context: Context): RecordingMode {
        val support = RoundVideoCameraSupport(context)
        val p = prefs(context)
        sanitizePreferences(context, support)
        val manualMode = p.getBoolean(MODE, DEFAULT_MANUAL_MODE)
        Log.i(
            "RoundVideoDiag",
            "prefs dump: mode(manual)=$manualMode" +
                " allPrefs=${p.all}" +
                " startDelayMs=${recordingStartDelayMs(context)}" +
                " maxDurationSec=${maxRecordingDurationSeconds(context)}",
        )
        if (!manualMode) {
            val autoCfg = RecordingMode.Auto.preferredConfig
            Log.i("RoundVideoDiag", "recordingMode=AUTO preferredConfig=$autoCfg")
            return RecordingMode.Auto
        }

        val d = RecordingConfig()
        val storedQuality = p.getString(QUALITY, DEFAULT_QUALITY)
        val rawQuality = resolveVideoQuality(storedQuality)
        val quality = capQualityForTelegramRoundVideo(
            rawQuality,
            rawQuality.outputSize.width,
            rawQuality.outputSize.height,
        )
        val aePriority = fromPref(p, AE_PRIORITY, AePrioritySetting::class.java, DEFAULT_AE_PRIORITY)
        val antibanding = fromPref(p, ANTIBANDING, AntibandingSetting::class.java, DEFAULT_ANTIBANDING)
        val noise = fromPref(p, NOISE, NoiseReductionSetting::class.java, DEFAULT_NOISE)
        val hotPixel = fromPref(p, HOT_PIXEL, HotPixelSetting::class.java, d.hotPixelCorrection)
        val shading = fromPref(p, SHADING, ShadingSetting::class.java, d.lensShading)
        val colorCorrection = fromPref(p, COLOR_CORRECTION, ColorCorrectionSetting::class.java, DEFAULT_COLOR_CORRECTION)
        val stabilization = fromPref(p, STABILIZATION, StabilizationSetting::class.java, DEFAULT_STABILIZATION)
        val opticalStabilization = fromPref(
            p,
            OPTICAL_STABILIZATION,
            OpticalStabilizationSetting::class.java,
            DEFAULT_OPTICAL_STABILIZATION,
        )
        val edge = fromPref(p, EDGE, EdgeSetting::class.java, DEFAULT_EDGE)
        val distortion = fromPref(p, DISTORTION, DistortionCorrectionSetting::class.java, d.distortionCorrection)
        val aberration = fromPref(p, ABERRATION, AberrationCorrectionSetting::class.java, d.aberrationCorrection)
        val tonemap = fromPref(p, TONEMAP, TonemapSetting::class.java, DEFAULT_TONEMAP)
        val awb = fromPref(p, AWB, AwbSetting::class.java, DEFAULT_AWB)
        val exposureMode = fromPref(p, EXPOSURE_MODE, ExposureMode::class.java, d.exposureMode)
        val focus = fromPref(p, FOCUS, FocusSetting::class.java, DEFAULT_FOCUS)

        val enablePrewarm = p.getBoolean(ENABLE_CONCURRENT_PREWARM, DEFAULT_ENABLE_CONCURRENT_PREWARM) &&
            support.isPrewarmAvailable
        val prewarmFps = p.getInt(CONCURRENT_PREWARM_FPS, DEFAULT_CONCURRENT_PREWARM_FPS)

        val requestedFps = p.getInt(FPS, DEFAULT_FPS)
        val requestedHoldFps = p.getBoolean(HOLD_FPS, DEFAULT_HOLD_FPS) && support.canHoldFps(requestedFps)
        val requestedZoom = java.lang.Float.intBitsToFloat(
            p.getInt(ZOOM, java.lang.Float.floatToIntBits(DEFAULT_ZOOM)),
        )
        val faceMetering = p.getBoolean(FACE_AWARE_METERING, DEFAULT_FACE_AWARE_METERING) &&
            support.isFaceMeteringAvailable
        val faceExposure = p.getBoolean(FACE_AWARE_EXPOSURE, DEFAULT_FACE_AWARE_EXPOSURE) &&
            faceMetering && support.isFaceExposureAvailable

        Log.i(
            "RoundVideoDiag",
            "recordingMode=CUSTOM check vs hardware:" +
                " storedQuality=$storedQuality -> $quality (supported=${support.optionAvailable(QUALITY, storedQuality ?: "MAX")})" +
                " requestedFps=$requestedFps (supported=${support.optionAvailable(FPS, requestedFps.toString())})" +
                " holdFps=$requestedHoldFps (supported=${support.canHoldFps(requestedFps)})" +
                " requestedZoom=$requestedZoom (supported=${support.optionAvailable(ZOOM, String.format(Locale.US, "%.1f", requestedZoom))})" +
                " opticalStab=$opticalStabilization (supported=${support.optionAvailable(OPTICAL_STABILIZATION, opticalStabilization.name)})" +
                " stab=$stabilization (supported=${support.optionAvailable(STABILIZATION, stabilization.name)})" +
                " noise=$noise (supported=${support.optionAvailable(NOISE, noise.name)})" +
                " faceMetering=$faceMetering (avail=${support.isFaceMeteringAvailable})" +
                " faceExposure=$faceExposure (avail=${support.isFaceExposureAvailable})",
        )

        val customConfig = RecordingConfig(
            quality,
            clampBitrate(p.getInt(BITRATE, DEFAULT_BITRATE)),
            requestedFps,
            enablePrewarm,
            prewarmFps,
            d.iFrameIntervalSeconds,
            d.maxBFrames,
            requestedHoldFps,
            p.getBoolean(LOW_LIGHT_BOOST, DEFAULT_LOW_LIGHT_BOOST) && support.optionAvailable(LOW_LIGHT_BOOST, "true"),
            aePriority,
            antibanding,
            noise,
            hotPixel,
            shading,
            colorCorrection,
            p.getInt(COLOR_TEMPERATURE, d.colorTemperatureKelvin),
            d.colorTint,
            stabilization,
            opticalStabilization,
            edge,
            distortion,
            aberration,
            tonemap,
            awb,
            p.getBoolean(AE_LOCK, d.aeLock) && support.optionAvailable(AE_LOCK, "true"),
            p.getBoolean(AWB_LOCK, d.awbLock) && support.optionAvailable(AWB_LOCK, "true"),
            p.getInt(EXPOSURE_STEPS, DEFAULT_EXPOSURE_STEPS),
            exposureMode,
            p.getInt(MANUAL_EXPOSURE_US, d.manualExposureTimeUs.toInt()).toLong(),
            p.getInt(MANUAL_ISO, d.manualIso),
            focus,
            java.lang.Float.intBitsToFloat(
                p.getInt(MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(d.manualFocusDistance)),
            ),
            requestedZoom,
            p.getBoolean(REAR_GL_ZOOM, false) && support.rowAvailable(REAR_GL_ZOOM),
            d.aperture,
            false, // Never bake a circular mask into the MP4: Telegram clips the preview itself.
            d.hidePreviewUntilRecording,
            d.audioSampleRate,
            p.getInt(AUDIO_BITRATE, DEFAULT_AUDIO_BITRATE),
            faceMetering,
            faceExposure,
        )
        Log.i("RoundVideoDiag", "Built RecordingConfig=$customConfig")
        return RecordingMode.Custom(customConfig)
    }

    /** Fill missing preferences once, preserving existing user choices. */
    private fun prefs(context: Context): SharedPreferences {
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!p.getBoolean(KEY_DEFAULTS_INITIALIZED, false)) {
            synchronized(this) {
                if (!p.getBoolean(KEY_DEFAULTS_INITIALIZED, false)) {
                    seedMissingDefaults(p)
                }
            }
            sanitizePreferences(context, RoundVideoCameraSupport(context))
        }
        return p
    }

    internal fun seedMissingDefaults(p: SharedPreferences) {
        val e = p.edit()
        if (!p.contains(RECORDER)) e.putBoolean(RECORDER, DEFAULT_RECORDER)
        if (!p.contains(MODE)) e.putBoolean(MODE, DEFAULT_MANUAL_MODE)
        if (!p.contains(QUALITY)) e.putString(QUALITY, DEFAULT_QUALITY)
        if (!p.contains(FPS)) e.putInt(FPS, DEFAULT_FPS)
        if (!p.contains(BITRATE)) e.putInt(BITRATE, DEFAULT_BITRATE)
        if (!p.contains(HOLD_FPS)) e.putBoolean(HOLD_FPS, DEFAULT_HOLD_FPS)
        if (!p.contains(LOW_LIGHT_BOOST)) e.putBoolean(LOW_LIGHT_BOOST, DEFAULT_LOW_LIGHT_BOOST)
        if (!p.contains(AE_PRIORITY)) e.putString(AE_PRIORITY, "OFF")
        if (!p.contains(EXPOSURE_STEPS)) e.putInt(EXPOSURE_STEPS, DEFAULT_EXPOSURE_STEPS)
        if (!p.contains(AWB)) e.putString(AWB, "AUTO")
        if (!p.contains(FOCUS)) e.putString(FOCUS, "CONTINUOUS_VIDEO")
        if (!p.contains(ANTIBANDING)) e.putString(ANTIBANDING, DEFAULT_INITIAL_ANTIBANDING)
        if (!p.contains(ZOOM)) e.putInt(ZOOM, java.lang.Float.floatToIntBits(DEFAULT_ZOOM))
        if (!p.contains(REAR_GL_ZOOM)) e.putBoolean(REAR_GL_ZOOM, false)
        if (!p.contains(NOISE)) e.putString(NOISE, "OFF")
        if (!p.contains(STABILIZATION)) e.putString(STABILIZATION, "OEM_DEFAULT")
        if (!p.contains(OPTICAL_STABILIZATION)) e.putString(OPTICAL_STABILIZATION, "ON")
        if (!p.contains(EDGE)) e.putString(EDGE, "HIGH_QUALITY")
        if (!p.contains(COLOR_CORRECTION)) e.putString(COLOR_CORRECTION, "HIGH_QUALITY")
        if (!p.contains(TONEMAP)) e.putString(TONEMAP, "HIGH_QUALITY")
        if (!p.contains(AUDIO_BITRATE)) e.putInt(AUDIO_BITRATE, DEFAULT_AUDIO_BITRATE)
        if (!p.contains(RECORDING_START_DELAY)) e.putInt(RECORDING_START_DELAY, DEFAULT_RECORDING_START_DELAY_MS)
        if (!p.contains(MAX_DURATION)) e.putInt(MAX_DURATION, DEFAULT_MAX_DURATION_SECONDS)
        if (!p.contains(ENABLE_CONCURRENT_PREWARM)) {
            e.putBoolean(ENABLE_CONCURRENT_PREWARM, DEFAULT_ENABLE_CONCURRENT_PREWARM)
        }
        if (!p.contains(CONCURRENT_PREWARM_FPS)) e.putInt(CONCURRENT_PREWARM_FPS, DEFAULT_CONCURRENT_PREWARM_FPS)
        if (!p.contains(FACE_AWARE_METERING)) e.putBoolean(FACE_AWARE_METERING, DEFAULT_FACE_AWARE_METERING)
        if (!p.contains(FACE_AWARE_EXPOSURE)) e.putBoolean(FACE_AWARE_EXPOSURE, DEFAULT_FACE_AWARE_EXPOSURE)
        e.putBoolean(KEY_DEFAULTS_INITIALIZED, true).apply()
    }

    internal fun isThirtySecondProfile(p: SharedPreferences): Boolean {
        val automatic = !p.getBoolean(MODE, DEFAULT_MANUAL_MODE)
        val quality = p.getString(QUALITY, DEFAULT_QUALITY)
        val bitrate = p.getInt(BITRATE, DEFAULT_BITRATE)
        return isThirtySecondProfile(automatic, quality, bitrate)
    }

    internal fun isThirtySecondProfile(isAutomatic: Boolean, quality: String?, bitrate: Int): Boolean {
        if (isAutomatic) return true
        val highResolution = quality == "MAX" || quality == "TELEGRAM_NOTE_MAX" || quality == "QHD"
        val effectiveBitrate = min(MAX_BITRATE, bitrate)
        return highResolution && effectiveBitrate >= MAX_BITRATE
    }

    internal fun maxAllowedDurationSeconds(p: SharedPreferences): Int =
        if (isThirtySecondProfile(p)) 30 else 60

    internal fun clampRecordingDurationSeconds(
        isAutomatic: Boolean,
        configured: Int,
        maxAllowed: Int,
    ): Int {
        if (isAutomatic) return 30
        return max(1, min(configured, maxAllowed))
    }

    internal fun clampRecordingStartDelayMs(isAutomatic: Boolean, saved: Int): Long {
        if (isAutomatic) return DEFAULT_RECORDING_START_DELAY_MS.toLong()
        return max(0, min(MAX_RECORDING_START_DELAY_MS, saved)).toLong()
    }

    internal fun clampBitrate(bitrate: Int): Int = max(MIN_BITRATE, min(MAX_BITRATE, bitrate))

    internal fun resolveVideoQuality(storedQuality: String?): VideoQuality = when (storedQuality ?: "") {
        "DEFAULT_TELEGRAM" -> VideoQuality.TELEGRAM
        "MEDIUM" -> VideoQuality.IPHONE_LIKE
        "MAX" -> VideoQuality.TELEGRAM_NOTE_MAX
        else -> safeEnum(VideoQuality::class.java, storedQuality, VideoQuality.TELEGRAM_NOTE_MAX)
    }

    // Telegram MessageObject.isRoundVideoDocument rejects w/h > 1280.
    // Old 1440x1440 selection must not silently send a square regular video.
    internal fun capQualityForTelegramRoundVideo(
        quality: VideoQuality,
        width: Int,
        height: Int,
    ): VideoQuality = if (width > 1280 || height > 1280) VideoQuality.FULL_HD else quality

    internal fun <T : Enum<T>> safeEnum(cls: Class<T>, name: String?, fallback: T): T {
        if (name == null) return fallback
        return try {
            java.lang.Enum.valueOf(cls, name)
        } catch (_: IllegalArgumentException) {
            fallback
        }
    }

    private fun <T : Enum<T>> fromPref(
        p: SharedPreferences,
        key: String,
        cls: Class<T>,
        fallback: T,
    ): T = safeEnum(cls, p.getString(key, fallback.name), fallback)
}
