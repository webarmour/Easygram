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
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_AE_PRIORITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_ANTIBANDING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_AUDIO_AUTO_GAIN_CONTROL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_AUDIO_BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_AUDIO_CHANNELS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_AUDIO_NOISE_SUPPRESSOR
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_AUDIO_SOURCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_AWB
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_COLOR_CORRECTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_CONCURRENT_PREWARM_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_DOWNSCALE_FILTER
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_EDGE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_ENABLE_CONCURRENT_PREWARM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_ENCODER_MAX_COMPLEXITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_ENCODER_OPERATING_RATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_EXPOSURE_STEPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_FACE_AWARE_EXPOSURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_FACE_AWARE_METERING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_GL_SHARPENING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_HOLD_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_INSTANT_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_LOW_LIGHT_BOOST
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_MANUAL_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_MAX_DURATION_SECONDS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_NOISE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_OPTICAL_STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_OVERSAMPLE_SOURCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_PORTRAIT_BOKEH
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_RECORDING_START_DELAY_MS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_TAP_TO_FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_TONEMAP
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_TORCH_ENABLED
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DEFAULT_ZOOM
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
import org.telegram.easygram.roundvideo.RoundVideoPreferences.LOW_LIGHT_BOOST
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_EXPOSURE_US
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_FOCUS_DISTANCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_ISO
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MAX_DURATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MAX_RECORDING_START_DELAY_MS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.NOISE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.OPTICAL_STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.OVERSAMPLE_SOURCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.PORTRAIT_BOKEH
import org.telegram.easygram.roundvideo.RoundVideoPreferences.QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REAR_GL_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RECORDING_START_DELAY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SHADING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TAP_TO_FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TONEMAP
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TORCH_ENABLED
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_BITRATE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_QP_MAX
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ZOOM
import org.telegram.easygram.roundvideo.ui.RoundVideoSettingsSchema
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Compact, checksum-verified, forward- and backward-compatible encoder/decoder for sharing
 * Easygram video-message settings as a single short code (`EGV1-...`).
 *
 * Wire layout (Base64URL without padding, prefixed with `EGV1-`):
 * `[fieldCount: LEB128 varint][packedFields: MSB-first bitstream][crc16: 2 bytes big-endian]`
 *
 * Evolution contract:
 * - Existing entries in [fields] are FROZEN in order, bit width, and value mapping.
 * - New settings MUST ONLY be appended to the end of [fields].
 * - Decoding an older (shorter) code updates only the fields present in that code, leaving
 *   newly added settings untouched.
 * - Decoding a newer (longer) code verifies CRC-16 over the full byte stream, applies all
 *   known fields, and cleanly ignores trailing unknown fields.
 */
object RoundVideoSettingsCodec {

    const val PREFIX_BASE = "EGV"
    const val FORMAT_VERSION = 1
    const val PREFIX = "$PREFIX_BASE$FORMAT_VERSION-"

    private const val MAX_CODE_LENGTH = 2048
    private const val MAX_FIELD_COUNT = 4096

    private val VIDEO_BITRATE_CHOICES = intArrayOf(500_000, 1_000_000, 1_500_000, 2_000_000)
    private val AUDIO_BITRATE_CHOICES = intArrayOf(64_000, 96_000, 128_000, 192_000)

    enum class ErrorReason {
        EMPTY,
        UNSUPPORTED_VERSION,
        INVALID_FORMAT,
        INVALID_CHECKSUM,
    }

    sealed class ApplyResult {
        data class Success(
            val appliedFieldCount: Int,
            val adjustedToDefaultCount: Int,
            val ignoredExtraFieldCount: Int,
        ) : ApplyResult()

        data class Error(val reason: ErrorReason) : ApplyResult()
    }

    internal data class DecodedFieldValue(
        val spec: FieldSpec,
        val value: Any,
        val wasUnknownEnumIndex: Boolean = false,
    )

    internal sealed class DecodeResult {
        data class Success(
            val fields: List<DecodedFieldValue>,
            val ignoredExtraFieldCount: Int,
        ) : DecodeResult()

        data class Error(val reason: ErrorReason) : DecodeResult()
    }

