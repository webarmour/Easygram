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

enum class SizeLimitRiskLevel {
    NONE,
    MODERATE,
    HIGH,
}

enum class SizeLimitRiskReason {
    CQ_IGNORES_BITRATE,
    QP_MAX_STRICT_HIGH_LOAD,
    QP_MAX_WITH_ENTROPY_AMPLIFIERS,
    VBR_STRONG_SHARPENING_NOISE,
    HIGH_ISO_WITHOUT_DENOISE,
    TIGHT_LONG_DURATION_BUDGET,
}

enum class SizeLimitSensitiveSetting {
    BITRATE_MODE,
    VIDEO_QP_MAX,
    GL_SHARPENING,
    NOISE_REDUCTION,
    EDGE_ENHANCEMENT,
    VIDEO_BITRATE,
    FPS,
    QUALITY,
    MANUAL_ISO,
    I_FRAME_INTERVAL,
    AUDIO_BITRATE,
    MAX_DURATION,
}

data class SizeLimitRiskAssessment(
    val level: SizeLimitRiskLevel,
    val reasons: List<SizeLimitRiskReason>,
    val sensitiveSettings: List<SizeLimitSensitiveSetting>,
    val targetDurationSeconds: Int,
) {
    val hasWarning: Boolean
        get() = level != SizeLimitRiskLevel.NONE

    companion object {
        fun none(targetDurationSeconds: Int = 30): SizeLimitRiskAssessment =
            SizeLimitRiskAssessment(
                level = SizeLimitRiskLevel.NONE,
                reasons = emptyList(),
                sensitiveSettings = emptyList(),
                targetDurationSeconds = targetDurationSeconds,
            )
    }
}

data class SizeLimitRiskBannerState(
    val assessment: SizeLimitRiskAssessment,
    val visible: Boolean,
) {
    companion object {
        fun none(targetDurationSeconds: Int = 30): SizeLimitRiskBannerState =
            SizeLimitRiskBannerState(
                assessment = SizeLimitRiskAssessment.none(targetDurationSeconds),
                visible = false,
            )
    }
}

/**
 * Evaluates whether the active round-video configuration has a high likelihood of hitting
 * Telegram's 12 MiB round-video limit (11.6 MB safe auto-stop) before reaching the configured
 * recording duration (typically 30s at 2 Mbps, 45s at 1.5 Mbps, or 60s at <= 1 Mbps).
 */
object RoundVideoSizeLimitRiskAnalyzer {

    // Safe video+audio payload budget after MP4 container overhead (~11.25 MB = 90 Mbit).
    private const val SAFE_PAYLOAD_BITS = 90_000_000.0
    private const val HIGH_PIXEL_RATE = 24_000_000L // 640x640 @ 60 FPS = 24,576,000 px/s
    private const val MEDIUM_HIGH_PIXEL_RATE = 12_000_000L // 640x640 @ 30 FPS or 480x480 @ 60 FPS

    data class Input(
        val isAutomatic: Boolean,
        val quality: String,
        val fps: Int,
        val videoBitrate: Int,
        val audioBitrate: Int,
        val videoBitrateMode: String,
        val videoQpMax: Int,
        val glSharpeningPercent: Int,
        val noiseReduction: String,
        val edgeEnhancement: String,
        val holdFpsInLowLight: Boolean,
        val iFrameIntervalSeconds: Int,
        val exposureMode: String,
        val aePriority: String,
        val manualIso: Int,
        val maxDurationSeconds: Int,
        val sdkInt: Int = Build.VERSION.SDK_INT,
    )

