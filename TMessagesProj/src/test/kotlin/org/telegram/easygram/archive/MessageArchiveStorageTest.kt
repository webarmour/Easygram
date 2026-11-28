/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.tgnet.TLRPC
import java.io.File
import java.nio.file.Files

class MessageArchiveStorageTest {

    @Test
    fun pageRange_loadType0_newestAndOlderPages() {
        var queriedAbove = false
        val newest = MessageArchiveStorage.computeArchivePageRange(
            loadType = 0,
            maxId = 0,
            count = 30,
            minLoaded = 100,
            maxLoaded = 130,
            reachedOldest = false,
            hasCachedAbove = {
                queriedAbove = true
                false
            },
        )
        assertFalse(queriedAbove)
        assertEquals(MessageArchiveStorage.ArchivePageRange(100L, Int.MAX_VALUE.toLong(), 30), newest)

        val boundedOlder = MessageArchiveStorage.computeArchivePageRange(
            loadType = 0,
            maxId = 200,
            count = 30,
            minLoaded = 150,
            maxLoaded = 199,
            reachedOldest = false,
            hasCachedAbove = { true },
        )
        assertEquals(MessageArchiveStorage.ArchivePageRange(150L, 199L, 500), boundedOlder)

        val reachedOldest = MessageArchiveStorage.computeArchivePageRange(
            loadType = 0,
            maxId = 150,
            count = 30,
            minLoaded = 10,
            maxLoaded = 149,
            reachedOldest = true,
            hasCachedAbove = { true },
        )
        assertEquals(MessageArchiveStorage.ArchivePageRange(1L, 149L, 30), reachedOldest)
    }

    @Test
    fun pageRange_loadType1_andAroundPages() {
        val newerBounded = MessageArchiveStorage.computeArchivePageRange(
            loadType = 1,
            maxId = 100,
            count = 20,
            minLoaded = 101,
            maxLoaded = 120,
            reachedOldest = false,
            hasCachedAbove = { mid -> mid == 120 },
        )
        assertEquals(MessageArchiveStorage.ArchivePageRange(101L, 120L, 500), newerBounded)

        val newerOpenTop = MessageArchiveStorage.computeArchivePageRange(
            loadType = 1,
            maxId = 100,
            count = 20,
            minLoaded = 101,
            maxLoaded = 120,
            reachedOldest = false,
            hasCachedAbove = { false },
        )
        assertEquals(MessageArchiveStorage.ArchivePageRange(101L, Int.MAX_VALUE.toLong(), 20), newerOpenTop)

        val aroundBounded = MessageArchiveStorage.computeArchivePageRange(
            loadType = 2,
            maxId = 50,
            count = 25,
            minLoaded = 40,
            maxLoaded = 60,
            reachedOldest = false,
            hasCachedAbove = { true },
        )
        assertEquals(MessageArchiveStorage.ArchivePageRange(40L, 60L, 500), aroundBounded)
    }

    @Test
    fun pageRange_emptyPageAndOverflowGuards() {
        var queriedAbove = false
        val emptyLoad0 = MessageArchiveStorage.computeArchivePageRange(
            loadType = 0,
            maxId = 10,
            count = 0,
            minLoaded = Int.MAX_VALUE,
            maxLoaded = 0,
            reachedOldest = false,
            hasCachedAbove = {
                queriedAbove = true
                true
            },
        )
        assertFalse(queriedAbove)
        assertEquals(MessageArchiveStorage.ArchivePageRange(1L, 9L, 1), emptyLoad0)

        // maxId == Int.MAX_VALUE with loadType == 1 must not overflow into negative Int
        val maxIdOverflow = MessageArchiveStorage.computeArchivePageRange(
            loadType = 1,
            maxId = Int.MAX_VALUE,
            count = 20,
            minLoaded = Int.MAX_VALUE,
            maxLoaded = 0,
            reachedOldest = false,
            hasCachedAbove = { false },
        )
        assertNull(maxIdOverflow)

        // lowerBound > upperBound (maxId == 1 -> upperBound == 0 < lowerBound == 1)
        val inverted = MessageArchiveStorage.computeArchivePageRange(
            loadType = 0,
            maxId = 1,
            count = 20,
            minLoaded = Int.MAX_VALUE,
            maxLoaded = 0,
            reachedOldest = true,
            hasCachedAbove = { false },
        )
        assertNull(inverted)
    }