    internal sealed class FieldSpec(
        val key: String,
        val bitWidth: Int,
    ) {
        abstract fun readRaw(prefs: SharedPreferences): Int
        abstract fun defaultRaw(): Int
        abstract fun defaultTypedValue(): Any
        abstract fun decodeValue(raw: Int): Pair<Any, Boolean>
        abstract fun writeToEditor(editor: SharedPreferences.Editor, value: Any)
        abstract fun readNormalizedFromPrefs(prefs: SharedPreferences): Any

        class BoolField(
            key: String,
            private val defaultValue: Boolean,
        ) : FieldSpec(key, 1) {
            override fun readRaw(prefs: SharedPreferences): Int =
                if (prefs.getBoolean(key, defaultValue)) 1 else 0

            override fun defaultRaw(): Int = if (defaultValue) 1 else 0

            override fun defaultTypedValue(): Any = defaultValue

            override fun decodeValue(raw: Int): Pair<Any, Boolean> = (raw != 0) to false

            override fun writeToEditor(editor: SharedPreferences.Editor, value: Any) {
                editor.putBoolean(key, value as Boolean)
            }

            override fun readNormalizedFromPrefs(prefs: SharedPreferences): Any =
                prefs.getBoolean(key, defaultValue)
        }

        class EnumField(
            key: String,
            bitWidth: Int,
            private val values: List<String>,
            private val defaultValue: String,
            private val normalizer: (String?) -> String? = { it },
        ) : FieldSpec(key, bitWidth) {
            override fun readRaw(prefs: SharedPreferences): Int {
                val normalized = normalizer(prefs.getString(key, defaultValue)) ?: defaultValue
                val idx = values.indexOf(normalized)
                if (idx >= 0) return idx
                return defaultRaw()
            }

            override fun defaultRaw(): Int {
                val defIdx = values.indexOf(defaultValue)
                return if (defIdx >= 0) defIdx else 0
            }

            override fun defaultTypedValue(): Any = defaultValue

            override fun decodeValue(raw: Int): Pair<Any, Boolean> {
                return if (raw in values.indices) {
                    values[raw] to false
                } else {
                    defaultValue to true
                }
            }

            override fun writeToEditor(editor: SharedPreferences.Editor, value: Any) {
                editor.putString(key, value as String)
            }

            override fun readNormalizedFromPrefs(prefs: SharedPreferences): Any =
                normalizer(prefs.getString(key, defaultValue)) ?: defaultValue
        }

        class ScaledIntField(
            key: String,
            bitWidth: Int,
            private val defaultValue: Int,
            private val offset: Int = 0,
            private val step: Int = 1,
            private val minValue: Int = Int.MIN_VALUE,
            private val maxValue: Int = Int.MAX_VALUE,
            private val snapChoices: IntArray? = null,
            private val tolerateLegacyString: Boolean = false,
        ) : FieldSpec(key, bitWidth) {
            private val maxRaw: Int = (1 shl bitWidth) - 1

            private fun readInt(prefs: SharedPreferences): Int {
                if (!tolerateLegacyString) {
                    return prefs.getInt(key, defaultValue)
                }
                return try {
                    prefs.getInt(key, defaultValue)
                } catch (_: Exception) {
                    try {
                        prefs.getString(key, defaultValue.toString())?.toInt() ?: defaultValue
                    } catch (_: Exception) {
                        defaultValue
                    }
                }
            }

            private fun encodeInt(value: Int): Int {
                val clamped = value.coerceIn(minValue, maxValue)
                val scaled = ((clamped - offset).toDouble() / step.toDouble()).roundToInt()
                return scaled.coerceIn(0, maxRaw)
            }

            override fun readRaw(prefs: SharedPreferences): Int = encodeInt(readInt(prefs))

            override fun defaultRaw(): Int = encodeInt(defaultValue)

            override fun defaultTypedValue(): Any = defaultValue

            override fun decodeValue(raw: Int): Pair<Any, Boolean> {
                val unscaled = (raw * step + offset).coerceIn(minValue, maxValue)
                val finalValue = if (snapChoices != null && snapChoices.isNotEmpty()) {
                    snapChoices.minByOrNull { abs(it - unscaled) } ?: defaultValue
                } else {
                    unscaled
                }
                return finalValue to false
            }

            override fun writeToEditor(editor: SharedPreferences.Editor, value: Any) {
                editor.putInt(key, value as Int)
            }

            override fun readNormalizedFromPrefs(prefs: SharedPreferences): Any = readInt(prefs)
        }

        class TenthsFloatBitsField(
            key: String,
            bitWidth: Int,
            private val defaultValue: Float,
        ) : FieldSpec(key, bitWidth) {
            private val maxRaw: Int = (1 shl bitWidth) - 1

            private fun readFloat(prefs: SharedPreferences): Float =
                java.lang.Float.intBitsToFloat(
                    prefs.getInt(key, java.lang.Float.floatToIntBits(defaultValue)),
                )

            override fun readRaw(prefs: SharedPreferences): Int {
                val f = readFloat(prefs)
                if (!f.isFinite()) return defaultRaw()
                return (f * 10f).roundToInt().coerceIn(0, maxRaw)
            }

            override fun defaultRaw(): Int = (defaultValue * 10f).roundToInt().coerceIn(0, maxRaw)

            override fun defaultTypedValue(): Any = defaultValue

            override fun decodeValue(raw: Int): Pair<Any, Boolean> = (raw / 10f) to false

            override fun writeToEditor(editor: SharedPreferences.Editor, value: Any) {
                editor.putInt(key, java.lang.Float.floatToIntBits(value as Float))
            }

            override fun readNormalizedFromPrefs(prefs: SharedPreferences): Any =
                (readFloat(prefs) * 10f).roundToInt() / 10f
        }
    }