    @JvmStatic
    fun analyze(context: Context): SizeLimitRiskAssessment {
        val prefs = context.applicationContext.getSharedPreferences(
            RoundVideoPreferences.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        val automatic = RoundVideoPreferences.isAutomatic(context) ||
            RoundVideoPreferences.activePreset(context) != null
        val maxDuration = RoundVideoPreferences.maxRecordingDurationSeconds(context)
        return analyze(prefs, automatic, maxDuration, Build.VERSION.SDK_INT)
    }

    @JvmStatic
    fun evaluateBannerState(context: Context): SizeLimitRiskBannerState {
        val prefs = context.applicationContext.getSharedPreferences(
            RoundVideoPreferences.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        val automatic = RoundVideoPreferences.isAutomatic(context) ||
            RoundVideoPreferences.activePreset(context) != null
        val maxDuration = RoundVideoPreferences.maxRecordingDurationSeconds(context)
        return evaluateBannerState(prefs, automatic, maxDuration, Build.VERSION.SDK_INT)
    }

    @JvmStatic
    fun dismissWarning(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(
            RoundVideoPreferences.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        val automatic = RoundVideoPreferences.isAutomatic(context) ||
            RoundVideoPreferences.activePreset(context) != null
        val maxDuration = RoundVideoPreferences.maxRecordingDurationSeconds(context)
        dismissWarning(prefs, automatic, maxDuration, Build.VERSION.SDK_INT)
    }

    internal fun analyze(
        prefs: SharedPreferences,
        isAutomatic: Boolean,
        maxDurationSeconds: Int,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): SizeLimitRiskAssessment {
        if (isAutomatic) {
            return SizeLimitRiskAssessment.none(30)
        }
        return analyze(readInput(prefs, false, maxDurationSeconds, sdkInt))
    }

    internal fun evaluateBannerState(
        prefs: SharedPreferences,
        isAutomatic: Boolean,
        maxDurationSeconds: Int,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): SizeLimitRiskBannerState {
        val input = readInput(prefs, isAutomatic, maxDurationSeconds, sdkInt)
        val assessment = analyze(input)
        val dismissedFingerprint = prefs.getString(RoundVideoPreferences.SIZE_RISK_DISMISSED_FINGERPRINT, null)
        if (!assessment.hasWarning) {
            if (dismissedFingerprint != null) {
                prefs.edit().remove(RoundVideoPreferences.SIZE_RISK_DISMISSED_FINGERPRINT).apply()
            }
            return SizeLimitRiskBannerState(assessment, visible = false)
        }
        val currentFingerprint = riskFingerprint(input)
        if (dismissedFingerprint == currentFingerprint) {
            return SizeLimitRiskBannerState(assessment, visible = false)
        }
        if (dismissedFingerprint != null) {
            prefs.edit().remove(RoundVideoPreferences.SIZE_RISK_DISMISSED_FINGERPRINT).apply()
        }
        return SizeLimitRiskBannerState(assessment, visible = true)
    }

    internal fun dismissWarning(
        prefs: SharedPreferences,
        isAutomatic: Boolean,
        maxDurationSeconds: Int,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ) {
        val input = readInput(prefs, isAutomatic, maxDurationSeconds, sdkInt)
        val assessment = analyze(input)
        if (assessment.hasWarning) {
            prefs.edit()
                .putString(RoundVideoPreferences.SIZE_RISK_DISMISSED_FINGERPRINT, riskFingerprint(input))
                .apply()
        } else {
            prefs.edit().remove(RoundVideoPreferences.SIZE_RISK_DISMISSED_FINGERPRINT).apply()
        }
    }

    internal fun readInput(
        prefs: SharedPreferences,
        isAutomatic: Boolean,
        maxDurationSeconds: Int,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Input = Input(
        isAutomatic = isAutomatic,
        quality = prefs.getString(RoundVideoPreferences.QUALITY, RoundVideoPreferences.DEFAULT_QUALITY)
            ?: RoundVideoPreferences.DEFAULT_QUALITY,
        fps = prefs.getInt(RoundVideoPreferences.FPS, RoundVideoPreferences.DEFAULT_FPS),
        videoBitrate = prefs.getInt(RoundVideoPreferences.BITRATE, RoundVideoPreferences.DEFAULT_BITRATE),
        audioBitrate = prefs.getInt(RoundVideoPreferences.AUDIO_BITRATE, RoundVideoPreferences.DEFAULT_AUDIO_BITRATE),
        videoBitrateMode = prefs.getString(
            RoundVideoPreferences.VIDEO_BITRATE_MODE,
            RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name,
        ) ?: RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name,
        videoQpMax = RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX,
        glSharpeningPercent = RoundVideoPreferences.DEFAULT_GL_SHARPENING,
        noiseReduction = prefs.getString(RoundVideoPreferences.NOISE, RoundVideoPreferences.DEFAULT_NOISE.name)
            ?: RoundVideoPreferences.DEFAULT_NOISE.name,
        edgeEnhancement = prefs.getString(RoundVideoPreferences.EDGE, RoundVideoPreferences.DEFAULT_EDGE.name)
            ?: RoundVideoPreferences.DEFAULT_EDGE.name,
        holdFpsInLowLight = prefs.getBoolean(RoundVideoPreferences.HOLD_FPS, RoundVideoPreferences.DEFAULT_HOLD_FPS),
        iFrameIntervalSeconds = prefs.getInt(
            RoundVideoPreferences.I_FRAME_INTERVAL,
            RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL,
        ),
        exposureMode = prefs.getString(RoundVideoPreferences.EXPOSURE_MODE, "AUTO") ?: "AUTO",
        aePriority = prefs.getString(RoundVideoPreferences.AE_PRIORITY, RoundVideoPreferences.DEFAULT_AE_PRIORITY.name)
            ?: RoundVideoPreferences.DEFAULT_AE_PRIORITY.name,
        manualIso = prefs.getInt(RoundVideoPreferences.MANUAL_ISO, 400),
        maxDurationSeconds = maxDurationSeconds,
        sdkInt = sdkInt,
    )

    internal fun riskFingerprint(input: Input): String {
        if (input.isAutomatic) return ""
        val width = widthForQuality(input.quality)
        val fps = input.fps.coerceAtLeast(1)
        val effectiveBitrate = RoundVideoPreferences.clampBitrate(input.videoBitrate)
        val audioBitrate = input.audioBitrate.coerceAtLeast(0)
        val isCq = input.videoBitrateMode == "CQ"
        val effectiveQpMax = if (isCq || input.sdkInt < 31) 0 else input.videoQpMax.coerceIn(0, 51)
        val sharpening = input.glSharpeningPercent.coerceIn(0, 100)
        val effectiveManualIso = if (input.exposureMode == "MANUAL" || input.aePriority == "ISO") {
            input.manualIso
        } else {
            0
        }
        val durationSec = input.maxDurationSeconds.coerceAtLeast(1)
        return listOf(
            width,
            fps,
            effectiveBitrate,
            audioBitrate,
            input.videoBitrateMode,
            effectiveQpMax,
            sharpening,
            input.noiseReduction,
            input.edgeEnhancement,
            if (input.holdFpsInLowLight) 1 else 0,
            input.iFrameIntervalSeconds,
            effectiveManualIso,
            durationSec,
        ).joinToString("|")
    }

    internal fun analyze(input: Input): SizeLimitRiskAssessment {
        val durationSec = input.maxDurationSeconds.coerceAtLeast(1)
        if (input.isAutomatic) {
            return SizeLimitRiskAssessment.none(30)
        }

        val width = widthForQuality(input.quality)
        val pixelRate = width.toLong() * width.toLong() * input.fps.coerceAtLeast(1)
        val effectiveBitrate = RoundVideoPreferences.clampBitrate(input.videoBitrate)
        val isCq = input.videoBitrateMode == "CQ"
        val isVbr = input.videoBitrateMode == "VBR"
        val effectiveQpMax = if (isCq || input.sdkInt < 31) 0 else input.videoQpMax.coerceIn(0, 51)
        val noiseOff = input.noiseReduction == "OFF"
        val edgeHigh = input.edgeEnhancement == "HIGH_QUALITY"
        val sharpening = input.glSharpeningPercent.coerceIn(0, 100)
        val doubleSharpening = edgeHigh && sharpening >= 40
        val shortKeyframe = input.iFrameIntervalSeconds <= 1
        val forcedHighIso = input.manualIso >= 1600 &&
            (input.exposureMode == "MANUAL" || input.aePriority == "ISO")

        var level = SizeLimitRiskLevel.NONE
        val reasons = LinkedHashSet<SizeLimitRiskReason>(4)
        val sensitive = LinkedHashSet<SizeLimitSensitiveSetting>(6)

        fun raise(candidate: SizeLimitRiskLevel, reason: SizeLimitRiskReason) {
            if (candidate.ordinal > level.ordinal) {
                level = candidate
            }
            reasons.add(reason)
        }

        // 1. CQ mode completely disables target bitrate control.
        if (isCq) {
            val cqLevel = if (durationSec >= 15 || pixelRate >= MEDIUM_HIGH_PIXEL_RATE || sharpening >= 30) {
                SizeLimitRiskLevel.HIGH
            } else {
                SizeLimitRiskLevel.MODERATE
            }
            raise(cqLevel, SizeLimitRiskReason.CQ_IGNORES_BITRATE)
            sensitive.add(SizeLimitSensitiveSetting.BITRATE_MODE)
            if (sharpening >= 30) sensitive.add(SizeLimitSensitiveSetting.GL_SHARPENING)
            if (noiseOff) sensitive.add(SizeLimitSensitiveSetting.NOISE_REDUCTION)
            if (input.fps >= 60) sensitive.add(SizeLimitSensitiveSetting.FPS)
            if (width >= 640) sensitive.add(SizeLimitSensitiveSetting.QUALITY)
        }

        // 2. Active QP max overrides KEY_BIT_RATE on Android 12+ hardware encoders whenever
        // scene complexity/noise demands a higher QP than the configured cap.
        if (effectiveQpMax > 0) {
            val hasStrongSharpening = sharpening >= 50
            val hasMediumSharpening = sharpening >= 30
            val hasHighFrequencyCombo = (hasMediumSharpening && noiseOff) || doubleSharpening || hasStrongSharpening
            var qpTriggered = false

            when {
                effectiveQpMax <= 36 -> {
                    if (pixelRate >= HIGH_PIXEL_RATE && durationSec >= 15) {
                        raise(SizeLimitRiskLevel.HIGH, SizeLimitRiskReason.QP_MAX_STRICT_HIGH_LOAD)
                        if (hasHighFrequencyCombo || noiseOff) {
                            raise(SizeLimitRiskLevel.HIGH, SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS)
                        }
                        qpTriggered = true
                    } else if (pixelRate >= HIGH_PIXEL_RATE && durationSec >= 10 && hasStrongSharpening && noiseOff) {
                        raise(SizeLimitRiskLevel.HIGH, SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS)
                        qpTriggered = true
                    } else if (pixelRate >= MEDIUM_HIGH_PIXEL_RATE && durationSec >= 15) {
                        if (hasHighFrequencyCombo || (noiseOff && isVbr && shortKeyframe)) {
                            raise(SizeLimitRiskLevel.HIGH, SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS)
                            qpTriggered = true
                        } else if (noiseOff || sharpening >= 20 || (isVbr && input.fps >= 60)) {
                            raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.QP_MAX_STRICT_HIGH_LOAD)
                            qpTriggered = true
                        }
                    } else if (durationSec >= 20 && hasStrongSharpening && noiseOff) {
                        raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS)
                        qpTriggered = true
                    }
                }

                effectiveQpMax <= 40 -> {
                    if (pixelRate >= HIGH_PIXEL_RATE && durationSec >= 15) {
                        if (hasHighFrequencyCombo) {
                            raise(SizeLimitRiskLevel.HIGH, SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS)
                            qpTriggered = true
                        } else if (
                            hasMediumSharpening ||
                            (noiseOff && (isVbr || forcedHighIso || (input.holdFpsInLowLight && shortKeyframe)))
                        ) {
                            raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS)
                            qpTriggered = true
                        }
                    } else if (pixelRate >= MEDIUM_HIGH_PIXEL_RATE && durationSec >= 20 && hasStrongSharpening && noiseOff) {
                        raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS)
                        qpTriggered = true
                    }
                }

                effectiveQpMax <= 44 -> {
                    if (
                        pixelRate >= HIGH_PIXEL_RATE &&
                        durationSec >= 20 &&
                        hasStrongSharpening &&
                        noiseOff &&
                        (isVbr || shortKeyframe || doubleSharpening)
                    ) {
                        raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS)
                        qpTriggered = true
                    }
                }
            }

            if (qpTriggered) {
                sensitive.add(SizeLimitSensitiveSetting.VIDEO_QP_MAX)
                if (sharpening >= 20) sensitive.add(SizeLimitSensitiveSetting.GL_SHARPENING)
                if (noiseOff) sensitive.add(SizeLimitSensitiveSetting.NOISE_REDUCTION)
                if (doubleSharpening) sensitive.add(SizeLimitSensitiveSetting.EDGE_ENHANCEMENT)
                if (input.fps >= 60) sensitive.add(SizeLimitSensitiveSetting.FPS)
                if (width >= 640) sensitive.add(SizeLimitSensitiveSetting.QUALITY)
                if (shortKeyframe && isVbr) sensitive.add(SizeLimitSensitiveSetting.I_FRAME_INTERVAL)
            }
        }

