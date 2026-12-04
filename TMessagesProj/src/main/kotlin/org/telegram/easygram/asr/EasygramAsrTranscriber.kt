/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.text.TextUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildVars
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.ui.Components.TranscribeButton
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

/**
 * Transcribes a voice message or a round video on the device: makes sure the file is downloaded, picks the
 * language model, decodes the audio and runs the recognizer. Results are delivered on the UI thread.
 */
object EasygramAsrTranscriber {

    const val ERROR_NO_MODEL = 1
    const val ERROR_DOWNLOAD = 2
    const val ERROR_DECODE = 3
    const val ERROR_TOO_LONG = 4
    const val ERROR_ENGINE = 5

    /** The message seems to be in a language whose model is not downloaded (see `lang`). */
    const val ERROR_NO_LANG_MODEL = 6

    fun interface Callback {
        /**
         * `text` is null on failure, then `error` is one of the ERROR_ constants;
         * `lang` is the language the message was taken for.
         */
        fun onResult(text: String?, error: Int, lang: String?)
    }

    fun interface PartialCallback {
        /** Cumulative text recognized so far (delivered on the UI thread). */
        fun onPartial(text: String, lang: String?)
    }

    /** Whether the transcribe button should transcribe this message locally. */
    @JvmStatic
    fun canTranscribe(m: MessageObject?): Boolean {
        if (m == null || m.messageOwner == null || !(m.isVoice || m.isRoundVideo)) {
            return false
        }
        if (!EasygramAsrSettings.isEnabled()) {
            return false
        }
        val tgModelName = EasygramAsrSettings.getSelectedTelegramModelName()
        if (!tgModelName.isNullOrEmpty()) {
            val tgModel = org.telegram.ui.Dictation.DictationAsr.findModelByName(tgModelName)
            if (tgModel != null && org.telegram.ui.Dictation.DictationAsr.isDownloaded(tgModel)) {
                return false
            }
        }
        return EasygramAsrModelManager.readyModelFor(EasygramAsrModels.LANG_RU) != null ||
            EasygramAsrModelManager.readyModelFor(EasygramAsrModels.LANG_EN) != null
    }

    /** Whether Telegram's servers can transcribe this message (active subscription or enabled group). */
    @JvmStatic
    fun hasServerTranscription(m: MessageObject): Boolean =
        TranscribeButton.hasRealPremium(m.currentAccount) || TranscribeButton.isFreeTranscribeInChat(m)

    /**
     * File → audio → language (by the voice when the identification model is downloaded, otherwise by the chat)
     * → model → text.
     *
     * @param allowOtherLang when the message seems to be in a language without a downloaded model, transcribe it
     *                       with the model of the other language anyway instead of failing with ERROR_NO_LANG_MODEL
     */
    @JvmStatic
    fun transcribe(m: MessageObject, forcedLang: String?, allowOtherLang: Boolean, callback: Callback): Runnable =
        transcribe(m, forcedLang, allowOtherLang, null, callback)

    @JvmStatic
    fun transcribe(
        m: MessageObject,
        forcedLang: String?,
        allowOtherLang: Boolean,
        partialCallback: PartialCallback?,
        callback: Callback,
    ): Runnable {
        val cancelled = AtomicBoolean(false)
        val cancelDownload = resolveFile(m, cancelled) { file ->
            if (cancelled.get()) {
                return@resolveFile
            }
            log("file " + if (file == null) "null" else "${file.absolutePath} ${file.length()} bytes")
            if (file == null) {
                callback.onResult(null, ERROR_DOWNLOAD, null)
                return@resolveFile
            }
            val byVoice = forcedLang == null && EasygramAsrSettings.getLangMode() == EasygramAsrSettings.LANG_AUTO
            EasygramAsrEngine.queue.postRunnable {
                if (cancelled.get()) {
                    return@postRunnable
                }
                val samples: FloatArray? = try {
                    EasygramAsrAudio.decode(file, cancelled)
                } catch (_: EasygramAsrAudio.TooLongException) {
                    AndroidUtilities.runOnUIThread {
                        if (!cancelled.get()) callback.onResult(null, ERROR_TOO_LONG, null)
                    }
                    return@postRunnable
                } catch (e: Throwable) {
                    FileLog.e(e)
                    null
                }
                if (cancelled.get()) {
                    return@postRunnable
                }
                if (samples == null) {
                    AndroidUtilities.runOnUIThread {
                        if (!cancelled.get()) callback.onResult(null, ERROR_DECODE, null)
                    }
                    return@postRunnable
                }
                if (BuildVars.LOGS_ENABLED) {
                    var peak = 0f
                    for (v in samples) peak = max(peak, abs(v))
                    log("decoded ${samples.size} samples (${samples.size / EasygramAsrAudio.SAMPLE_RATE.toFloat()} s), peak $peak")
                }
                val voiceLang = if (byVoice) EasygramAsrEngine.identifyLanguage(samples) else null
                if (cancelled.get()) {
                    return@postRunnable
                }
                val audio = samples
                AndroidUtilities.runOnUIThread {
                    if (cancelled.get()) {
                        return@runOnUIThread
                    }
                    AsrLanguageDetector.pickLanguage(m, forcedLang, voiceLang) { lang, confident ->
                        if (cancelled.get()) {
                            return@pickLanguage
                        }
                        var model = EasygramAsrModelManager.readyModelFor(lang)
                        if (model == null) {
                            val other = if (EasygramAsrModels.LANG_RU == lang) EasygramAsrModels.LANG_EN else EasygramAsrModels.LANG_RU
                            val fallback = EasygramAsrModelManager.readyModelFor(other)
                            if (fallback == null) {
                                callback.onResult(null, ERROR_NO_MODEL, lang)
                                return@pickLanguage
                            }
                            if (confident && !allowOtherLang) {
                                // a Russian model turns English speech into Cyrillic nonsense (and back): ask first
                                callback.onResult(null, ERROR_NO_LANG_MODEL, lang)
                                return@pickLanguage
                            }
                            model = fallback
                        }
                        val finalModel = model
                        log("lang $lang confident=$confident model ${finalModel.id}")
                        val enginePartial = if (partialCallback != null) {
                            EasygramAsrEngine.Partial { partialText ->
                                AndroidUtilities.runOnUIThread {
                                    if (!cancelled.get()) {
                                        partialCallback.onPartial(partialText, finalModel.lang)
                                    }
                                }
                            }
                        } else {
                            null
                        }
                        EasygramAsrEngine.queue.postRunnable {
                            if (cancelled.get()) {
                                return@postRunnable
                            }
                            var text: String? = null
                            var error = 0
                            try {
                                text = EasygramAsrEngine.transcribe(finalModel, audio, cancelled, null, enginePartial)
                                if (text == null) {
                                    error = ERROR_ENGINE
                                }
                            } catch (e: Throwable) {
                                FileLog.e(e)
                                error = ERROR_ENGINE
                            }
                            val finalText = text
                            val finalError = error
                            AndroidUtilities.runOnUIThread {
                                if (!cancelled.get()) {
                                    callback.onResult(finalText, finalError, finalModel.lang)
                                }
                            }
                        }
                    }
                }
            }
        }
        return Runnable {
            cancelled.set(true)
            cancelDownload?.run()
        }
    }

