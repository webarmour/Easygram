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

    @Test
    fun midScreenMessageKeepsTopPinnedWhileExpandingDownward() {
        val anchor = EasygramChatTranscriptionUpdater.computeAnchorTop(
            currentCellTop = 600,
            oldCellBottom = 760,
            oldCellHeight = 160,
            newCellHeight = 1800,
            viewportTop = 250,
            viewportBottom = 2150,
            readingBandPx = 500,
            bottomEdgeTolerancePx = 22,
        )
        assertEquals(600, anchor)
    }

    @Test
    fun scrolledPastTopMessageKeepsNegativeTopPinned() {
        val anchor = EasygramChatTranscriptionUpdater.computeAnchorTop(
            currentCellTop = -600,
            oldCellBottom = 1800,
            oldCellHeight = 2400,
            newCellHeight = 2900,
            viewportTop = 250,
            viewportBottom = 2150,
            readingBandPx = 500,
            bottomEdgeTolerancePx = 22,
        )
        assertEquals(-600, anchor)
    }

    @Test
    fun bottomHuggingMessageRisesUpToReadingBandThenFreezesTop() {
        // Initial short growth: rises just enough to keep the first lines above the input bar.
        val first = EasygramChatTranscriptionUpdater.computeAnchorTop(
            currentCellTop = 1980,
            oldCellBottom = 2140,
            oldCellHeight = 160,
            newCellHeight = 260,
            viewportTop = 250,
            viewportBottom = 2150,
            readingBandPx = 500,
            bottomEdgeTolerancePx = 22,
        )
        assertEquals(1890, first)

        // Grows past readingBandPx: caps at viewportBottom - readingBandPx = 1650.
        val capped = EasygramChatTranscriptionUpdater.computeAnchorTop(
            currentCellTop = 1890,
            oldCellBottom = 2150,
            oldCellHeight = 260,
            newCellHeight = 900,
            viewportTop = 250,
            viewportBottom = 2150,
            readingBandPx = 500,
            bottomEdgeTolerancePx = 22,
        )
        assertEquals(1650, capped)

        // Subsequent growth after bottom passes viewportBottom: strictly stays pinned at 1650.
        val pinned = EasygramChatTranscriptionUpdater.computeAnchorTop(
            currentCellTop = 1650,
            oldCellBottom = 2550,
            oldCellHeight = 900,
            newCellHeight = 1400,
            viewportTop = 250,
            viewportBottom = 2150,
            readingBandPx = 500,
            bottomEdgeTolerancePx = 22,
        )
        assertEquals(1650, pinned)
    }

    @Test
    fun messagePeekingAtBottomWhileReadingOlderMessagesDoesNotJump() {
        val anchor = EasygramChatTranscriptionUpdater.computeAnchorTop(
            currentCellTop = 1950,
            oldCellBottom = 2800,
            oldCellHeight = 850,
            newCellHeight = 1100,
            viewportTop = 250,
            viewportBottom = 2150,
            readingBandPx = 500,
            bottomEdgeTolerancePx = 22,
        )
        assertEquals(1950, anchor)
    }

    @Test
    fun shrinkingCellNeverShiftsTopUpward() {
        val anchor = EasygramChatTranscriptionUpdater.computeAnchorTop(
            currentCellTop = 1900,
            oldCellBottom = 2150,
            oldCellHeight = 250,
            newCellHeight = 200,
            viewportTop = 250,
            viewportBottom = 2150,
            readingBandPx = 500,
            bottomEdgeTolerancePx = 22,
        )
        assertEquals(1900, anchor)
    }

    @Test
    fun tinySplitScreenViewportNeverPushesTopAboveViewportTop() {
        val anchor = EasygramChatTranscriptionUpdater.computeAnchorTop(
            currentCellTop = 380,
            oldCellBottom = 490,
            oldCellHeight = 110,
            newCellHeight = 600,
            viewportTop = 200,
            viewportBottom = 500,
            readingBandPx = 500,
            bottomEdgeTolerancePx = 22,
        )
        assertEquals(200, anchor)
    }
}
