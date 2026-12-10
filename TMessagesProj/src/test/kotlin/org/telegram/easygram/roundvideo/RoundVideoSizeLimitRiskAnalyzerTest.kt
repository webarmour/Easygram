/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.easygram.roundvideo.ui.RoundVideoSettingsFormatter
import org.telegram.easygram.roundvideo.ui.RoundVideoStringResolver

class RoundVideoSizeLimitRiskAnalyzerTest {

    private fun defaultManualInput(
        isAutomatic: Boolean = false,
        quality: String = RoundVideoPreferences.DEFAULT_QUALITY,
        fps: Int = RoundVideoPreferences.DEFAULT_FPS,
        videoBitrate: Int = RoundVideoPreferences.DEFAULT_BITRATE,
        audioBitrate: Int = RoundVideoPreferences.DEFAULT_AUDIO_BITRATE,
        videoBitrateMode: String = RoundVideoPreferences.DEFAULT_VIDEO_BITRATE_MODE.name,
        videoQpMax: Int = RoundVideoPreferences.DEFAULT_VIDEO_QP_MAX,
        glSharpeningPercent: Int = RoundVideoPreferences.DEFAULT_GL_SHARPENING,
        noiseReduction: String = RoundVideoPreferences.DEFAULT_NOISE.name,
        edgeEnhancement: String = RoundVideoPreferences.DEFAULT_EDGE.name,
        holdFpsInLowLight: Boolean = RoundVideoPreferences.DEFAULT_HOLD_FPS,
        iFrameIntervalSeconds: Int = RoundVideoPreferences.DEFAULT_I_FRAME_INTERVAL,
        exposureMode: String = "AUTO",
        aePriority: String = RoundVideoPreferences.DEFAULT_AE_PRIORITY.name,
        manualIso: Int = 400,
        maxDurationSeconds: Int = 30,
        sdkInt: Int = 35,
    ) = RoundVideoSizeLimitRiskAnalyzer.Input(
        isAutomatic = isAutomatic,
        quality = quality,
        fps = fps,
        videoBitrate = videoBitrate,
        audioBitrate = audioBitrate,
        videoBitrateMode = videoBitrateMode,
        videoQpMax = videoQpMax,
        glSharpeningPercent = glSharpeningPercent,
        noiseReduction = noiseReduction,
        edgeEnhancement = edgeEnhancement,
        holdFpsInLowLight = holdFpsInLowLight,
        iFrameIntervalSeconds = iFrameIntervalSeconds,
        exposureMode = exposureMode,
        aePriority = aePriority,
        manualIso = manualIso,
        maxDurationSeconds = maxDurationSeconds,
        sdkInt = sdkInt,
    )

