/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.tgnet.TLRPC

class ChatExportStorageTest {

    @Test
    fun sanitizeFilename_stripsUnsafeCharactersAndCollapsesUnderscores() {
        assertEquals("", ChatExportStorage.sanitizeFilename(null))
        assertEquals("", ChatExportStorage.sanitizeFilename("   "))
        assertEquals("My_Chat_2026", ChatExportStorage.sanitizeFilename(" /My: Chat*? #2026% "))
    }

    @Test
    fun makeUniqueArchiveFileName_deduplicatesCaseInsensitivelyAndAddsExtension() {
        val used = HashSet<String>()
        val msg = TLRPC.TL_message().apply { id = 42 }
        val d1 = ExportMediaDescriptor(
            message = msg,
            messageKey = "1_42",
            kind = ExportMediaKind.DOCUMENT,
            photo = null,
            photoSize = null,
            document = null,
            displayName = "Report",
            extension = "pdf",
            mimeType = "application/pdf",
            sizeBytes = 100L,
            durationSec = 0,
            stickerEmoji = "",
            isTtlMedia = false
        )
        val d2 = ExportMediaDescriptor(
            message = msg,
            messageKey = "1_42",
            kind = ExportMediaKind.DOCUMENT,
            photo = null,
            photoSize = null,
            document = null,
            displayName = "report",
            extension = "pdf",
            mimeType = "application/pdf",
            sizeBytes = 100L,
            durationSec = 0,
            stickerEmoji = "",
            isTtlMedia = false
        )

        assertEquals("42_Report.pdf", ChatExportStorage.makeUniqueArchiveFileName(d1, used))
        assertEquals("42_report_1.pdf", ChatExportStorage.makeUniqueArchiveFileName(d2, used))
    }

    @Test
    fun makeUniqueArchiveFileName_truncatesVeryLongNamesKeepingExtension() {
        val used = HashSet<String>()
        val msg = TLRPC.TL_message().apply { id = 7 }
        val longName = "a".repeat(120) + ".mp4"
        val desc = ExportMediaDescriptor(
            message = msg,
            messageKey = "1_7",
            kind = ExportMediaKind.VIDEO,
            photo = null,
            photoSize = null,
            document = null,
            displayName = longName,
            extension = "mp4",
            mimeType = "video/mp4",
            sizeBytes = 100L,
            durationSec = 10,
            stickerEmoji = "",
            isTtlMedia = false
        )

        val result = ChatExportStorage.makeUniqueArchiveFileName(desc, used)
        assertTrue(result.length <= 80)
        assertTrue(result.endsWith(".mp4"))
    }

    @Test
    fun buildOutputFileName_usesFallbackTitleAndDateRange() {
        val config = ChatExportConfig(
            currentAccount = 0,
            dialogId = -10012345L,
            mergeDialogId = 0L,
            topicId = 0L,
            isTopic = false,
            isSavedMode = false,
            chatTitle = "///",
            chatSubtitle = "",
            startDateSec = 1_704_067_200, // 2024-01-01 UTC
            endDateSec = 1_704_153_600,   // 2024-01-02 UTC
            periodDescription = "",
            includeMedia = true
        )

        val name = ChatExportStorage.buildOutputFileName(config, "zip")
        assertTrue(name.startsWith("export_chat_10012345_"))
        assertTrue(name.endsWith(".zip"))
    }
}
