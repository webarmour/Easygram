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
import io.github.webarmour.videomessagerecorder.camera.AudioSourceSetting
import io.github.webarmour.videomessagerecorder.camera.AwbSetting
import io.github.webarmour.videomessagerecorder.camera.ColorCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.DistortionCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.DownscaleFilterSetting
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
import io.github.webarmour.videomessagerecorder.camera.VideoBitrateModeSetting
import io.github.webarmour.videomessagerecorder.camera.VideoQuality
import org.telegram.messenger.BuildVars
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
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
    const val LIVE_PREVIEW = "live_preview"
    const val REMEMBER_LAST_CAMERA = "remember_last_camera"
    const val RIGHT_VERTICAL_CONTROLS = "right_vertical_controls"
    const val PREVIEW_30_FPS = "preview_30_fps"
    const val LAST_CAMERA_REAR = "last_camera_rear"
    const val MODE = "mode"
    const val SELECTED_PRESET = "selected_preset"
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
    const val OVERSAMPLE_SOURCE = "oversample_source"
    const val DOWNSCALE_FILTER = "downscale_filter"
    const val GL_SHARPENING = "gl_sharpening"
    const val I_FRAME_INTERVAL = "i_frame_interval"
    const val VIDEO_BITRATE_MODE = "video_bitrate_mode"
    const val ENCODER_MAX_COMPLEXITY = "encoder_max_complexity"
    const val ENCODER_OPERATING_RATE = "encoder_operating_rate"
    const val VIDEO_QP_MAX = "video_qp_max"
    const val AUDIO_SOURCE = "audio_source"
    const val AUDIO_CHANNELS = "audio_channels"
    const val AUDIO_NOISE_SUPPRESSOR = "audio_noise_suppressor"
    const val AUDIO_AUTO_GAIN_CONTROL = "audio_auto_gain_control"
    const val PORTRAIT_BOKEH = "portrait_bokeh"
    const val INSTANT_ZOOM = "instant_zoom"
    const val TORCH_ENABLED = "torch_enabled"
    const val TAP_TO_FOCUS = "tap_to_focus"
    const val SIZE_RISK_DISMISSED_FINGERPRINT = "size_risk_dismissed_fingerprint"
    const val COLLAPSED_SECTIONS = "collapsed_sections"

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
    const val DEFAULT_OVERSAMPLE_SOURCE = false
    const val DEFAULT_GL_SHARPENING = 0
    const val DEFAULT_I_FRAME_INTERVAL = 1
    const val DEFAULT_ENCODER_MAX_COMPLEXITY = false
    const val DEFAULT_ENCODER_OPERATING_RATE = true
    const val DEFAULT_VIDEO_QP_MAX = 0
    const val DEFAULT_AUDIO_CHANNELS = 1
    const val DEFAULT_AUDIO_NOISE_SUPPRESSOR = false
    const val DEFAULT_AUDIO_AUTO_GAIN_CONTROL = false
    const val DEFAULT_PORTRAIT_BOKEH = false
    const val DEFAULT_INSTANT_ZOOM = true
    const val DEFAULT_TORCH_ENABLED = false
    const val DEFAULT_TAP_TO_FOCUS = true
    const val DEFAULT_RIGHT_VERTICAL_CONTROLS = false
    const val DEFAULT_PREVIEW_30_FPS = false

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
    @JvmField val DEFAULT_OPTICAL_STABILIZATION: OpticalStabilizationSetting = OpticalStabilizationSetting.OFF
    @JvmField val DEFAULT_EDGE: EdgeSetting = EdgeSetting.HIGH_QUALITY
    @JvmField val DEFAULT_COLOR_CORRECTION: ColorCorrectionSetting = ColorCorrectionSetting.HIGH_QUALITY
    @JvmField val DEFAULT_TONEMAP: TonemapSetting = TonemapSetting.HIGH_QUALITY
    @JvmField val DEFAULT_DOWNSCALE_FILTER: DownscaleFilterSetting = DownscaleFilterSetting.BILINEAR
    @JvmField val DEFAULT_VIDEO_BITRATE_MODE: VideoBitrateModeSetting = VideoBitrateModeSetting.VBR
    @JvmField val DEFAULT_AUDIO_SOURCE: AudioSourceSetting = AudioSourceSetting.MIC

    private val modeCacheLock = Any()
    private val modeCacheGeneration = AtomicLong(0L)
    @Volatile private var observedPrefs: SharedPreferences? = null
    @Volatile private var observedSupport: RoundVideoCameraSupportQuery? = null
    @Volatile private var cachedRecordingMode: RecordingMode? = null

    // Held as a strong field reference because SharedPreferences stores listeners in a WeakHashMap.
    private val prefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || !isNonRecordingModeKey(key)) {
            invalidateRecordingModeCache()
        }
    }

    /**
     * Keys written outside recording configuration (for example [LAST_CAMERA_REAR] updated on
     * every recording session, or settings-UI layout state) that never affect [recordingMode].
     */
    internal fun isNonRecordingModeKey(key: String): Boolean =
        key == LAST_CAMERA_REAR ||
            key == COLLAPSED_SECTIONS ||
            key == SIZE_RISK_DISMISSED_FINGERPRINT ||
            key == RIGHT_VERTICAL_CONTROLS ||
            key == LIVE_PREVIEW

    @JvmStatic
    fun invalidateRecordingModeCache() {
        modeCacheGeneration.incrementAndGet()
        cachedRecordingMode = null
    }

    @JvmStatic
    fun isRecordingModeCached(): Boolean = cachedRecordingMode != null

    private fun bindCacheObserver(p: SharedPreferences, support: RoundVideoCameraSupportQuery) {
        if (observedPrefs === p && observedSupport === support) return
        synchronized(modeCacheLock) {
            if (observedPrefs !== p) {
                observedPrefs?.unregisterOnSharedPreferenceChangeListener(prefChangeListener)
                p.registerOnSharedPreferenceChangeListener(prefChangeListener)
                observedPrefs = p
                modeCacheGeneration.incrementAndGet()
                cachedRecordingMode = null
            }
            if (observedSupport !== support) {
                observedSupport = support
                modeCacheGeneration.incrementAndGet()
                cachedRecordingMode = null
            }
        }
    }

    @JvmStatic
    fun isAutomatic(context: Context): Boolean = !prefs(context).getBoolean(MODE, DEFAULT_MANUAL_MODE)

    @JvmStatic
    fun activePreset(context: Context): RoundVideoDeviceTier? = RoundVideoPresets.activePreset(prefs(context))

    @JvmStatic
    fun rememberLastCamera(context: Context): Boolean = prefs(context).getBoolean(REMEMBER_LAST_CAMERA, false)

    @JvmStatic
    fun isRightVerticalControlsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(RIGHT_VERTICAL_CONTROLS, DEFAULT_RIGHT_VERTICAL_CONTROLS)

    @JvmStatic
    fun isPreview30FpsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(PREVIEW_30_FPS, DEFAULT_PREVIEW_30_FPS)

    @JvmStatic
    fun lastCameraWasRear(context: Context): Boolean = prefs(context).getBoolean(LAST_CAMERA_REAR, false)

    @JvmStatic
    fun setLastCameraWasRear(context: Context, rear: Boolean) {
        prefs(context).edit().putBoolean(LAST_CAMERA_REAR, rear).apply()
    }

    @JvmStatic
    fun isTapToFocusEnabled(context: Context): Boolean {
        if (isAutomatic(context)) return DEFAULT_TAP_TO_FOCUS
        val preset = activePreset(context)
        if (preset != null) return RoundVideoPresets.presetConfig(preset).tapToFocusEnabled
        val p = prefs(context)
        val focus = fromPref(p, FOCUS, FocusSetting::class.java, DEFAULT_FOCUS)
        return focus != FocusSetting.MANUAL && p.getBoolean(TAP_TO_FOCUS, DEFAULT_TAP_TO_FOCUS)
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
        val preset = activePreset(context)
        if (preset != null) return RoundVideoPresets.presetStartDelayMs(preset)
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
        val preset = activePreset(context)
        if (preset != null) return RoundVideoPresets.presetMaxDurationSeconds(preset)
        val configured = prefs(context).getInt(MAX_DURATION, DEFAULT_MAX_DURATION_SECONDS)
        return clampRecordingDurationSeconds(false, configured, maxAllowedDurationSeconds(context))
    }

    @JvmStatic
    fun recordingMode(context: Context): RecordingMode {
        val support = RoundVideoCameraSupport.get(context)
        val p = prefs(context)
        return resolveRecordingModeCached(
            p = p,
            support = support.asQuery(),
            logDiagnostics = true,
            contextForLogs = context,
        )
    }

    internal fun resolveRecordingModeCached(
        p: SharedPreferences,
        support: RoundVideoCameraSupportQuery,
        logDiagnostics: Boolean = false,
        contextForLogs: Context? = null,
    ): RecordingMode {
        bindCacheObserver(p, support)
        cachedRecordingMode?.let { cached ->
            if (logDiagnostics && BuildVars.LOGS_ENABLED) {
                Log.i("RoundVideoDiag", "recordingMode (cached)=$cached")
            }
            return cached
        }

        // Sanitize before snapshotting modeCacheGeneration so any clamping edits complete first,
        // while any concurrent external preference change during construction invalidates caching.
        RoundVideoPreferenceSanitizer.sanitizePreferences(p, support)
        val generationSnapshot = modeCacheGeneration.get()
        val built = buildRecordingModeFromSanitizedPrefs(
            p = p,
            support = support,
            logDiagnostics = logDiagnostics,
            contextForLogs = contextForLogs,
        )
        synchronized(modeCacheLock) {
            if (observedPrefs === p &&
                observedSupport === support &&
                modeCacheGeneration.get() == generationSnapshot
            ) {
                cachedRecordingMode = built
            }
        }
        return built
    }

    private fun buildRecordingModeFromSanitizedPrefs(
        p: SharedPreferences,
        support: RoundVideoCameraSupportQuery,
        logDiagnostics: Boolean,
        contextForLogs: Context?,
    ): RecordingMode {
        val manualMode = p.getBoolean(MODE, DEFAULT_MANUAL_MODE)
        val activePreset = RoundVideoPresets.activePreset(p)
        if (logDiagnostics && BuildVars.LOGS_ENABLED) {
            val delayLog = contextForLogs?.let { recordingStartDelayMs(it) } ?: -1L
            val maxDurLog = contextForLogs?.let { maxRecordingDurationSeconds(it) } ?: maxAllowedDurationSeconds(p)
            Log.i(
                "RoundVideoDiag",
                "prefs dump: mode(manual)=$manualMode preset=$activePreset" +
                    " allPrefs=${p.all}" +
                    " startDelayMs=$delayLog" +
                    " maxDurationSec=$maxDurLog",
            )
        }
        if (!manualMode) {
            if (logDiagnostics && BuildVars.LOGS_ENABLED) {
                val autoCfg = RecordingMode.Auto.preferredConfig
                Log.i("RoundVideoDiag", "recordingMode=AUTO preferredConfig=$autoCfg")
            }
            return RecordingMode.Auto
        }
        if (activePreset != null) {
            val presetCfg = RoundVideoPresets.presetConfigForDevice(activePreset, support)
                .copy(preview30FpsDuringRecording = p.getBoolean(PREVIEW_30_FPS, DEFAULT_PREVIEW_30_FPS))
            if (logDiagnostics && BuildVars.LOGS_ENABLED) {
                Log.i("RoundVideoDiag", "recordingMode=PRESET($activePreset) config=$presetCfg")
            }
            return RecordingMode.Custom(presetCfg)
        }

        val d = RecordingConfig()
        val storedQuality = p.getString(QUALITY, DEFAULT_QUALITY)
        val rawQuality = resolveVideoQuality(storedQuality)
        val rawSidePx = videoQualitySidePx(rawQuality)
        val quality = capQualityForTelegramRoundVideo(
            rawQuality,
            rawSidePx,
            rawSidePx,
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
            support.isPrewarmAvailable()
        val prewarmFps = p.getInt(CONCURRENT_PREWARM_FPS, DEFAULT_CONCURRENT_PREWARM_FPS)
            .coerceIn(1, RoundVideoCameraSupport.MAX_CONCURRENT_PREWARM_FPS)

        val requestedFps = p.getInt(FPS, DEFAULT_FPS)
        val requestedHoldFps = p.getBoolean(HOLD_FPS, DEFAULT_HOLD_FPS) && support.canHoldFps(requestedFps)
        val requestedZoom = java.lang.Float.intBitsToFloat(
            p.getInt(ZOOM, java.lang.Float.floatToIntBits(DEFAULT_ZOOM)),
        )
        val faceMetering = p.getBoolean(FACE_AWARE_METERING, DEFAULT_FACE_AWARE_METERING) &&
            support.isFaceMeteringAvailable()
        val faceExposure = p.getBoolean(FACE_AWARE_EXPOSURE, DEFAULT_FACE_AWARE_EXPOSURE) &&
            faceMetering && support.isFaceExposureAvailable()

        // Heavy / low-ROI GPU and encoder tuning options are hidden from the Easygram UI and
        // forced to safe defaults so stale saved preferences cannot degrade 60 fps stability.
        val oversampleSource = DEFAULT_OVERSAMPLE_SOURCE
        val downscaleFilter = DEFAULT_DOWNSCALE_FILTER
        val glSharpeningPercent = DEFAULT_GL_SHARPENING
        val iFrameIntervalSeconds = p.getInt(I_FRAME_INTERVAL, DEFAULT_I_FRAME_INTERVAL).coerceIn(1, 5)
        val rawBitrateMode = fromPref(p, VIDEO_BITRATE_MODE, VideoBitrateModeSetting::class.java, DEFAULT_VIDEO_BITRATE_MODE)
        val videoBitrateMode = if (support.optionAvailable(VIDEO_BITRATE_MODE, rawBitrateMode.name)) {
            rawBitrateMode
        } else {
            safeEnum(
                VideoBitrateModeSetting::class.java,
                support.firstSupported(VIDEO_BITRATE_MODE, DEFAULT_VIDEO_BITRATE_MODE.name, "VBR", "CBR", "CQ"),
                DEFAULT_VIDEO_BITRATE_MODE,
            )
        }
        val encoderMaxComplexity = DEFAULT_ENCODER_MAX_COMPLEXITY
        val encoderOperatingRate = p.getBoolean(ENCODER_OPERATING_RATE, DEFAULT_ENCODER_OPERATING_RATE)
        val videoQpMax = DEFAULT_VIDEO_QP_MAX
        val rawAudioSource = fromPref(p, AUDIO_SOURCE, AudioSourceSetting::class.java, DEFAULT_AUDIO_SOURCE)
        val audioSource = if (support.optionAvailable(AUDIO_SOURCE, rawAudioSource.name)) {
            rawAudioSource
        } else {
            DEFAULT_AUDIO_SOURCE
        }
        val requestedAudioChannels = p.getInt(AUDIO_CHANNELS, DEFAULT_AUDIO_CHANNELS)
        val audioChannels = if (requestedAudioChannels == 2 && support.optionAvailable(AUDIO_CHANNELS, "2")) 2 else 1
        val audioNoiseSuppressor = p.getBoolean(AUDIO_NOISE_SUPPRESSOR, DEFAULT_AUDIO_NOISE_SUPPRESSOR) &&
            audioSource != AudioSourceSetting.UNPROCESSED &&
            support.rowAvailable(AUDIO_NOISE_SUPPRESSOR)
        val audioAutoGainControl = p.getBoolean(AUDIO_AUTO_GAIN_CONTROL, DEFAULT_AUDIO_AUTO_GAIN_CONTROL) &&
            audioSource != AudioSourceSetting.UNPROCESSED &&
            support.rowAvailable(AUDIO_AUTO_GAIN_CONTROL)
        val portraitBokeh = p.getBoolean(PORTRAIT_BOKEH, DEFAULT_PORTRAIT_BOKEH) &&
            support.canPortraitBokeh(storedQuality, requestedFps)
        val instantZoom = p.getBoolean(INSTANT_ZOOM, DEFAULT_INSTANT_ZOOM) &&
            support.rowAvailable(INSTANT_ZOOM)
        val torchEnabled = p.getBoolean(TORCH_ENABLED, DEFAULT_TORCH_ENABLED) &&
            support.rowAvailable(TORCH_ENABLED)
        val tapToFocusEnabled = p.getBoolean(TAP_TO_FOCUS, DEFAULT_TAP_TO_FOCUS) &&
            focus != FocusSetting.MANUAL &&
            support.rowAvailable(TAP_TO_FOCUS)

        if (logDiagnostics && BuildVars.LOGS_ENABLED) {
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
                    " faceMetering=$faceMetering (avail=${support.isFaceMeteringAvailable()})" +
                    " faceExposure=$faceExposure (avail=${support.isFaceExposureAvailable()})" +
                    " oversample=$oversampleSource (avail=${support.canOversampleSource(storedQuality, requestedFps)})" +
                    " downscale=$downscaleFilter glSharp=$glSharpeningPercent%" +
                    " iFrame=${iFrameIntervalSeconds}s bitrateMode=$videoBitrateMode" +
                    " maxComplexity=$encoderMaxComplexity opRate=$encoderOperatingRate qpMax=$videoQpMax" +
                    " audioSource=$audioSource ch=$audioChannels ns=$audioNoiseSuppressor agc=$audioAutoGainControl" +
                    " bokeh=$portraitBokeh (avail=${support.canPortraitBokeh(storedQuality, requestedFps)})" +
                    " instantZoom=$instantZoom torch=$torchEnabled tapToFocus=$tapToFocusEnabled",
            )
        }

        val customConfig = RecordingConfig(
            quality = quality,
            videoBitrate = clampBitrate(p.getInt(BITRATE, DEFAULT_BITRATE)),
            frameRate = requestedFps,
            enableConcurrentPrewarm = enablePrewarm,
            concurrentPrewarmFps = prewarmFps,
            iFrameIntervalSeconds = iFrameIntervalSeconds,
            maxBFrames = d.maxBFrames,
            holdFpsInLowLight = requestedHoldFps,
            lowLightBoost = p.getBoolean(LOW_LIGHT_BOOST, DEFAULT_LOW_LIGHT_BOOST) &&
                support.optionAvailable(LOW_LIGHT_BOOST, "true"),
            aePriority = aePriority,
            antibanding = antibanding,
            noiseReduction = noise,
            hotPixelCorrection = hotPixel,
            lensShading = shading,
            colorCorrection = colorCorrection,
            colorTemperatureKelvin = p.getInt(COLOR_TEMPERATURE, d.colorTemperatureKelvin),
            colorTint = d.colorTint,
            stabilization = stabilization,
            opticalStabilization = opticalStabilization,
            edgeEnhancement = edge,
            distortionCorrection = distortion,
            aberrationCorrection = aberration,
            tonemap = tonemap,
            awb = awb,
            aeLock = p.getBoolean(AE_LOCK, d.aeLock) && support.optionAvailable(AE_LOCK, "true"),
            awbLock = p.getBoolean(AWB_LOCK, d.awbLock) && support.optionAvailable(AWB_LOCK, "true"),
            exposureCompensationSteps = p.getInt(EXPOSURE_STEPS, DEFAULT_EXPOSURE_STEPS),
            exposureMode = exposureMode,
            manualExposureTimeUs = p.getInt(MANUAL_EXPOSURE_US, d.manualExposureTimeUs.toInt()).toLong(),
            manualIso = p.getInt(MANUAL_ISO, d.manualIso),
            focus = focus,
            manualFocusDistance = java.lang.Float.intBitsToFloat(
                p.getInt(MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(d.manualFocusDistance)),
            ),
            zoomRatio = requestedZoom,
            enableRearGlZoom = p.getBoolean(REAR_GL_ZOOM, false) && support.rowAvailable(REAR_GL_ZOOM),
            aperture = d.aperture,
            circleMaskInSavedVideo = false, // Never bake a circular mask into the MP4: Telegram clips the preview itself.
            hidePreviewUntilRecording = d.hidePreviewUntilRecording,
            audioSampleRate = d.audioSampleRate,
            audioBitrate = p.getInt(AUDIO_BITRATE, DEFAULT_AUDIO_BITRATE),
            faceAwareMetering = faceMetering,
            faceAwareExposure = faceExposure,
            oversampleSource = oversampleSource,
            downscaleFilter = downscaleFilter,
            glSharpening = glSharpeningPercent / 100f,
            videoBitrateMode = videoBitrateMode,
            encoderMaxComplexity = encoderMaxComplexity,
            encoderOperatingRate = encoderOperatingRate,
            videoQpMax = videoQpMax,
            audioSource = audioSource,
            audioChannels = audioChannels,
            audioNoiseSuppressor = audioNoiseSuppressor,
            audioAutoGainControl = audioAutoGainControl,
            portraitBokeh = portraitBokeh,
            instantZoom = instantZoom,
            torchEnabled = torchEnabled,
            tapToFocusEnabled = tapToFocusEnabled,
            preview30FpsDuringRecording = p.getBoolean(PREVIEW_30_FPS, DEFAULT_PREVIEW_30_FPS),
        )
        if (logDiagnostics && BuildVars.LOGS_ENABLED) {
            Log.i("RoundVideoDiag", "Built RecordingConfig=$customConfig")
        }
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
            sanitizePreferences(context, RoundVideoCameraSupport.get(context))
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
        if (!p.contains(NOISE)) e.putString(NOISE, DEFAULT_NOISE.name)
        if (!p.contains(STABILIZATION)) e.putString(STABILIZATION, DEFAULT_STABILIZATION.name)
        if (!p.contains(OPTICAL_STABILIZATION)) e.putString(OPTICAL_STABILIZATION, DEFAULT_OPTICAL_STABILIZATION.name)
        if (!p.contains(EDGE)) e.putString(EDGE, DEFAULT_EDGE.name)
        if (!p.contains(COLOR_CORRECTION)) e.putString(COLOR_CORRECTION, DEFAULT_COLOR_CORRECTION.name)
        if (!p.contains(TONEMAP)) e.putString(TONEMAP, DEFAULT_TONEMAP.name)
        if (!p.contains(AUDIO_BITRATE)) e.putInt(AUDIO_BITRATE, DEFAULT_AUDIO_BITRATE)
        if (!p.contains(RECORDING_START_DELAY)) e.putInt(RECORDING_START_DELAY, DEFAULT_RECORDING_START_DELAY_MS)
        if (!p.contains(MAX_DURATION)) e.putInt(MAX_DURATION, DEFAULT_MAX_DURATION_SECONDS)
        if (!p.contains(ENABLE_CONCURRENT_PREWARM)) {
            e.putBoolean(ENABLE_CONCURRENT_PREWARM, DEFAULT_ENABLE_CONCURRENT_PREWARM)
        }
        if (!p.contains(CONCURRENT_PREWARM_FPS)) e.putInt(CONCURRENT_PREWARM_FPS, DEFAULT_CONCURRENT_PREWARM_FPS)
        if (!p.contains(FACE_AWARE_METERING)) e.putBoolean(FACE_AWARE_METERING, DEFAULT_FACE_AWARE_METERING)
        if (!p.contains(FACE_AWARE_EXPOSURE)) e.putBoolean(FACE_AWARE_EXPOSURE, DEFAULT_FACE_AWARE_EXPOSURE)
        if (!p.contains(OVERSAMPLE_SOURCE)) e.putBoolean(OVERSAMPLE_SOURCE, DEFAULT_OVERSAMPLE_SOURCE)
        if (!p.contains(DOWNSCALE_FILTER)) e.putString(DOWNSCALE_FILTER, DEFAULT_DOWNSCALE_FILTER.name)
        if (!p.contains(GL_SHARPENING)) e.putInt(GL_SHARPENING, DEFAULT_GL_SHARPENING)
        if (!p.contains(I_FRAME_INTERVAL)) e.putInt(I_FRAME_INTERVAL, DEFAULT_I_FRAME_INTERVAL)
        if (!p.contains(VIDEO_BITRATE_MODE)) e.putString(VIDEO_BITRATE_MODE, DEFAULT_VIDEO_BITRATE_MODE.name)
        if (!p.contains(ENCODER_MAX_COMPLEXITY)) e.putBoolean(ENCODER_MAX_COMPLEXITY, DEFAULT_ENCODER_MAX_COMPLEXITY)
        if (!p.contains(ENCODER_OPERATING_RATE)) e.putBoolean(ENCODER_OPERATING_RATE, DEFAULT_ENCODER_OPERATING_RATE)
        if (!p.contains(VIDEO_QP_MAX)) e.putInt(VIDEO_QP_MAX, DEFAULT_VIDEO_QP_MAX)
        if (!p.contains(AUDIO_SOURCE)) e.putString(AUDIO_SOURCE, DEFAULT_AUDIO_SOURCE.name)
        if (!p.contains(AUDIO_CHANNELS)) e.putInt(AUDIO_CHANNELS, DEFAULT_AUDIO_CHANNELS)
        if (!p.contains(AUDIO_NOISE_SUPPRESSOR)) e.putBoolean(AUDIO_NOISE_SUPPRESSOR, DEFAULT_AUDIO_NOISE_SUPPRESSOR)
        if (!p.contains(AUDIO_AUTO_GAIN_CONTROL)) e.putBoolean(AUDIO_AUTO_GAIN_CONTROL, DEFAULT_AUDIO_AUTO_GAIN_CONTROL)
        if (!p.contains(PORTRAIT_BOKEH)) e.putBoolean(PORTRAIT_BOKEH, DEFAULT_PORTRAIT_BOKEH)
        if (!p.contains(INSTANT_ZOOM)) e.putBoolean(INSTANT_ZOOM, DEFAULT_INSTANT_ZOOM)
        if (!p.contains(TORCH_ENABLED)) e.putBoolean(TORCH_ENABLED, DEFAULT_TORCH_ENABLED)
        if (!p.contains(TAP_TO_FOCUS)) e.putBoolean(TAP_TO_FOCUS, DEFAULT_TAP_TO_FOCUS)
        e.putBoolean(KEY_DEFAULTS_INITIALIZED, true).apply()
        invalidateRecordingModeCache()
    }

    internal fun isThirtySecondProfile(p: SharedPreferences): Boolean {
        val automatic = !p.getBoolean(MODE, DEFAULT_MANUAL_MODE)
        val preset = RoundVideoPresets.activePreset(p)
        if (preset != null) {
            return RoundVideoPresets.presetMaxDurationSeconds(preset) <= 30
        }
        val quality = p.getString(QUALITY, DEFAULT_QUALITY)
        val bitrate = p.getInt(BITRATE, DEFAULT_BITRATE)
        val bitrateMode = p.getString(VIDEO_BITRATE_MODE, DEFAULT_VIDEO_BITRATE_MODE.name)
        val qpMax = DEFAULT_VIDEO_QP_MAX
        return isThirtySecondProfile(automatic, quality, bitrate, bitrateMode, qpMax)
    }

    internal fun isThirtySecondProfile(
        isAutomatic: Boolean,
        quality: String?,
        bitrate: Int,
        videoBitrateMode: String? = null,
        videoQpMax: Int = 0,
    ): Boolean {
        if (isAutomatic) return true
        val effectiveBitrate = min(MAX_BITRATE, bitrate)
        if (effectiveBitrate >= MAX_BITRATE) return true
        if (videoBitrateMode == VideoBitrateModeSetting.CQ.name) return true
        if (videoQpMax > 0) return true
        return false
    }

    internal fun maxAllowedDurationSeconds(p: SharedPreferences): Int {
        val preset = RoundVideoPresets.activePreset(p)
        if (preset != null) return RoundVideoPresets.presetMaxDurationSeconds(preset)
        if (isThirtySecondProfile(p)) return 30
        val effectiveBitrate = min(MAX_BITRATE, p.getInt(BITRATE, DEFAULT_BITRATE))
        return if (effectiveBitrate >= 1_500_000) 45 else 60
    }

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

    internal fun videoQualitySidePx(quality: VideoQuality): Int = when (quality) {
        VideoQuality.COMPACT -> 320
        VideoQuality.TELEGRAM -> 384
        VideoQuality.IPHONE_LIKE -> 400
        VideoQuality.HIGH -> 480
        VideoQuality.TELEGRAM_NOTE_MAX -> 640
        VideoQuality.HD -> 720
        VideoQuality.FULL_HD -> 1080
        VideoQuality.QHD -> 1440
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
