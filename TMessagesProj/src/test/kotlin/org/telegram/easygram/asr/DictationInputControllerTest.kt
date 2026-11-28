/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.easygram.asr.DictationInputController.TapModeOutcome

class DictationInputControllerTest {

    @Test
    fun formatInsertedText_addsSpacesOnlyAroundNonWhitespaceNeighbors() {
        assertEquals("hello", DictationInputController.formatInsertedText("", 0, 0, "hello"))
        assertEquals(" world", DictationInputController.formatInsertedText("hello", 5, 5, "world"))
        assertEquals("world", DictationInputController.formatInsertedText("hello ", 6, 6, "world"))
        assertEquals("hello ", DictationInputController.formatInsertedText("world", 0, 0, "hello"))
        assertEquals("hello", DictationInputController.formatInsertedText(" world", 0, 0, "hello"))
        assertEquals(" mid ", DictationInputController.formatInsertedText("ab", 1, 1, "mid"))
        assertEquals(" mid ", DictationInputController.formatInsertedText("a b", 1, 2, "mid"))
        assertEquals("mid", DictationInputController.formatInsertedText("a x b", 2, 3, "mid"))
    }

    @Test
    fun computeSlideToCancelProgress_clampsAndUsesContainerFraction() {
        // 35% of 1000 = 350, capped by maxDistancePx = 280
        assertEquals(1f, DictationInputController.computeSlideToCancelProgress(500f, 500f, 1000, 280f), 1e-5f)
        assertEquals(0.5f, DictationInputController.computeSlideToCancelProgress(360f, 500f, 1000, 280f), 1e-5f)
        assertEquals(0f, DictationInputController.computeSlideToCancelProgress(100f, 500f, 1000, 280f), 1e-5f)
        assertEquals(1f, DictationInputController.computeSlideToCancelProgress(700f, 500f, 1000, 280f), 1e-5f)
        // Narrow container: 35% of 200 = 70 < 280
        assertEquals(0.5f, DictationInputController.computeSlideToCancelProgress(65f, 100f, 200, 280f), 1e-5f)
        // Zero-width container guarded by max(1f, ...)
        assertEquals(0f, DictationInputController.computeSlideToCancelProgress(99f, 100f, 0, 280f), 1e-5f)

        assertTrue(DictationInputController.shouldCancelOnRelease(0.44f))
        assertFalse(DictationInputController.shouldCancelOnRelease(0.45f))
    }

    @Test
    fun computeNextModeOnTap_cyclesVoiceVideoDictationAndRespectsRestrictions() {
        // Voice -> Video when video recording allowed
        assertEquals(
            TapModeOutcome.SWITCH_TO_VIDEO,
            DictationInputController.computeNextModeOnTap(
                isInVideoMode = false,
                hasRecordVideo = true,
                sendVoiceEnabled = true,
                sendRoundEnabled = true,
                forbidden = false,
                canUseDictation = true,
            ),
        )
        // Video -> Dictation when dictation available
        assertEquals(
            TapModeOutcome.SWITCH_TO_DICTATION,
            DictationInputController.computeNextModeOnTap(
                isInVideoMode = true,
                hasRecordVideo = true,
                sendVoiceEnabled = true,
                sendRoundEnabled = true,
                forbidden = false,
                canUseDictation = true,
            ),
        )
        // Video -> Voice when dictation unavailable
        assertEquals(
            TapModeOutcome.SWITCH_TO_VOICE,
            DictationInputController.computeNextModeOnTap(
                isInVideoMode = true,
                hasRecordVideo = true,
                sendVoiceEnabled = true,
                sendRoundEnabled = true,
                forbidden = false,
                canUseDictation = false,
            ),
        )
        // Forbidden media + dictation unavailable -> ban hint
        assertEquals(
            TapModeOutcome.SHOW_BAN_HINT,
            DictationInputController.computeNextModeOnTap(
                isInVideoMode = false,
                hasRecordVideo = true,
                sendVoiceEnabled = false,
                sendRoundEnabled = false,
                forbidden = true,
                canUseDictation = false,
            ),
        )
    }

    @Test
    fun computeRestrictionMode_forcesDictationAndRestoresSavedPrefs() {
        val forced = DictationInputController.computeRestrictionMode(
            forbidden = true,
            canUseDictation = true,
            previouslyForced = false,
            hasRecordVideo = true,
            savedDictationMode = { false },
            savedVideoMode = { false },
            currentDictationMode = false,
            currentVideoMode = true,
        )
        assertTrue(forced.dictationMode)
        assertTrue(forced.videoMode)
        assertTrue(forced.forcedByRestrictions)

        val restored = DictationInputController.computeRestrictionMode(
            forbidden = false,
            canUseDictation = true,
            previouslyForced = true,
            hasRecordVideo = true,
            savedDictationMode = { false },
            savedVideoMode = { true },
            currentDictationMode = true,
            currentVideoMode = false,
        )
        assertFalse(restored.dictationMode)
        assertTrue(restored.videoMode)
        assertFalse(restored.forcedByRestrictions)

        val unchanged = DictationInputController.computeRestrictionMode(
            forbidden = false,
            canUseDictation = true,
            previouslyForced = false,
            hasRecordVideo = true,
            savedDictationMode = { true },
            savedVideoMode = { true },
            currentDictationMode = false,
            currentVideoMode = false,
        )
        assertFalse(unchanged.dictationMode)
        assertFalse(unchanged.videoMode)
        assertFalse(unchanged.forcedByRestrictions)
    }

    @Test
    fun isMediaRecordingForbidden_andCircleHitTest() {
        assertTrue(
            DictationInputController.isMediaRecordingForbidden(
                voiceMessagesForbidden = true,
                hasChat = false,
                isInVideoMode = false,
                hasRecordVideo = true,
                canSendRoundVideo = true,
                canSendVoice = true,
            ),
        )
        assertFalse(
            DictationInputController.isMediaRecordingForbidden(
                voiceMessagesForbidden = false,
                hasChat = false,
                isInVideoMode = true,
                hasRecordVideo = false,
                canSendRoundVideo = false,
                canSendVoice = false,
            ),
        )
        assertTrue(
            DictationInputController.isMediaRecordingForbidden(
                voiceMessagesForbidden = false,
                hasChat = true,
                isInVideoMode = true,
                hasRecordVideo = true,
                canSendRoundVideo = false,
                canSendVoice = true,
            ),
        )
        assertFalse(
            DictationInputController.isMediaRecordingForbidden(
                voiceMessagesForbidden = false,
                hasChat = true,
                isInVideoMode = false,
                hasRecordVideo = false,
                canSendRoundVideo = false,
                canSendVoice = true,
            ),
        )

        assertTrue(DictationInputController.isWithinCircle(10f, 10f, 10f, 10f, 5f))
        assertTrue(DictationInputController.isWithinCircle(13f, 14f, 10f, 10f, 5f))
        assertFalse(DictationInputController.isWithinCircle(14f, 14f, 10f, 10f, 5f))
        assertEquals("currentModeDictationChannel", DictationInputController.dictationPrefKey(true))
        assertEquals("currentModeDictation", DictationInputController.dictationPrefKey(false))
        assertEquals("currentModeVideoChannel", DictationInputController.videoPrefKey(true))
        assertEquals("currentModeVideo", DictationInputController.videoPrefKey(false))
    }
}
