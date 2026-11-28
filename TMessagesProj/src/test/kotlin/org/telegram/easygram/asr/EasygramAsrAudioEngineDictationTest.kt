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
import org.junit.Assert.assertTrue
import org.junit.Test

class EasygramAsrAudioEngineDictationTest {

    @Test
    fun resamplerPassthroughAndDownsamplePreserveDcAndLength() {
        val passthroughIn = FloatArray(1600) { i -> (i % 7) * 0.1f }
        val passthroughOut = EasygramAsrAudio.Output(16000, 1600)
        passthroughOut.write(passthroughIn, passthroughIn.size)
        val passthrough = passthroughOut.finish()
        assertArrayEquals(passthroughIn, passthrough, 1e-6f)

        // 48 kHz constant 0.5f -> 16 kHz should have ~1/3 samples and settle at 0.5f after filter warm-up
        val in48k = FloatArray(4800) { 0.5f }
        val out16k = EasygramAsrAudio.Output(48000, 1600)
        out16k.write(in48k, in48k.size)
        val resampled = out16k.finish()
        assertEquals(1600, resampled.size)
        for (i in 100 until resampled.size) {
            assertEquals(0.5f, resampled[i], 1e-3f)
        }
    }

    @Test
    fun outputBufferGrowsAndKeepsSmallTailSlack() {
        val out = EasygramAsrAudio.Output(16000, 1024)
        val chunk = FloatArray(1000) { 0.25f }
        out.write(chunk, chunk.size)
        // Slack is 24 <= 256: returns backing array without reallocation
        val finished = out.finish()
        assertEquals(1024, finished.size)
        assertEquals(0.25f, finished[999], 1e-6f)
        assertEquals(0f, finished[1000], 1e-6f)

        // Growing past initial capacity and leaving > 256 slack trims to exact size
        val growing = EasygramAsrAudio.Output(16000, 1024)
        val data = FloatArray(2000) { 0.75f }
        growing.write(data, data.size)
        val trimmed = growing.finish()
        assertEquals(2000, trimmed.size)
        assertEquals(0.75f, trimmed[1999], 1e-6f)
    }

    @Test
    fun segmentEndFindsQuietestWindowAndRespectsShortAudio() {
        val rate = EasygramAsrAudio.SAMPLE_RATE
        // Short audio returns samples.size directly
        val shortSamples = FloatArray(10 * rate) { 0.5f }
        assertEquals(shortSamples.size, findAsrSegmentEnd(shortSamples, 0, 15, 25, rate))

        // Long audio with silence injected around 18s should split near 18s
        val longSamples = FloatArray(30 * rate) { 0.8f }
        val quietStart = 18 * rate
        val quietEnd = quietStart + rate / 5
        for (i in quietStart until quietEnd) {
            longSamples[i] = 0f
        }
        val split = findAsrSegmentEnd(longSamples, 0, 15, 25, rate)
        assertTrue("Expected split inside silent gap, got $split", split in quietStart..quietEnd)
    }

    @Test
    fun postProcessNormalizesWhitespaceAndCapitalizesWhenNoPunctuation() {
        assertEquals("Привет мир", postProcessAsrText(hasPunctuation = false, text = "  привет   мир \n "))
        assertEquals("hello world.", postProcessAsrText(hasPunctuation = true, text = "  hello\tworld.  "))
        assertEquals("", postProcessAsrText(hasPunctuation = false, text = "   "))
    }

    @Test
    fun dictationQuietSplitSelectsSilentFrameNearChunkTail() {
        val rate = EasygramAsrAudio.SAMPLE_RATE
        val chunk = FloatArray(2 * rate) { 0.6f }
        val frame = rate / 50 // 320 samples
        val silentOffset = chunk.size - 5 * frame
        for (i in silentOffset until silentOffset + frame) {
            chunk[i] = 0f
        }
        val split = EasygramDictation.quietSplit(chunk, rate)
        assertEquals(silentOffset + frame / 2, split)
    }
}