    // file ----------------------------------------------------------------------------------------------------------

    private fun resolveFile(m: MessageObject, cancelled: AtomicBoolean, callback: (File?) -> Unit): Runnable? {
        val account = m.currentAccount
        var file: File? = null
        val attachPath = m.messageOwner?.attachPath
        if (!TextUtils.isEmpty(attachPath)) {
            val attach = File(attachPath!!)
            if (attach.exists() && attach.length() > 0L) {
                file = attach
            }
        }
        if (file == null) {
            val path = FileLoader.getInstance(account).getPathToMessage(m.messageOwner)
            if (path != null && path.exists() && path.length() > 0L) {
                file = path
            }
        }
        if (file != null) {
            callback(file)
            return null
        }
        val document = m.document
        if (document == null) {
            callback(null)
            return null
        }
        val fileName = FileLoader.getAttachFileName(document)
        val center = NotificationCenter.getInstance(account)
        val observer = object : NotificationCenter.NotificationCenterDelegate {
            override fun didReceivedNotification(id: Int, acc: Int, vararg args: Any?) {
                if (args.isEmpty() || fileName != args[0]) {
                    return
                }
                center.removeObserver(this, NotificationCenter.fileLoaded)
                center.removeObserver(this, NotificationCenter.fileLoadFailed)
                if (cancelled.get()) {
                    return
                }
                if (id == NotificationCenter.fileLoaded) {
                    val loaded = if (args.size > 1 && args[1] is File) {
                        args[1] as File
                    } else {
                        FileLoader.getInstance(account).getPathToMessage(m.messageOwner)
                    }
                    callback(if (loaded != null && loaded.exists()) loaded else null)
                } else {
                    callback(null)
                }
            }
        }
        center.addObserver(observer, NotificationCenter.fileLoaded)
        center.addObserver(observer, NotificationCenter.fileLoadFailed)
        log("downloading $fileName")
        FileLoader.getInstance(account).loadFile(document, m, FileLoader.PRIORITY_HIGH, 0)
        // never leave the button spinning (and ignoring taps) if no load event ever comes
        val timeout = Runnable {
            if (!cancelled.get() && center.hasObservers(NotificationCenter.fileLoaded) && removeIfPending(center, observer)) {
                val path = FileLoader.getInstance(account).getPathToMessage(m.messageOwner)
                log("download wait timed out, file " + if (path != null && path.exists()) "exists" else "missing")
                callback(if (path != null && path.exists() && path.length() > 0L) path else null)
            }
        }
        AndroidUtilities.runOnUIThread(timeout, 90_000L)
        return Runnable {
            AndroidUtilities.cancelRunOnUIThread(timeout)
            center.removeObserver(observer, NotificationCenter.fileLoaded)
            center.removeObserver(observer, NotificationCenter.fileLoadFailed)
        }
    }

    private fun removeIfPending(
        center: NotificationCenter,
        observer: NotificationCenter.NotificationCenterDelegate,
    ): Boolean {
        val list = center.getObservers(NotificationCenter.fileLoaded)
        if (list == null || !list.contains(observer)) {
            return false
        }
        center.removeObserver(observer, NotificationCenter.fileLoaded)
        center.removeObserver(observer, NotificationCenter.fileLoadFailed)
        return true
    }

    internal fun log(message: String) {
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("easygram asr: $message")
        }
    }
}
