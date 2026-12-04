/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EasygramChatTranscriptionUpdaterTest {

    @Test
    fun idleRecyclerViewNeverDefers() {
        assertFalse(
            EasygramChatTranscriptionUpdater.shouldDeferUpdate(
                isScrolling = false,
                isFinal = false,
                hasVisibleCell = true,
                isAlreadyOpen = true,
            ),
        )
        assertFalse(
            EasygramChatTranscriptionUpdater.shouldDeferUpdate(
                isScrolling = false,
                isFinal = false,
                hasVisibleCell = false,
                isAlreadyOpen = false,
            ),
        )
    }

    @Test
    fun initialOpenWhileScrollingIsNotDeferred() {
        assertFalse(
            EasygramChatTranscriptionUpdater.shouldDeferUpdate(
                isScrolling = true,
                isFinal = false,
                hasVisibleCell = true,
                isAlreadyOpen = false,
            ),
        )
    }

    @Test
    fun finalUpdateWhileScrollingIsNotDeferred() {
        assertFalse(
            EasygramChatTranscriptionUpdater.shouldDeferUpdate(
                isScrolling = true,
                isFinal = true,
                hasVisibleCell = true,
                isAlreadyOpen = true,
            ),
        )
        assertFalse(
            EasygramChatTranscriptionUpdater.shouldDeferUpdate(
                isScrolling = true,
                isFinal = true,
                hasVisibleCell = false,
                isAlreadyOpen = false,
            ),
        )
    }

    @Test
    fun streamingChunkWhileScrollingDefersForAlreadyOpenOrOffscreen() {
        assertTrue(
            EasygramChatTranscriptionUpdater.shouldDeferUpdate(
                isScrolling = true,
                isFinal = false,
                hasVisibleCell = true,
                isAlreadyOpen = true,
            ),
        )
        assertTrue(
            EasygramChatTranscriptionUpdater.shouldDeferUpdate(
                isScrolling = true,
                isFinal = false,
                hasVisibleCell = false,
                isAlreadyOpen = false,
            ),
        )
    }
}
