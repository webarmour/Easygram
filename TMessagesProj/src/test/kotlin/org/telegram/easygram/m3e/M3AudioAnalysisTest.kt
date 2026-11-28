/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3AudioAnalysisTest {

    private class FakeTimeSource(
        var nowMs: Long = 1000L,
        var posMs: Long = 0L
    ) : MusicBeatTracker.TimeSource {
        override fun elapsedRealtime(): Long = nowMs
        override fun audioPositionMs(): Long = posMs
    }

    @Test
    fun waveformNormalize_handlesSilenceAndDynamicsAndCacheRoundTrip() {
        // All silence -> all zeros
        val silent = AudioWaveformGenerator.normalize(DoubleArray(10) { 1e-5 })
        assertArrayEquals(FloatArray(10), silent, 1e-6f)

        // Quiet + loud + silence mix: silence stays 0, quiet >= 0.04, loudest reaches 1.0
        val rms = DoubleArray(40) { i ->
            when {
                i < 5 -> 0.0
                i < 20 -> 0.02
                else -> 0.8
            }
        }
        val levels = AudioWaveformGenerator.normalize(rms)
        for (i in 0 until 5) assertEquals(0f, levels[i], 1e-6f)
        assertTrue(levels[10] in 0.04f..0.2f)
        assertEquals(1f, levels[35], 1e-5f)

        // Disk cache encode/decode round-trip within 1/255 quantization error
        val encoded = AudioWaveformGenerator.encodeCacheBytes(levels)
        val decoded = AudioWaveformGenerator.decodeCacheBytes(encoded)
        assertEquals(levels.size, decoded.size)
        for (i in levels.indices) {
            assertEquals(levels[i], decoded[i], 1f / 255f + 1e-5f)
        }
    }

    @Test
    fun drumOnsetDetector_detectsKickPeakAndRespectsRefractory() {
        val detector = DrumOnsetDetector()
        val binHz = 44100f / 1024f // ~43.07 Hz/bin
        val bins = 512
        val baseline = FloatArray(bins) { 0.1f }

        // Prime > HISTORY/2 windows of steady background
        var t = 0L
        for (w in 0 until 40) {
            val hits = detector.process(t, baseline, binHz)
            assertEquals(0f, hits[DrumOnsetDetector.KICK], 1e-6f)
            assertEquals(0f, hits[DrumOnsetDetector.SNARE], 1e-6f)
            assertEquals(0f, hits[DrumOnsetDetector.HAT], 1e-6f)
            t += 23L
        }

        // Inject a strong kick burst (40..250 Hz -> bins 1..6)
        val kickFrame = baseline.clone()
        for (b in 1..6) kickFrame[b] = 5.0f
        detector.process(t, kickFrame, binHz) // candidate queued (1-window look-ahead)
        t += 23L
        val afterKick = detector.process(t, baseline, binHz)
        assertTrue("Expected kick hit >= 0.3, got ${afterKick[DrumOnsetDetector.KICK]}", afterKick[DrumOnsetDetector.KICK] >= 0.3f)

        // Immediate second kick within 110ms refractory window should be suppressed
        t += 23L
        detector.process(t, kickFrame, binHz)
        t += 23L
        val suppressed = detector.process(t, baseline, binHz)
        assertEquals(0f, suppressed[DrumOnsetDetector.KICK], 1e-6f)
    }

    @Test
    fun drumOnsetDetector_rejectsClapWhenHatDominated() {
        val detector = DrumOnsetDetector()
        val binHz = 44100f / 1024f
        val bins = 512
        val baseline = FloatArray(bins) { 0.1f }

        var t = 0L
        for (w in 0 until 40) {
            detector.process(t, baseline, binHz)
            t += 23L
        }

        // Hat-dominated transient (6..12 kHz huge, small spillover into 1..6 kHz, no body 180..400 Hz)
        val hatFrame = baseline.clone()
        val midStart = (1000f / binHz).toInt()
        val midEnd = (6000f / binHz).toInt()
        val hatStart = (6000f / binHz).toInt()
        val hatEnd = (12000f / binHz).toInt()
        for (b in midStart..midEnd) hatFrame[b] = 0.6f
        for (b in hatStart..hatEnd) hatFrame[b] = 4.0f

        detector.process(t, hatFrame, binHz)
        t += 23L
        val hits = detector.process(t, baseline, binHz)
        assertTrue("Expected hat hit", hits[DrumOnsetDetector.HAT] >= 0.3f)
        assertEquals("Clap/snare should be rejected when hat-dominated", 0f, hits[DrumOnsetDetector.SNARE], 1e-6f)
    }

    @Test
    fun musicBeatTracker_pumpsTimelineDecaysHitsAndSelfHealsAnchor() {
        val clock = FakeTimeSource(nowMs = 5000L, posMs = 1000L)
        val tracker = MusicBeatTracker(clock)

        assertFalse(tracker.isActive())
        tracker.markInterest()
        assertTrue(tracker.isActive())

        tracker.resetTimeline(generation = 1, positionMs = 1000L)
        // Wrong generation ignored
        tracker.enqueue(generation = 2, offsetMs = 0L, level = 0.9f, bassLevel = 0.8f, kick = 1f, snare = 0f, hat = 0f)
        assertEquals(0f, tracker.pulse, 1e-6f)

        // Enqueue hit at offset 0 (t=1000ms)
        tracker.enqueue(generation = 1, offsetMs = 0L, level = 0.8f, bassLevel = 0.6f, kick = 0.9f, snare = 0f, hat = 0f)
        assertEquals(0.9f, tracker.getHit(DrumOnsetDetector.KICK), 1e-5f)
        assertEquals(0.9f, tracker.pulse, 1e-5f)
        assertTrue(tracker.energy > 0.3f)
        assertTrue(tracker.bassTremble > 0.1f)

        // Advance wall clock by 170ms (1 kick decay constant -> ~1/e)
        clock.nowMs += 170L
        assertEquals(0.9f * Math.exp(-1.0).toFloat(), tracker.getHit(DrumOnsetDetector.KICK), 1e-4f)

        // Stale fade-out after > 800ms with no new audio windows
        clock.nowMs += 900L
        assertEquals(0f, tracker.energy, 1e-6f)
        assertEquals(0f, tracker.bassTremble, 1e-6f)

        // Self-heal anchor when head is > 2500ms ahead of playback position
        tracker.resetTimeline(generation = 2, positionMs = 10_000L)
        tracker.enqueue(generation = 2, offsetMs = 0L, level = 1f, bassLevel = 1f, kick = 0f, snare = 0.8f, hat = 0f)
        clock.posMs = 1000L // head is 9000ms ahead -> should re-anchor and apply immediately
        assertTrue("Self-heal should re-anchor and fire snare hit", tracker.getHit(DrumOnsetDetector.SNARE) > 0.7f)
    }
}
