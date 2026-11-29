/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.easygram.archive.MessageHistoryDialog
import org.telegram.tgnet.TLRPC

class ChatActivityDelegatesTest {

    @Test
    fun swipeDelete_progressHapticsAndThresholds() {
        assertEquals(0f, SwipeDeleteController.computeDeleteProgress(-100f, 115f, 60f), 1e-5f)
        assertEquals(0.5f, SwipeDeleteController.computeDeleteProgress(-145f, 115f, 60f), 1e-5f)
        assertEquals(1f, SwipeDeleteController.computeDeleteProgress(-200f, 115f, 60f), 1e-5f)

        assertEquals(60, SwipeDeleteController.computeHapticAmplitude(0f))
        assertEquals(150, SwipeDeleteController.computeHapticAmplitude(0.5f))
        assertEquals(240, SwipeDeleteController.computeHapticAmplitude(1.5f))

        assertTrue(SwipeDeleteController.isWithinRevokeWindow(1000, 900, 100))
        assertFalse(SwipeDeleteController.isWithinRevokeWindow(1001, 900, 100))

        assertTrue(SwipeDeleteController.shouldTriggerSwipeDelete(true, -175f, 175f))
        assertFalse(SwipeDeleteController.shouldTriggerSwipeDelete(true, -174.9f, 175f))
        assertFalse(SwipeDeleteController.shouldTriggerSwipeDelete(false, -200f, 175f))
    }

    @Test
    fun swipeDelete_interceptsAndBuffersOnlyPendingIds() {
        val controller = SwipeDeleteController()
        // Without pending IDs, notifications pass through
        assertFalse(controller.interceptDeletedNotification(listOf(1, 2), true, arrayOf("payload")))
        assertNull(controller.consumePendingNotification())
    }

    @Test
    fun externalMediaSender_mimeHelpers() {
        assertTrue(ExternalMediaSender.isVideoMimeType("video/mp4"))
        assertTrue(ExternalMediaSender.isVideoMimeType("video/quicktime"))
        assertFalse(ExternalMediaSender.isVideoMimeType("image/jpeg"))
        assertFalse(ExternalMediaSender.isVideoMimeType(null))

        assertEquals("image/png", ExternalMediaSender.resolvePhotoMimeType("image/png"))
        assertEquals("image/jpeg", ExternalMediaSender.resolvePhotoMimeType(null))
    }

    @Test
    fun messageHistoryDialog_deduplicatesNonContentUpdatesAndReversesOrder() {
        val v1 = TLRPC.TL_message().apply {
            message = "first"
            edit_date = 0
            date = 100
        }
        val v2OldViews = TLRPC.TL_message().apply {
            message = "second"
            edit_date = 200
            date = 100
            views = 5
        }
        val v2NewViews = TLRPC.TL_message().apply {
            message = "second"
            edit_date = 200
            date = 100
            views = 12
        }
        val v3WithPhoto = TLRPC.TL_message().apply {
            message = "second"
            edit_date = 200
            date = 100
            media = TLRPC.TL_messageMediaPhoto()
        }

        // Storage returns newest first: [v3WithPhoto, v2NewViews, v2OldViews, v1]
        val result = MessageHistoryDialog.deduplicateVersions(listOf(v3WithPhoto, v2NewViews, v2OldViews, v1))
        assertEquals(3, result.size)
        assertEquals("first", result[0].message)
        // Consecutive duplicate keeps the later snapshot (v2NewViews with views=12)
        assertEquals("second", result[1].message)
        assertEquals(12, result[1].views)
        assertNull(result[1].media)
        // Media change is preserved as a separate version
        assertNotNull(result[2].media)
    }

    @Test
    fun messageHistoryDialog_collapsesSnapshotsWithDifferentEditDates() {
        val original = TLRPC.TL_message().apply { message = "first" }
        val edited = TLRPC.TL_message().apply { message = "second" }
        val confirmed = TLRPC.TL_message().apply {
            message = "second"
            media = TLRPC.TL_messageMediaEmpty()
            edit_date = 200
        }
        val reverted = TLRPC.TL_message().apply {
            message = "first"
            edit_date = 300
            localArchiveDeleted = true
        }

        assertEquals(listOf(original, confirmed), MessageHistoryDialog.deduplicateVersions(
            listOf(confirmed, edited, original),
        ))
        assertEquals(listOf(original, confirmed, reverted), MessageHistoryDialog.deduplicateVersions(
            listOf(reverted, confirmed, edited, original),
        ))
    }

    @Test
    fun messageHistoryDialog_keepsFormattingAndAttachmentEdits() {
        val original = TLRPC.TL_message().apply {
            message = "caption"
            media = TLRPC.TL_messageMediaPhoto().apply {
                photo = TLRPC.TL_photo().apply { id = 123L }
            }
        }
        val formatted = TLRPC.TL_message().apply {
            message = "caption"
            media = original.media
            entities.add(TLRPC.TL_messageEntityBold().apply { length = 7 })
        }
        val replaced = TLRPC.TL_message().apply {
            message = "caption"
            media = TLRPC.TL_messageMediaPhoto().apply {
                photo = TLRPC.TL_photo().apply { id = 456L }
            }
            entities.add(TLRPC.TL_messageEntityBold().apply { length = 7 })
        }
        val confirmed = TLRPC.TL_message().apply {
            message = "caption"
            media = TLRPC.TL_messageMediaPhoto().apply {
                photo = TLRPC.TL_photo().apply { id = 456L }
            }
            entities.add(TLRPC.TL_messageEntityBold().apply { length = 7 })
            edit_date = 200
        }

        assertEquals(listOf(original, formatted, confirmed), MessageHistoryDialog.deduplicateVersions(
            listOf(confirmed, replaced, formatted, original),
        ))
    }

    @Test
    fun chatHeaderSwapHelper_computesSwapAndMargins() {
        assertTrue(ChatHeaderSwapHelper.shouldSwapCallForSearch(true, hasSearchIconItem = true, isOtherPrivateUser = true))
        assertFalse(ChatHeaderSwapHelper.shouldSwapCallForSearch(false, hasSearchIconItem = true, isOtherPrivateUser = true))
        assertFalse(ChatHeaderSwapHelper.shouldSwapCallForSearch(true, hasSearchIconItem = false, isOtherPrivateUser = true))
        assertFalse(ChatHeaderSwapHelper.shouldSwapCallForSearch(true, hasSearchIconItem = true, isOtherPrivateUser = false))

        assertEquals(92, ChatHeaderSwapHelper.computeAvatarRightMarginDp(true))
        assertEquals(52, ChatHeaderSwapHelper.computeAvatarRightMarginDp(false))
    }
}
