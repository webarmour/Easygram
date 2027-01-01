/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import io.github.webarmour.videomessagerecorder.camera.AberrationCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.AePrioritySetting
import io.github.webarmour.videomessagerecorder.camera.AntibandingSetting
import io.github.webarmour.videomessagerecorder.camera.AudioSourceSetting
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
import io.github.webarmour.videomessagerecorder.camera.VideoBitrateModeSetting
import io.github.webarmour.videomessagerecorder.camera.VideoQuality
import org.telegram.messenger.SharedConfig

/**
 * Hardware performance tier used to recommend a Video Messages recording preset.
 */
enum class RoundVideoDeviceTier(val storageValue: String) {
    FLAGSHIP("flagship"),
    MIDRANGE("midrange"),
    BUDGET("budget"),
    ;

    companion object {
        @JvmStatic
        fun fromStorageValue(raw: String?): RoundVideoDeviceTier? =
            values().firstOrNull { it.storageValue == raw }
    }
}

/**
 * Curated Video Messages presets tailored for flagship, midrange, and budget Android devices.
 *
 * Presets are non-destructive: selecting a preset only updates [RoundVideoPreferences.MODE] and
 * [RoundVideoPreferences.SELECTED_PRESET] without overwriting any previously saved manual settings.
 * Switching back to Manual restores the user's exact custom configuration intact.
 */
object RoundVideoPresets {

    private const val GIB: Long = 1024L * 1024L * 1024L
    private const val FLAGSHIP_RAM_MIN_BYTES: Long = (7.5 * GIB).toLong()
    private const val MIDRANGE_RAM_MIN_BYTES: Long = (4.5 * GIB).toLong()

    /**
     * Returns the currently active preset tier, or `null` when in Automatic or Manual mode.
     */
    @JvmStatic
    fun activePreset(prefs: SharedPreferences): RoundVideoDeviceTier? {
        if (!prefs.getBoolean(RoundVideoPreferences.MODE, RoundVideoPreferences.DEFAULT_MANUAL_MODE)) {
            return null
        }
        return RoundVideoDeviceTier.fromStorageValue(
            prefs.getString(RoundVideoPreferences.SELECTED_PRESET, null),
        )
    }

    /**
     * Selects [tier] as the active mode without modifying any saved manual preferences.
     */
    @JvmStatic
    fun selectPreset(prefs: SharedPreferences, tier: RoundVideoDeviceTier) {
        prefs.edit()
            .putBoolean(RoundVideoPreferences.MODE, true)
            .putString(RoundVideoPreferences.SELECTED_PRESET, tier.storageValue)
            .apply()
        RoundVideoPreferences.invalidateRecordingModeCache()
    }

    @JvmStatic
    fun presetStartDelayMs(tier: RoundVideoDeviceTier): Long = when (tier) {
        RoundVideoDeviceTier.FLAGSHIP -> 200L
        RoundVideoDeviceTier.MIDRANGE -> 200L
        RoundVideoDeviceTier.BUDGET -> 250L
    }

    @JvmStatic
    fun presetMaxDurationSeconds(tier: RoundVideoDeviceTier): Int = when (tier) {
        RoundVideoDeviceTier.FLAGSHIP -> 30
        RoundVideoDeviceTier.MIDRANGE -> 45
        RoundVideoDeviceTier.BUDGET -> 60
    }

