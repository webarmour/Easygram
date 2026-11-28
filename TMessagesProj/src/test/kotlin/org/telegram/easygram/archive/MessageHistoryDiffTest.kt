/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.archive

import org.junit.Assert.assertEquals
import org.junit.Test
import org.telegram.easygram.archive.MessageHistoryDiff.DiffChunk
import org.telegram.easygram.archive.MessageHistoryDiff.DiffOp

class MessageHistoryDiffTest {

    @Test
    fun tokenizeHandlesWordsWhitespacePunctuationAndEmojiSurrogatePairs() {
        val tokens = MessageHistoryDiff.tokenize("hello_world!  🚀😊")
        assertEquals(listOf("hello_world", "!", "  ", "🚀", "😊"), tokens)
    }

    @Test
    fun diffChunksPreservesPrefixSuffixAndFindsWordReplacement() {
        val chunks = MessageHistoryDiff.diffChunks("Привет старый мир!", "Привет новый мир!")
        assertEquals(
            listOf(
                DiffChunk(DiffOp.EQUAL, "Привет "),
                DiffChunk(DiffOp.REMOVED, "старый"),
                DiffChunk(DiffOp.ADDED, "новый"),
                DiffChunk(DiffOp.EQUAL, " мир!")
            ),
            chunks
        )
    }

    @Test
    fun diffChunksHandlesNullEmptyAndIdenticalTexts() {
        assertEquals(emptyList<DiffChunk>(), MessageHistoryDiff.diffChunks(null, ""))
        assertEquals(
            listOf(DiffChunk(DiffOp.ADDED, "new text")),
            MessageHistoryDiff.diffChunks(null, "new text")
        )
        assertEquals(
            listOf(DiffChunk(DiffOp.REMOVED, "old text")),
            MessageHistoryDiff.diffChunks("old text", null)
        )
        assertEquals(
            listOf(DiffChunk(DiffOp.EQUAL, "same text")),
            MessageHistoryDiff.diffChunks("same text", "same text")
        )
    }

    @Test
    fun diffChunksFallsBackToWholeBlockWhenLcsCellBudgetExceeded() {
        val chunks = MessageHistoryDiff.diffChunks(
            oldText = "start a b c end",
            newText = "start x y z end",
            maxLcsCells = 4
        )
        assertEquals(
            listOf(
                DiffChunk(DiffOp.EQUAL, "start "),
                DiffChunk(DiffOp.REMOVED, "a b c"),
                DiffChunk(DiffOp.ADDED, "x y z"),
                DiffChunk(DiffOp.EQUAL, " end")
            ),
            chunks
        )
    }
}
