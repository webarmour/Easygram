/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.telegram.messenger.LocaleController
import org.telegram.ui.Dictation.DictationAsr
import org.telegram.ui.Dictation.DictationLanguages
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Easygram policy and audio-preparation helpers for Telegram's on-device `DictationAsr` (`tinyasr`)
 * voice/round-video transcription:
 *
 * - Respects the user's explicitly selected Telegram model and Easygram's language mode
 *   (`Auto` / `Russian` / `English`), keeping language detection strictly within the chosen model.
 * - For short voice messages (<= [SHORT_AUDIO_MULTI_LANG_MS]) on a pinned multi-language model,
 *   skips Whisper-tiny LID (`tinylid`) and passes the model's languages directly to `tinyasr`,
 *   which scores each language with the full Zipformer2 model instead of locking onto a noisy short-clip
 *   LID guess.
 * - Uses speech-duration-aware confidence thresholds (`minConfidence`) so short clips never lock onto
 *   a single wrong language at 0.60 confidence.
 * - Prepends [LEAD_SILENCE_MS] of leading silence (and gently normalizes very quiet speech) for
 *   short/medium files so Silero VAD and Zipformer2's left acoustic context do not clip speech that
 *   begins immediately at t = 0.
 */
object EasygramTelegramAsrHelper {

    const val SAMPLE_RATE = 16_000
    const val SHORT_AUDIO_MULTI_LANG_MS = 5_000
    const val MAX_MULTI_LANG_FOR_SHORT_DIRECT = 4

    /** 320 ms = 5120 samples = 10 Silero VAD chunks (512) = 8 tinyasr frames (640). */
    const val LEAD_SILENCE_MS = 320
    const val LEAD_SILENCE_SAMPLES = LEAD_SILENCE_MS * (SAMPLE_RATE / 1000)

    /** Cap padding/normalization copy to <= 60 s (~3.8 MB) to avoid OOM on very long voice messages. */
    const val LEAD_PAD_MAX_SAMPLES = 60 * SAMPLE_RATE

    /** Gentle gain boost range for quietly spoken voice messages (never amplifies near-silence). */
    const val QUIET_PEAK_MIN = 0.008f
    const val QUIET_PEAK_MAX = 0.25f
    const val QUIET_TARGET_PEAK = 0.50f
    const val QUIET_MAX_GAIN = 6.0f

    class PreparedPcm(
        @JvmField val samples: FloatArray,
        @JvmField val leadPadMs: Int,
    )

    /**
     * Resolves the Telegram ASR route for a voice/round-video message, honoring Easygram's selected
     * Telegram model and language setting.
     */
    @JvmStatic
    fun resolveTelegramVoiceRoute(dialogId: Long): DictationAsr.Route? {
        val chatCandidates = DictationLanguages.collectForFile(dialogId)
        val selectedName = EasygramAsrSettings.getSelectedTelegramModelName()
        if (!selectedName.isNullOrEmpty()) {
            val model = DictationAsr.findModelByName(selectedName)
            if (model != null) {
                return resolveTelegramModelRoute(model, chatCandidates)
            }
        }
        return DictationAsr.route(chatCandidates)
    }

    /**
     * Resolves a pinned Telegram ASR route for an explicit [model], honoring Easygram's language
     * setting (`Auto` / `Russian` / `English`) and ordering languages by [candidates] -> app locale
     * -> model languages.
     */
    @JvmStatic
    fun resolveTelegramModelRoute(
        model: DictationAsr.Model?,
        candidates: List<String>?,
    ): DictationAsr.Route? {
        if (model == null) {
            return null
        }
        val explicitLang = resolveExplicitLangCode(EasygramAsrSettings.getLangMode())
        if (explicitLang != null && model.has(explicitLang)) {
            return DictationAsr.routeForPinnedModel(model, explicitLang, candidates, true)
        }
        val appLang = try {
            LocaleController.getInstance().currentLocale?.language
        } catch (_: Throwable) {
            null
        }
        val orderedLangs = buildOrderedModelLangs(model.langs, candidates, appLang)
        return DictationAsr.routeForPinnedModel(
            model,
            orderedLangs,
            candidates,
            model.langs.size <= 1,
        )
    }

    @JvmStatic
    fun resolveExplicitLangCode(langMode: Int): String? = when (langMode) {
        EasygramAsrSettings.LANG_RU -> EasygramAsrModels.LANG_RU
        EasygramAsrSettings.LANG_EN -> EasygramAsrModels.LANG_EN
        else -> null
    }

    /**
     * Orders [modelLangs] with matching [chatCandidates] first, then [appLang], then the model's
     * remaining languages, comma-separated without duplicates.
     */
    @JvmStatic
    fun buildOrderedModelLangs(
        modelLangs: Array<String>?,
        chatCandidates: List<String>?,
        appLang: String?,
    ): String {
        if (modelLangs.isNullOrEmpty()) {
            return ""
        }
        val ordered = ArrayList<String>(modelLangs.size)
        fun tryAdd(tag: String?) {
            if (tag.isNullOrEmpty()) {
                return
            }
            val base = normalizeBaseLang(tag)
            if (base.isEmpty() || ordered.contains(base)) {
                return
            }
            if (modelLangs.any { it == base }) {
                ordered.add(base)
            }
        }
        if (chatCandidates != null) {
            for (c in chatCandidates) {
                tryAdd(c)
            }
        }
        tryAdd(appLang)
        for (l in modelLangs) {
            if (!ordered.contains(l)) {
                ordered.add(l)
            }
        }
        return ordered.joinToString(",")
    }

