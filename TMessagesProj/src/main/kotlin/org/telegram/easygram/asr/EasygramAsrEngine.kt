/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Process
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentification
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentificationConfig
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentificationWhisperConfig
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.BuildVars
import org.telegram.messenger.DispatchQueue
import org.telegram.messenger.FileLog
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private val WHITESPACE_REGEX = Regex("\\s+")

/** End of the segment starting at [start]: the quietest 30 ms between [minSec] and [maxSec] in. */
internal fun findAsrSegmentEnd(
    samples: FloatArray,
    start: Int,
    minSec: Int,
    maxSec: Int,
    rate: Int = EasygramAsrAudio.SAMPLE_RATE,
): Int {
    if (samples.size - start <= maxSec * rate) {
        return samples.size
    }
    val frame = rate * 30 / 1000
    val from = start + minSec * rate
    val to = start + maxSec * rate - frame
    var best = to
    var bestEnergy = Double.MAX_VALUE
    var f = from
    while (f <= to) {
        var energy = 0.0
        for (i in f until f + frame) {
            energy += samples[i] * samples[i]
        }
        if (energy < bestEnergy) {
            bestEnergy = energy
            best = f + frame / 2
        }
        f += frame / 2
    }
    return best
}

internal fun postProcessAsrText(hasPunctuation: Boolean, text: String): String {
    val cleaned = text.replace(WHITESPACE_REGEX, " ").trim()
    if (!hasPunctuation && cleaned.isNotEmpty()) {
        // T-one writes lower case without punctuation: at least start with a capital letter
        return Character.toUpperCase(cleaned[0]) + cleaned.substring(1)
    }
    return cleaned
}

/**
 * Runs sherpa-onnx on its own low-priority thread. One model is kept loaded at a time and released after
 * [IDLE_UNLOAD_MS] without work, or as soon as the system asks for memory.
 */
object EasygramAsrEngine {

    private const val IDLE_UNLOAD_MS = 20_000L

    /** After long audio the user is usually reading/scrolling rather than transcribing again right away. */
    private const val LONG_AUDIO_UNLOAD_MS = 5_000L
    private const val LONG_AUDIO_SAMPLES = 45 * EasygramAsrAudio.SAMPLE_RATE

    /** Offline models are fed segments of at most this length, cut at the quietest moment. */
    private const val MAX_SEGMENT_SEC = 25
    private const val MIN_SEGMENT_SEC = 15

    /** Chunked streaming for voice/round-video transcription (also used by gentle mode). */
    private const val GENTLE_MAX_SEGMENT_SEC = 10
    private const val GENTLE_MIN_SEGMENT_SEC = 6
    private const val GENTLE_REST = 0.5f

    /** Interval between partial updates emitted by streaming (T-one) models. */
    private const val ONLINE_PARTIAL_STEP_SAMPLES = 2 * EasygramAsrAudio.SAMPLE_RATE

    /** The language identification model looks at most at this much of the start of the message. */
    private const val LID_MAX_SEC = 20

    @JvmField
    val queue = DispatchQueue("easygramAsr", true, Process.THREAD_PRIORITY_BACKGROUND)

    // touched only on the queue
    private var loadedModel: EasygramAsrModels.Model? = null
    private var loadedThreads = 0
    private var offline: OfflineRecognizer? = null
    private var online: OnlineRecognizer? = null
    private var lid: SpokenLanguageIdentification? = null

    private var memoryCallbacksRegistered = false

    private val unloadRunnable = Runnable { release() }

    fun interface Progress {
        /** 0..1, called on the engine thread. */
        fun onProgress(progress: Float)
    }

    fun interface Partial {
        /** Cumulative post-processed text decoded so far, called on the engine thread. */
        fun onPartial(text: String)
    }

