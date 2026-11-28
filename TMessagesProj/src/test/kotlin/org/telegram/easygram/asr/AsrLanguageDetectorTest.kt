/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrLanguageDetectorTest {

    @Test
    fun countScriptsIgnoresUrlsMentionsCommandsDigitsAndCountsRealWords() {
        val text = "Привет мир https://example.com/test @user #tag /start foo_bar file.txt abc123 hello"
        val counts = AsrLanguageDetector.countScripts(text)
        // "Привет" (6) + "мир" (3) = 9 Cyrillic; "hello" (5) = 5 Latin
        assertArrayEquals(intArrayOf(9, 5), counts)
    }

    @Test
    fun resolveImmediateLangHandlesForcedVoiceLidSlavicAndModes() {
        assertEquals(
            AsrLanguageDetector.LangDecision(EasygramAsrModels.LANG_EN, true),
            AsrLanguageDetector.resolveImmediateLang(EasygramAsrModels.LANG_EN, EasygramAsrModels.LANG_RU, EasygramAsrSettings.LANG_RU),
        )
        assertEquals(
            AsrLanguageDetector.LangDecision(EasygramAsrModels.LANG_RU, true),
            AsrLanguageDetector.resolveImmediateLang(null, EasygramAsrModels.LANG_RU, EasygramAsrSettings.LANG_AUTO),
        )
        assertEquals(
            AsrLanguageDetector.LangDecision(EasygramAsrModels.LANG_RU, false),
            AsrLanguageDetector.resolveImmediateLang(null, "uk", EasygramAsrSettings.LANG_AUTO),
        )
        // Non-Slavic third language falls through to chat/mode
        assertNull(AsrLanguageDetector.resolveImmediateLang(null, "de", EasygramAsrSettings.LANG_AUTO))
        assertEquals(
            AsrLanguageDetector.LangDecision(EasygramAsrModels.LANG_EN, true),
            AsrLanguageDetector.resolveImmediateLang(null, "de", EasygramAsrSettings.LANG_EN),
        )
    }

    @Test
    fun decideFromScriptsEnforcesThresholdsAsymmetricRatiosAndSavedMessages() {
        // Below 40 letters -> falls back to UI lang, not confident
        val sparse = AsrLanguageDetector.decideFromScripts(20, 5, EasygramAsrModels.LANG_EN, false)
        assertEquals(EasygramAsrModels.LANG_EN, sparse.lang)
        assertFalse(sparse.confident)

        // Matching UI lang needs 2x majority for confidence
        val ruUiRuChat = AsrLanguageDetector.decideFromScripts(40, 20, EasygramAsrModels.LANG_RU, false)
        assertEquals(EasygramAsrModels.LANG_RU, ruUiRuChat.lang)
        assertTrue(ruUiRuChat.confident)

        // Going against UI lang needs 4x majority for confidence
        val ruUiEnChat3x = AsrLanguageDetector.decideFromScripts(15, 45, EasygramAsrModels.LANG_RU, false)
        assertEquals(EasygramAsrModels.LANG_EN, ruUiEnChat3x.lang)
        assertFalse(ruUiEnChat3x.confident)

        val ruUiEnChat4x = AsrLanguageDetector.decideFromScripts(15, 60, EasygramAsrModels.LANG_RU, false)
        assertEquals(EasygramAsrModels.LANG_EN, ruUiEnChat4x.lang)
        assertTrue(ruUiEnChat4x.confident)

        // Saved Messages is never confident
        val saved = AsrLanguageDetector.decideFromScripts(0, 100, EasygramAsrModels.LANG_EN, true)
        assertEquals(EasygramAsrModels.LANG_EN, saved.lang)
        assertFalse(saved.confident)
    }

    @Test
    fun dialogCacheRespectsTenMinuteTtlAndUiLangMapping() {
        AsrLanguageDetector.clearCacheForTests()
        val decision = AsrLanguageDetector.LangDecision(EasygramAsrModels.LANG_RU, true)
        AsrLanguageDetector.putCachedLang(42L, decision, 1_000L)
        assertEquals(decision, AsrLanguageDetector.getCachedLang(42L, 1_000L + 599_999L))
        assertNull(AsrLanguageDetector.getCachedLang(42L, 1_000L + 600_000L))

        assertEquals(EasygramAsrModels.LANG_RU, AsrLanguageDetector.uiLanguageToAsrLang("ru"))
        assertEquals(EasygramAsrModels.LANG_RU, AsrLanguageDetector.uiLanguageToAsrLang("uk"))
        assertEquals(EasygramAsrModels.LANG_EN, AsrLanguageDetector.uiLanguageToAsrLang("en"))
        assertEquals(EasygramAsrModels.LANG_EN, AsrLanguageDetector.uiLanguageToAsrLang(null))
    }
}
