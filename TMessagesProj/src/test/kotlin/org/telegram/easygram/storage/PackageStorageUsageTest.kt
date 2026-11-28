/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.easygram.storage.PackageStorageUsage.Category
import java.io.File

class PackageStorageUsageTest {

    @Test
    fun resolveFileCategory_classifiesMessageDatabasesOnlyFromOther() {
        val explicit = mapOf(File("/data/cache") to Category.CACHE)

        assertEquals(
            Category.MESSAGE_DATABASES,
            PackageStorageUsage.resolveFileCategory(File("/data/files/cache4.db"), Category.OTHER, explicit),
        )
        assertEquals(
            Category.MESSAGE_DATABASES,
            PackageStorageUsage.resolveFileCategory(File("/data/files/cache4.db-wal"), Category.OTHER, explicit),
        )
        assertEquals(
            Category.MESSAGE_DATABASES,
            PackageStorageUsage.resolveFileCategory(File("/data/files/cache4.db-shm"), Category.OTHER, explicit),
        )
        // Explicit category takes precedence over inherited
        assertEquals(
            Category.CACHE,
            PackageStorageUsage.resolveFileCategory(File("/data/cache"), Category.OTHER, explicit),
        )
        // Non-OTHER inherited category is not reclassified to MESSAGE_DATABASES
        assertEquals(
            Category.CACHE,
            PackageStorageUsage.resolveFileCategory(File("/data/cache/cache4.db"), Category.CACHE, explicit),
        )
    }

    @Test
    fun computeBreakdown_subtractsStandardSectionsAndComputesAndroidOtherRemainder() {
        val sizes = LongArray(Category.values().size)
        sizes[Category.APP.ordinal] = 100L
        sizes[Category.ARCHIVED_MEDIA.ordinal] = 50L
        sizes[Category.MESSAGE_DATABASES.ordinal] = 40L
        sizes[Category.LOGS.ordinal] = 30L
        sizes[Category.MEDIA.ordinal] = 250L
        sizes[Category.CACHE.ordinal] = 120L
        sizes[Category.OTHER.ordinal] = 20L

        val usage = PackageStorageUsage.createForTest(
            sizes = sizes,
            systemTotal = 700L,
        )

        val result = usage.computeBreakdown(
            photoSize = 100L,
            videoSize = 100L,
            documentsSize = 0L,
            musicSize = 0L,
            audioSize = 0L,
            storiesSize = 0L, // mediaShown = 200 -> remaining MEDIA = 50
            stickersCacheSize = 20L,
            cacheSize = 80L,
            cacheTempSize = 0L, // cacheShown = 100 -> remaining CACHE = 20
            logsSize = 10L, // remaining LOGS = 20
        )

        // Initial displayedTotal = 200 + 100 + 10 = 310
        // + APP(100) + ARCHIVED_MEDIA(50) + MESSAGE_DATABASES(40) + LOGS(20) + MEDIA(50) + CACHE(20) + OTHER(20) = 610
        // + ANDROID_OTHER = max(0, 700 - 610) = 90 -> displayedTotal = 700 == systemTotal (no extra Total row)
        assertEquals(700L, result.displayedStorageTotal)
        val byCategory = result.rows.associate { it.category to it.sizeBytes }
        assertEquals(100L, byCategory[Category.APP])
        assertEquals(50L, byCategory[Category.ARCHIVED_MEDIA])
        assertEquals(40L, byCategory[Category.MESSAGE_DATABASES])
        assertEquals(20L, byCategory[Category.LOGS])
        assertEquals(50L, byCategory[Category.MEDIA])
        assertEquals(20L, byCategory[Category.CACHE])
        assertEquals(20L, byCategory[Category.OTHER])
        assertEquals(90L, byCategory[Category.ANDROID_OTHER])
        assertFalse("Total row should not appear when displayedTotal equals systemTotal", byCategory.containsKey(null))
    }