    /**
     * Must be called on [queue]. The language of the speech as a Whisper code ("ru", "en", "uk"...), or null
     * when the model is not downloaded or fails.
     */
    @JvmStatic
    fun identifyLanguage(samples: FloatArray): String? {
        val model = EasygramAsrModels.byId(EasygramAsrModels.LID_MODEL_ID)
        if (model == null || !EasygramAsrModelManager.isReady(model)) {
            return null
        }
        queue.cancelRunnable(unloadRunnable)
        registerMemoryCallbacks()
        try {
            val start = SystemClock.elapsedRealtime()
            var identifier = lid
            if (identifier == null) {
                val dir = EasygramAsrModelManager.modelDir(model)
                val whisper = SpokenLanguageIdentificationWhisperConfig().apply {
                    encoder = File(dir, "tiny-encoder.int8.onnx").absolutePath
                    decoder = File(dir, "tiny-decoder.int8.onnx").absolutePath
                }
                val config = SpokenLanguageIdentificationConfig().apply {
                    this.whisper = whisper
                    numThreads = minOf(2, EasygramAsrSettings.getThreads())
                    provider = "cpu"
                }
                identifier = SpokenLanguageIdentification(null, config)
                lid = identifier
            }
            val n = minOf(samples.size, LID_MAX_SEC * EasygramAsrAudio.SAMPLE_RATE)
            val head = if (n == samples.size) samples else samples.copyOf(n)
            val stream = identifier.createStream()
            val lang = try {
                stream.acceptWaveform(head, EasygramAsrAudio.SAMPLE_RATE)
                identifier.compute(stream)
            } finally {
                stream.release()
            }
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("easygram asr: voice language $lang in ${SystemClock.elapsedRealtime() - start}ms")
            }
            return lang
        } catch (e: Throwable) {
            FileLog.e(e)
            return null
        } finally {
            // Release Whisper LID (~103 MB) immediately so it never coexists in RAM with the ASR recognizer.
            releaseLid()
            if (offline != null || online != null) {
                queue.postRunnable(unloadRunnable, IDLE_UNLOAD_MS)
            }
        }
    }

    /** Must be called on [queue]. Returns the text (possibly empty) or null when cancelled. */
    @JvmStatic
    @JvmOverloads
    @Throws(Exception::class)
    fun transcribe(
        model: EasygramAsrModels.Model,
        samples: FloatArray,
        cancelled: AtomicBoolean,
        progress: Progress?,
        partial: Partial? = null,
    ): String? {
        queue.cancelRunnable(unloadRunnable)
        try {
            val start = SystemClock.elapsedRealtime()
            ensureLoaded(model)
            val loaded = SystemClock.elapsedRealtime()
            val text = if (model.engine == EasygramAsrModels.ENGINE_TONE_CTC) {
                runOnline(samples, cancelled, progress, partial, model.punctuation)
            } else {
                runOffline(samples, cancelled, progress, partial, model.punctuation)
            }
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d(
                    "easygram asr: ${model.id} ${samples.size / EasygramAsrAudio.SAMPLE_RATE.toFloat()}s audio, load " +
                        "${loaded - start}ms, decode ${SystemClock.elapsedRealtime() - loaded}ms, threads $loadedThreads",
                )
            }
            return text?.let { postProcessAsrText(model.punctuation, it) }
        } finally {
            val unloadDelay = if (samples.size >= LONG_AUDIO_SAMPLES) LONG_AUDIO_UNLOAD_MS else IDLE_UNLOAD_MS
            queue.postRunnable(unloadRunnable, unloadDelay)
        }
    }

    private fun registerMemoryCallbacks() {
        if (!memoryCallbacksRegistered) {
            memoryCallbacksRegistered = true
            ApplicationLoader.applicationContext.registerComponentCallbacks(object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                    ) {
                        onLowMemory()
                    }
                }

                override fun onConfigurationChanged(newConfig: Configuration) {
                }

                override fun onLowMemory() {
                    EasygramAsrEngine.onLowMemory()
                }
            })
        }
    }

    private fun ensureLoaded(model: EasygramAsrModels.Model) {
        registerMemoryCallbacks()
        val threads = EasygramAsrSettings.getThreads()
        if (loadedModel === model && loadedThreads == threads && (offline != null || online != null)) {
            return
        }
        releaseLid()
        releaseRecognizer()
        val dir = EasygramAsrModelManager.modelDir(model)
        val tokens = File(dir, "tokens.txt").absolutePath
        if (model.engine == EasygramAsrModels.ENGINE_TONE_CTC) {
            val mc = OnlineModelConfig().apply {
                toneCtc = OnlineToneCtcModelConfig(File(dir, "model.onnx").absolutePath)
                this.tokens = tokens
                numThreads = threads
                provider = "cpu"
            }
            val config = OnlineRecognizerConfig().apply {
                featConfig = FeatureConfig(EasygramAsrAudio.SAMPLE_RATE, 80, 0f)
                modelConfig = mc
                enableEndpoint = false
                decodingMethod = "greedy_search"
            }
            online = OnlineRecognizer(null, config)
        } else {
            val mc = OfflineModelConfig()
            when (model.engine) {
                EasygramAsrModels.ENGINE_NEMO_CTC -> {
                    mc.nemo = OfflineNemoEncDecCtcModelConfig(File(dir, "model.int8.onnx").absolutePath)
                }
                EasygramAsrModels.ENGINE_MOONSHINE_V2 -> {
                    mc.moonshine = OfflineMoonshineModelConfig().apply {
                        encoder = File(dir, "encoder_model.ort").absolutePath
                        mergedDecoder = File(dir, "decoder_model_merged.ort").absolutePath
                    }
                }
                EasygramAsrModels.ENGINE_NEMO_TRANSDUCER -> {
                    mc.transducer = OfflineTransducerModelConfig().apply {
                        encoder = File(dir, "encoder.int8.onnx").absolutePath
                        decoder = File(dir, "decoder.int8.onnx").absolutePath
                        joiner = File(dir, "joiner.int8.onnx").absolutePath
                    }
                    mc.modelType = "nemo_transducer"
                }
            }
            mc.tokens = tokens
            mc.numThreads = threads
            mc.provider = "cpu"
            val config = OfflineRecognizerConfig().apply {
                featConfig = FeatureConfig(EasygramAsrAudio.SAMPLE_RATE, 80, 0f)
                modelConfig = mc
                decodingMethod = "greedy_search"
            }
            offline = OfflineRecognizer(null, config)
        }
        loadedModel = model
        loadedThreads = threads
    }

    private fun runOffline(
        samples: FloatArray,
        cancelled: AtomicBoolean,
        progress: Progress?,
        partial: Partial?,
        hasPunctuation: Boolean,
    ): String? {
        val recognizer = offline ?: return ""
        val text = StringBuilder()
        val rate = EasygramAsrAudio.SAMPLE_RATE
        var start = 0
        val gentle = EasygramAsrSettings.isGentle()
        val useShortSegments = gentle || partial != null
        while (start < samples.size) {
            if (cancelled.get()) {
                return null
            }
            val segmentStart = SystemClock.elapsedRealtime()
            val end = if (useShortSegments) {
                findAsrSegmentEnd(samples, start, GENTLE_MIN_SEGMENT_SEC, GENTLE_MAX_SEGMENT_SEC, rate)
            } else {
                findAsrSegmentEnd(samples, start, MIN_SEGMENT_SEC, MAX_SEGMENT_SEC, rate)
            }
            val segment = if (start == 0 && end == samples.size) {
                samples
            } else {
                FloatArray(end - start).also { dst ->
                    System.arraycopy(samples, start, dst, 0, dst.size)
                }
            }
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(segment, rate)
                recognizer.decode(stream)
                val part = recognizer.getResult(stream).text.trim()
                if (part.isNotEmpty()) {
                    if (text.isNotEmpty()) {
                        text.append(' ')
                    }
                    text.append(part)
                }
            } finally {
                stream.release()
            }
            start = end
            progress?.onProgress(start / samples.size.toFloat())
            if (partial != null && start < samples.size && text.isNotEmpty() && !cancelled.get()) {
                partial.onPartial(postProcessAsrText(hasPunctuation, text.toString()))
            }
            if (gentle && start < samples.size) {
                rest(SystemClock.elapsedRealtime() - segmentStart)
            }
        }
        return text.toString()
    }

    /** Gentle mode: lets the CPU cool down for a part of the time the last piece of work took. */
    private fun rest(workMs: Long) {
        try {
            Thread.sleep(minOf(3000L, (workMs * GENTLE_REST).toLong()))
        } catch (_: InterruptedException) {
        }
    }

    private fun runOnline(
        samples: FloatArray,
        cancelled: AtomicBoolean,
        progress: Progress?,
        partial: Partial?,
        hasPunctuation: Boolean,
    ): String? {
        val recognizer = online ?: return ""
        val stream = recognizer.createStream("")
        try {
            val chunk = EasygramAsrAudio.SAMPLE_RATE // 1 s
            var buf = FloatArray(chunk)
            val gentle = EasygramAsrSettings.isGentle()
            var workStart = SystemClock.elapsedRealtime()
            var pos = 0
            var lastEmitPos = 0
            var lastEmitted = ""
            while (pos < samples.size) {
                if (cancelled.get()) {
                    return null
                }
                if (gentle && pos > 0 && pos % (chunk * 5) == 0) {
                    val now = SystemClock.elapsedRealtime()
                    rest(now - workStart) // every 5 seconds of audio
                    workStart = SystemClock.elapsedRealtime()
                }
                val n = minOf(chunk, samples.size - pos)
                if (n != buf.size) {
                    buf = FloatArray(n)
                }
                System.arraycopy(samples, pos, buf, 0, n)
                stream.acceptWaveform(buf, EasygramAsrAudio.SAMPLE_RATE)
                while (recognizer.isReady(stream)) {
                    recognizer.decode(stream)
                }
                val decodedSamples = pos + n
                progress?.onProgress(decodedSamples / samples.size.toFloat())
                if (partial != null &&
                    decodedSamples < samples.size &&
                    decodedSamples - lastEmitPos >= ONLINE_PARTIAL_STEP_SAMPLES &&
                    !cancelled.get()
                ) {
                    val current = recognizer.getResult(stream).text.trim()
                    if (current.isNotEmpty() && current != lastEmitted) {
                        lastEmitted = current
                        lastEmitPos = decodedSamples
                        partial.onPartial(postProcessAsrText(hasPunctuation, current))
                    }
                }
                pos += chunk
            }
            // a little silence so the model flushes its last frames
            stream.acceptWaveform(FloatArray(EasygramAsrAudio.SAMPLE_RATE / 2), EasygramAsrAudio.SAMPLE_RATE)
            stream.inputFinished()
            while (recognizer.isReady(stream)) {
                recognizer.decode(stream)
            }
            return recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    /** Releases the loaded recognizer; runs on the queue. */
    private fun release() {
        releaseLid()
        releaseRecognizer()
    }

    private fun releaseLid() {
        lid?.release()
        lid = null
    }

    private fun releaseRecognizer() {
        offline?.release()
        offline = null
        online?.release()
        online = null
        loadedModel = null
    }

    @JvmStatic
    fun releaseIfLoaded(model: EasygramAsrModels.Model) {
        queue.postRunnable {
            if (model.engine == EasygramAsrModels.ENGINE_WHISPER_LID) {
                releaseLid()
            } else if (loadedModel === model) {
                releaseRecognizer()
            }
        }
    }

    /** The system is short of memory: drop the model now instead of after the idle timeout. */
    @JvmStatic
    fun onLowMemory() {
        queue.postRunnable { release() }
    }
}
