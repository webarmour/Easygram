/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EasygramTelegramAsrHelperTest {

    @Test
    fun resolveExplicitLangCodeMapsSettings() {
        assertEquals(EasygramAsrModels.LANG_RU, EasygramTelegramAsrHelper.resolveExplicitLangCode(EasygramAsrSettings.LANG_RU))
        assertEquals(EasygramAsrModels.LANG_EN, EasygramTelegramAsrHelper.resolveExplicitLangCode(EasygramAsrSettings.LANG_EN))
        assertNull(EasygramTelegramAsrHelper.resolveExplicitLangCode(EasygramAsrSettings.LANG_AUTO))
    }

    @Test
    fun buildOrderedModelLangsPrioritizesChatThenAppThenModel() {
        val modelLangs = arrayOf("en", "ru", "uk")
        assertEquals(
            "ru,en,uk",
            EasygramTelegramAsrHelper.buildOrderedModelLangs(modelLangs, emptyList(), "ru"),
        )
        assertEquals(
            "uk,ru,en",
            EasygramTelegramAsrHelper.buildOrderedModelLangs(modelLangs, listOf("de", "uk-UA", "ru_RU", "uk"), "en"),
        )
        assertEquals(
            "en,ru,uk",
            EasygramTelegramAsrHelper.buildOrderedModelLangs(modelLangs, null, null),
        )
        assertEquals(
            "",
            EasygramTelegramAsrHelper.buildOrderedModelLangs(emptyArray(), listOf("ru"), "ru"),
        )
    }

    @Test
    fun shouldSkipLidForShortPinnedRespectsDurationAndLangCount() {
        val fiveSeconds = 5 * EasygramTelegramAsrHelper.SAMPLE_RATE
        assertTrue(EasygramTelegramAsrHelper.shouldSkipLidForShortPinned(fiveSeconds * 4, 1))
        assertTrue(EasygramTelegramAsrHelper.shouldSkipLidForShortPinned(fiveSeconds, 3))
        assertTrue(EasygramTelegramAsrHelper.shouldSkipLidForShortPinned(16_000, 4))
        assertFalse(EasygramTelegramAsrHelper.shouldSkipLidForShortPinned(fiveSeconds + 1, 3))
        assertFalse(EasygramTelegramAsrHelper.shouldSkipLidForShortPinned(16_000, 5))
    }

    @Test
    fun effectiveMinConfidenceScalesWithSpeechDuration() {
        assertEquals(2.0f, EasygramTelegramAsrHelper.effectiveMinConfidence(0), 1e-6f)
        assertEquals(2.0f, EasygramTelegramAsrHelper.effectiveMinConfidence(999), 1e-6f)
        assertEquals(0.85f, EasygramTelegramAsrHelper.effectiveMinConfidence(1_000), 1e-6f)
        assertEquals(0.85f, EasygramTelegramAsrHelper.effectiveMinConfidence(1_999), 1e-6f)
        assertEquals(0.75f, EasygramTelegramAsrHelper.effectiveMinConfidence(2_000), 1e-6f)
        assertEquals(0.75f, EasygramTelegramAsrHelper.effectiveMinConfidence(4_999), 1e-6f)
        assertEquals(0.60f, EasygramTelegramAsrHelper.effectiveMinConfidence(5_000), 1e-6f)
    }

    @Test
    fun selectPinnedRouteLangsNeverLocksShortNoisyClipToSingleLang() {
        val modelLangs = arrayOf("en", "ru", "uk")
        val lidLangs = arrayOf("en", "ru", "uk", "other")
        // Short clip (1.5 s) with noisy 0.70 English guess should NOT lock to "en" alone.
        val probs = floatArrayOf(0.70f, 0.25f, 0.05f, 0.0f)
        val result = EasygramTelegramAsrHelper.selectPinnedRouteLangs(
            modelLangs = modelLangs,
            fallbackLangs = "ru,en,uk",
            lidLangs = lidLangs,
            probs = probs,
            speechMs = 1_500,
        )
        assertEquals("en,ru,uk", result)
    }

    @Test
    fun selectPinnedRouteLangsLocksConfidentLongClipToModelLang() {
        val modelLangs = arrayOf("en", "ru", "uk")
        val lidLangs = arrayOf("en", "ru", "uk", "other")
        val probs = floatArrayOf(0.05f, 0.88f, 0.05f, 0.02f)
        val result = EasygramTelegramAsrHelper.selectPinnedRouteLangs(
            modelLangs = modelLangs,
            fallbackLangs = "en,ru,uk",
            lidLangs = lidLangs,
            probs = probs,
            speechMs = 6_000,
        )
        assertEquals("ru", result)
    }

    @Test
    fun selectPinnedRouteLangsStaysInsidePinnedModelWhenOtherOrNull() {
        val modelLangs = arrayOf("en", "ru", "uk")
        val lidLangs = arrayOf("en", "ru", "uk", "other")

        val otherOnly = floatArrayOf(0.03f, 0.04f, 0.02f, 0.91f)
        assertEquals(
            "ru,en,uk",
            EasygramTelegramAsrHelper.selectPinnedRouteLangs(modelLangs, "ru,en,uk", lidLangs, otherOnly, 8_000),
        )
        assertEquals(
            "ru,en,uk",
            EasygramTelegramAsrHelper.selectPinnedRouteLangs(modelLangs, "ru,en,uk", lidLangs, null, 8_000),
        )
        assertEquals(
            "ru",
            EasygramTelegramAsrHelper.selectPinnedRouteLangs(arrayOf("ru"), "ru", lidLangs, otherOnly, 8_000),
        )
    }

    @Test
    fun preparePcmForFileAsrPrependsLeadSilenceAndPreservesNormalAudio() {
        val pcm = floatArrayOf(0.4f, -0.5f, 0.2f)
        val prepared = EasygramTelegramAsrHelper.preparePcmForFileAsr(pcm)
        assertEquals(EasygramTelegramAsrHelper.LEAD_SILENCE_MS, prepared.leadPadMs)
        assertEquals(EasygramTelegramAsrHelper.LEAD_SILENCE_SAMPLES + pcm.size, prepared.samples.size)
        for (i in 0 until EasygramTelegramAsrHelper.LEAD_SILENCE_SAMPLES) {
            assertEquals(0f, prepared.samples[i], 0f)
        }
        assertEquals(0.4f, prepared.samples[EasygramTelegramAsrHelper.LEAD_SILENCE_SAMPLES], 1e-6f)
        assertEquals(-0.5f, prepared.samples[EasygramTelegramAsrHelper.LEAD_SILENCE_SAMPLES + 1], 1e-6f)
        assertEquals(0.2f, prepared.samples[EasygramTelegramAsrHelper.LEAD_SILENCE_SAMPLES + 2], 1e-6f)
    }

    @Test
    fun preparePcmForFileAsrNormalizesQuietSpeechWithoutAmplifyingNearSilence() {
        // Moderately quiet speech: peak 0.10 -> boosted to target peak 0.50 (gain 5x)
        val quiet = floatArrayOf(0.10f, -0.05f)
        val preparedQuiet = EasygramTelegramAsrHelper.preparePcmForFileAsr(quiet)
        val offset = EasygramTelegramAsrHelper.LEAD_SILENCE_SAMPLES
        assertEquals(0.50f, preparedQuiet.samples[offset], 1e-5f)
        assertEquals(-0.25f, preparedQuiet.samples[offset + 1], 1e-5f)

        // Very quiet speech: peak 0.02 -> capped at max gain 6x -> 0.12
        val veryQuiet = floatArrayOf(0.02f, -0.02f)
        val preparedVeryQuiet = EasygramTelegramAsrHelper.preparePcmForFileAsr(veryQuiet)
        assertEquals(0.12f, preparedVeryQuiet.samples[offset], 1e-5f)
        assertEquals(-0.12f, preparedVeryQuiet.samples[offset + 1], 1e-5f)

        // Near silence: peak 0.002 (< QUIET_PEAK_MIN) -> left unamplified
        val nearSilence = floatArrayOf(0.002f, -0.001f)
        val preparedSilence = EasygramTelegramAsrHelper.preparePcmForFileAsr(nearSilence)
        assertEquals(0.002f, preparedSilence.samples[offset], 1e-6f)
        assertTrue(abs(preparedSilence.samples[offset + 1] - (-0.001f)) < 1e-6f)
    }

    @Test
    fun preparePcmForFileAsrSkipsPaddingForEmptyOrOver60sAudio() {
        val empty = EasygramTelegramAsrHelper.preparePcmForFileAsr(FloatArray(0))
        assertEquals(0, empty.leadPadMs)
        assertEquals(0, empty.samples.size)

        val tooLong = FloatArray(EasygramTelegramAsrHelper.LEAD_PAD_MAX_SAMPLES + 1)
        val preparedLong = EasygramTelegramAsrHelper.preparePcmForFileAsr(tooLong)
        assertEquals(0, preparedLong.leadPadMs)
        assertSame(tooLong, preparedLong.samples)
    }
}
