/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.easygram.roundvideo.ui.EasygramInstantCameraView

class RoundVideoSessionControllerTest {

    @Test
    fun maxDurationDelay_leaves500msSafetyMarginAndNeverNegative() {
        assertEquals(59_500L, RoundVideoSessionController.computeMaxDurationDelayMs(60_000L, 0L))
        assertEquals(29_500L, RoundVideoSessionController.computeMaxDurationDelayMs(30_000L, 0L))
        assertEquals(19_500L, RoundVideoSessionController.computeMaxDurationDelayMs(60_000L, 40_000L))
        assertEquals(0L, RoundVideoSessionController.computeMaxDurationDelayMs(30_000L, 29_700L))
        assertEquals(0L, RoundVideoSessionController.computeMaxDurationDelayMs(30_000L, 35_000L))
    }

    @Test
    fun recordStoppedReason_matchesTelegramStopStates() {
        assertEquals(4, RoundVideoSessionController.computeRecordStoppedReason(0L, 3))
        assertEquals(4, RoundVideoSessionController.computeRecordStoppedReason(799L, 1))
        assertEquals(2, RoundVideoSessionController.computeRecordStoppedReason(800L, 3))
        assertEquals(5, RoundVideoSessionController.computeRecordStoppedReason(800L, 1))
        assertEquals(5, RoundVideoSessionController.computeRecordStoppedReason(5_000L, 2))
    }

    @Test
    fun zoomReleaseDuration_skipsTinyDeltaAndClampsBetween500And800Ms() {
        assertNull(RoundVideoSessionController.computeZoomReleaseDurationMs(1.0f, 1.0f))
        assertNull(RoundVideoSessionController.computeZoomReleaseDurationMs(2.0f, 2.0005f))
        assertEquals(500L, RoundVideoSessionController.computeZoomReleaseDurationMs(1.5f, 1.0f))
        assertEquals(700L, RoundVideoSessionController.computeZoomReleaseDurationMs(3.5f, 1.0f))
        assertEquals(800L, RoundVideoSessionController.computeZoomReleaseDurationMs(6.0f, 1.0f))
    }

    @Test
    fun telegramRoundVideoDimensionLimit_allows1280AndRejectsLarger() {
        assertFalse(RoundVideoSessionController.exceedsTelegramRoundVideoLimit(720, 720))
        assertFalse(RoundVideoSessionController.exceedsTelegramRoundVideoLimit(1280, 1280))
        assertTrue(RoundVideoSessionController.exceedsTelegramRoundVideoLimit(1281, 1280))
        assertTrue(RoundVideoSessionController.exceedsTelegramRoundVideoLimit(1280, 1440))
    }

    @Test
    fun touchInterceptBounds_onlyInsidePreviewContainer() {
        assertTrue(RoundVideoSessionController.shouldInterceptTouchCoords(100f, 200f, 100f, 200f, 300, 300))
        assertTrue(RoundVideoSessionController.shouldInterceptTouchCoords(399.9f, 499.9f, 100f, 200f, 300, 300))
        assertFalse(RoundVideoSessionController.shouldInterceptTouchCoords(99.9f, 250f, 100f, 200f, 300, 300))
        assertFalse(RoundVideoSessionController.shouldInterceptTouchCoords(400f, 250f, 100f, 200f, 300, 300))
        assertFalse(RoundVideoSessionController.shouldInterceptTouchCoords(250f, 500f, 100f, 200f, 300, 300))
    }