    /**
     * APPEND-ONLY registry of every encoded video-message setting.
     * NEVER reorder, remove, or change bit widths of existing entries!
     * Always append new settings at the end of this list.
     */
    internal val fields: List<FieldSpec> = listOf(
        // 0..1: Mode & core quality
        FieldSpec.BoolField(MODE, DEFAULT_MANUAL_MODE),
        FieldSpec.EnumField(
            key = QUALITY,
            bitWidth = 3,
            values = listOf("COMPACT", "DEFAULT_TELEGRAM", "MEDIUM", "HIGH", "MAX"),
            defaultValue = DEFAULT_QUALITY,
            normalizer = RoundVideoPreferenceSanitizer::normalizeLegacyQuality,
        ),
        FieldSpec.ScaledIntField(
            key = BITRATE,
            bitWidth = 6,
            defaultValue = DEFAULT_BITRATE,
            step = 100_000,
            minValue = RoundVideoPreferences.MIN_BITRATE,
            maxValue = RoundVideoPreferences.MAX_BITRATE,
            snapChoices = VIDEO_BITRATE_CHOICES,
        ),
        FieldSpec.ScaledIntField(
            key = FPS,
            bitWidth = 7,
            defaultValue = DEFAULT_FPS,
            minValue = 1,
            maxValue = 127,
        ),
        FieldSpec.BoolField(OVERSAMPLE_SOURCE, DEFAULT_OVERSAMPLE_SOURCE),
        FieldSpec.ScaledIntField(
            key = MAX_DURATION,
            bitWidth = 6,
            defaultValue = DEFAULT_MAX_DURATION_SECONDS,
            minValue = 1,
            maxValue = 60,
        ),
        // 6..10: Video encoder
        FieldSpec.EnumField(
            key = VIDEO_BITRATE_MODE,
            bitWidth = 3,
            values = listOf("VBR", "CBR", "CQ"),
            defaultValue = DEFAULT_VIDEO_BITRATE_MODE.name,
        ),
        FieldSpec.ScaledIntField(
            key = VIDEO_QP_MAX,
            bitWidth = 6,
            defaultValue = DEFAULT_VIDEO_QP_MAX,
            minValue = 0,
            maxValue = 51,
        ),
        FieldSpec.ScaledIntField(
            key = I_FRAME_INTERVAL,
            bitWidth = 4,
            defaultValue = DEFAULT_I_FRAME_INTERVAL,
            minValue = 1,
            maxValue = 5,
        ),
        FieldSpec.BoolField(ENCODER_MAX_COMPLEXITY, DEFAULT_ENCODER_MAX_COMPLEXITY),
        FieldSpec.BoolField(ENCODER_OPERATING_RATE, DEFAULT_ENCODER_OPERATING_RATE),
        // 11..20: Light & exposure
        FieldSpec.EnumField(
            key = EXPOSURE_MODE,
            bitWidth = 2,
            values = listOf("AUTO", "MANUAL"),
            defaultValue = "AUTO",
        ),
        FieldSpec.ScaledIntField(
            key = EXPOSURE_STEPS,
            bitWidth = 5,
            defaultValue = DEFAULT_EXPOSURE_STEPS,
            offset = -16,
            minValue = -16,
            maxValue = 15,
        ),
        FieldSpec.BoolField(LOW_LIGHT_BOOST, DEFAULT_LOW_LIGHT_BOOST),
        FieldSpec.BoolField(TORCH_ENABLED, DEFAULT_TORCH_ENABLED),
        FieldSpec.BoolField(HOLD_FPS, DEFAULT_HOLD_FPS),
        FieldSpec.EnumField(
            key = AE_PRIORITY,
            bitWidth = 3,
            values = listOf("OFF", "ISO", "SHUTTER"),
            defaultValue = DEFAULT_AE_PRIORITY.name,
        ),
        FieldSpec.ScaledIntField(
            key = MANUAL_ISO,
            bitWidth = 8,
            defaultValue = 400,
            step = 50,
            minValue = 50,
            maxValue = 12_750,
        ),
        FieldSpec.ScaledIntField(
            key = MANUAL_EXPOSURE_US,
            bitWidth = 16,
            defaultValue = 10_000,
            minValue = 1,
            maxValue = 65_535,
        ),
        FieldSpec.BoolField(AE_LOCK, false),
        FieldSpec.EnumField(
            key = ANTIBANDING,
            bitWidth = 3,
            values = listOf("OFF", "HZ_50", "HZ_60", "AUTO"),
            defaultValue = DEFAULT_ANTIBANDING.name,
        ),
        // 21..28: Focus & zoom
        FieldSpec.EnumField(
            key = FOCUS,
            bitWidth = 3,
            values = listOf("CONTINUOUS_VIDEO", "AUTO", "MANUAL"),
            defaultValue = DEFAULT_FOCUS.name,
        ),
        FieldSpec.BoolField(FACE_AWARE_METERING, DEFAULT_FACE_AWARE_METERING),
        FieldSpec.BoolField(FACE_AWARE_EXPOSURE, DEFAULT_FACE_AWARE_EXPOSURE),
        FieldSpec.BoolField(TAP_TO_FOCUS, DEFAULT_TAP_TO_FOCUS),
        FieldSpec.TenthsFloatBitsField(MANUAL_FOCUS_DISTANCE, 8, 0f),
        FieldSpec.TenthsFloatBitsField(ZOOM, 7, DEFAULT_ZOOM),
        FieldSpec.BoolField(REAR_GL_ZOOM, false),
        FieldSpec.BoolField(INSTANT_ZOOM, DEFAULT_INSTANT_ZOOM),
        // 29..33: Stabilization & frame effects
        FieldSpec.EnumField(
            key = OPTICAL_STABILIZATION,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "OFF", "ON"),
            defaultValue = DEFAULT_OPTICAL_STABILIZATION.name,
        ),
        FieldSpec.EnumField(
            key = STABILIZATION,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "OFF", "VIDEO", "PREVIEW"),
            defaultValue = DEFAULT_STABILIZATION.name,
        ),
        FieldSpec.BoolField(PORTRAIT_BOKEH, DEFAULT_PORTRAIT_BOKEH),
        FieldSpec.EnumField(
            key = DOWNSCALE_FILTER,
            bitWidth = 3,
            values = listOf("BILINEAR", "SUPERSAMPLED"),
            defaultValue = DEFAULT_DOWNSCALE_FILTER.name,
        ),
        FieldSpec.ScaledIntField(
            key = GL_SHARPENING,
            bitWidth = 7,
            defaultValue = DEFAULT_GL_SHARPENING,
            minValue = 0,
            maxValue = 100,
        ),
        // 34..44: Color & camera ISP
        FieldSpec.EnumField(
            key = NOISE,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "OFF", "MINIMAL", "FAST", "HIGH_QUALITY"),
            defaultValue = DEFAULT_NOISE.name,
        ),
        FieldSpec.EnumField(
            key = EDGE,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "OFF", "FAST", "HIGH_QUALITY"),
            defaultValue = DEFAULT_EDGE.name,
        ),
        FieldSpec.EnumField(
            key = TONEMAP,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "FAST", "HIGH_QUALITY"),
            defaultValue = DEFAULT_TONEMAP.name,
        ),
        FieldSpec.EnumField(
            key = COLOR_CORRECTION,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "FAST", "HIGH_QUALITY", "CCT"),
            defaultValue = DEFAULT_COLOR_CORRECTION.name,
        ),
        FieldSpec.EnumField(
            key = AWB,
            bitWidth = 4,
            values = listOf(
                "AUTO",
                "INCANDESCENT",
                "FLUORESCENT",
                "WARM_FLUORESCENT",
                "DAYLIGHT",
                "CLOUDY_DAYLIGHT",
                "TWILIGHT",
                "SHADE",
            ),
            defaultValue = DEFAULT_AWB.name,
        ),
        FieldSpec.ScaledIntField(
            key = COLOR_TEMPERATURE,
            bitWidth = 7,
            defaultValue = 5000,
            offset = 2000,
            step = 100,
            minValue = 2000,
            maxValue = 14_700,
        ),
        FieldSpec.BoolField(AWB_LOCK, false),
        FieldSpec.EnumField(
            key = DISTORTION,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "OFF", "FAST", "HIGH_QUALITY"),
            defaultValue = "FAST",
        ),
        FieldSpec.EnumField(
            key = SHADING,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "OFF", "FAST", "HIGH_QUALITY"),
            defaultValue = "FAST",
        ),
        FieldSpec.EnumField(
            key = ABERRATION,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "OFF", "FAST", "HIGH_QUALITY"),
            defaultValue = "FAST",
        ),
        FieldSpec.EnumField(
            key = HOT_PIXEL,
            bitWidth = 3,
            values = listOf("OEM_DEFAULT", "OFF", "FAST", "HIGH_QUALITY"),
            defaultValue = "FAST",
        ),
        // 45..49: Audio
        FieldSpec.EnumField(
            key = AUDIO_SOURCE,
            bitWidth = 4,
            values = listOf("MIC", "CAMCORDER", "VOICE_RECOGNITION", "VOICE_COMMUNICATION", "UNPROCESSED"),
            defaultValue = DEFAULT_AUDIO_SOURCE.name,
        ),
        FieldSpec.ScaledIntField(
            key = AUDIO_BITRATE,
            bitWidth = 9,
            defaultValue = DEFAULT_AUDIO_BITRATE,
            step = 1000,
            minValue = 64_000,
            maxValue = 192_000,
            snapChoices = AUDIO_BITRATE_CHOICES,
        ),
        FieldSpec.ScaledIntField(
            key = AUDIO_CHANNELS,
            bitWidth = 2,
            defaultValue = DEFAULT_AUDIO_CHANNELS,
            minValue = 1,
            maxValue = 2,
        ),
        FieldSpec.BoolField(AUDIO_NOISE_SUPPRESSOR, DEFAULT_AUDIO_NOISE_SUPPRESSOR),
        FieldSpec.BoolField(AUDIO_AUTO_GAIN_CONTROL, DEFAULT_AUDIO_AUTO_GAIN_CONTROL),
        // 50..53: Camera & startup
        FieldSpec.ScaledIntField(
            key = RECORDING_START_DELAY,
            bitWidth = 11,
            defaultValue = DEFAULT_RECORDING_START_DELAY_MS,
            minValue = 0,
            maxValue = MAX_RECORDING_START_DELAY_MS,
        ),
        FieldSpec.BoolField(ENABLE_CONCURRENT_PREWARM, DEFAULT_ENABLE_CONCURRENT_PREWARM),
        FieldSpec.ScaledIntField(
            key = CONCURRENT_PREWARM_FPS,
            bitWidth = 7,
            defaultValue = DEFAULT_CONCURRENT_PREWARM_FPS,
            minValue = 1,
            maxValue = 127,
            tolerateLegacyString = true,
        ),
        FieldSpec.BoolField(REMEMBER_LAST_CAMERA, false),
    )

    internal val allEncodedKeys: List<String> = fields.map { it.key }

    @JvmStatic
    fun encode(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(
            RoundVideoPreferences.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        return encode(prefs)
    }

    @JvmStatic
    fun encode(prefs: SharedPreferences): String = encodeWithSpecs(prefs, fields)

    @JvmStatic
    fun applyCode(
        context: Context,
        rawCode: String,
        support: RoundVideoCameraSupport?,
    ): ApplyResult {
        val prefs = context.applicationContext.getSharedPreferences(
            RoundVideoPreferences.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        return applyCode(rawCode, prefs, support?.asQuery())
    }

    internal fun applyCode(
        rawCode: String,
        prefs: SharedPreferences,
        support: RoundVideoCameraSupportQuery?,
        specs: List<FieldSpec> = fields,
    ): ApplyResult {
        val decoded = when (val result = decodeWithSpecs(rawCode, specs)) {
            is DecodeResult.Error -> return ApplyResult.Error(result.reason)
            is DecodeResult.Success -> result
        }

        // Write ONLY the fields present in the code; newer settings beyond the code's length remain untouched.
        // Hidden legacy slots are normalized to safe defaults so old codes cannot re-enable heavy options.
        val editor = prefs.edit()
        for (item in decoded.fields) {
            val valueToWrite = if (item.spec.key in RoundVideoSettingsSchema.HIDDEN_LEGACY_KEYS) {
                item.spec.defaultTypedValue()
            } else {
                item.value
            }
            item.spec.writeToEditor(editor, valueToWrite)
        }
        editor.apply()
        RoundVideoPreferences.invalidateRecordingModeCache()

        if (support != null) {
            RoundVideoPreferenceSanitizer.sanitizePreferences(prefs, support)
        }

        val isAutomatic = !prefs.getBoolean(MODE, DEFAULT_MANUAL_MODE)
        var adjustedCount = 0
        if (!isAutomatic) {
            for (item in decoded.fields) {
                if (item.spec.key in RoundVideoSettingsSchema.HIDDEN_LEGACY_KEYS) continue
                if (item.wasUnknownEnumIndex) {
                    adjustedCount++
                    continue
                }
                val after = item.spec.readNormalizedFromPrefs(prefs)
                if (after != item.value) {
                    adjustedCount++
                }
            }
        }

        return ApplyResult.Success(
            appliedFieldCount = decoded.fields.size,
            adjustedToDefaultCount = adjustedCount,
            ignoredExtraFieldCount = decoded.ignoredExtraFieldCount,
        )
    }

    internal fun encodeWithSpecs(
        prefs: SharedPreferences,
        specs: List<FieldSpec>,
    ): String {
        val bitWriter = BitWriter()
        for (spec in specs) {
            val raw = if (spec.key in RoundVideoSettingsSchema.HIDDEN_LEGACY_KEYS) {
                spec.defaultRaw()
            } else {
                spec.readRaw(prefs)
            }
            bitWriter.writeBits(raw, spec.bitWidth)
        }
        val payloadBytes = bitWriter.toByteArray()

        val bodyOut = ByteArrayOutputStream(2 + payloadBytes.size)
        writeVarInt(bodyOut, specs.size)
        bodyOut.write(payloadBytes)
        val bodyBytes = bodyOut.toByteArray()

        val crc = computeCrc16(FORMAT_VERSION, bodyBytes)
        val finalBytes = ByteArray(bodyBytes.size + 2)
        System.arraycopy(bodyBytes, 0, finalBytes, 0, bodyBytes.size)
        finalBytes[bodyBytes.size] = ((crc ushr 8) and 0xFF).toByte()
        finalBytes[bodyBytes.size + 1] = (crc and 0xFF).toByte()

        return PREFIX + encodeBase64UrlNoPadding(finalBytes)
    }

    internal fun decodeWithSpecs(
        rawCode: String,
        specs: List<FieldSpec>,
    ): DecodeResult {
        val cleaned = rawCode.filterNot { it.isWhitespace() || it == '\u200B' || it == '\uFEFF' }
        if (cleaned.isEmpty()) {
            return DecodeResult.Error(ErrorReason.EMPTY)
        }
        if (cleaned.length > MAX_CODE_LENGTH) {
            return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        }

        val dashIndex = cleaned.indexOf('-')
        if (dashIndex <= PREFIX_BASE.length) {
            return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        }
        val header = cleaned.substring(0, dashIndex)
        if (!header.startsWith(PREFIX_BASE, ignoreCase = true)) {
            return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        }
        val version = header.substring(PREFIX_BASE.length).toIntOrNull()
            ?: return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        if (version != FORMAT_VERSION) {
            return DecodeResult.Error(
                if (version > FORMAT_VERSION) ErrorReason.UNSUPPORTED_VERSION else ErrorReason.INVALID_FORMAT,
            )
        }

        val encodedPayload = cleaned.substring(dashIndex + 1)
        if (encodedPayload.isEmpty()) {
            return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        }
        val rawBytes = decodeBase64UrlNoPadding(encodedPayload)
            ?: return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        // Minimum: 1 byte varint + 1 byte payload + 2 bytes CRC-16.
        if (rawBytes.size < 4) {
            return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        }

        val bodyLength = rawBytes.size - 2
        val expectedCrc = ((rawBytes[bodyLength].toInt() and 0xFF) shl 8) or
            (rawBytes[bodyLength + 1].toInt() and 0xFF)
        val actualCrc = computeCrc16(FORMAT_VERSION, rawBytes, bodyLength)
        if (actualCrc != expectedCrc) {
            return DecodeResult.Error(ErrorReason.INVALID_CHECKSUM)
        }

        val varInt = readVarInt(rawBytes, bodyLength)
            ?: return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        val fieldCount = varInt.first
        val payloadOffset = varInt.second
        if (fieldCount <= 0 || fieldCount > MAX_FIELD_COUNT) {
            return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
        }

        val payloadByteCount = bodyLength - payloadOffset
        val readableCount = min(fieldCount, specs.size)
        var requiredBits = 0
        for (i in 0 until readableCount) {
            requiredBits += specs[i].bitWidth
        }

        if (fieldCount <= specs.size) {
            val expectedPayloadBytes = (requiredBits + 7) / 8
            if (payloadByteCount != expectedPayloadBytes) {
                return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
            }
        } else {
            if (payloadByteCount * 8 < requiredBits) {
                return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
            }
        }

        val bitReader = BitReader(rawBytes, payloadOffset, payloadByteCount)
        val decoded = ArrayList<DecodedFieldValue>(readableCount)
        for (i in 0 until readableCount) {
            val spec = specs[i]
            val rawVal = bitReader.readBits(spec.bitWidth)
            val (decodedValue, unknownEnum) = spec.decodeValue(rawVal)
            decoded.add(DecodedFieldValue(spec, decodedValue, unknownEnum))
        }

        // For known-length codes, verify trailing padding bits in the last byte are zero.
        if (fieldCount <= specs.size) {
            val paddingBits = payloadByteCount * 8 - requiredBits
            if (paddingBits > 0 && bitReader.readBits(paddingBits) != 0) {
                return DecodeResult.Error(ErrorReason.INVALID_FORMAT)
            }
        }

        val extraFields = if (fieldCount > specs.size) fieldCount - specs.size else 0
        return DecodeResult.Success(decoded, extraFields)
    }

    private class BitWriter {
        private val bytes = ByteArrayOutputStream()
        private var currentByte = 0
        private var bitsFilled = 0

        fun writeBits(value: Int, bitCount: Int) {
            for (shift in (bitCount - 1) downTo 0) {
                val bit = (value ushr shift) and 1
                currentByte = (currentByte shl 1) or bit
                bitsFilled++
                if (bitsFilled == 8) {
                    bytes.write(currentByte)
                    currentByte = 0
                    bitsFilled = 0
                }
            }
        }

        fun toByteArray(): ByteArray {
            if (bitsFilled > 0) {
                bytes.write(currentByte shl (8 - bitsFilled))
                currentByte = 0
                bitsFilled = 0
            }
            return bytes.toByteArray()
        }
    }

    private class BitReader(
        private val data: ByteArray,
        private val offset: Int,
        private val length: Int,
    ) {
        private var bitPos = 0

        fun readBits(bitCount: Int): Int {
            var result = 0
            repeat(bitCount) {
                val byteIndex = offset + (bitPos ushr 3)
                val bitInByte = 7 - (bitPos and 7)
                val bit = if (byteIndex < offset + length) {
                    (data[byteIndex].toInt() ushr bitInByte) and 1
                } else {
                    0
                }
                result = (result shl 1) or bit
                bitPos++
            }
            return result
        }
    }

    private fun writeVarInt(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (v >= 0x80) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v)
    }

    private fun readVarInt(data: ByteArray, limit: Int): Pair<Int, Int>? {
        var result = 0
        var shift = 0
        var index = 0
        while (index < limit && shift <= 28) {
            val b = data[index++].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) {
                return result to index
            }
            shift += 7
        }
        return null
    }

    /** CRC-16/CCITT-FALSE over `[versionByte] + data[0 until length]`. */
    private fun computeCrc16(version: Int, data: ByteArray, length: Int = data.size): Int {
        var crc = 0xFFFF
        crc = updateCrc16Byte(crc, version and 0xFF)
        for (i in 0 until length) {
            crc = updateCrc16Byte(crc, data[i].toInt() and 0xFF)
        }
        return crc and 0xFFFF
    }

    private fun updateCrc16Byte(crcInit: Int, byteVal: Int): Int {
        var crc = crcInit xor (byteVal shl 8)
        repeat(8) {
            crc = if ((crc and 0x8000) != 0) {
                ((crc shl 1) xor 0x1021) and 0xFFFF
            } else {
                (crc shl 1) and 0xFFFF
            }
        }
        return crc
    }

    private const val BASE64_URL_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private val BASE64_URL_DECODE = IntArray(128) { -1 }.apply {
        for (i in BASE64_URL_ALPHABET.indices) {
            this[BASE64_URL_ALPHABET[i].code] = i
        }
    }

    private fun encodeBase64UrlNoPadding(input: ByteArray): String {
        val sb = StringBuilder((input.size * 4 + 2) / 3)
        var i = 0
        while (i < input.size) {
            val b0 = input[i++].toInt() and 0xFF
            val hasB1 = i < input.size
            val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
            val hasB2 = i < input.size
            val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(BASE64_URL_ALPHABET[(triple ushr 18) and 0x3F])
            sb.append(BASE64_URL_ALPHABET[(triple ushr 12) and 0x3F])
            if (hasB1) sb.append(BASE64_URL_ALPHABET[(triple ushr 6) and 0x3F])
            if (hasB2) sb.append(BASE64_URL_ALPHABET[triple and 0x3F])
        }
        return sb.toString()
    }

    private fun decodeBase64UrlNoPadding(input: String): ByteArray? {
        val len = input.length
        if (len == 0 || len % 4 == 1) return null
        val outLen = (len * 3) / 4
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < len) {
            val c0 = decodeBase64Char(input[i++])
            val c1 = decodeBase64Char(input[i++])
            if (c0 < 0 || c1 < 0) return null
            val remaining = len - i
            val c2 = if (remaining >= 1) decodeBase64Char(input[i++]) else 0
            val c3 = if (remaining >= 2) decodeBase64Char(input[i++]) else 0
            if (c2 < 0 || c3 < 0) return null

            // Reject non-canonical trailing bits in partial final quantum.
            if (remaining == 0 && (c1 and 0x0F) != 0) return null
            if (remaining == 1 && (c2 and 0x03) != 0) return null

            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (remaining >= 1) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (remaining >= 2) out[outIdx++] = (triple and 0xFF).toByte()
        }
        return out
    }

    private fun decodeBase64Char(ch: Char): Int {
        val code = ch.code
        return if (code < BASE64_URL_DECODE.size) BASE64_URL_DECODE[code] else -1
    }
}
