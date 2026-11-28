/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

class M3eBeatAudioAnalyzerTest {

    private data class EnqueuedWindow(
        val generation: Int,
        val offsetMs: Long,
        val level: Float,
        val bassLevel: Float,
        val kick: Float,
        val snare: Float,
        val hat: Float,
    )

    private class RecordingSink(var active: Boolean = true) : M3eBeatAudioAnalyzer.Sink {
        val resets = mutableListOf<Int>()
        val windows = mutableListOf<EnqueuedWindow>()

        override fun isActive(): Boolean = active

        override fun onStreamReset(generation: Int) {
            resets += generation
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
            windows += EnqueuedWindow(generation, offsetMs, level, bassLevel, kick, snare, hat)
        }
    }

    private fun pcm16StereoSine(frames: Int, sampleRate: Int, freqHz: Double, amplitude: Double): ByteBuffer {
        val buf = ByteBuffer.allocate(frames * 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val sample = (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude * 32767.0).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            buf.putShort(sample)
            buf.putShort(sample)
        }
        buf.flip()
        return buf
    }

    private fun pcmFloatMonoSine(frames: Int, sampleRate: Int, freqHz: Double, amplitude: Float): ByteBuffer {
        val buf = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            buf.putFloat((sin(2.0 * PI * freqHz * i / sampleRate) * amplitude).toFloat())
        }
        buf.flip()
        return buf
    }

    @Test
    fun onFlush_allocatesStrictlyIncreasingGlobalGenerations() {
        val sink1 = RecordingSink()
        val sink2 = RecordingSink()
        val analyzer1 = M3eBeatAudioAnalyzer(sink1)
        val analyzer2 = M3eBeatAudioAnalyzer(sink2)

        analyzer1.onFlush(48000, 2, C.ENCODING_PCM_16BIT)
        analyzer2.onFlush(44100, 1, C.ENCODING_PCM_FLOAT)
        analyzer1.onFlush(48000, 2, C.ENCODING_PCM_16BIT)

        assertEquals(2, sink1.resets.size)
        assertEquals(1, sink2.resets.size)
        assertTrue(sink2.resets[0] > sink1.resets[0])
        assertTrue(sink1.resets[1] > sink2.resets[0])
    }

    @Test
    fun onAudioBuffer_doesNotMutateInputPosition_andHandlesArbitraryChunking() {
        val sink = RecordingSink(active = true)
        val analyzer = M3eBeatAudioAnalyzer(sink)
        val sampleRate = 48000
        analyzer.onFlush(sampleRate, 2, C.ENCODING_PCM_16BIT)

        // Feed 2048 stereo frames split into uneven chunks (300 + 724 + 1024)
        val chunk1 = pcm16StereoSine(300, sampleRate, 80.0, 0.9)
        val chunk2 = pcm16StereoSine(724, sampleRate, 80.0, 0.9)
        val chunk3 = pcm16StereoSine(1024, sampleRate, 80.0, 0.9)

        analyzer.onAudioBuffer(chunk1)
        assertEquals("Input buffer position must remain untouched", 0, chunk1.position())
        assertTrue(sink.windows.isEmpty())

        analyzer.onAudioBuffer(chunk2)
        assertEquals(0, chunk2.position())
        assertEquals(1, sink.windows.size)

        analyzer.onAudioBuffer(chunk3)
        assertEquals(2, sink.windows.size)

        // Window 0 centre = 512 frames @ 48kHz = 10ms; window 1 uses look-ahead (prevWindowTimeMs = 10ms)
        val expectedFirstTimeMs = (1024L - 512L) * 1000L / sampleRate
        assertEquals(expectedFirstTimeMs, sink.windows[0].offsetMs)
        assertEquals(expectedFirstTimeMs, sink.windows[1].offsetMs)
        assertEquals(sink.resets[0], sink.windows[0].generation)
        assertTrue(sink.windows[0].level in 0f..1f)
        assertTrue(sink.windows[0].bassLevel > 0.5f)
    }

    @Test
    fun inactiveSkipBeat_preservesTimelineContinuityForSubsequentActiveWindows() {
        val sink = RecordingSink(active = false)
        val analyzer = M3eBeatAudioAnalyzer(sink)
        val sampleRate = 48000
        analyzer.onFlush(sampleRate, 1, C.ENCODING_PCM_FLOAT)

        // Skip 4800 frames (= 100ms) while inactive
        val skipped = pcmFloatMonoSine(4800, sampleRate, 100.0, 0.8f)
        analyzer.onAudioBuffer(skipped)
        assertEquals(0, skipped.position())
        assertTrue(sink.windows.isEmpty())

        // Activate and feed 1024 frames -> centre should be at (4800 + 512) / 48000 = 110ms
        sink.active = true
        analyzer.onAudioBuffer(pcmFloatMonoSine(1024, sampleRate, 100.0, 0.8f))
        assertEquals(1, sink.windows.size)
        val expectedMs = (4800L + 512L) * 1000L / sampleRate
        assertEquals(expectedMs, sink.windows[0].offsetMs)
    }

    @Test
    fun unsupportedEncoding_skipsWithoutCrashingOrEmitting() {
        val sink = RecordingSink(active = true)
        val analyzer = M3eBeatAudioAnalyzer(sink)
        analyzer.onFlush(48000, 2, C.ENCODING_PCM_24BIT)

        val buf = ByteBuffer.allocate(4096)
        analyzer.onAudioBuffer(buf)
        assertTrue(sink.windows.isEmpty())
        assertEquals(0, buf.position())
    }

    @Test
    fun bassTrembleSmoothstep_andBandLevelMath() {
        assertEquals(0f, M3eBeatAudioAnalyzer.computeBassTrembleLevel(4.5f), 1e-6f)
        assertEquals(0f, M3eBeatAudioAnalyzer.computeBassTrembleLevel(4.7f), 1e-6f)
        assertEquals(0.5f, M3eBeatAudioAnalyzer.computeBassTrembleLevel(4.925f), 1e-4f)
        assertEquals(1f, M3eBeatAudioAnalyzer.computeBassTrembleLevel(5.15f), 1e-6f)
        assertEquals(1f, M3eBeatAudioAnalyzer.computeBassTrembleLevel(6.0f), 1e-6f)

        // Constant magnitude of 3+4i (=5.0) across all bins -> log1p(5.0)
        val re = FloatArray(16) { 3f }
        val im = FloatArray(16) { 4f }
        val level = M3eBeatAudioAnalyzer.bandLevel(re, im, binHz = 43.066406f, fromHz = 40f, toHz = 160f)
        assertEquals(Math.log1p(5.0).toFloat(), level, 1e-5f)
    }
}