        // 3. Even with QP max = Auto, VBR at 2 Mbps can overshoot 12 MB on heavily sharpened
        // un-denoised / double-sharpened high-FPS video.
        if (isVbr && effectiveQpMax == 0 && effectiveBitrate >= RoundVideoPreferences.MAX_BITRATE && durationSec >= 20) {
            val vbrTriggered = when {
                sharpening >= 70 && (noiseOff || doubleSharpening) && pixelRate >= MEDIUM_HIGH_PIXEL_RATE -> {
                    raise(SizeLimitRiskLevel.HIGH, SizeLimitRiskReason.VBR_STRONG_SHARPENING_NOISE)
                    true
                }
                sharpening >= 50 && (noiseOff || doubleSharpening) && pixelRate >= MEDIUM_HIGH_PIXEL_RATE -> {
                    raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.VBR_STRONG_SHARPENING_NOISE)
                    true
                }
                sharpening >= 40 && noiseOff && edgeHigh && pixelRate >= HIGH_PIXEL_RATE && shortKeyframe -> {
                    raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.VBR_STRONG_SHARPENING_NOISE)
                    true
                }
                sharpening >= 70 && pixelRate >= HIGH_PIXEL_RATE -> {
                    raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.VBR_STRONG_SHARPENING_NOISE)
                    true
                }
                else -> false
            }
            if (vbrTriggered) {
                sensitive.add(SizeLimitSensitiveSetting.GL_SHARPENING)
                if (noiseOff) sensitive.add(SizeLimitSensitiveSetting.NOISE_REDUCTION)
                if (doubleSharpening) sensitive.add(SizeLimitSensitiveSetting.EDGE_ENHANCEMENT)
                sensitive.add(SizeLimitSensitiveSetting.VIDEO_BITRATE)
                if (shortKeyframe) sensitive.add(SizeLimitSensitiveSetting.I_FRAME_INTERVAL)
            }
        }

        // 4. Forced high ISO (>= 1600) with Noise Reduction OFF guarantees heavy grain on every frame.
        if (forcedHighIso && noiseOff && durationSec >= 20) {
            var isoTriggered = false
            if (effectiveQpMax in 1..40 && pixelRate >= MEDIUM_HIGH_PIXEL_RATE) {
                val isoLevel = if (effectiveQpMax <= 36 || sharpening >= 30) {
                    SizeLimitRiskLevel.HIGH
                } else {
                    SizeLimitRiskLevel.MODERATE
                }
                raise(isoLevel, SizeLimitRiskReason.HIGH_ISO_WITHOUT_DENOISE)
                isoTriggered = true
            } else if (
                isVbr &&
                effectiveBitrate >= RoundVideoPreferences.MAX_BITRATE &&
                (sharpening >= 30 || (pixelRate >= HIGH_PIXEL_RATE && shortKeyframe))
            ) {
                raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.HIGH_ISO_WITHOUT_DENOISE)
                isoTriggered = true
            }
            if (isoTriggered) {
                sensitive.add(SizeLimitSensitiveSetting.MANUAL_ISO)
                sensitive.add(SizeLimitSensitiveSetting.NOISE_REDUCTION)
                if (effectiveQpMax > 0) sensitive.add(SizeLimitSensitiveSetting.VIDEO_QP_MAX)
                if (sharpening >= 30) sensitive.add(SizeLimitSensitiveSetting.GL_SHARPENING)
            }
        }

        // 5. Tight long-duration budgets (45s at 1.5 Mbps or 60s at 1.0 Mbps) in VBR leave
        // minimal VBR overshoot headroom before 12 MB when paired with sharpening, noise, or 192k audio.
        if (isVbr && effectiveQpMax == 0 && durationSec > 30) {
            val nominalBits = (effectiveBitrate.toLong() + input.audioBitrate.coerceAtLeast(0).toLong()) * durationSec
            if (nominalBits > 0L) {
                val headroomRatio = SAFE_PAYLOAD_BITS / nominalBits.toDouble()
                val riskyLongEntropy = (sharpening >= 40 && (noiseOff || edgeHigh)) ||
                    (noiseOff && pixelRate >= HIGH_PIXEL_RATE && shortKeyframe && input.audioBitrate >= 192_000)
                if (headroomRatio < 1.28 && riskyLongEntropy) {
                    raise(SizeLimitRiskLevel.MODERATE, SizeLimitRiskReason.TIGHT_LONG_DURATION_BUDGET)
                    sensitive.add(SizeLimitSensitiveSetting.MAX_DURATION)
                    if (sharpening >= 40) sensitive.add(SizeLimitSensitiveSetting.GL_SHARPENING)
                    if (noiseOff) sensitive.add(SizeLimitSensitiveSetting.NOISE_REDUCTION)
                    if (input.audioBitrate >= 192_000) sensitive.add(SizeLimitSensitiveSetting.AUDIO_BITRATE)
                    if (shortKeyframe) sensitive.add(SizeLimitSensitiveSetting.I_FRAME_INTERVAL)
                    sensitive.add(SizeLimitSensitiveSetting.VIDEO_BITRATE)
                }
            }
        }

        return SizeLimitRiskAssessment(
            level = level,
            reasons = reasons.toList(),
            sensitiveSettings = sensitive.toList(),
            targetDurationSeconds = durationSec,
        )
    }

    private fun widthForQuality(quality: String): Int = when (quality) {
        "COMPACT" -> 320
        "DEFAULT_TELEGRAM", "TELEGRAM" -> 384
        "MEDIUM", "IPHONE_LIKE" -> 400
        "HIGH" -> 480
        else -> 640
    }
}