    @Test
    fun computeBreakdown_addsTotalRowWhenDisplayedExceedsSystemTotal() {
        val sizes = LongArray(Category.values().size)
        sizes[Category.APP.ordinal] = 100L
        sizes[Category.MEDIA.ordinal] = 50L

        val usage = PackageStorageUsage.createForTest(
            sizes = sizes,
            systemTotal = 120L,
        )

        val result = usage.computeBreakdown(
            photoSize = 80L,
            videoSize = 0L,
            documentsSize = 0L,
            musicSize = 0L,
            audioSize = 0L,
            storiesSize = 0L,
            stickersCacheSize = 0L,
            cacheSize = 0L,
            cacheTempSize = 0L,
            logsSize = 0L,
        )

        // mediaShown = 80, MEDIA remainder = max(0, 50 - 80) = 0, APP = 100 -> displayedTotal = 180 != 120
        assertEquals(180L, result.displayedStorageTotal)
        assertEquals(2, result.rows.size)
        assertEquals(Category.APP, result.rows[0].category)
        assertNull(result.rows[1].category)
        assertEquals(120L, result.rows[1].sizeBytes)
    }

    @Test
    fun categoryCleanupSpecs_andClearDirCount() {
        assertTrue(Category.ARCHIVED_MEDIA.canClear())
        assertTrue(Category.MESSAGE_DATABASES.canClear())
        assertTrue(Category.LOGS.canClear())
        assertTrue(Category.MEDIA.canClear())
        assertTrue(Category.CACHE.canClear())
        assertFalse(Category.APP.canClear())
        assertFalse(Category.OTHER.canClear())
        assertFalse(Category.ANDROID_OTHER.canClear())

        val mediaSpec = EasygramStorageCleaner.buildCategoryCleanupSpec(Category.MEDIA)
        assertNotNull(mediaSpec)
        assertArrayEquals(
            booleanArrayOf(true, true, true, true, true, true, false, false, false, false),
            mediaSpec!!.selection,
        )
        assertEquals(9, EasygramStorageCleaner.computeClearDirCount(mediaSpec.selection, includePublicMedia = false))
        assertEquals(11, EasygramStorageCleaner.computeClearDirCount(mediaSpec.selection, includePublicMedia = true))

        val cacheSpec = EasygramStorageCleaner.buildCategoryCleanupSpec(Category.CACHE)
        assertNotNull(cacheSpec)
        assertArrayEquals(
            booleanArrayOf(false, false, false, false, false, false, true, true, true, false),
            cacheSpec!!.selection,
        )
        assertEquals(3, EasygramStorageCleaner.computeClearDirCount(cacheSpec.selection, includePublicMedia = false))

        val logsSpec = EasygramStorageCleaner.buildCategoryCleanupSpec(Category.LOGS)
        assertNotNull(logsSpec)
        assertArrayEquals(
            booleanArrayOf(false, false, false, false, false, false, false, false, false, true),
            logsSpec!!.selection,
        )
        assertEquals(1, EasygramStorageCleaner.computeClearDirCount(logsSpec.selection, includePublicMedia = false))

        assertNull(EasygramStorageCleaner.buildCategoryCleanupSpec(Category.APP))
        assertNull(EasygramStorageCleaner.buildCategoryCleanupSpec(Category.OTHER))
    }

    @Test
    fun archiveCleanupMessage_andSectionPercent() {
        val message = EasygramStorageCleaner.buildArchiveCleanupMessage(
            baseMessage = "Confirm cleanup",
            currentAccount = 1,
            maxAccounts = 4,
            archivedMediaByAccount = longArrayOf(500L, 0L, 0L, 200L),
            unassignedArchiveMedia = 50L,
            isValidAccount = { it == 0 || it == 1 },
            accountLabel = { account -> if (account == 0) "Alice" else "Slot ${account + 1}" },
            formatCurrentAccountLabel = { "$it (current)" },
            unassignedLabel = "Unassigned",
            formatSize = { "${it}B" },
        )

        assertEquals(
            "Confirm cleanup\n\nAlice — 500B\nSlot 2 (current) — 0B\nSlot 4 — 200B\nUnassigned — 50B",
            message,
        )

        assertEquals(0, EasygramStorageCleaner.computeSectionPercent(100L, 0L))
        assertEquals(25, EasygramStorageCleaner.computeSectionPercent(250L, 1000L))
        assertEquals(33, EasygramStorageCleaner.computeSectionPercent(1L, 3L))
    }
}
