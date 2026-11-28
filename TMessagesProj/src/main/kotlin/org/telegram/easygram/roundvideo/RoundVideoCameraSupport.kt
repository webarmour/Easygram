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
import android.os.Build
import android.util.Log
import java.util.Arrays
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Camera2 capability intersection: settings are shared by front and rear cameras. */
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
                    var faceMetering = cameras.isNotEmpty()
                    var faceExposure = cameras.isNotEmpty()
                    for (c in cameras) {
                        if (!faceMeteringSupportedOnCamera(c)) {
                            faceMetering = false
                        }
                        if (!faceExposureSupportedOnCamera(c)) {
                            faceExposure = false
                        }
                    }
                    faceMeteringAvailable = faceMetering
                    faceExposureAvailable = faceExposure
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
                            " zoom1.0=${optionAvailable("zoom", "1.0")}"
                    )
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

    override fun rowAvailable(key: String): Boolean {
        if (key == "enable_concurrent_prewarm") return isPrewarmAvailable()
        if (key == "concurrent_prewarm_fps") {
            return isPrewarmAvailable() && countSupported(key, PREWARM_FPS_VALUES) > 1
        }
        if (key == "face_aware_metering") return isFaceMeteringAvailable()
        if (key == "face_aware_exposure") return isFaceExposureAvailable()
        if (cameras.isEmpty()) return false
        return when (key) {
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

        internal fun isPerCameraFeature(key: String): Boolean =
            key == "optical_stabilization" ||
                key == "focus" ||
                key == "manual_focus_distance" ||
                key == "exposure_mode" ||
                key == "manual_iso" ||
                key == "manual_exposure_us"

        internal fun qualityMinSidePx(value: String): Int = when (value) {
            "COMPACT" -> 320
            "DEFAULT_TELEGRAM", "TELEGRAM" -> 384
            "MEDIUM", "IPHONE_LIKE" -> 400
            "HIGH" -> 480
            "MAX", "TELEGRAM_NOTE_MAX" -> 640
            else -> -1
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
                    val requested = value.toInt()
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