    @Test
    fun sqlBuilders_preserveExactSchemaAndLocalDeletionPrecedence() {
        assertEquals(
            "UPDATE message_archive SET deleted = 2 WHERE uid = -100123 AND mid IN (1,2,3)",
            MessageArchiveStorage.buildMarkLocallyDeletedSql(-100123L, "1,2,3"),
        )
        assertEquals(
            "UPDATE message_archive SET deleted = 2 WHERE mid IN (4,5) AND uid IN (SELECT uid FROM messages_v2 WHERE mid IN (4,5) AND is_channel = 0)",
            MessageArchiveStorage.buildMarkLocallyDeletedSql(0L, "4,5"),
        )
        assertEquals(
            "UPDATE message_archive SET deleted = CASE WHEN deleted = 2 THEN 2 ELSE 1 END WHERE uid = 42 AND mid IN (7,8)",
            MessageArchiveStorage.buildMarkRemotelyDeletedSql(42L, "7,8"),
        )
        assertEquals(
            "UPDATE message_archive SET deleted = CASE WHEN deleted = 2 THEN 2 ELSE 1 END WHERE mid IN (7,8) AND uid IN (SELECT uid FROM messages_v2 WHERE mid IN (7,8) AND is_channel = 0)",
            MessageArchiveStorage.buildMarkRemotelyDeletedSql(0L, "7,8"),
        )
        assertEquals(
            "UPDATE message_archive SET deleted = CASE WHEN deleted = 2 THEN 2 ELSE 1 END WHERE uid = -999 AND mid <= 150",
            MessageArchiveStorage.buildMarkChannelDeletedUpToSql(999L, 150),
        )
        assertEquals(
            "SELECT a.data FROM message_archive a WHERE a.uid = -100 AND a.deleted = 1 AND a.mid >= 10 AND a.mid <= 50 AND a.id = (SELECT MAX(b.id) FROM message_archive b WHERE b.uid = a.uid AND b.mid = a.mid) ORDER BY a.mid DESC LIMIT 500",
            MessageArchiveStorage.buildArchiveQuerySql(-100L, 10L, 50L, 0L, 500),
        )
        assertEquals(
            "SELECT a.data FROM message_archive a WHERE a.uid = -100 AND a.deleted = 1 AND a.mid >= 10 AND a.mid <= 50 AND a.topic_id = 777 AND a.id = (SELECT MAX(b.id) FROM message_archive b WHERE b.uid = a.uid AND b.mid = a.mid) ORDER BY a.mid DESC LIMIT 30",
            MessageArchiveStorage.buildArchiveQuerySql(-100L, 10L, 50L, 777L, 30),
        )
    }

    @Test
    fun messageComparatorAndPositiveCount_orderDescendingByDateThenId() {
        val m1 = TLRPC.TL_message().apply { id = 10; date = 1000 }
        val m2 = TLRPC.TL_message().apply { id = 12; date = 1000 }
        val m3 = TLRPC.TL_message().apply { id = 5; date = 2000 }
        val pending = TLRPC.TL_message().apply { id = -1; date = 1500 }

        assertEquals(3, MessageArchiveStorage.countPositiveMessageIds(listOf(m1, m2, m3, pending)))

        val list = mutableListOf<TLRPC.Message>(m1, m2, m3, pending)
        list.sortWith(MessageArchiveStorage.ARCHIVED_MESSAGE_COMPARATOR)
        assertEquals(listOf(5, -1, 12, 10), list.map { it.id })
    }

    @Test
    fun parseArchiveMediaAccount_andDeleteRecursive() {
        assertEquals(0, MessageArchiveStorage.parseArchiveMediaAccount("0", 4))
        assertEquals(3, MessageArchiveStorage.parseArchiveMediaAccount("3", 4))
        assertEquals(-1, MessageArchiveStorage.parseArchiveMediaAccount("4", 4))
        assertEquals(-1, MessageArchiveStorage.parseArchiveMediaAccount("-1", 4))
        assertEquals(-1, MessageArchiveStorage.parseArchiveMediaAccount("account0", 4))
        assertEquals(-1, MessageArchiveStorage.parseArchiveMediaAccount(null, 4))

        val root = Files.createTempDirectory("easygram_archive_test").toFile()
        val nested = File(root, "123_45")
        assertTrue(nested.mkdirs())
        val mediaFile = File(nested, "photo.jpg")
        mediaFile.writeText("dummy")
        assertTrue(mediaFile.isFile)

        assertTrue(MessageArchiveStorage.deleteRecursive(root))
        assertFalse(root.exists())
        // Deleting a non-existent path returns true (idempotent)
        assertTrue(MessageArchiveStorage.deleteRecursive(root))
    }
}
