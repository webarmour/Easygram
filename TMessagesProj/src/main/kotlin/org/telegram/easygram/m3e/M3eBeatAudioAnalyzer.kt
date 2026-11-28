/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import androidx.media3.common.C
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DrumOnsetDetector
import org.telegram.messenger.FourierTransform
import org.telegram.messenger.MusicBeatTracker
import org.telegram.ui.Components.VideoPlayer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Audio-thread PCM beat analyzer for Material 3 Expressive UI elements.
 *
 * Down-mixes arbitrary-sized PCM chunks (16-bit integer or 32-bit float) to mono, runs a
 * 1024-sample FFT per window, detects kick/snare/hat onsets via [DrumOnsetDetector], and
 * dispatches continuous bass/loudness levels to [MusicBeatTracker].
 */
class M3eBeatAudioAnalyzer internal constructor(
    private val sink: Sink,
) {
    internal interface Sink {
        fun isActive(): Boolean
        fun onStreamReset(generation: Int)
        fun enqueue(
            generation: Int,
            offsetMs: Long,
            level: Float,
            bassLevel: Float,
            kick: Float,
            snare: Float,
            hat: Float,
        )
    }

    constructor(source: VideoPlayer) : this(TrackerSink(source))

    private val beatFft = FourierTransform.FFT(BEAT_FFT_SIZE, 44100f)
    private val beatMono = FloatArray(BEAT_FFT_SIZE)
    private val drumDetector = DrumOnsetDetector()

    private var beatFill = 0
    private var beatSampleRate = 44100
    private var beatChannels = 2
    private var beatEncoding = C.ENCODING_PCM_16BIT

    private var beatFramesSinceFlush = 0L
    private var beatGeneration = -1
    private var beatLogMag: FloatArray? = null
    private var beatPrevWindowTimeMs = -1L
    private var beatBassMaxLevel = 1e-3f
    private var beatRmsMax = 1e-3f

    fun onFlush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        beatSampleRate = if (sampleRateHz > 0) sampleRateHz else 44100
        beatChannels = if (channelCount > 0) channelCount else 2
        beatEncoding = encoding
        beatFill = 0
        beatFramesSinceFlush = 0L
        drumDetector.reset()
        beatPrevWindowTimeMs = -1L
        // Globally unique: every track gets a new VideoPlayer, so a per-player counter would repeat
        // and let late results of the previous track block the new one's queue.
        val generation = BEAT_GENERATION.incrementAndGet()
        beatGeneration = generation
        // Stream (re)started (start / seek): the tracker anchors its timeline to the player position.
        // The previous track's player also flushes while being released (after the new one started),
        // so the tracker only accepts resets coming from the current audio player.
        sink.onStreamReset(generation)
    }

    /**
     * Processes one PCM chunk from ExoPlayer's audio thread.
     * Every PCM frame is counted to keep the media timeline exact; heavier FFT analysis runs only
     * while at least one M3E consumer is active.
     */
    fun onAudioBuffer(input: ByteBuffer) {
        if (sink.isActive()) {
            analyzeBeat(input)
        } else {
            skipBeat(input)
        }
    }

    private fun skipBeat(input: ByteBuffer) {
        val bytesPerSample = if (beatEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        beatFramesSinceFlush += input.remaining() / (bytesPerSample * maxOf(1, beatChannels))
        beatFill = 0
    }

    private fun analyzeBeat(input: ByteBuffer) {
        val buf = input.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val isFloat = beatEncoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val channels = maxOf(1, beatChannels)
        val frameBytes = bytesPerSample * channels
        if (beatEncoding != C.ENCODING_PCM_16BIT && !isFloat) {
            skipBeat(input) // unusual formats: keep the timeline, no analysis
            return
        }
        while (buf.remaining() >= frameBytes) {
            var sum = 0f
            var c = 0
            while (c < channels) {
                sum += if (isFloat) buf.float else buf.short / 32768f
                c++
            }
            beatMono[beatFill++] = sum / channels
            beatFramesSinceFlush++
            if (beatFill == BEAT_FFT_SIZE) {
                beatFill = 0
                processBeatWindow()
            }
        }
    }

    /**
     * One analysis window: band levels -> [DrumOnsetDetector] (kick / snare / hat hits),
     * plus a continuous bass + loudness level.
     */
    private fun processBeatWindow() {
        var sumSq = 0f
        for (i in 0 until BEAT_FFT_SIZE) {
            val sample = beatMono[i]
            sumSq += sample * sample
        }
        val rms = Math.sqrt((sumSq / BEAT_FFT_SIZE).toDouble()).toFloat()
        beatFft.forward(beatMono)
        val re = beatFft.spectrumReal
        val im = beatFft.spectrumImaginary
        val binHz = beatSampleRate / BEAT_FFT_SIZE.toFloat()

        val bass = bandLevel(re, im, binHz, 40f, 160f)

        // Log-magnitude spectrum up to ~12.5 kHz for the per-bin onset detector
        val bins = minOf(re.size, (12500f / binHz).toInt() + 2)
        var logMag = beatLogMag
        if (logMag == null || logMag.size != bins) {
            logMag = FloatArray(bins)
            beatLogMag = logMag
        }
        for (i in 0 until bins) {
            logMag[i] = Math.log1p(Math.sqrt((re[i] * re[i] + im[i] * im[i]).toDouble())).toFloat()
        }

        // Media time of the window centre since the last flush
        val windowTimeMs = (beatFramesSinceFlush - BEAT_FFT_SIZE / 2) * 1000L / maxOf(1, beatSampleRate)
        // The detector picks peaks with one window of look-ahead: its hits belong to the previous window
        val offsetMs = if (beatPrevWindowTimeMs >= 0L) beatPrevWindowTimeMs else windowTimeMs
        beatPrevWindowTimeMs = windowTimeMs
        val hits = drumDetector.process(windowTimeMs, logMag, binHz)
        val kick = hits[DrumOnsetDetector.KICK]
        val snare = hits[DrumOnsetDetector.SNARE]
        val hat = hits[DrumOnsetDetector.HAT]

        // Continuous level: bass + loudness relative to slowly decaying maxima
        beatBassMaxLevel = maxOf(bass, beatBassMaxLevel * 0.996f)
        beatRmsMax = maxOf(rms, beatRmsMax * 0.996f)
        val bassNorm = (bass / beatBassMaxLevel).coerceIn(0f, 1f)
        // Bass tremble uses the ABSOLUTE low-end level (log1p of mean 40-160 Hz magnitude): measured on real
        // tracks a quiet / filtered bass sits around 4.4-4.6, a heavy 808 / saw bass at 5.0-5.5. Relative-to-peak
        // normalisation made it fire at full strength on the very first notes of a track.
        val bassLevel = computeBassTrembleLevel(bass)
        val level = (0.55f * bassNorm + 0.45f * (rms / beatRmsMax)).coerceIn(0f, 1f)

        // The tracker plays results out in sync with the player's audible position
        // (ExoPlayer decodes in bursts, well ahead of what is heard).
        sink.enqueue(beatGeneration, offsetMs, level, bassLevel, kick, snare, hat)
    }

    private class TrackerSink(private val source: VideoPlayer) : Sink {
        override fun isActive(): Boolean = MusicBeatTracker.getInstance().isActive()

        override fun onStreamReset(generation: Int) {
            AndroidUtilities.runOnUIThread {
                MusicBeatTracker.getInstance().onStreamReset(source, generation)
            }
        }

        override fun enqueue(
            generation: Int,
            offsetMs: Long,
            level: Float,
            bassLevel: Float,
            kick: Float,
            snare: Float,
            hat: Float,
        ) {
            AndroidUtilities.runOnUIThread {
                MusicBeatTracker.getInstance().enqueue(
                    generation,
                    offsetMs,
                    level,
                    bassLevel,
                    kick,
                    snare,
                    hat,
                )
            }
        }
    }

    companion object {
        internal const val BEAT_FFT_SIZE = 1024
        private val BEAT_GENERATION = AtomicInteger()

        internal fun bandLevel(
            re: FloatArray,
            im: FloatArray,
            binHz: Float,
            fromHz: Float,
            toHz: Float,
        ): Float {
            val from = maxOf(1, (fromHz / binHz).toInt())
            val to = maxOf(from, minOf(re.size - 1, Math.ceil((toHz / binHz).toDouble()).toInt()))
            var sum = 0f
            for (i in from..to) {
                sum += Math.sqrt((re[i] * re[i] + im[i] * im[i]).toDouble()).toFloat()
            }
            // Log compression makes the flux independent of the absolute loudness of the track
            return Math.log1p((sum / (to - from + 1)).toDouble()).toFloat()
        }

        internal fun computeBassTrembleLevel(bass: Float): Float {
            val tb = ((bass - 4.7f) / (5.15f - 4.7f)).coerceIn(0f, 1f)
            return tb * tb * (3f - 2f * tb)
        }
    }
}