    @Test
    fun automaticMode_hasNoRisk() {
        val result = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                isAutomatic = true,
                videoBitrateMode = "CQ",
                videoQpMax = 36,
                glSharpeningPercent = 100,
            ),
        )
        assertEquals(SizeLimitRiskLevel.NONE, result.level)
        assertFalse(result.hasWarning)
        assertTrue(result.reasons.isEmpty())
    }

    @Test
    fun easygramManualDefaults_haveNoRisk() {
        val result = RoundVideoSizeLimitRiskAnalyzer.analyze(defaultManualInput())
        assertEquals(SizeLimitRiskLevel.NONE, result.level)
        assertFalse(result.hasWarning)
    }

    @Test
    fun mildDaylightSharpeningWithoutQpMax_hasNoRisk() {
        val result = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(glSharpeningPercent = 30),
        )
        assertEquals(SizeLimitRiskLevel.NONE, result.level)
    }

    @Test
    fun cqMode_alwaysTriggersWarning() {
        val high = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(videoBitrateMode = "CQ", maxDurationSeconds = 30),
        )
        assertEquals(SizeLimitRiskLevel.HIGH, high.level)
        assertTrue(SizeLimitRiskReason.CQ_IGNORES_BITRATE in high.reasons)

        val shortLowRes = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                quality = "COMPACT",
                fps = 30,
                videoBitrateMode = "CQ",
                maxDurationSeconds = 10,
            ),
        )
        assertEquals(SizeLimitRiskLevel.MODERATE, shortLowRes.level)
        assertTrue(SizeLimitRiskReason.CQ_IGNORES_BITRATE in shortLowRes.reasons)
    }

    @Test
    fun qpMax36At640x60_triggersHighRiskEvenWithZeroSharpeningAndCbr() {
        val vbr = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(videoQpMax = 36, glSharpeningPercent = 0),
        )
        assertEquals(SizeLimitRiskLevel.HIGH, vbr.level)
        assertTrue(SizeLimitRiskReason.QP_MAX_STRICT_HIGH_LOAD in vbr.reasons)

        val cbr = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(videoBitrateMode = "CBR", videoQpMax = 36, noiseReduction = "FAST"),
        )
        assertEquals(SizeLimitRiskLevel.HIGH, cbr.level)
        assertTrue(SizeLimitRiskReason.QP_MAX_STRICT_HIGH_LOAD in cbr.reasons)
    }

    @Test
    fun qpMax36WithGlSharpening50AndNoiseOff_triggersHighRiskEvenAt10Seconds() {
        val result = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoQpMax = 36,
                glSharpeningPercent = 50,
                noiseReduction = "OFF",
                maxDurationSeconds = 10,
            ),
        )
        assertEquals(SizeLimitRiskLevel.HIGH, result.level)
        assertTrue(SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS in result.reasons)
    }

    @Test
    fun qpMax36At640x30WithDenoiseAndNoSharpening_isSafe() {
        val result = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                quality = "MAX",
                fps = 30,
                videoQpMax = 36,
                glSharpeningPercent = 0,
                noiseReduction = "FAST",
            ),
        )
        assertEquals(SizeLimitRiskLevel.NONE, result.level)
    }

    @Test
    fun qpMax40At640x60_warnsWithNoiseOffOrSharpening_butSafeWhenDenoised() {
        val noisyDefault = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(videoQpMax = 40, glSharpeningPercent = 0, noiseReduction = "OFF"),
        )
        assertEquals(SizeLimitRiskLevel.MODERATE, noisyDefault.level)
        assertTrue(SizeLimitRiskReason.QP_MAX_WITH_ENTROPY_AMPLIFIERS in noisyDefault.reasons)

        val sharpened = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(videoQpMax = 40, glSharpeningPercent = 30, noiseReduction = "OFF"),
        )
        assertEquals(SizeLimitRiskLevel.HIGH, sharpened.level)

        val clean = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoQpMax = 40,
                glSharpeningPercent = 0,
                noiseReduction = "FAST",
                iFrameIntervalSeconds = 2,
            ),
        )
        assertEquals(SizeLimitRiskLevel.NONE, clean.level)
    }

    @Test
    fun qpMax44_warnsOnlyOnExtremeSharpenedNoiseAt640x60() {
        val extreme = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoQpMax = 44,
                glSharpeningPercent = 50,
                noiseReduction = "OFF",
            ),
        )
        assertEquals(SizeLimitRiskLevel.MODERATE, extreme.level)

        val calm = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoQpMax = 44,
                glSharpeningPercent = 20,
                noiseReduction = "OFF",
            ),
        )
        assertEquals(SizeLimitRiskLevel.NONE, calm.level)
    }

    @Test
    fun qpMaxIgnoredBelowApi31() {
        val result = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(videoQpMax = 36, sdkInt = 30),
        )
        assertEquals(SizeLimitRiskLevel.NONE, result.level)
    }

    @Test
    fun vbr2MbpsWithStrongGlSharpeningAndNoiseOff_warnsWithoutQpMax_whileCbrIsSafe() {
        val vbr50 = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoBitrateMode = "VBR",
                videoQpMax = 0,
                glSharpeningPercent = 50,
                noiseReduction = "OFF",
            ),
        )
        assertEquals(SizeLimitRiskLevel.MODERATE, vbr50.level)
        assertTrue(SizeLimitRiskReason.VBR_STRONG_SHARPENING_NOISE in vbr50.reasons)

        val vbr70 = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoBitrateMode = "VBR",
                videoQpMax = 0,
                glSharpeningPercent = 70,
                noiseReduction = "OFF",
            ),
        )
        assertEquals(SizeLimitRiskLevel.HIGH, vbr70.level)

        val cbr70 = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoBitrateMode = "CBR",
                videoQpMax = 0,
                glSharpeningPercent = 70,
                noiseReduction = "OFF",
            ),
        )
        assertEquals(SizeLimitRiskLevel.NONE, cbr70.level)
    }

    @Test
    fun highManualIsoWithoutDenoise_warnsInVbr2MbpsOrQpMax() {
        val vbrHighIso = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                exposureMode = "MANUAL",
                manualIso = 3200,
                noiseReduction = "OFF",
                iFrameIntervalSeconds = 1,
            ),
        )
        assertEquals(SizeLimitRiskLevel.MODERATE, vbrHighIso.level)
        assertTrue(SizeLimitRiskReason.HIGH_ISO_WITHOUT_DENOISE in vbrHighIso.reasons)

        val isoWithDenoise = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                exposureMode = "MANUAL",
                manualIso = 3200,
                noiseReduction = "FAST",
            ),
        )
        assertEquals(SizeLimitRiskLevel.NONE, isoWithDenoise.level)
    }

    @Test
    fun tightLongDuration45sAnd60sInVbr_warnsWithSharpeningOr192kAudioNoise() {
        val vbr45Sharpened = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoBitrate = 1_500_000,
                audioBitrate = 192_000,
                maxDurationSeconds = 45,
                glSharpeningPercent = 40,
                noiseReduction = "OFF",
            ),
        )
        assertEquals(SizeLimitRiskLevel.MODERATE, vbr45Sharpened.level)
        assertTrue(SizeLimitRiskReason.TIGHT_LONG_DURATION_BUDGET in vbr45Sharpened.reasons)

        val cbr45Sharpened = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoBitrateMode = "CBR",
                videoBitrate = 1_500_000,
                audioBitrate = 192_000,
                maxDurationSeconds = 45,
                glSharpeningPercent = 40,
                noiseReduction = "OFF",
            ),
        )
        assertEquals(SizeLimitRiskLevel.NONE, cbr45Sharpened.level)
    }

    @Test
    fun short5sDuration_suppressesNonCqWarnings() {
        val result = RoundVideoSizeLimitRiskAnalyzer.analyze(
            defaultManualInput(
                videoQpMax = 36,
                glSharpeningPercent = 50,
                noiseReduction = "OFF",
                maxDurationSeconds = 5,
            ),
        )
        assertEquals(SizeLimitRiskLevel.NONE, result.level)
    }

    @Test
    fun shouldNotifyOnChange_triggersOnEntryEscalationAndNewReasonOnly() {
        val none = SizeLimitRiskAssessment.none(30)
        val modVbr = SizeLimitRiskAssessment(
            SizeLimitRiskLevel.MODERATE,
            listOf(SizeLimitRiskReason.VBR_STRONG_SHARPENING_NOISE),
            30,
        )
        val highVbr = SizeLimitRiskAssessment(
            SizeLimitRiskLevel.HIGH,
            listOf(SizeLimitRiskReason.VBR_STRONG_SHARPENING_NOISE),
            30,
        )
        val highWithIso = SizeLimitRiskAssessment(
            SizeLimitRiskLevel.HIGH,
            listOf(SizeLimitRiskReason.VBR_STRONG_SHARPENING_NOISE, SizeLimitRiskReason.HIGH_ISO_WITHOUT_DENOISE),
            30,
        )

        assertTrue(RoundVideoSizeLimitRiskAnalyzer.shouldNotifyOnChange(none, modVbr))
        assertTrue(RoundVideoSizeLimitRiskAnalyzer.shouldNotifyOnChange(modVbr, highVbr))
        assertTrue(RoundVideoSizeLimitRiskAnalyzer.shouldNotifyOnChange(highVbr, highWithIso))
        assertFalse(RoundVideoSizeLimitRiskAnalyzer.shouldNotifyOnChange(highVbr, highVbr))
        assertFalse(RoundVideoSizeLimitRiskAnalyzer.shouldNotifyOnChange(highVbr, modVbr))
        assertFalse(RoundVideoSizeLimitRiskAnalyzer.shouldNotifyOnChange(modVbr, none))
    }

    @Test
    fun formatterProducesTitleBodyAndBulletinForAllReasons() {
        val resolver = object : RoundVideoStringResolver {
            override fun getString(resId: Int): String = "str:$resId"
            override fun formatString(resId: Int, vararg args: Any): String =
                "fmt:$resId:${args.joinToString(",")}"
        }
        for (reason in SizeLimitRiskReason.values()) {
            val assessment = SizeLimitRiskAssessment(SizeLimitRiskLevel.HIGH, listOf(reason), 30)
            assertTrue(RoundVideoSettingsFormatter.formatSizeLimitRiskTitle(assessment, resolver).contains("30"))
            val body = RoundVideoSettingsFormatter.formatSizeLimitRiskBody(assessment, resolver)
            assertTrue(body.contains("\n"))
            assertTrue(RoundVideoSettingsFormatter.formatSizeLimitRiskBulletinSubtitle(assessment, resolver).isNotEmpty())
        }
    }
}
