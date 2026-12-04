/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EasygramTranscriptionRevealTest {

    @Test
    fun durationClampsBetweenMinimumAndMaximum() {
        assertEquals(650L, EasygramTranscriptionReveal.computeRevealDuration(0))
        assertEquals(650L, EasygramTranscriptionReveal.computeRevealDuration(10))
        assertEquals(1120L, EasygramTranscriptionReveal.computeRevealDuration(50))
        assertEquals(2100L, EasygramTranscriptionReveal.computeRevealDuration(500))

        assertEquals(480L, EasygramTranscriptionReveal.computeChunkDuration(0))
        assertEquals(480L, EasygramTranscriptionReveal.computeChunkDuration(10))
        assertEquals(900L, EasygramTranscriptionReveal.computeChunkDuration(50))
        assertEquals(1400L, EasygramTranscriptionReveal.computeChunkDuration(500))
    }

    @Test
    fun expirationChecksPendingTimeoutAndActiveSettleWindow() {
        // Pending (start < 0): expires strictly after 15_000 ms
        assertFalse(EasygramTranscriptionReveal.isRunExpired(1_000L, -1L, 0L, 16_000L))
        assertTrue(EasygramTranscriptionReveal.isRunExpired(1_000L, -1L, 0L, 16_001L))

        // Active: expires strictly after duration + SETTLE_MS
        assertFalse(EasygramTranscriptionReveal.isRunExpired(1_000L, 2_000L, 1_000L, 3_420L))
        assertTrue(EasygramTranscriptionReveal.isRunExpired(1_000L, 2_000L, 1_000L, 3_421L))
    }

    @Test
    fun scramblePreservesScriptCaseAndDigitsDeterministically() {
        val cyrLower = EasygramTranscriptionReveal.scrambleChar('п', 3, 5L)
        assertTrue(cyrLower in 'а'..'я')

        val cyrUpper = EasygramTranscriptionReveal.scrambleChar('П', 3, 5L)
        assertTrue(cyrUpper in 'А'..'Я')

        val latLower = EasygramTranscriptionReveal.scrambleChar('h', 3, 5L)
        assertTrue(latLower in 'a'..'z')

        val latUpper = EasygramTranscriptionReveal.scrambleChar('H', 3, 5L)
        assertTrue(latUpper in 'A'..'Z')

        val digit = EasygramTranscriptionReveal.scrambleChar('7', 3, 5L)
        assertTrue(digit in '0'..'9')

        // Deterministic hash & progress
        assertEquals(cyrLower, EasygramTranscriptionReveal.scrambleChar('п', 3, 5L))
        assertTrue(EasygramTranscriptionReveal.revealHash(-12345) >= 0)
        assertEquals(0f, EasygramTranscriptionReveal.computeWordProgress(120f, 500f, 0f, 0), 1e-6f)
        assertEquals(1f, EasygramTranscriptionReveal.computeWordProgress(540f, 500f, 0f, 0), 1e-6f)
    }
}
