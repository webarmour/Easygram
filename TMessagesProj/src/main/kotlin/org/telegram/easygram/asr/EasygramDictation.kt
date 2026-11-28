/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.asr.EasygramAsrModelManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/** Captures microphone PCM and submits it to the shared local ASR engine. */
class EasygramDictation(
    private val model: EasygramAsrModels.Model,
    private val live: Boolean,
    private val listener: Listener,
) {
    interface Listener {
        fun onText(text: String)
        fun onAmplitude(amplitude: Double)
        fun onCaptureStopped()
        fun onFinished(failed: Boolean)
    }

    private val cancelled = AtomicBoolean()
    @Volatile
    private var stopped = false
    // Accessed only on the recognizer queue.
    private var decodeFailed = false

    fun start() {
        Thread({ capture() }, "easygramDictation").start()
    }

    fun stop() {
        stopped = true
    }

    fun cancel() {
        cancelled.set(true)
        stop()
    }

    @SuppressLint("MissingPermission") // The composer checks RECORD_AUDIO before starting.
    private fun capture() {
        var recorder: AudioRecord? = null
        var failed = false
        try {
            if (stopped) {
                return
            }
            val minBuffer = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) {
                throw IllegalStateException("Unsupported dictation audio format")
            }
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, RATE / 5),
            )
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("Dictation microphone did not start")
            }
            val input = ShortArray(RATE / 10)
            val segment = FloatArray(if (live) CHUNK_SAMPLES else MAX_SAMPLES)
            var total = 0
            var size = 0
            while (!stopped && total < MAX_SAMPLES) {
                val read = recorder.read(input, 0, minOf(input.size, segment.size - size))
                if (read < 0) {
                    throw IllegalStateException("Dictation microphone read failed: $read")
                }
                var energy = 0.0
                for (i in 0 until read) {
                    val sample = input[i]
                    segment[size++] = sample / 32768f
                    energy += sample.toDouble() * sample.toDouble()
                }
                if (read > 0) {
                    val amplitude = sqrt(energy / read)
                    AndroidUtilities.runOnUIThread {
                        if (!stopped && !cancelled.get()) {
                            listener.onAmplitude(amplitude)
                        }
                    }
                }
                total += read
                if (size == segment.size) {
                    if (!live) {
                        break
                    }
                    val split = quietSplit(segment)
                    submit(segment.copyOf(split))
                    size -= split
                    System.arraycopy(segment, split, segment, 0, size)
                }
            }
            if (size > 0 && !cancelled.get()) {
                submit(segment.copyOf(size))
            }
        } catch (e: Exception) {
            FileLog.e(e)
            failed = true
        } finally {
            recorder?.release()
            AndroidUtilities.runOnUIThread {
                if (!cancelled.get()) {
                    listener.onCaptureStopped()
                }
            }
            val captureFailed = failed
            EasygramAsrEngine.queue.postRunnable {
                val error = captureFailed || decodeFailed
                AndroidUtilities.runOnUIThread {
                    if (!cancelled.get()) {
                        listener.onFinished(error)
                    }
                }
            }
        }
    }

    private fun submit(samples: FloatArray) {
        EasygramAsrEngine.queue.postRunnable {
            if (cancelled.get() || decodeFailed) {
                return@postRunnable
            }
            try {
                if (!EasygramAsrModelManager.isReady(model)) {
                    decodeFailed = true
                    return@postRunnable
                }
                val text = EasygramAsrEngine.transcribe(model, samples, cancelled, null)
                if (!text.isNullOrEmpty()) {
                    AndroidUtilities.runOnUIThread {
                        if (!cancelled.get()) {
                            listener.onText(text)
                        }
                    }
                }
            } catch (e: Throwable) {
                FileLog.e(e)
                decodeFailed = true
            }
        }
    }

    companion object {
        private const val RATE = EasygramAsrAudio.SAMPLE_RATE
        private const val MAX_SAMPLES = 60 * RATE
        private const val CHUNK_SAMPLES = 2 * RATE
        private const val MODEL = "easygramDictationModel"

        private fun settings(): SharedPreferences = MessagesController.getGlobalMainSettings()

        @JvmStatic
        fun getModel(): EasygramAsrModels.Model? =
            EasygramAsrModels.byId(settings().getString(MODEL, null))

        @JvmStatic
        fun setModel(model: EasygramAsrModels.Model) {
            settings().edit().putString(MODEL, model.id).apply()
        }

        @JvmStatic
        fun isLive(): Boolean = false

        // Prefer a quiet frame near the end of a chunk to reduce cuts in the middle of words.
        internal fun quietSplit(samples: FloatArray, rate: Int = RATE): Int {
            val frame = rate / 50
            var split = samples.size - frame / 2
            var quietest = Float.MAX_VALUE
            var offset = samples.size - frame
            val minOffset = samples.size - rate / 2
            while (offset >= minOffset) {
                var energy = 0f
                for (i in offset until offset + frame) {
                    energy += samples[i] * samples[i]
                }
                if (energy < quietest) {
                    quietest = energy
                    split = offset + frame / 2
                }
                offset -= frame
            }
            return split
        }
    }
}