    /**
     * Base curated [RecordingConfig] for [tier] before device-specific capability clamping.
     */
    @JvmStatic
    fun presetConfig(tier: RoundVideoDeviceTier): RecordingConfig = when (tier) {
        RoundVideoDeviceTier.FLAGSHIP -> RecordingConfig(
            quality = VideoQuality.TELEGRAM_NOTE_MAX, // 640x640
            videoBitrate = 2_000_000,
            frameRate = 60,
            enableConcurrentPrewarm = false,
            concurrentPrewarmFps = 60,
            iFrameIntervalSeconds = 2,
            maxBFrames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) 1 else 0,
            holdFpsInLowLight = true,
            lowLightBoost = false,
            aePriority = AePrioritySetting.OFF,
            antibanding = AntibandingSetting.AUTO,
            noiseReduction = NoiseReductionSetting.OFF,
            hotPixelCorrection = HotPixelSetting.HIGH_QUALITY,
            lensShading = ShadingSetting.HIGH_QUALITY,
            colorCorrection = ColorCorrectionSetting.HIGH_QUALITY,
            stabilization = StabilizationSetting.PREVIEW,
            opticalStabilization = OpticalStabilizationSetting.OFF,
            edgeEnhancement = EdgeSetting.HIGH_QUALITY,
            distortionCorrection = DistortionCorrectionSetting.FAST,
            aberrationCorrection = AberrationCorrectionSetting.HIGH_QUALITY,
            tonemap = TonemapSetting.HIGH_QUALITY,
            awb = AwbSetting.AUTO,
            aeLock = false,
            awbLock = false,
            exposureCompensationSteps = -2,
            exposureMode = ExposureMode.AUTO,
            focus = FocusSetting.CONTINUOUS_VIDEO,
            zoomRatio = 1.0f,
            enableRearGlZoom = false,
            audioBitrate = 192_000,
            faceAwareMetering = true,
            faceAwareExposure = false,
            oversampleSource = RoundVideoPreferences.DEFAULT_OVERSAMPLE_SOURCE,
            downscaleFilter = RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER,
            glSharpening = 0f,
            videoBitrateMode = VideoBitrateModeSetting.VBR,
            encoderMaxComplexity = false,
            encoderOperatingRate = true,
            videoQpMax = 0,
            audioSource = AudioSourceSetting.CAMCORDER,
            audioChannels = 1,
            audioNoiseSuppressor = false,
            audioAutoGainControl = false,
            portraitBokeh = false,
            instantZoom = true,
            torchEnabled = false,
            tapToFocusEnabled = true,
        )

