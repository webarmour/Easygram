/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Log
import android.util.Size
import org.telegram.messenger.BuildVars
import java.util.Arrays
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Camera2 capability probe for front and rear cameras.
 * Core stream parameters (`quality`, `fps`, `hold_fps`, `concurrent_prewarm_fps`, `zoom`) require
 * both cameras (`AND`); per-camera tuning, stabilization, low-light, face tracking, and ISP
 * features are enabled whenever at least one camera supports them (`OR`), with per-camera scope
 * reporting so the UI can clearly badge single-camera options.
 */
class RoundVideoCameraSupport(context: Context) : RoundVideoCameraSupportQuery {

    private val cameras = ArrayList<CameraCharacteristics>(2)
    private var frontCamera: CameraCharacteristics? = null
    private var rearCamera: CameraCharacteristics? = null
    private val prewarmAvailable: Boolean

    // Default to unsupported: matches this class's "unknown hardware capability = unsupported"
    // policy if an exception below leaves this unset.
    private var faceMeteringAvailable: Boolean = false

    // Stricter than faceMeteringAvailable: requires an actual AE region (not just AF), since
    // that is specifically what CONTROL_AE_REGIONS face tracking needs.
    private var faceExposureAvailable: Boolean = false

    // Video encoder & audio capture capabilities (device-global).
    private var cachedCodecInfos: Array<MediaCodecInfo> = emptyArray()
    private var supportedVideoBitrateModes: Set<String> = emptySet()
    private var videoComplexitySupported: Boolean = false
    private var videoQpBoundsSupported: Boolean = false
    private var unprocessedAudioSupported: Boolean = false
    private var stereoAudioSupported: Boolean = false
    private var audioNoiseSuppressorAvailable: Boolean = false
    private var audioAutoGainControlAvailable: Boolean = false

