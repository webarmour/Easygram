/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.os.SystemClock
import android.text.TextUtils
import org.telegram.SQLite.SQLiteCursor
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Resolves the target speech recognition language for a message using:
 * 1. Explicit override / Whisper voice LID / user language mode,
 * 2. Cached per-dialog script statistics (Cyrillic vs Latin over recent messages),
 * 3. App UI language fallback.
 */
internal object AsrLanguageDetector {

    private const val CACHE_TTL_MS = 10 * 60_000L
    private val WORD_DOT_WORD_REGEX = Regex(".*\\w\\.\\w.*")
    private val DIGIT_REGEX = Regex(".*\\d.*")

    data class LangDecision(
        val lang: String,
        val confident: Boolean,
    )

    private class CachedLang(
        val lang: String,
        val confident: Boolean,
        val time: Long,
    )

    private val dialogLangs = HashMap<Long, CachedLang>()

    /**
     * Letters of real words only: links, mentions, hashtags, e-mails, commands, file names and words with digits
     * are Latin in any language and would make every chat look English.
     */
    fun countScripts(text: String): IntArray {
        var cyrillic = 0
        var latin = 0
        val n = min(text.length, 1000)
        var i = 0
        while (i < n) {
            while (i < n && Character.isWhitespace(text[i])) i++
            val start = i
            while (i < n && !Character.isWhitespace(text[i])) i++
            if (start == i) continue
            val token = text.substring(start, i)
            if (token.contains("://") ||
                token.startsWith("www.") ||
                token.indexOf('@') >= 0 ||
                token.indexOf('#') >= 0 ||
                token.startsWith("/") ||
                token.indexOf('_') >= 0 ||
                WORD_DOT_WORD_REGEX.matches(token) ||
                DIGIT_REGEX.matches(token)
            ) {
                continue
            }
            for (k in 0 until token.length) {
                val c = token[k]
                if (c in '\u0400'..'\u04FF') {
                    cyrillic++
                } else if (c in 'a'..'z' || c in 'A'..'Z') {
                    latin++
                }
            }
        }
        return intArrayOf(cyrillic, latin)
    }

    fun resolveImmediateLang(
        forcedLang: String?,
        voiceLang: String?,
        langMode: Int,
    ): LangDecision? {
        if (forcedLang != null) {
            return LangDecision(forcedLang, true)
        }
        if (EasygramAsrModels.LANG_RU == voiceLang || EasygramAsrModels.LANG_EN == voiceLang) {
            return LangDecision(voiceLang, true) // heard in the message itself: better than any guess from the chat
        }
        if (voiceLang != null) {
            // Ukrainian, Belarusian... are closer to the Russian model; anything else: fall back to the chat
            val slavic = voiceLang == "uk" || voiceLang == "be" || voiceLang == "bg" || voiceLang == "sr" || voiceLang == "kk"
            if (slavic) {
                return LangDecision(EasygramAsrModels.LANG_RU, false)
            }
        }
        if (langMode == EasygramAsrSettings.LANG_RU) {
            return LangDecision(EasygramAsrModels.LANG_RU, true)
        }
        if (langMode == EasygramAsrSettings.LANG_EN) {
            return LangDecision(EasygramAsrModels.LANG_EN, true)
        }
        return null
    }

    fun uiLanguageToAsrLang(uiLanguageCode: String?): String =
        if (uiLanguageCode == "ru" || uiLanguageCode == "uk" || uiLanguageCode == "be" || uiLanguageCode == "kk") {
            EasygramAsrModels.LANG_RU
        } else {
            EasygramAsrModels.LANG_EN
        }

    fun decideFromScripts(
        cyrillic: Int,
        latin: Int,
        uiLang: String,
        isSavedMessages: Boolean,
    ): LangDecision {
        val lang: String
        var confident: Boolean
        if (cyrillic + latin < 40) {
            lang = uiLang
            confident = false
        } else {
            lang = if (cyrillic >= latin) EasygramAsrModels.LANG_RU else EasygramAsrModels.LANG_EN
            // going against the app language needs a clearer majority
            val ratio = if (lang == uiLang) 2 else 4
            confident = max(cyrillic, latin) >= ratio * min(cyrillic, latin)
        }
        if (isSavedMessages) {
            confident = false // Saved Messages: notes, links and forwards say little about a voice message
        }
        return LangDecision(lang, confident)
    }

    fun getCachedLang(dialogId: Long, nowMs: Long): LangDecision? {
        val cached = dialogLangs[dialogId] ?: return null
        return if (nowMs - cached.time < CACHE_TTL_MS) {
            LangDecision(cached.lang, cached.confident)
        } else {
            null
        }
    }

    fun putCachedLang(dialogId: Long, decision: LangDecision, nowMs: Long) {
        dialogLangs[dialogId] = CachedLang(decision.lang, decision.confident, nowMs)
    }

    fun clearCacheForTests() {
        dialogLangs.clear()
    }

    /**
     * Forced language, then the setting; in "auto" mode the language heard by the identification model, else the
     * script of the recent text messages of the chat (Cyrillic or Latin), and the app language when there is too
     * little text (then not confident).
     */
    fun pickLanguage(
        m: MessageObject,
        forcedLang: String?,
        voiceLang: String?,
        callback: (lang: String, confident: Boolean) -> Unit,
    ) {
        val immediate = resolveImmediateLang(forcedLang, voiceLang, EasygramAsrSettings.getLangMode())
        if (immediate != null) {
            callback(immediate.lang, immediate.confident)
            return
        }
        val dialogId = m.dialogId
        val cached = getCachedLang(dialogId, SystemClock.elapsedRealtime())
        if (cached != null) {
            callback(cached.lang, cached.confident)
            return
        }
        val account = m.currentAccount
        val storage = MessagesStorage.getInstance(account)
        storage.storageQueue.postRunnable {
            var cyrillic = 0
            var latin = 0
            var cursor: SQLiteCursor? = null
            try {
                cursor = storage.database.queryFinalized(
                    String.format(
                        Locale.US,
                        "SELECT data FROM messages_v2 WHERE uid = %d ORDER BY mid DESC LIMIT 60",
                        dialogId,
                    ),
                )
                while (cursor.next()) {
                    val data = cursor.byteBufferValue(0) ?: continue
                    val message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false)
                    data.reuse()
                    if (message == null || TextUtils.isEmpty(message.message)) {
                        continue
                    }
                    val counts = countScripts(message.message)
                    cyrillic += counts[0]
                    latin += counts[1]
                }
            } catch (e: Exception) {
                FileLog.e(e)
            } finally {
                cursor?.dispose()
            }
            val ui = LocaleController.getInstance().currentLocale?.language
            val uiLang = uiLanguageToAsrLang(ui)
            val isSavedMessages = dialogId == UserConfig.getInstance(account).clientUserId
            val decision = decideFromScripts(cyrillic, latin, uiLang, isSavedMessages)
            EasygramAsrTranscriber.log(
                "chat script cyrillic=$cyrillic latin=$latin -> ${decision.lang}" +
                    if (decision.confident) " (confident)" else "",
            )
            AndroidUtilities.runOnUIThread {
                putCachedLang(dialogId, decision, SystemClock.elapsedRealtime())
                callback(decision.lang, decision.confident)
            }
        }
    }
}