    @Test
    fun buildVideoEditedInfo_populatesRoundVideoFlagsAndPositiveMinimums() {
        val info = RoundVideoSessionController.buildVideoEditedInfo(
            path = "/tmp/round.mp4",
            fileLength = 123_456L,
            width = 720,
            height = 720,
            durationMs = 4_250L,
            frameRate = 30,
        )
        assertTrue(info.roundVideo)
        assertEquals(-1L, info.startTime)
        assertEquals(-1L, info.endTime)
        assertEquals("/tmp/round.mp4", info.originalPath)
        assertEquals(4_250L, info.estimatedDuration)
        assertEquals(123_456L, info.estimatedSize)
        assertEquals(30, info.framerate)
        assertEquals(720, info.resultWidth)
        assertEquals(720, info.originalWidth)
        assertEquals(720, info.resultHeight)
        assertEquals(720, info.originalHeight)

        val zeroFallbacks = RoundVideoSessionController.buildVideoEditedInfo(
            path = "/tmp/zero.mp4",
            fileLength = 0L,
            width = 360,
            height = 360,
            durationMs = 0L,
            frameRate = 30,
        )
        assertEquals(1L, zeroFallbacks.estimatedDuration)
        assertEquals(1L, zeroFallbacks.estimatedSize)
    }

    @Test
    fun remainingFileSizeBudget_staysBelowTelegram12MiBLimit() {
        assertTrue(RoundVideoSessionController.SAFE_ROUND_VIDEO_MAX_BYTES < RoundVideoSessionController.TELEGRAM_ROUND_VIDEO_MAX_BYTES)
        assertEquals(
            RoundVideoSessionController.SAFE_ROUND_VIDEO_MAX_BYTES,
            RoundVideoSessionController.computeRemainingFileSizeBudget(0L),
        )
        val afterFirstSegment = RoundVideoSessionController.computeRemainingFileSizeBudget(6_000_000L)
        assertEquals(
            RoundVideoSessionController.SAFE_ROUND_VIDEO_MAX_BYTES - 6_000_000L - RoundVideoSessionController.MERGE_OVERHEAD_RESERVE_BYTES,
            afterFirstSegment,
        )
        assertEquals(0L, RoundVideoSessionController.computeRemainingFileSizeBudget(12_000_000L))
    }

    @Test
    fun rightVerticalButtonsTranslation_alignsWithLockColumnAndClearsViewOnce() {
        // 1px == 1dp scale for readable assertions.
        val islandPx = 44
        val padPx = 3
        val vmRowGapPx = 16
        val viewOnceClearancePx = 20
        val buttonsHeightPx = (islandPx + 2 * padPx) * 2 + (16 - 2 * padPx) // 50 + 10 + 50 = 110
        val lockCx = 360
        val lockCy = 700
        val minY = 40

        val (tx, ty) = EasygramInstantCameraView.computeRightVerticalButtonsTranslation(
            localLockCx = lockCx,
            localLockCy = lockCy,
            buttonsHeightPx = buttonsHeightPx,
            islandPx = islandPx,
            islandPadPx = padPx,
            vmRowGapPx = vmRowGapPx,
            viewOnceClearancePx = viewOnceClearancePx,
            minY = minY,
        )

        // Horizontal center of the 50dp-wide column must match lockCx (360).
        val columnCenterX = tx + (islandPx + 2 * padPx) / 2f
        assertEquals(lockCx.toFloat(), columnCenterX, 0.01f)

        // View-once visual top is lockCy - 22 - 16 - 44 = 618.
        // Switch camera visual bottom is ty + buttonsHeightPx - padPx = 618 - 20 = 598.
        val viewOnceTop = lockCy - islandPx / 2f - vmRowGapPx - islandPx
        val switchVisualBottom = ty + buttonsHeightPx - padPx
        assertEquals(viewOnceTop - viewOnceClearancePx, switchVisualBottom, 0.01f)
        assertTrue(switchVisualBottom < viewOnceTop)

        // Clamps to minY on very short screens so buttons never go off-screen.
        val (_, clampedTy) = EasygramInstantCameraView.computeRightVerticalButtonsTranslation(
            localLockCx = lockCx,
            localLockCy = 150,
            buttonsHeightPx = buttonsHeightPx,
            islandPx = islandPx,
            islandPadPx = padPx,
            vmRowGapPx = vmRowGapPx,
            viewOnceClearancePx = viewOnceClearancePx,
            minY = minY,
        )
        assertEquals(minY.toFloat(), clampedTy, 0.01f)
    }
}