    init {
        var canPrewarm = false
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                if (manager != null) {
                    val concurrent = manager.concurrentCameraIds
                    if (concurrent.isNotEmpty()) {
                        canPrewarm = true
                    }
                }
            } catch (_: Throwable) {
            }
        }
        prewarmAvailable = canPrewarm

        if (Build.VERSION.SDK_INT >= 28) {
            val manager = context.getSystemService(CameraManager::class.java)
            if (manager != null) {
                try {
                    var front: CameraCharacteristics? = null
                    var rear: CameraCharacteristics? = null
                    var rearScore = Float.POSITIVE_INFINITY
                    var logicalRearSelected = false
                    for (id in manager.cameraIdList) {
                        val c = manager.getCameraCharacteristics(id)
                        val facing = c.get(CameraCharacteristics.LENS_FACING)
                        if (BuildVars.LOGS_ENABLED) {
                            val fpsRanges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                            Log.i(
                                TAG,
                                "CameraSupport cameraId=$id" +
                                    " facing=$facing" +
                                    " fpsRanges=${Arrays.toString(fpsRanges)}" +
                                    " maxAeRegions=${c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)}" +
                                    " maxAfRegions=${c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)}" +
                                    " faceDetectModes=${Arrays.toString(c.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES))}"
                            )
                        }
                        if (facing == CameraMetadata.LENS_FACING_FRONT && front == null) {
                            front = c
                        }
                        if (facing == CameraMetadata.LENS_FACING_BACK) {
                            val logical = has(
                                c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA
                            )
                            val score = focalLengthScore(c)
                            if ((!logicalRearSelected && logical) ||
                                (!logicalRearSelected && rear == null) ||
                                (!logicalRearSelected && score < rearScore)
                            ) {
                                rear = c
                                rearScore = score
                                logicalRearSelected = logical
                            }
                        }
                    }
                    if (front != null) {
                        frontCamera = front
                        cameras.add(front)
                    }
                    if (rear != null) {
                        rearCamera = rear
                        cameras.add(rear)
                    }
                    faceMeteringAvailable = cameras.any { faceMeteringSupportedOnCamera(it) }
                    faceExposureAvailable = cameras.any { faceExposureSupportedOnCamera(it) }
                } catch (error: CameraAccessException) {
                    Log.e(TAG, "CameraSupport init error", error)
                    cameras.clear()
                } catch (error: SecurityException) {
                    Log.e(TAG, "CameraSupport init error", error)
                    cameras.clear()
                } catch (error: IllegalArgumentException) {
                    Log.e(TAG, "CameraSupport init error", error)
                    cameras.clear()
                }
            }
            probeVideoEncoderCapabilities()
            probeAudioCapabilities(context)
            if (BuildVars.LOGS_ENABLED) {
                Log.i(
                    TAG,
                    "CameraSupport summary: selectedCameras=${cameras.size}" +
                        " prewarmAvailable=$prewarmAvailable" +
                        " faceMeteringAvailable=$faceMeteringAvailable" +
                        " faceExposureAvailable=$faceExposureAvailable" +
                        " fps24=${optionAvailable("fps", "24")}" +
                        " fps30=${optionAvailable("fps", "30")}" +
                        " fps60=${optionAvailable("fps", "60")}" +
                        " hold_fps=${optionAvailable("hold_fps", "true")}" +
                        " zoom0.8=${optionAvailable("zoom", "0.8")}" +
                        " zoom1.0=${optionAvailable("zoom", "1.0")}" +
                        " oversampleMax60=${canOversampleSource("MAX", 60)}" +
                        " oversampleMax30=${canOversampleSource("MAX", 30)}" +
                        " bitrateModes=$supportedVideoBitrateModes" +
                        " videoComplexity=$videoComplexitySupported" +
                        " videoQpBounds=$videoQpBoundsSupported" +
                        " unprocessedAudio=$unprocessedAudioSupported" +
                        " stereoAudio=$stereoAudioSupported" +
                        " audioNs=$audioNoiseSuppressorAvailable" +
                        " audioAgc=$audioAutoGainControlAvailable" +
                        " bokehMax30=${canPortraitBokeh("MAX", 30)}" +
                        " instantZoom=${optionAvailable("instant_zoom", "true")}" +
                        " torch=${optionAvailable("torch_enabled", "true")}" +
                        " tapToFocus=${optionAvailable("tap_to_focus", "true")}"
                )
            }
        }
    }

    private fun probeVideoEncoderCapabilities() {
        try {
            val codecInfos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            cachedCodecInfos = codecInfos
            val selected = selectPreferredAvcEncoder(codecInfos, 640, 640, 30.0)
                ?: selectPreferredAvcEncoder(codecInfos, 320, 320, 30.0)
                ?: selectPreferredAvcEncoder(codecInfos, null, null, null)
            val encoderCaps = selected
                ?.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                ?.encoderCapabilities
            if (encoderCaps != null) {
                val modes = LinkedHashSet<String>(3)
                if (encoderCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)) {
                    modes.add("VBR")
                }
                if (encoderCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)) {
                    modes.add("CBR")
                }
                if (encoderCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CQ)) {
                    modes.add("CQ")
                }
                supportedVideoBitrateModes = modes
                val complexityRange = encoderCaps.complexityRange
                videoComplexitySupported = complexityRange != null && complexityRange.upper > complexityRange.lower
                videoQpBoundsSupported = Build.VERSION.SDK_INT >= 31
            }
        } catch (error: Throwable) {
            Log.e(TAG, "CameraSupport video encoder probe error", error)
        }
    }

    private fun probeAudioCapabilities(context: Context) {
        try {
            val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
            unprocessedAudioSupported =
                audioManager?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        } catch (error: Throwable) {
            Log.e(TAG, "CameraSupport unprocessed audio probe error", error)
        }
        try {
            val stereoRecordOk = AudioRecord.getMinBufferSize(
                48_000,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            ) > 0
            var aacStereoOk = true
            try {
                val infos = if (cachedCodecInfos.isNotEmpty()) {
                    cachedCodecInfos
                } else {
                    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                }
                val aacEncoders = infos.filter { info ->
                    info.isEncoder && info.supportedTypes.any {
                        it.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)
                    }
                }
                if (aacEncoders.isNotEmpty()) {
                    aacStereoOk = aacEncoders.any { info ->
                        val maxCh = info.getCapabilitiesForType(MediaFormat.MIMETYPE_AUDIO_AAC)
                            ?.audioCapabilities
                            ?.maxInputChannelCount
                        maxCh == null || maxCh >= 2
                    }
                }
            } catch (_: Throwable) {
            }
            stereoAudioSupported = stereoRecordOk && aacStereoOk
        } catch (error: Throwable) {
            Log.e(TAG, "CameraSupport stereo audio probe error", error)
        }
        try {
            audioNoiseSuppressorAvailable = NoiseSuppressor.isAvailable()
        } catch (error: Throwable) {
            Log.e(TAG, "CameraSupport NoiseSuppressor probe error", error)
        }
        try {
            audioAutoGainControlAvailable = AutomaticGainControl.isAvailable()
        } catch (error: Throwable) {
            Log.e(TAG, "CameraSupport AutomaticGainControl probe error", error)
        }
    }

    override fun isPrewarmAvailable(): Boolean = prewarmAvailable

    override fun isFaceMeteringAvailable(): Boolean = faceMeteringAvailable

    override fun isFaceExposureAvailable(): Boolean = faceExposureAvailable

    override fun hasMultipleCameras(): Boolean = frontCamera != null && rearCamera != null

    fun hasRearCamera(): Boolean = rearCamera != null

    /**
     * Returns true if every selected camera has an advertised AE target FPS range whose lower
     * bound is at least [targetFps] (matching `CameraUtils.chooseVideoFpsRange` when
     * `holdFpsInLowLight` is enabled).
     */
    override fun canHoldFps(fps: Int): Boolean {
        if (cameras.isEmpty()) return false
        for (c in cameras) {
            val ranges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: return false
            var holdsOnCamera = false
            for (range in ranges) {
                val lower = range.lower
                val upper = range.upper
                if (lower != null && lower >= fps && upper != null && upper >= fps) {
                    holdsOnCamera = true
                    break
                }
            }
            if (!holdsOnCamera) return false
        }
        return true
    }

    /**
     * Returns true if at least one selected camera has a rate-compatible SurfaceTexture stream
     * with a short side strictly larger than the base chosen short side (targeting up to 2x the
     * output short side, capped at 1080p), matching `CameraUtils.cameraSupportsOversampleSource`.
     */
    override fun canOversampleSource(quality: String?, fps: Int): Boolean {
        if (cameras.isEmpty()) return false
        val targetShortSide = qualityMinSidePx(quality ?: "MAX")
        if (targetShortSide <= 0) return false
        return cameras.any { cameraSupportsOversample(it, targetShortSide, fps) }
    }

    /**
     * Returns true if at least one selected camera advertises
     * `CONTROL_EXTENDED_SCENE_MODE_BOKEH_CONTINUOUS` (API 30+) and exposes a `SurfaceTexture`
     * size fitting the capability's `maxStreamingSize` at [fps], matching the library's
     * `CameraUtils.cameraSupportsPortraitBokeh`.
     */
    override fun canPortraitBokeh(quality: String?, fps: Int): Boolean {
        if (Build.VERSION.SDK_INT < 30 || cameras.isEmpty()) return false
        val targetShortSide = qualityMinSidePx(quality ?: "MAX")
        if (targetShortSide <= 0) return false
        return cameras.any { cameraSupportsBokeh(it, targetShortSide, fps) }
    }

    override fun canSupportQualityAtFps(quality: String?, fps: Int): Boolean {
        if (cameras.isEmpty()) return false
        val targetShortSide = qualityMinSidePx(quality ?: "MAX")
        if (targetShortSide <= 0 || fps <= 0) return false
        val maxFrameDurationNs = 1_000_000_000L / fps
        for (c in cameras) {
            val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return false
            val sizes = map.getOutputSizes(SurfaceTexture::class.java) ?: return false
            val hasRateCompatibleStream = sizes.any { supported ->
                if (min(supported.width, supported.height) < targetShortSide) {
                    false
                } else {
                    val minDur = try {
                        map.getOutputMinFrameDuration(SurfaceTexture::class.java, supported)
                    } catch (_: Throwable) {
                        0L
                    }
                    minDur <= 0L || minDur <= maxFrameDurationNs
                }
            }
            if (!hasRateCompatibleStream) return false
        }
        if (cachedCodecInfos.isNotEmpty()) {
            return selectPreferredAvcEncoder(
                cachedCodecInfos,
                targetShortSide,
                targetShortSide,
                fps.toDouble(),
            ) != null
        }
        return true
    }

    override fun optionCameraScope(key: String, value: String): RoundVideoCameraScope {
        val front = frontCamera ?: return RoundVideoCameraScope.BOTH
        val rear = rearCamera ?: return RoundVideoCameraScope.BOTH
        if (!isPerCameraFeature(key)) return RoundVideoCameraScope.BOTH
        return combineCameraScope(
            frontSupported = onCamera(front, key, value),
            rearSupported = onCamera(rear, key, value),
        )
    }

    override fun rowCameraScope(
        key: String,
        quality: String?,
        fps: Int,
        selectedValue: String?,
    ): RoundVideoCameraScope {
        val front = frontCamera ?: return RoundVideoCameraScope.BOTH
        val rear = rearCamera ?: return RoundVideoCameraScope.BOTH
        val targetShortSide = qualityMinSidePx(quality ?: "MAX")
        return when (key) {
            "rear_gl_zoom" -> RoundVideoCameraScope.REAR_ONLY
            "face_aware_metering" -> combineCameraScope(
                frontSupported = faceMeteringSupportedOnCamera(front),
                rearSupported = faceMeteringSupportedOnCamera(rear),
            )
            "face_aware_exposure" -> combineCameraScope(
                frontSupported = faceExposureSupportedOnCamera(front),
                rearSupported = faceExposureSupportedOnCamera(rear),
            )
            "oversample_source" -> if (targetShortSide > 0) {
                combineCameraScope(
                    frontSupported = cameraSupportsOversample(front, targetShortSide, fps),
                    rearSupported = cameraSupportsOversample(rear, targetShortSide, fps),
                )
            } else {
                RoundVideoCameraScope.BOTH
            }
            "portrait_bokeh" -> if (Build.VERSION.SDK_INT >= 30 && targetShortSide > 0) {
                combineCameraScope(
                    frontSupported = cameraSupportsBokeh(front, targetShortSide, fps),
                    rearSupported = cameraSupportsBokeh(rear, targetShortSide, fps),
                )
            } else {
                RoundVideoCameraScope.BOTH
            }
            "low_light_boost", "ae_lock", "awb_lock", "instant_zoom", "torch_enabled", "tap_to_focus" ->
                optionCameraScope(key, "true")
            else -> {
                if (!isPerCameraFeature(key)) return RoundVideoCameraScope.BOTH
                if (!selectedValue.isNullOrEmpty()) {
                    val selectedScope = optionCameraScope(key, selectedValue)
                    if (selectedScope != RoundVideoCameraScope.BOTH) {
                        return selectedScope
                    }
                }
                combineCameraScope(
                    frontSupported = rowAvailableOnCamera(front, key),
                    rearSupported = rowAvailableOnCamera(rear, key),
                )
            }
        }
    }

    private fun cameraSupportsOversample(
        c: CameraCharacteristics,
        targetShortSide: Int,
        fps: Int,
    ): Boolean {
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return false
        val sizes = map.getOutputSizes(SurfaceTexture::class.java) ?: return false
        if (sizes.isEmpty()) return false
        val widths = IntArray(sizes.size)
        val heights = IntArray(sizes.size)
        val durations = LongArray(sizes.size)
        for (i in sizes.indices) {
            val s = sizes[i]
            widths[i] = s.width
            heights[i] = s.height
            durations[i] = try {
                map.getOutputMinFrameDuration(SurfaceTexture::class.java, s)
            } catch (_: Throwable) {
                0L
            }
        }
        return supportsOversampleFromSizes(targetShortSide, fps, widths, heights, durations)
    }

    private fun cameraSupportsBokeh(
        c: CameraCharacteristics,
        targetShortSide: Int,
        fps: Int,
    ): Boolean {
        val maxStreaming = continuousBokehMaxStreamingSize(c) ?: return false
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return false
        val sizes = map.getOutputSizes(SurfaceTexture::class.java) ?: return false
        if (sizes.isEmpty()) return false
        val widths = IntArray(sizes.size)
        val heights = IntArray(sizes.size)
        val durations = LongArray(sizes.size)
        for (i in sizes.indices) {
            val s = sizes[i]
            widths[i] = s.width
            heights[i] = s.height
            durations[i] = try {
                map.getOutputMinFrameDuration(SurfaceTexture::class.java, s)
            } catch (_: Throwable) {
                0L
            }
        }
        return supportsBokehFromSizes(
            targetShortSide = targetShortSide,
            targetFps = fps,
            maxStreamWidth = maxStreaming.width,
            maxStreamHeight = maxStreaming.height,
            widths = widths,
            heights = heights,
            minFrameDurationsNs = durations,
        )
    }

    private fun countSupportedOnCamera(c: CameraCharacteristics, key: String, values: Array<String>): Int {
        var count = 0
        for (value in values) {
            if (onCamera(c, key, value)) count++
        }
        return count
    }

    private fun rowAvailableOnCamera(c: CameraCharacteristics, key: String): Boolean {
        return when (key) {
            "exposure_steps" -> countSupportedOnCamera(c, key, EXPOSURE_STEP_VALUES) > 1
            "zoom" -> countSupportedOnCamera(c, key, ZOOM_VALUES) > 1
            "manual_iso" -> countSupportedOnCamera(c, key, MANUAL_ISO_VALUES) > 1
            "manual_exposure_us" -> countSupportedOnCamera(c, key, MANUAL_EXPOSURE_US_VALUES) > 1
            "manual_focus_distance" -> countSupportedOnCamera(c, key, MANUAL_FOCUS_VALUES) > 1
            "color_temperature_kelvin" -> countSupportedOnCamera(c, key, COLOR_TEMP_VALUES) > 1
            "ae_priority" -> countSupportedOnCamera(c, key, AE_PRIORITY_VALUES) > 1
            "exposure_mode" -> countSupportedOnCamera(c, key, EXPOSURE_MODE_VALUES) > 1
            else -> {
                val values = allModes(key) ?: return true
                var explicitCount = 0
                for (value in values) {
                    if (value == "OEM_DEFAULT") continue
                    if (onCamera(c, key, value) && ++explicitCount >= 2) return true
                }
                false
            }
        }
    }

    override fun rowAvailable(key: String): Boolean {
        if (key == "enable_concurrent_prewarm") return isPrewarmAvailable()
        if (key == "concurrent_prewarm_fps") {
            return isPrewarmAvailable() && countSupported(key, PREWARM_FPS_VALUES) > 1
        }
        if (key == "face_aware_metering") return isFaceMeteringAvailable()
        if (key == "face_aware_exposure") return isFaceExposureAvailable()
        if (cameras.isEmpty()) return false
        return when (key) {
            "live_preview" -> true
            "quality" -> countSupported(key, QUALITY_VALUES) > 1
            "fps" -> countSupported(key, FPS_VALUES) > 1
            "low_light_boost", "hold_fps", "ae_lock", "awb_lock" -> optionAvailable(key, "true")
            "exposure_steps" -> countSupported(key, EXPOSURE_STEP_VALUES) > 1
            "zoom" -> countSupported(key, ZOOM_VALUES) > 1
            "rear_gl_zoom" -> hasRearCamera()
            "manual_iso" -> countSupported(key, MANUAL_ISO_VALUES) > 1
            "manual_exposure_us" -> countSupported(key, MANUAL_EXPOSURE_US_VALUES) > 1
            "manual_focus_distance" -> countSupported(key, MANUAL_FOCUS_VALUES) > 1
            "color_temperature_kelvin" -> countSupported(key, COLOR_TEMP_VALUES) > 1
            "ae_priority" -> countSupported(key, AE_PRIORITY_VALUES) > 1
            "exposure_mode" -> countSupported(key, EXPOSURE_MODE_VALUES) > 1
            "oversample_source" -> canOversampleSource("MAX", 30)
            "downscale_filter", "gl_sharpening", "i_frame_interval", "encoder_operating_rate", "audio_source" -> true
            "video_bitrate_mode" -> countSupported(key, VIDEO_BITRATE_MODE_VALUES) > 1
            "encoder_max_complexity" -> videoComplexitySupported
            "video_qp_max" -> videoQpBoundsSupported
            "audio_channels" -> stereoAudioSupported
            "audio_noise_suppressor" -> audioNoiseSuppressorAvailable
            "audio_auto_gain_control" -> audioAutoGainControlAvailable
            "portrait_bokeh" -> canPortraitBokeh("MAX", 30)
            "instant_zoom", "torch_enabled", "tap_to_focus" -> optionAvailable(key, "true")
            else -> {
                val values = allModes(key) ?: return true // Software-only settings.
                var explicitCount = 0
                for (value in values) {
                    if (value == "OEM_DEFAULT") continue
                    if (optionAvailable(key, value) && ++explicitCount >= 2) return true
                }
                false
            }
        }
    }

    fun countSupported(key: String, values: Array<String>): Int {
        var count = 0
        for (value in values) {
            if (optionAvailable(key, value)) count++
        }
        return count
    }

    override fun firstSupported(key: String, fallback: String, vararg candidates: String): String {
        for (candidate in candidates) {
            if (optionAvailable(key, candidate)) return candidate
        }
        return fallback
    }

    /** Unknown/undisclosed hardware capabilities are treated as unsupported. */
    override fun optionAvailable(key: String, value: String): Boolean {
        if (cameras.isEmpty()) return false
        when (key) {
            "downscale_filter" -> return value == "BILINEAR" || value == "SUPERSAMPLED"
            "gl_sharpening" -> return value.toIntOrNull()?.let { it in 0..100 } == true
            "i_frame_interval" -> return I_FRAME_INTERVAL_VALUES.contains(value)
            "video_bitrate_mode" -> return supportedVideoBitrateModes.contains(value)
            "encoder_max_complexity" -> return value == "false" || videoComplexitySupported
            "encoder_operating_rate" -> return true
            "video_qp_max" -> return value == "0" || (videoQpBoundsSupported && VIDEO_QP_MAX_VALUES.contains(value))
            "audio_source" -> return when (value) {
                "MIC", "CAMCORDER", "VOICE_RECOGNITION", "VOICE_COMMUNICATION" -> true
                "UNPROCESSED" -> unprocessedAudioSupported
                else -> false
            }
            "audio_channels" -> return value == "1" || (value == "2" && stereoAudioSupported)
            "audio_noise_suppressor" -> return value == "false" || audioNoiseSuppressorAvailable
            "audio_auto_gain_control" -> return value == "false" || audioAutoGainControlAvailable
        }
        if (isPerCameraFeature(key)) {
            for (c in cameras) {
                if (onCamera(c, key, value)) return true
            }
            return false
        }
        for (c in cameras) {
            if (!onCamera(c, key, value)) return false
        }
        return true
    }

    companion object {
        private const val TAG = "RoundVideoDiag"
        const val MAX_CONCURRENT_PREWARM_FPS = 60

        @Volatile
        private var cachedInstance: RoundVideoCameraSupport? = null
        private val cacheLock = Any()
        private val prewarming = AtomicBoolean(false)

        /** Returns the process-cached capability snapshot, probing once if needed. */
        @JvmStatic
        fun get(context: Context): RoundVideoCameraSupport {
            cachedInstance?.let { return it }
            val appContext = context.applicationContext ?: context
            return synchronized(cacheLock) {
                cachedInstance ?: RoundVideoCameraSupport(appContext).also {
                    cachedInstance = it
                }
            }
        }

        /**
         * Asynchronously prewarms the process-cached capability snapshot and resolved
         * [RoundVideoPreferences.recordingMode] off the UI thread.
         */
        @JvmStatic
        fun prewarm(context: Context) {
            val needSupport = cachedInstance == null
            val needMode = !RoundVideoPreferences.isRecordingModeCached()
            if ((!needSupport && !needMode) || !prewarming.compareAndSet(false, true)) return
            val appContext = context.applicationContext ?: context
            Thread({
                try {
                    get(appContext)
                    RoundVideoPreferences.recordingMode(appContext)
                } catch (_: Throwable) {
                } finally {
                    prewarming.set(false)
                }
            }, "RoundVideoSupportPrewarm").apply {
                isDaemon = true
                start()
            }
        }

        private val QUALITY_VALUES = arrayOf("COMPACT", "DEFAULT_TELEGRAM", "MEDIUM", "HIGH", "MAX")
        private val FPS_VALUES = arrayOf("24", "30", "60")
        private val PREWARM_FPS_VALUES = arrayOf("15", "30", "60")
        private val EXPOSURE_STEP_VALUES = arrayOf("-7", "-6", "-5", "-4", "-3", "-2", "-1", "0", "1", "2", "3")
        private val ZOOM_VALUES = arrayOf("0.8", "1.0", "1.2", "1.5", "2.0")
        private val MANUAL_ISO_VALUES = arrayOf("100", "200", "400", "800", "1600", "3200")
        private val MANUAL_EXPOSURE_US_VALUES = arrayOf("1000", "2000", "4000", "8000", "10000", "16667", "33333")
        private val MANUAL_FOCUS_VALUES = arrayOf("0", "0.5", "1", "2", "5", "10")
        private val COLOR_TEMP_VALUES = arrayOf("2700", "3200", "4000", "5000", "5600", "6500", "7500")
        private val AE_PRIORITY_VALUES = arrayOf("OFF", "ISO", "SHUTTER")
        private val EXPOSURE_MODE_VALUES = arrayOf("AUTO", "MANUAL")
        private val VIDEO_BITRATE_MODE_VALUES = arrayOf("VBR", "CBR", "CQ")
        private val I_FRAME_INTERVAL_VALUES = arrayOf("1", "2", "3", "5")
        private val VIDEO_QP_MAX_VALUES = arrayOf("0", "36", "40", "44")
        private const val OVERSAMPLE_MAX_SHORT_SIDE = 1080

        private val NOISE_NAMES = arrayOf("OFF", "MINIMAL", "FAST", "HIGH_QUALITY")
        private val NOISE_CODES = intArrayOf(0, 3, 1, 2)
        private val OFF_FAST_HQ_NAMES = arrayOf("OFF", "FAST", "HIGH_QUALITY")
        private val OFF_FAST_HQ_CODES = intArrayOf(0, 1, 2)
        private val STAB_NAMES = arrayOf("OFF", "VIDEO", "PREVIEW")
        private val STAB_CODES = intArrayOf(0, 1, 2)
        private val OIS_NAMES = arrayOf("OFF", "ON")
        private val OIS_CODES = intArrayOf(0, 1)
        private val TONEMAP_NAMES = arrayOf("FAST", "HIGH_QUALITY")
        private val TONEMAP_CODES = intArrayOf(1, 2)
        private val COLOR_CORR_NAMES = arrayOf("FAST", "HIGH_QUALITY", "CCT")
        private val COLOR_CORR_CODES = intArrayOf(1, 2, 3)
        private val AWB_NAMES = arrayOf(
            "AUTO", "INCANDESCENT", "FLUORESCENT", "WARM_FLUORESCENT",
            "DAYLIGHT", "CLOUDY_DAYLIGHT", "TWILIGHT", "SHADE"
        )
        private val AWB_CODES = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        private val ANTIBANDING_NAMES = arrayOf("OFF", "HZ_50", "HZ_60", "AUTO")
        private val ANTIBANDING_CODES = intArrayOf(0, 1, 2, 3)

        private val ALL_NOISE = arrayOf("OEM_DEFAULT", "OFF", "MINIMAL", "FAST", "HIGH_QUALITY")
        private val ALL_OFF_FAST_HQ = arrayOf("OEM_DEFAULT", "OFF", "FAST", "HIGH_QUALITY")
        private val ALL_COLOR_CORR = arrayOf("OEM_DEFAULT", "FAST", "HIGH_QUALITY", "CCT")
        private val ALL_STAB = arrayOf("OEM_DEFAULT", "OFF", "VIDEO", "PREVIEW")
        private val ALL_OIS = arrayOf("OEM_DEFAULT", "OFF", "ON")
        private val ALL_TONEMAP = arrayOf("OEM_DEFAULT", "FAST", "HIGH_QUALITY")
        private val ALL_ANTIBANDING = arrayOf("AUTO", "OFF", "HZ_50", "HZ_60")
        private val ALL_FOCUS = arrayOf("CONTINUOUS_VIDEO", "AUTO", "MANUAL")

        /**
         * Mirrors the library's own FaceMeteringTracker.supported check: face detection plus at
         * least one AE or AF metering region, all explicitly advertised by the camera.
         */
        private fun faceMeteringSupportedOnCamera(c: CameraCharacteristics): Boolean {
            val hasSimpleFaceDetect = has(
                c.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES),
                CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE
            )
            val maxFaceCount = c.get(CameraCharacteristics.STATISTICS_INFO_MAX_FACE_COUNT)
            val maxAeRegions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)
            val maxAfRegions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)
            return hasSimpleFaceDetect &&
                maxFaceCount != null && maxFaceCount > 0 &&
                ((maxAeRegions != null && maxAeRegions > 0) || (maxAfRegions != null && maxAfRegions > 0))
        }

        /** Like [faceMeteringSupportedOnCamera], but specifically requires an AE region. */
        private fun faceExposureSupportedOnCamera(c: CameraCharacteristics): Boolean {
            val hasSimpleFaceDetect = has(
                c.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES),
                CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE
            )
            val maxFaceCount = c.get(CameraCharacteristics.STATISTICS_INFO_MAX_FACE_COUNT)
            val maxAeRegions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)
            return hasSimpleFaceDetect &&
                maxFaceCount != null && maxFaceCount > 0 &&
                maxAeRegions != null && maxAeRegions > 0
        }

        private fun focalLengthScore(c: CameraCharacteristics): Float {
            val sensor = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return Float.POSITIVE_INFINITY
            val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            return focalLengthScore(sensor.width, sensor.height, focal)
        }

        internal fun focalLengthScore(sensorWidth: Float, sensorHeight: Float, focal: FloatArray?): Float {
            if (focal == null || focal.isEmpty()) return Float.POSITIVE_INFINITY
            val side = max(sensorWidth, sensorHeight)
            if (side <= 0f) return Float.POSITIVE_INFINITY
            var minFocal = focal[0]
            for (f in focal) minFocal = min(minFocal, f)
            return abs(minFocal * 36f / side - 26f)
        }

        internal fun combineCameraScope(
            frontSupported: Boolean,
            rearSupported: Boolean,
        ): RoundVideoCameraScope = when {
            rearSupported && !frontSupported -> RoundVideoCameraScope.REAR_ONLY
            frontSupported && !rearSupported -> RoundVideoCameraScope.FRONT_ONLY
            else -> RoundVideoCameraScope.BOTH
        }

        internal fun isPerCameraFeature(key: String): Boolean = when (key) {
            // Core stream / prewarm timing / initial zoom settings must be supported by BOTH cameras (AND).
            "quality",
            "fps",
            "hold_fps",
            "concurrent_prewarm_fps",
            "zoom",
            // Device-global software / encoder / audio settings (not per-camera Camera2 keys).
            "live_preview",
            "mode",
            "bitrate",
            "max_duration",
            "downscale_filter",
            "gl_sharpening",
            "i_frame_interval",
            "video_bitrate_mode",
            "encoder_max_complexity",
            "encoder_operating_rate",
            "video_qp_max",
            "audio_source",
            "audio_channels",
            "audio_bitrate",
            "audio_noise_suppressor",
            "audio_auto_gain_control",
            "recording_start_delay",
            "enable_concurrent_prewarm",
            "remember_last_camera",
            -> false
            // All other Camera2 features (stabilization, oversample, low-light, face tracking,
            // focus, exposure, OIS, bokeh, instant zoom, torch, tap-to-focus, and ISP modes) use OR.
            else -> true
        }

        private fun continuousBokehMaxStreamingSize(c: CameraCharacteristics): Size? {
            if (Build.VERSION.SDK_INT < 30) return null
            val caps = c.get(CameraCharacteristics.CONTROL_AVAILABLE_EXTENDED_SCENE_MODE_CAPABILITIES)
                ?: return null
            for (cap in caps) {
                if (cap.mode == CameraMetadata.CONTROL_EXTENDED_SCENE_MODE_BOKEH_CONTINUOUS) {
                    return cap.maxStreamingSize
                }
            }
            return null
        }

        internal fun supportsBokehFromSizes(
            targetShortSide: Int,
            targetFps: Int,
            maxStreamWidth: Int,
            maxStreamHeight: Int,
            widths: IntArray,
            heights: IntArray,
            minFrameDurationsNs: LongArray,
        ): Boolean {
            if (targetShortSide <= 0 || widths.isEmpty()) return false
            val targetFrameDurationNs = 1_000_000_000L / max(1, targetFps)
            val maxW = max(maxStreamWidth, maxStreamHeight)
            val maxH = min(maxStreamWidth, maxStreamHeight)
            for (i in widths.indices) {
                val w = widths[i]
                val h = heights[i]
                val fitsCap = maxW <= 0 || maxH <= 0 || (max(w, h) <= maxW && min(w, h) <= maxH)
                if (!fitsCap) continue
                val dur = if (i < minFrameDurationsNs.size) minFrameDurationsNs[i] else 0L
                if (dur <= 0L || dur <= targetFrameDurationNs) {
                    return true
                }
            }
            return false
        }

        internal fun qualityMinSidePx(value: String): Int = when (value) {
            "COMPACT" -> 320
            "DEFAULT_TELEGRAM", "TELEGRAM" -> 384
            "MEDIUM", "IPHONE_LIKE" -> 400
            "HIGH" -> 480
            "MAX", "TELEGRAM_NOTE_MAX", "QHD" -> 640
            else -> -1
        }

        internal fun supportsOversampleFromSizes(
            targetShortSide: Int,
            targetFps: Int,
            widths: IntArray,
            heights: IntArray,
            minFrameDurationsNs: LongArray,
        ): Boolean {
            if (targetShortSide <= 0 || widths.isEmpty()) return false
            val targetFrameDurationNs = 1_000_000_000L / max(1, targetFps)
            val rateIndices = ArrayList<Int>(widths.size)
            for (i in widths.indices) {
                val dur = if (i < minFrameDurationsNs.size) minFrameDurationsNs[i] else 0L
                if (dur <= 0L || dur <= targetFrameDurationNs) {
                    rateIndices.add(i)
                }
            }
            if (rateIndices.isEmpty()) {
                for (i in widths.indices) rateIndices.add(i)
            }

            // Determine base chosen short side (mirrors CameraUtils.chooseCameraSourceSize(oversample=false)).
            var baseBestIdx = -1
            var baseBestArea = Long.MAX_VALUE
            var baseBestDiff = Int.MAX_VALUE
            for (i in rateIndices) {
                val shortSide = min(widths[i], heights[i])
                if (shortSide < targetShortSide) continue
                val area = widths[i].toLong() * heights[i].toLong()
                val diff = abs(widths[i] - heights[i])
                if (area < baseBestArea || (area == baseBestArea && diff < baseBestDiff)) {
                    baseBestArea = area
                    baseBestDiff = diff
                    baseBestIdx = i
                }
            }
            if (baseBestIdx < 0) {
                var bestPenalty = Double.POSITIVE_INFINITY
                for (i in rateIndices) {
                    val longSide = max(widths[i], heights[i]).toFloat()
                    val shortSide = min(widths[i], heights[i]).toFloat()
                    if (shortSide <= 0f) continue
                    val aspect = longSide / shortSide
                    val penalty = abs(shortSide - targetShortSide) / max(1, targetShortSide).toDouble() +
                        abs(aspect - (4f / 3f)) * 0.35
                    if (penalty < bestPenalty) {
                        bestPenalty = penalty
                        baseBestIdx = i
                    }
                }
            }
            if (baseBestIdx < 0) return false
            val baseShortSide = min(widths[baseBestIdx], heights[baseBestIdx])

            val oversampleShortSide = max(
                targetShortSide,
                min(targetShortSide * 2, OVERSAMPLE_MAX_SHORT_SIDE),
            )
            if (oversampleShortSide <= targetShortSide) return false

            var overBestIdx = -1
            var overBestArea = Long.MAX_VALUE
            var overBestDiff = Int.MAX_VALUE
            for (i in rateIndices) {
                val shortSide = min(widths[i], heights[i])
                if (shortSide < oversampleShortSide) continue
                val area = widths[i].toLong() * heights[i].toLong()
                val diff = abs(widths[i] - heights[i])
                if (area < overBestArea || (area == overBestArea && diff < overBestDiff)) {
                    overBestArea = area
                    overBestDiff = diff
                    overBestIdx = i
                }
            }
            if (overBestIdx < 0) return false
            return min(widths[overBestIdx], heights[overBestIdx]) > baseShortSide
        }

        private fun selectPreferredAvcEncoder(
            codecInfos: Array<MediaCodecInfo>,
            width: Int?,
            height: Int?,
            frameRate: Double?,
        ): MediaCodecInfo? {
            var selected: MediaCodecInfo? = null
            var selectedHw = false
            var selectedSwOnly = true
            for (info in codecInfos) {
                if (!info.isEncoder) continue
                if (info.supportedTypes.none { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }) {
                    continue
                }
                val caps = try {
                    info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                } catch (_: Throwable) {
                    continue
                }
                if (width != null && height != null && frameRate != null) {
                    if (caps.videoCapabilities?.areSizeAndRateSupported(width, height, frameRate) != true) {
                        continue
                    }
                }
                val hw = isHardwareAcceleratedCompat(info)
                val swOnly = isSoftwareOnlyCompat(info)
                if (selected == null ||
                    (hw && !selectedHw) ||
                    (hw == selectedHw && !swOnly && selectedSwOnly)
                ) {
                    selected = info
                    selectedHw = hw
                    selectedSwOnly = swOnly
                }
            }
            return selected
        }

        private fun isHardwareAcceleratedCompat(info: MediaCodecInfo): Boolean =
            if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated else !isSoftwareOnlyCompat(info)

        private fun isSoftwareOnlyCompat(info: MediaCodecInfo): Boolean =
            if (Build.VERSION.SDK_INT >= 29) {
                info.isSoftwareOnly
            } else {
                info.name.startsWith("OMX.google.", ignoreCase = true) ||
                    info.name.startsWith("c2.android.", ignoreCase = true)
            }

        internal fun fpsSupportedByBounds(requested: Int, lowers: IntArray, uppers: IntArray): Boolean {
            var anyStandardUpper = false
            for (i in uppers.indices) {
                val upper = uppers[i]
                if (upper == 15 || upper == 24 || upper == 30 || upper == 60) {
                    anyStandardUpper = true
                }
                if (upper == requested) return true
            }
            if (!anyStandardUpper) {
                for (i in uppers.indices) {
                    if (requested in lowers[i]..uppers[i]) return true
                }
            }
            return false
        }

        private fun onCamera(c: CameraCharacteristics, key: String, value: String): Boolean {
            return when (key) {
                "quality" -> {
                    val size = qualityMinSidePx(value)
                    if (size < 0) return false
                    val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return false
                    val sizes = map.getOutputSizes(SurfaceTexture::class.java) ?: return false
                    for (supported in sizes) {
                        if (min(supported.width, supported.height) >= size) return true
                    }
                    false
                }
                "fps", "concurrent_prewarm_fps" -> {
                    val requested = value.toIntOrNull() ?: return false
                    if (key == "concurrent_prewarm_fps" && requested > MAX_CONCURRENT_PREWARM_FPS) {
                        return false
                    }
                    val ranges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: return false
                    var anyStandardUpper = false
                    for (supported in ranges) {
                        val upper = supported.upper ?: continue
                        if (upper == 15 || upper == 24 || upper == 30 || upper == 60) {
                            anyStandardUpper = true
                        }
                        if (upper == requested) return true
                    }
                    if (!anyStandardUpper) {
                        for (supported in ranges) {
                            if (supported.contains(requested)) return true
                        }
                    }
                    false
                }
                "low_light_boost" -> {
                    Build.VERSION.SDK_INT >= 35 && has(
                        c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES),
                        CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
                    )
                }
                "hold_fps" -> {
                    val fps = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: return false
                    for (range in fps) {
                        if (range.lower >= 24) return true
                    }
                    false
                }
                "ae_lock" -> c.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true
                "awb_lock" -> c.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) == true
                "exposure_steps" -> {
                    val range = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                    range != null && range.contains(value.toInt())
                }
                "zoom" -> {
                    val zoom = value.toFloat()
                    if (Build.VERSION.SDK_INT >= 30) {
                        val range = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                        range != null && range.contains(zoom)
                    } else {
                        val maxZoom = c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
                        zoom >= 1f && maxZoom != null && zoom <= maxZoom
                    }
                }
                "exposure_mode" -> value == "AUTO" || manualSensor(c)
                "manual_iso" -> {
                    val range = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                    manualSensor(c) && range != null && range.contains(value.toInt())
                }
                "manual_exposure_us" -> {
                    val range = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                    manualSensor(c) && range != null && range.contains(value.toLong() * 1000L)
                }
                "manual_focus_distance" -> {
                    val maxFocus = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
                    val requested = value.toFloat()
                    maxFocus != null && maxFocus > 0f && requested >= 0f && requested <= maxFocus
                }
                "color_temperature_kelvin" -> {
                    if (Build.VERSION.SDK_INT < 36) return false
                    val range = c.get(CameraCharacteristics.COLOR_CORRECTION_COLOR_TEMPERATURE_RANGE)
                    range != null && range.contains(value.toInt())
                }
                "ae_priority" -> {
                    value == "OFF" || (Build.VERSION.SDK_INT >= 36 && has(
                        c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_PRIORITY_MODES),
                        if (value == "ISO") 1 else 2
                    ))
                }
                "noise" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES),
                    NOISE_NAMES,
                    NOISE_CODES
                )
                "hot_pixel" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES),
                    OFF_FAST_HQ_NAMES,
                    OFF_FAST_HQ_CODES
                )
                "shading" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.SHADING_AVAILABLE_MODES),
                    OFF_FAST_HQ_NAMES,
                    OFF_FAST_HQ_CODES
                )
                "stabilization" -> {
                    if (value == "PREVIEW" && Build.VERSION.SDK_INT < 33) return false
                    nullableMode(
                        value,
                        c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES),
                        STAB_NAMES,
                        STAB_CODES
                    )
                }
                "optical_stabilization" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
                    OIS_NAMES,
                    OIS_CODES
                )
                "edge" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES),
                    OFF_FAST_HQ_NAMES,
                    OFF_FAST_HQ_CODES
                )
                "distortion" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES),
                    OFF_FAST_HQ_NAMES,
                    OFF_FAST_HQ_CODES
                )
                "aberration" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES),
                    OFF_FAST_HQ_NAMES,
                    OFF_FAST_HQ_CODES
                )
                "tonemap" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES),
                    TONEMAP_NAMES,
                    TONEMAP_CODES
                )
                "color_correction" -> {
                    if (value == "CCT" && Build.VERSION.SDK_INT < 36) return false
                    // The available-modes key is only published from API 36. Earlier versions
                    // expose no reliable per-mode capabilities: do not disable FAST/HIGH_QUALITY.
                    if (Build.VERSION.SDK_INT < 36) return true
                    if (value == "CCT" && !has(
                            c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES),
                            CameraMetadata.CONTROL_AWB_MODE_OFF
                        )
                    ) {
                        return false
                    }
                    nullableMode(
                        value,
                        c.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_MODES),
                        COLOR_CORR_NAMES,
                        COLOR_CORR_CODES
                    )
                }
                "awb" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES),
                    AWB_NAMES,
                    AWB_CODES
                )
                "antibanding" -> nullableMode(
                    value,
                    c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES),
                    ANTIBANDING_NAMES,
                    ANTIBANDING_CODES
                )
                "focus" -> {
                    val mode = when (value) {
                        "CONTINUOUS_VIDEO" -> 3
                        "AUTO" -> 1
                        else -> 0
                    }
                    if (value == "MANUAL") {
                        val maxFocus = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
                        if (maxFocus == null || maxFocus <= 0f) return false
                    }
                    has(c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES), mode)
                }
                "portrait_bokeh" -> Build.VERSION.SDK_INT >= 30 && continuousBokehMaxStreamingSize(c) != null
                "instant_zoom" -> Build.VERSION.SDK_INT >= 34 && has(
                    c.get(CameraCharacteristics.CONTROL_AVAILABLE_SETTINGS_OVERRIDES),
                    CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM,
                )
                "torch_enabled" -> c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                "tap_to_focus" -> {
                    val maxAf = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
                    val maxAe = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
                    val afModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                    val hasAfTap = maxAf > 0 && (
                        has(afModes, CameraMetadata.CONTROL_AF_MODE_AUTO) ||
                            has(afModes, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        )
                    hasAfTap || maxAe > 0
                }
                else -> true
            }
        }

        private fun manualSensor(c: CameraCharacteristics): Boolean {
            val capabilities = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            return has(capabilities, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        }

        internal fun nullableMode(
            value: String,
            supported: IntArray?,
            names: Array<String>,
            codes: IntArray
        ): Boolean {
            if (value == "OEM_DEFAULT") return supported != null && supported.isNotEmpty()
            for (i in names.indices) {
                if (names[i] == value) return has(supported, codes[i])
            }
            return false
        }

        internal fun has(values: IntArray?, mode: Int): Boolean {
            if (values == null) return false
            for (value in values) {
                if (value == mode) return true
            }
            return false
        }

        internal fun allModes(key: String): Array<String>? = when (key) {
            "noise" -> ALL_NOISE
            "hot_pixel", "shading", "distortion", "aberration", "edge" -> ALL_OFF_FAST_HQ
            "color_correction" -> ALL_COLOR_CORR
            "stabilization" -> ALL_STAB
            "optical_stabilization" -> ALL_OIS
            "tonemap" -> ALL_TONEMAP
            "awb" -> AWB_NAMES
            "antibanding" -> ALL_ANTIBANDING
            "focus" -> ALL_FOCUS
            else -> null
        }
    }
}