    /**
     * Returns true when a pinned model should skip `tinylid` and let `tinyasr` decode directly across
     * the model's languages (single-language models or short voice messages <= 5 s).
     */
    @JvmStatic
    fun shouldSkipLidForShortPinned(sampleCount: Int, modelLangCount: Int): Boolean {
        if (modelLangCount <= 1) {
            return true
        }
        val shortLimitSamples = SHORT_AUDIO_MULTI_LANG_MS * (SAMPLE_RATE / 1000)
        return sampleCount <= shortLimitSamples && modelLangCount <= MAX_MULTI_LANG_FOR_SHORT_DIRECT
    }

    /**
     * Minimum `tinylid` probability required to lock a file transcription to a single language,
     * scaling with the amount of detected speech (short clips require much higher confidence).
     */
    @JvmStatic
    fun effectiveMinConfidence(speechMs: Int): Float = when {
        speechMs < 1_000 -> 2.0f // never trust single-language LID under 1 s of speech
        speechMs < 2_000 -> 0.85f
        speechMs < 5_000 -> 0.75f
        else -> 0.60f
    }

    /**
     * Selects the language code(s) to pass to `tinyasr` for a user-pinned model given restricted
     * `tinylid` probabilities. Never leaves [modelLangs] and falls back cleanly to [fallbackLangs]
     * whenever LID is absent, uncertain, or predicts an out-of-model language.
     */
    @JvmStatic
    fun selectPinnedRouteLangs(
        modelLangs: Array<String>?,
        fallbackLangs: String,
        lidLangs: Array<String>?,
        probs: FloatArray?,
        speechMs: Int,
    ): String {
        if (modelLangs.isNullOrEmpty()) {
            return fallbackLangs
        }
        if (modelLangs.size == 1) {
            return modelLangs[0]
        }
        if (lidLangs == null || probs == null || lidLangs.size != probs.size || probs.isEmpty()) {
            return fallbackLangs
        }

        var topIdx = 0
        for (i in 1 until probs.size) {
            if (probs[i] > probs[topIdx]) {
                topIdx = i
            }
        }
        val topLang = lidLangs[topIdx]
        val topProb = probs[topIdx]
        val minP = effectiveMinConfidence(speechMs)
        if (topProb >= minP && modelLangs.any { it == topLang }) {
            return topLang
        }

        val indices = probs.indices
            .filter { probs[it] >= 0.10f && modelLangs.any { ml -> ml == lidLangs[it] } }
            .sortedByDescending { probs[it] }

        if (indices.isEmpty()) {
            return fallbackLangs
        }

        val chosen = ArrayList<String>(modelLangs.size)
        for (idx in indices) {
            val lang = lidLangs[idx]
            if (!chosen.contains(lang)) {
                chosen.add(lang)
            }
        }

        val fallbackList = fallbackLangs.split(',').filter { it.isNotEmpty() && modelLangs.any { ml -> ml == it } }
        if (speechMs < 2_000 || topProb < 0.50f) {
            for (fb in fallbackList) {
                if (!chosen.contains(fb)) {
                    chosen.add(fb)
                }
            }
        } else if (fallbackList.isNotEmpty()) {
            val first = fallbackList[0]
            if (!chosen.contains(first)) {
                chosen.add(first)
            }
        }

        return if (chosen.isEmpty()) fallbackLangs else chosen.joinToString(",")
    }

    /**
     * Prepends [LEAD_SILENCE_MS] of zero silence (and applies gentle gain normalization for quietly
     * spoken recordings) on short/medium audio clips (<= 60 s) so Silero VAD warms up cleanly and
     * Zipformer2 receives left acoustic context when speech starts immediately at t = 0.
     */
    @JvmStatic
    fun preparePcmForFileAsr(pcm: FloatArray?): PreparedPcm {
        if (pcm == null || pcm.isEmpty() || pcm.size > LEAD_PAD_MAX_SAMPLES) {
            return PreparedPcm(pcm ?: FloatArray(0), 0)
        }
        var peak = 0f
        for (i in pcm.indices) {
            val v = abs(pcm[i])
            if (v > peak) {
                peak = v
            }
        }
        val gain = if (peak >= QUIET_PEAK_MIN && peak < QUIET_PEAK_MAX) {
            min(QUIET_MAX_GAIN, QUIET_TARGET_PEAK / peak)
        } else {
            1f
        }
        return try {
            val out = FloatArray(LEAD_SILENCE_SAMPLES + pcm.size)
            if (gain == 1f) {
                System.arraycopy(pcm, 0, out, LEAD_SILENCE_SAMPLES, pcm.size)
            } else {
                for (i in pcm.indices) {
                    out[LEAD_SILENCE_SAMPLES + i] = max(-1f, min(1f, pcm[i] * gain))
                }
            }
            PreparedPcm(out, LEAD_SILENCE_MS)
        } catch (_: OutOfMemoryError) {
            PreparedPcm(pcm, 0)
        }
    }

    private fun normalizeBaseLang(tag: String): String {
        val cleaned = tag.trim().replace('_', '-')
        if (cleaned.isEmpty()) {
            return ""
        }
        val lang = Locale.forLanguageTag(cleaned).language
        return if (lang.isNullOrEmpty() || lang == "und") "" else lang.lowercase(Locale.ROOT)
    }
}