        RoundVideoDeviceTier.MIDRANGE -> RecordingConfig(
            quality = VideoQuality.TELEGRAM_NOTE_MAX, // 640x640
            videoBitrate = 1_500_000,
            frameRate = 30,
            enableConcurrentPrewarm = false,
            concurrentPrewarmFps = 30,
            iFrameIntervalSeconds = 2,
            maxBFrames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) 2 else 0,
            holdFpsInLowLight = true,
            lowLightBoost = false,
            aePriority = AePrioritySetting.OFF,
            antibanding = AntibandingSetting.AUTO,
            noiseReduction = NoiseReductionSetting.MINIMAL,
            hotPixelCorrection = HotPixelSetting.FAST,
            lensShading = ShadingSetting.FAST,
            colorCorrection = ColorCorrectionSetting.HIGH_QUALITY,
            stabilization = StabilizationSetting.OEM_DEFAULT,
            opticalStabilization = OpticalStabilizationSetting.OFF,
            edgeEnhancement = EdgeSetting.FAST,
            distortionCorrection = DistortionCorrectionSetting.FAST,
            aberrationCorrection = AberrationCorrectionSetting.FAST,
            tonemap = TonemapSetting.HIGH_QUALITY,
            awb = AwbSetting.AUTO,
            aeLock = false,
            awbLock = false,
            exposureCompensationSteps = 0,
            exposureMode = ExposureMode.AUTO,
            focus = FocusSetting.CONTINUOUS_VIDEO,
            zoomRatio = 1.0f,
            enableRearGlZoom = false,
            audioBitrate = 128_000,
            faceAwareMetering = true,
            faceAwareExposure = false,
            oversampleSource = RoundVideoPreferences.DEFAULT_OVERSAMPLE_SOURCE,
            downscaleFilter = RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER,
            glSharpening = 0f,
            videoBitrateMode = VideoBitrateModeSetting.VBR,
            encoderMaxComplexity = false,
            encoderOperatingRate = true,
            videoQpMax = 0,
            audioSource = AudioSourceSetting.MIC,
            audioChannels = 1,
            audioNoiseSuppressor = false,
            audioAutoGainControl = false,
            portraitBokeh = false,
            instantZoom = true,
            torchEnabled = false,
            tapToFocusEnabled = true,
        )

        RoundVideoDeviceTier.BUDGET -> RecordingConfig(
            quality = VideoQuality.HIGH, // 480x480
            videoBitrate = 1_000_000,
            frameRate = 30,
            enableConcurrentPrewarm = false,
            concurrentPrewarmFps = 15,
            iFrameIntervalSeconds = 2,
            maxBFrames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) 2 else 0,
            holdFpsInLowLight = false,
            lowLightBoost = false,
            aePriority = AePrioritySetting.OFF,
            antibanding = AntibandingSetting.AUTO,
            noiseReduction = NoiseReductionSetting.FAST,
            hotPixelCorrection = HotPixelSetting.FAST,
            lensShading = ShadingSetting.FAST,
            colorCorrection = ColorCorrectionSetting.FAST,
            stabilization = StabilizationSetting.OEM_DEFAULT,
            opticalStabilization = OpticalStabilizationSetting.OFF,
            edgeEnhancement = EdgeSetting.FAST,
            distortionCorrection = DistortionCorrectionSetting.FAST,
            aberrationCorrection = AberrationCorrectionSetting.FAST,
            tonemap = TonemapSetting.FAST,
            awb = AwbSetting.AUTO,
            aeLock = false,
            awbLock = false,
            exposureCompensationSteps = 0,
            exposureMode = ExposureMode.AUTO,
            focus = FocusSetting.CONTINUOUS_VIDEO,
            zoomRatio = 1.0f,
            enableRearGlZoom = false,
            audioBitrate = 96_000,
            faceAwareMetering = false,
            faceAwareExposure = false,
            oversampleSource = RoundVideoPreferences.DEFAULT_OVERSAMPLE_SOURCE,
            downscaleFilter = RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER,
            glSharpening = 0f,
            videoBitrateMode = VideoBitrateModeSetting.VBR,
            encoderMaxComplexity = false,
            encoderOperatingRate = false,
            videoQpMax = 0,
            audioSource = AudioSourceSetting.MIC,
            audioChannels = 1,
            audioNoiseSuppressor = false,
            audioAutoGainControl = false,
            portraitBokeh = false,
            instantZoom = false,
            torchEnabled = false,
            tapToFocusEnabled = true,
        )
    }

    /**
     * Adapts [presetConfig] in memory to the current device's camera/codec capabilities without
     * mutating any stored preferences.
     */
    internal fun presetConfigForDevice(
        tier: RoundVideoDeviceTier,
        support: RoundVideoCameraSupportQuery?,
    ): RecordingConfig {
        val base = presetConfig(tier)
        if (support == null) return base

        val fps = if (support.optionAvailable(RoundVideoPreferences.FPS, base.frameRate.toString())) {
            base.frameRate
        } else {
            support.firstSupported(RoundVideoPreferences.FPS, "30", "30", "24", "60")
                .toIntOrNull() ?: 30
        }
        val stabilization = if (support.optionAvailable(RoundVideoPreferences.STABILIZATION, base.stabilization.name)) {
            base.stabilization
        } else {
            RoundVideoPreferences.safeEnum(
                StabilizationSetting::class.java,
                support.firstSupported(RoundVideoPreferences.STABILIZATION, "OEM_DEFAULT", "OEM_DEFAULT", "PREVIEW", "VIDEO", "OFF"),
                StabilizationSetting.OEM_DEFAULT,
            )
        }
        val noise = if (support.optionAvailable(RoundVideoPreferences.NOISE, base.noiseReduction.name)) {
            base.noiseReduction
        } else {
            RoundVideoPreferences.safeEnum(
                NoiseReductionSetting::class.java,
                support.firstSupported(RoundVideoPreferences.NOISE, "OEM_DEFAULT", "OFF", "MINIMAL", "FAST", "OEM_DEFAULT"),
                NoiseReductionSetting.OEM_DEFAULT,
            )
        }
        val audioSource = if (support.optionAvailable(RoundVideoPreferences.AUDIO_SOURCE, base.audioSource.name)) {
            base.audioSource
        } else {
            AudioSourceSetting.MIC
        }
        val bitrateMode = if (support.optionAvailable(RoundVideoPreferences.VIDEO_BITRATE_MODE, base.videoBitrateMode.name)) {
            base.videoBitrateMode
        } else {
            RoundVideoPreferences.safeEnum(
                VideoBitrateModeSetting::class.java,
                support.firstSupported(RoundVideoPreferences.VIDEO_BITRATE_MODE, "VBR", "VBR", "CBR", "CQ"),
                VideoBitrateModeSetting.VBR,
            )
        }

        return base.copy(
            frameRate = fps,
            holdFpsInLowLight = base.holdFpsInLowLight && support.canHoldFps(fps),
            stabilization = stabilization,
            noiseReduction = noise,
            audioSource = audioSource,
            videoBitrateMode = bitrateMode,
            faceAwareMetering = base.faceAwareMetering && support.isFaceMeteringAvailable(),
            instantZoom = base.instantZoom && support.rowAvailable(RoundVideoPreferences.INSTANT_ZOOM),
            tapToFocusEnabled = base.tapToFocusEnabled && support.rowAvailable(RoundVideoPreferences.TAP_TO_FOCUS),
        )
    }

    /**
     * Detects the current device's hardware tier for video-message recording by combining:
     * - Android 12+ [Build.VERSION.MEDIA_PERFORMANCE_CLASS] (when certified)
     * - Total device RAM
     * - Telegram's [SharedConfig.getDevicePerformanceClass]
     * - Camera 60 FPS support from [RoundVideoCameraSupportQuery]
     */
    internal fun detectDeviceTier(
        context: Context?,
        support: RoundVideoCameraSupportQuery?,
    ): RoundVideoDeviceTier {
        val mediaPerfClass = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.VERSION.MEDIA_PERFORMANCE_CLASS
        } else {
            0
        }
        val totalRamBytes = readTotalRamBytes(context)
        val telegramPerfClass = try {
            SharedConfig.getDevicePerformanceClass()
        } catch (_: Throwable) {
            SharedConfig.PERFORMANCE_CLASS_AVERAGE
        }
        val supports60Fps = support?.optionAvailable(RoundVideoPreferences.FPS, "60") ?: true
        return detectDeviceTier(
            sdkInt = Build.VERSION.SDK_INT,
            mediaPerformanceClass = mediaPerfClass,
            totalRamBytes = totalRamBytes,
            telegramPerformanceClass = telegramPerfClass,
            supports60Fps = supports60Fps,
        )
    }

    /** Pure, JVM-testable device tier classifier. */
    internal fun detectDeviceTier(
        sdkInt: Int,
        mediaPerformanceClass: Int,
        totalRamBytes: Long,
        telegramPerformanceClass: Int,
        supports60Fps: Boolean,
    ): RoundVideoDeviceTier {
        if (telegramPerformanceClass <= SharedConfig.PERFORMANCE_CLASS_LOW) {
            return RoundVideoDeviceTier.BUDGET
        }
        if (totalRamBytes > 0L && totalRamBytes < MIDRANGE_RAM_MIN_BYTES) {
            return RoundVideoDeviceTier.BUDGET
        }
        if (telegramPerformanceClass == SharedConfig.PERFORMANCE_CLASS_AVERAGE) {
            return RoundVideoDeviceTier.MIDRANGE
        }
        // Certified Android 13+ Media Performance Class guarantees low-latency 60 FPS camera+AVC.
        val highRam = totalRamBytes <= 0L || totalRamBytes >= FLAGSHIP_RAM_MIN_BYTES
        val flagshipByMpc = mediaPerformanceClass >= 33 && supports60Fps &&
            (highRam || mediaPerformanceClass >= 34)
        val flagshipBySpecs = mediaPerformanceClass == 0 && sdkInt >= 31 && highRam && supports60Fps
        if (flagshipByMpc || flagshipBySpecs) {
            return RoundVideoDeviceTier.FLAGSHIP
        }
        return RoundVideoDeviceTier.MIDRANGE
    }

    private fun readTotalRamBytes(context: Context?): Long {
        if (context == null) return -1L
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return -1L
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.totalMem
        } catch (_: Throwable) {
            -1L
        }
    }
}
