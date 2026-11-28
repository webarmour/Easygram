/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.storage

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import org.telegram.easygram.archive.MessageArchiveStorage
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.Theme
import java.io.File

/**
 * Measures on-disk storage consumption of the Easygram package grouped by [Category], including
 * per-account local archive media attribution and Android `StorageStatsManager` totals.
 */
class PackageStorageUsage private constructor(
    @JvmField val sizes: LongArray,
    @JvmField val systemTotal: Long,
    @JvmField val archivedMediaByAccount: LongArray,
    @JvmField var unassignedArchiveMedia: Long,
) {
    enum class Category(
        @JvmField val label: Int,
        @JvmField val particle: Int,
    ) {
        APP(R.string.PackageStorageApp, R.raw.cache_documents),
        ARCHIVED_MEDIA(R.string.PackageStorageArchivedMedia, R.raw.cache_videos),
        MESSAGE_DATABASES(R.string.PackageStorageMessageDatabases, R.raw.cache_documents),
        LOGS(R.string.LocalLogsCache, R.raw.cache_other),
        MEDIA(R.string.PackageStorageMedia, R.raw.cache_photos),
        CACHE(R.string.PackageStorageCache, R.raw.cache_stickers),
        OTHER(R.string.PackageStorageOther, R.raw.cache_other),
        ANDROID_OTHER(R.string.PackageStorageUnattributed, R.raw.cache_other);

        fun colorKey(): Int = when (this) {
            APP -> Theme.key_statisticChartLine_indigo
            ARCHIVED_MEDIA -> Theme.key_statisticChartLine_purple
            MESSAGE_DATABASES -> Theme.key_statisticChartLine_blue
            LOGS -> Theme.key_statisticChartLine_golden
            MEDIA -> Theme.key_statisticChartLine_green
            CACHE -> Theme.key_statisticChartLine_cyan
            OTHER -> Theme.key_statisticChartLine_orange
            ANDROID_OTHER -> Theme.key_statisticChartLine_lightblue
        }

        fun canClear(): Boolean {
            return this == ARCHIVED_MEDIA ||
                this == MESSAGE_DATABASES ||
                this == LOGS ||
                this == MEDIA ||
                this == CACHE
        }

        companion object {
            @JvmStatic
            fun chartColors(): IntArray {
                val values = values()
                return IntArray(values.size) { values[it].colorKey() }
            }

            @JvmStatic
            fun chartParticles(): IntArray {
                val values = values()
                return IntArray(values.size) { values[it].particle }
            }
        }
    }

    data class BreakdownRow(
        @JvmField val category: Category?,
        @JvmField val labelResId: Int,
        @JvmField val sizeBytes: Long,
    )

    data class BreakdownResult(
        @JvmField val displayedStorageTotal: Long,
        @JvmField val rows: List<BreakdownRow>,
    )

    /**
     * Computes the additional package-storage rows and total displayed storage size, subtracting
     * media/cache/logs bytes already accounted for in Telegram's standard cache sections.
     */
    fun computeBreakdown(
        photoSize: Long,
        videoSize: Long,
        documentsSize: Long,
        musicSize: Long,
        audioSize: Long,
        storiesSize: Long,
        stickersCacheSize: Long,
        cacheSize: Long,
        cacheTempSize: Long,
        logsSize: Long,
    ): BreakdownResult {
        val mediaShown = maxOf(0L, photoSize) + maxOf(0L, videoSize) +
            maxOf(0L, documentsSize) + maxOf(0L, musicSize) +
            maxOf(0L, audioSize) + maxOf(0L, storiesSize)
        val cacheShown = maxOf(0L, stickersCacheSize) + maxOf(0L, cacheSize) + maxOf(0L, cacheTempSize)
        var displayedTotal = mediaShown + cacheShown + maxOf(0L, logsSize)

        val rows = ArrayList<BreakdownRow>(Category.values().size + 1)
        for (category in Category.values()) {
            var size = sizes[category.ordinal]
            size = when (category) {
                Category.MEDIA -> maxOf(0L, size - mediaShown)
                Category.CACHE -> maxOf(0L, size - cacheShown)
                Category.LOGS -> maxOf(0L, size - maxOf(0L, logsSize))
                Category.ANDROID_OTHER -> maxOf(0L, systemTotal - displayedTotal)
                else -> size
            }
            if (size > 0L) {
                displayedTotal += size
                rows.add(BreakdownRow(category, category.label, size))
            }
        }
        if (systemTotal >= 0L && systemTotal != displayedTotal) {
            rows.add(BreakdownRow(null, R.string.PackageStorageTotal, systemTotal))
        }
        return BreakdownResult(displayedTotal, rows)
    }

    companion object {
        @JvmStatic
        @Suppress("DEPRECATION")
        fun measure(context: Context): PackageStorageUsage {
            val sizes = LongArray(Category.values().size)
            val archivedMediaByAccount = LongArray(UserConfig.MAX_ACCOUNT_COUNT)
            var unassignedArchiveMedia = 0L

            val info = context.applicationInfo
            val categories = HashMap<File, Category>()
            val roots = HashSet<File>()
            addDataDirectory(context, roots, categories)
            if (Build.VERSION.SDK_INT >= 24) {
                addDataDirectory(context.createDeviceProtectedStorageContext(), roots, categories)
            }
            categories[MessageArchiveStorage.getArchiveMediaRoot()] = Category.ARCHIVED_MEDIA
            for (directory in context.getExternalFilesDirs(null)) {
                if (directory != null) {
                    roots.add(directory)
                    categories[File(directory, "logs")] = Category.LOGS
                }
            }
            for (directory in context.externalCacheDirs) {
                if (directory != null) {
                    roots.add(directory)
                    categories[directory] = Category.CACHE
                    categories[File(directory, "logs")] = Category.LOGS
                }
            }
            for (directory in context.externalMediaDirs) {
                if (directory != null) {
                    roots.add(directory)
                }
            }
            val mediaTypes = intArrayOf(
                FileLoader.MEDIA_DIR_IMAGE,
                FileLoader.MEDIA_DIR_VIDEO,
                FileLoader.MEDIA_DIR_AUDIO,
                FileLoader.MEDIA_DIR_DOCUMENT,
                FileLoader.MEDIA_DIR_FILES,
                FileLoader.MEDIA_DIR_STORIES,
            )
            for (type in mediaTypes) {
                val directory = FileLoader.checkDirectory(type)
                if (directory != null) {
                    categories[directory] = Category.MEDIA
                }
            }
            val mediaCache = FileLoader.checkDirectory(FileLoader.MEDIA_DIR_CACHE)
            if (mediaCache != null) {
                categories[mediaCache] = Category.CACHE
            }

            fun scan(file: File, inherited: Category) {
                try {
                    val stat = Os.lstat(file.absolutePath)
                    val category = resolveFileCategory(file, inherited, categories)
                    sizes[category.ordinal] += stat.st_blocks * 512L
                    if (OsConstants.S_ISDIR(stat.st_mode)) {
                        val children = file.listFiles() ?: return
                        for (child in children) {
                            if (category == Category.ARCHIVED_MEDIA && inherited != Category.ARCHIVED_MEDIA) {
                                val previousSize = sizes[category.ordinal]
                                scan(child, category)
                                val childSize = sizes[category.ordinal] - previousSize
                                val account = MessageArchiveStorage.getArchiveMediaAccount(child)
                                if (account >= 0) {
                                    archivedMediaByAccount[account] += childSize
                                } else {
                                    unassignedArchiveMedia += childSize
                                }
                            } else {
                                scan(child, category)
                            }
                        }
                    }
                } catch (_: ErrnoException) {
                    // A download or cleanup can move a file while the scan is running.
                }
            }

            for (root in roots) {
                scan(root, Category.OTHER)
            }

            var appBytes = 0L
            var dataBytes = -1L
            if (Build.VERSION.SDK_INT >= 26) {
                try {
                    val manager = context.getSystemService(StorageStatsManager::class.java)
                    if (manager != null) {
                        val stats = manager.queryStatsForPackage(
                            info.storageUuid ?: StorageManager.UUID_DEFAULT,
                            context.packageName,
                            Process.myUserHandle(),
                        )
                        appBytes = stats.appBytes
                        dataBytes = stats.dataBytes // Android includes cache bytes in data bytes.
                    }
                } catch (e: Exception) {
                    FileLog.e(e)
                }
            }
            if (dataBytes < 0L) {
                scan(File(info.sourceDir), Category.APP)
                val splits = info.splitSourceDirs
                if (splits != null) {
                    for (apk in splits) {
                        scan(File(apk), Category.APP)
                    }
                }
                val nativeLibDir = info.nativeLibraryDir
                if (nativeLibDir != null) {
                    scan(File(nativeLibDir), Category.APP)
                }
            } else {
                sizes[Category.APP.ordinal] = appBytes
            }
            val systemTotal = if (dataBytes < 0L) -1L else appBytes + dataBytes
            return PackageStorageUsage(sizes, systemTotal, archivedMediaByAccount, unassignedArchiveMedia)
        }

        internal fun createForTest(
            sizes: LongArray = LongArray(Category.values().size),
            systemTotal: Long = -1L,
            archivedMediaByAccount: LongArray = LongArray(UserConfig.MAX_ACCOUNT_COUNT),
            unassignedArchiveMedia: Long = 0L,
        ): PackageStorageUsage {
            return PackageStorageUsage(sizes, systemTotal, archivedMediaByAccount, unassignedArchiveMedia)
        }

        internal fun resolveFileCategory(
            file: File,
            inherited: Category,
            explicitCategories: Map<File, Category>,
        ): Category {
            val mapped = explicitCategories[file] ?: inherited
            if (mapped == Category.OTHER && isMessageDatabaseFileName(file.name)) {
                return Category.MESSAGE_DATABASES
            }
            return mapped
        }

        internal fun isMessageDatabaseFileName(fileName: String): Boolean {
            return fileName == "cache4.db" || fileName.startsWith("cache4.db-")
        }

        private fun addDataDirectory(
            context: Context,
            roots: MutableSet<File>,
            categories: MutableMap<File, Category>,
        ) {
            val directory = if (Build.VERSION.SDK_INT >= 24) {
                context.dataDir
            } else {
                File(context.applicationInfo.dataDir)
            }
            roots.add(directory)
            val cache = context.cacheDir
            categories[cache] = Category.CACHE
            categories[File(cache, "logs")] = Category.LOGS
            categories[context.codeCacheDir] = Category.CACHE
            categories[File(context.filesDir, "logs")] = Category.LOGS
        }
    }
}
