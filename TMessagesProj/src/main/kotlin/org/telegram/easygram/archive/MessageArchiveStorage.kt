/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.archive

import org.telegram.SQLite.SQLiteCursor
import org.telegram.SQLite.SQLiteDatabase
import org.telegram.SQLite.SQLiteException
import org.telegram.SQLite.SQLitePreparedStatement
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.BaseController
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReferenceArray
import java.util.function.Consumer

/**
 * Easygram local on-device message archive storage backed by `message_archive`
 * and `message_archive_media` tables in [MessagesStorage]'s SQLite database.
 */
class MessageArchiveStorage private constructor(num: Int) : BaseController(num) {

    fun getMessageVersions(
        dialogId: Long,
        messageId: Int,
        callback: Consumer<ArrayList<TLRPC.Message>>,
    ) {
        val storage = messagesStorage
        storage.storageQueue.postRunnable {
            val versions = ArrayList<TLRPC.Message>()
            var cursor: SQLiteCursor? = null
            try {
                val database = storage.database
                if (database != null) {
                    restoreArchivedMedia(database, dialogId, messageId)
                    cursor = database.queryFinalized(
                        "SELECT data, deleted FROM message_archive WHERE uid = $dialogId AND mid = $messageId ORDER BY id DESC LIMIT 50"
                    )
                    while (cursor.next()) {
                        val data = cursor.byteBufferValue(0)
                        if (data != null) {
                            val message = try {
                                TLRPC.Message.TLdeserialize(data, data.readInt32(false), false)
                            } finally {
                                data.reuse()
                            }
                            if (message != null) {
                                message.localArchiveDeleted = cursor.intValue(1) != 0
                                versions.add(message)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                storage.checkSQLException(e)
            } finally {
                cursor?.dispose()
            }
            AndroidUtilities.runOnUIThread { callback.accept(versions) }
        }
    }

    fun markLocallyDeletedMessages(dialogId: Long, messageIds: ArrayList<Int>?) {
        if (messageIds.isNullOrEmpty()) {
            return
        }
        val ids = ArrayList(messageIds)
        val storage = messagesStorage
        storage.storageQueue.postRunnable {
            try {
                val database = storage.database ?: return@postRunnable
                val mids = ids.joinToString(",")
                database.executeFast(buildMarkLocallyDeletedSql(dialogId, mids)).stepThis().dispose()
            } catch (e: Exception) {
                storage.checkSQLException(e)
            }
        }
    }

    fun archiveDownloadedMedia(dialogId: Long, messageId: Int, source: File?) {
        if (messageId <= 0 || dialogId == 0L || source == null || !source.isFile) {
            return
        }
        val storage = messagesStorage
        storage.storageQueue.postRunnable {
            if (!source.isFile) {
                return@postRunnable
            }
            val database = storage.database ?: return@postRunnable
            val directory = File(getArchiveMediaDirectory(currentAccount), "${dialogId}_$messageId")
            if (!directory.exists() && !directory.mkdirs()) {
                return@postRunnable
            }
            val archived = File(directory, source.name)
            var statement: SQLitePreparedStatement? = null
            try {
                if (!archived.isFile || archived.length() != source.length()) {
                    AndroidUtilities.copyFile(source, archived)
                }
                statement = database.executeFast(
                    "REPLACE INTO message_archive_media(uid, mid, original_path, archive_path) VALUES(?, ?, ?, ?)"
                )
                statement.bindLong(1, dialogId)
                statement.bindInteger(2, messageId)
                statement.bindString(3, source.absolutePath)
                statement.bindString(4, archived.absolutePath)
                statement.step()
            } catch (e: Exception) {
                FileLog.e(e)
            } finally {
                statement?.dispose()
            }
        }
    }

    fun clearMessageArchive(onComplete: Utilities.Callback<Boolean>) {
        val storage = messagesStorage
        storage.storageQueue.postRunnable {
            try {
                if (!deleteArchiveMediaDirectory(currentAccount)) {
                    throw IOException("Could not delete archived attachments")
                }
                val database = storage.database ?: throw IllegalStateException("Database is not open")
                database.executeFast("SAVEPOINT clear_message_archive").stepThis().dispose()
                try {
                    database.executeFast("DELETE FROM message_archive_media").stepThis().dispose()
                    database.executeFast("DELETE FROM message_archive").stepThis().dispose()
                } catch (e: Exception) {
                    database.executeFast("ROLLBACK TO clear_message_archive").stepThis().dispose()
                    throw e
                } finally {
                    database.executeFast("RELEASE clear_message_archive").stepThis().dispose()
                }
            } catch (e: Exception) {
                FileLog.e(e)
                AndroidUtilities.runOnUIThread { onComplete.run(false) }
                return@postRunnable
            }
            try {
                val database = storage.database
                if (database != null) {
                    database.executeFast("PRAGMA wal_checkpoint(TRUNCATE)").stepThis().dispose()
                    database.executeFast("VACUUM").stepThis().dispose()
                    database.executeFast("PRAGMA wal_checkpoint(TRUNCATE)").stepThis().dispose()
                }
            } catch (e: Exception) {
                FileLog.e(e)
            }
            AndroidUtilities.runOnUIThread {
                notificationCenter.postNotificationName(NotificationCenter.messageArchiveCleared)
                notificationCenter.postNotificationName(NotificationCenter.didClearDatabase)
                onComplete.run(true)
            }
        }
    }

    /**
     * Merges locally archived messages kept on the device in `message_archive` into a
     * loaded page of a server response. Runs synchronously on the storage queue, after any
     * pending `putMessages()` of the same response, so the archived copies never reach `messages_v2`.
     */
    fun appendArchivedDeletedMessagesSync(
        result: TLGen_messages_Messages?,
        dialogId: Long,
        topicId: Long,
        loadType: Int,
        maxId: Int,
        count: Int,
    ) {
        if (!SHOW_DELETED_MESSAGES_ENABLED || result?.messages == null || dialogId == 0L || DialogObject.isEncryptedDialog(dialogId)) {
            return
        }
        val storage = messagesStorage
        val storageQueue = storage.storageQueue
        val countDownLatch = CountDownLatch(1)
        val runnable = Runnable {
            try {
                val usersToLoad = ArrayList<Long>()
                val chatsToLoad = ArrayList<Long>()
                val animatedEmojiToLoad = ArrayList<Long>()
                val reachedOldest = loadType == 0 && countPositiveMessageIds(result.messages) < count
                if (appendArchivedDeletedMessages(
                        storage,
                        result,
                        dialogId,
                        topicId,
                        loadType,
                        maxId,
                        count,
                        reachedOldest,
                        usersToLoad,
                        chatsToLoad,
                        animatedEmojiToLoad,
                    ) > 0
                ) {
                    for (user in result.users) {
                        usersToLoad.remove(user.id)
                    }
                    for (chat in result.chats) {
                        chatsToLoad.remove(chat.id)
                    }
                    if (usersToLoad.isNotEmpty()) {
                        storage.getUsersInternal(usersToLoad, result.users)
                    }
                    if (chatsToLoad.isNotEmpty()) {
                        storage.getChatsInternal(chatsToLoad.joinToString(","), result.chats)
                    }
                }
            } catch (e: Exception) {
                storage.checkSQLException(e)
            } finally {
                countDownLatch.countDown()
            }
        }
        if (Thread.currentThread() === storageQueue) {
            runnable.run()
            return
        }
        storageQueue.postRunnable(runnable)
        try {
            countDownLatch.await()
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    /**
     * Page coverage (so consecutive pages never leave gaps between them):
     * - `loadType == 0` (older than `maxId` / newest page): `[minLoaded, maxId)`
     * - `loadType == 1` (newer than `maxId`): `(maxId, maxLoaded]`
     * - around (`2`, `3`, `4`): `[minLoaded, maxLoaded]`
     *
     * The upper side is opened up when nothing newer is cached, the lower side when the
     * page reached the start of history.
     */
    @Throws(Exception::class)
    fun appendArchivedDeletedMessages(
        storage: MessagesStorage,
        result: TLGen_messages_Messages,
        dialogId: Long,
        topicId: Long,
        loadType: Int,
        maxId: Int,
        count: Int,
        reachedOldest: Boolean,
        usersToLoad: ArrayList<Long>,
        chatsToLoad: ArrayList<Long>,
        animatedEmojiToLoad: ArrayList<Long>,
    ): Int {
        if (!SHOW_DELETED_MESSAGES_ENABLED) {
            return 0
        }
        val database = storage.database ?: return 0
        val fileLoader = FileLoader.getInstance(currentAccount)
        var minLoaded = Int.MAX_VALUE
        var maxLoaded = 0
        for (message in result.messages) {
            if (message.id > 0) {
                if (message.id < minLoaded) {
                    minLoaded = message.id
                }
                if (message.id > maxLoaded) {
                    maxLoaded = message.id
                }
                val cachedMedia = fileLoader.getPathToMessage(message, false)
                if (cachedMedia != null && cachedMedia.isFile) {
                    archiveDownloadedMedia(dialogId, message.id, cachedMedia)
                }
            }
        }
        val range = computeArchivePageRange(
            loadType = loadType,
            maxId = maxId,
            count = count,
            minLoaded = minLoaded,
            maxLoaded = maxLoaded,
            reachedOldest = reachedOldest,
            hasCachedAbove = { mid -> hasCachedMessagesAbove(database, dialogId, topicId, mid) },
        ) ?: return 0

        val archiveCursor = database.queryFinalized(
            buildArchiveQuerySql(dialogId, range.lowerBound, range.upperBound, topicId, range.limit)
        )
        val presentIds = HashSet<Int>(result.messages.size)
        for (existing in result.messages) {
            presentIds.add(existing.id)
        }
        var added = 0
        try {
            while (archiveCursor.next()) {
                val data = archiveCursor.byteBufferValue(0) ?: continue
                val message = try {
                    TLRPC.Message.TLdeserialize(data, data.readInt32(false), false)
                } finally {
                    data.reuse()
                }
                if (message == null || message is TLRPC.TL_messageEmpty || message.out) {
                    continue
                }
                if (presentIds.add(message.id)) {
                    restoreArchivedMedia(database, dialogId, message.id)
                    message.dialog_id = dialogId
                    message.unread = false
                    message.media_unread = false
                    MessageObject.markAsArchivedDeleted(message)
                    result.messages.add(message)
                    MessagesStorage.addUsersAndChatsFromMessage(
                        message,
                        usersToLoad,
                        chatsToLoad,
                        animatedEmojiToLoad,
                    )
                    added++
                }
            }
        } finally {
            archiveCursor.dispose()
        }
        if (added > 0) {
            result.messages.sortWith(ARCHIVED_MESSAGE_COMPARATOR)
        }
        return added
    }

    @Throws(Exception::class)
    private fun hasCachedMessagesAbove(
        database: SQLiteDatabase,
        dialogId: Long,
        topicId: Long,
        mid: Int,
    ): Boolean {
        val sql = if (topicId == 0L) {
            "SELECT 1 FROM messages_v2 WHERE uid = $dialogId AND mid > $mid LIMIT 1"
        } else {
            "SELECT 1 FROM messages_topics WHERE uid = $dialogId AND topic_id = $topicId AND mid > $mid LIMIT 1"
        }
        val cursor = database.queryFinalized(sql)
        return try {
            cursor.next()
        } finally {
            cursor.dispose()
        }
    }

    @Throws(Exception::class)
    private fun restoreArchivedMedia(database: SQLiteDatabase, dialogId: Long, messageId: Int) {
        val mediaCursor = database.queryFinalized(
            "SELECT original_path, archive_path FROM message_archive_media WHERE uid = $dialogId AND mid = $messageId"
        )
        try {
            while (mediaCursor.next()) {
                val original = File(mediaCursor.stringValue(0))
                val archived = File(mediaCursor.stringValue(1))
                if (!original.isFile && archived.isFile) {
                    val parent = original.parentFile
                    if (parent != null && (parent.exists() || parent.mkdirs())) {
                        try {
                            AndroidUtilities.copyFile(archived, original)
                        } catch (e: Exception) {
                            FileLog.e(e)
                        }
                    }
                }
            }
        } finally {
            mediaCursor.dispose()
        }
    }

    internal data class ArchivePageRange(
        val lowerBound: Long,
        val upperBound: Long,
        val limit: Int,
    )

    companion object {
        /**
         * Temporarily hides showing remotely deleted messages in chats.
         * Flip back to `true` to restore the feature without re-implementing it.
         */
        const val SHOW_DELETED_MESSAGES_ENABLED = false

        private const val ARCHIVE_MEDIA_DIR_NAME = "message_archive_media"
        private const val BOUNDED_PAGE_LIMIT = 500

        private val instances = AtomicReferenceArray<MessageArchiveStorage>(UserConfig.MAX_ACCOUNT_COUNT)

        internal val ARCHIVED_MESSAGE_COMPARATOR = Comparator<TLRPC.Message> { left, right ->
            val dateOrder = Integer.compare(right.date, left.date)
            if (dateOrder != 0) dateOrder else Integer.compare(right.id, left.id)
        }

        @JvmStatic
        fun getInstance(num: Int): MessageArchiveStorage {
            var localInstance = instances.get(num)
            if (localInstance == null) {
                synchronized(MessageArchiveStorage::class.java) {
                    localInstance = instances.get(num)
                    if (localInstance == null) {
                        localInstance = MessageArchiveStorage(num)
                        instances.set(num, localInstance)
                    }
                }
            }
            return localInstance!!
        }

        @JvmStatic
        @Throws(SQLiteException::class)
        fun createMessageArchive(database: SQLiteDatabase) {
            database.executeFast(
                "CREATE TABLE IF NOT EXISTS message_archive(id INTEGER PRIMARY KEY AUTOINCREMENT, uid INTEGER NOT NULL, mid INTEGER NOT NULL, topic_id INTEGER NOT NULL DEFAULT 0, date INTEGER NOT NULL, data BLOB NOT NULL, deleted INTEGER NOT NULL DEFAULT 0)"
            ).stepThis().dispose()
            database.executeFast(
                "CREATE INDEX IF NOT EXISTS message_archive_uid_mid ON message_archive(uid, mid, id)"
            ).stepThis().dispose()
            database.executeFast(
                "CREATE INDEX IF NOT EXISTS message_archive_deleted_date ON message_archive(uid, deleted, date, mid)"
            ).stepThis().dispose()
            database.executeFast(
                "CREATE TABLE IF NOT EXISTS message_archive_media(uid INTEGER NOT NULL, mid INTEGER NOT NULL, original_path TEXT NOT NULL, archive_path TEXT NOT NULL, PRIMARY KEY(uid, mid, original_path))"
            ).stepThis().dispose()
            database.executeFast(
                "CREATE TRIGGER IF NOT EXISTS archive_message_insert AFTER INSERT ON messages_v2 WHEN NEW.mid > 0 AND NEW.uid != 0 AND NOT EXISTS (SELECT 1 FROM message_archive WHERE uid = NEW.uid AND mid = NEW.mid AND data = NEW.data) BEGIN INSERT INTO message_archive(uid, mid, topic_id, date, data) VALUES(NEW.uid, NEW.mid, COALESCE(NEW.thread_reply_id, 0), NEW.date, NEW.data); END"
            ).stepThis().dispose()
            database.executeFast(
                "CREATE TRIGGER IF NOT EXISTS archive_message_update AFTER UPDATE OF data ON messages_v2 WHEN NEW.mid > 0 AND NEW.uid != 0 AND NEW.data != OLD.data AND NOT EXISTS (SELECT 1 FROM message_archive WHERE uid = NEW.uid AND mid = NEW.mid AND data = NEW.data) BEGIN INSERT INTO message_archive(uid, mid, topic_id, date, data) VALUES(NEW.uid, NEW.mid, COALESCE(NEW.thread_reply_id, 0), NEW.date, NEW.data); END"
            ).stepThis().dispose()
            database.executeFast(
                "CREATE TRIGGER IF NOT EXISTS archive_topic_message_insert AFTER INSERT ON messages_topics WHEN NEW.mid > 0 AND NEW.uid != 0 BEGIN UPDATE message_archive SET topic_id = NEW.topic_id WHERE uid = NEW.uid AND mid = NEW.mid AND data = NEW.data; INSERT INTO message_archive(uid, mid, topic_id, date, data) SELECT NEW.uid, NEW.mid, NEW.topic_id, NEW.date, NEW.data WHERE NOT EXISTS (SELECT 1 FROM message_archive WHERE uid = NEW.uid AND mid = NEW.mid AND data = NEW.data); END"
            ).stepThis().dispose()
            database.executeFast(
                "CREATE TRIGGER IF NOT EXISTS archive_topic_message_update AFTER UPDATE OF data ON messages_topics WHEN NEW.mid > 0 AND NEW.uid != 0 AND NEW.data != OLD.data BEGIN UPDATE message_archive SET topic_id = NEW.topic_id WHERE uid = NEW.uid AND mid = NEW.mid AND data = NEW.data; INSERT INTO message_archive(uid, mid, topic_id, date, data) SELECT NEW.uid, NEW.mid, NEW.topic_id, NEW.date, NEW.data WHERE NOT EXISTS (SELECT 1 FROM message_archive WHERE uid = NEW.uid AND mid = NEW.mid AND data = NEW.data); END"
            ).stepThis().dispose()
        }

        @JvmStatic
        @Throws(SQLiteException::class)
        fun markRemotelyDeletedMessages(database: SQLiteDatabase, dialogId: Long, ids: String) {
            database.executeFast(buildMarkRemotelyDeletedSql(dialogId, ids)).stepThis().dispose()
        }

        @JvmStatic
        @Throws(SQLiteException::class)
        fun markChannelMessagesDeletedUpTo(database: SQLiteDatabase, channelId: Long, mid: Int) {
            database.executeFast(buildMarkChannelDeletedUpToSql(channelId, mid)).stepThis().dispose()
        }

        @JvmStatic
        fun getArchiveMediaRoot(): File {
            return File(ApplicationLoader.getFilesDirFixed(), ARCHIVE_MEDIA_DIR_NAME)
        }

        @JvmStatic
        fun getArchiveMediaDirectory(account: Int): File {
            return File(getArchiveMediaRoot(), account.toString())
        }

        @JvmStatic
        fun getArchiveMediaAccount(directory: File?): Int {
            return parseArchiveMediaAccount(directory?.name, UserConfig.MAX_ACCOUNT_COUNT)
        }

        @JvmStatic
        fun deleteArchiveMediaDirectory(account: Int): Boolean {
            return deleteRecursive(getArchiveMediaDirectory(account))
        }

        internal fun parseArchiveMediaAccount(directoryName: String?, maxAccounts: Int): Int {
            if (directoryName == null) {
                return -1
            }
            for (account in 0 until maxAccounts) {
                if (directoryName == account.toString()) {
                    return account
                }
            }
            return -1
        }

        internal fun deleteRecursive(file: File): Boolean {
            if (file.isDirectory) {
                val children = file.listFiles() ?: return false
                for (child in children) {
                    if (!deleteRecursive(child)) {
                        return false
                    }
                }
            }
            return !file.exists() || file.delete()
        }

        internal fun countPositiveMessageIds(messages: List<TLRPC.Message>): Int {
            var count = 0
            for (message in messages) {
                if (message.id > 0) {
                    count++
                }
            }
            return count
        }

        internal fun computeArchivePageRange(
            loadType: Int,
            maxId: Int,
            count: Int,
            minLoaded: Int,
            maxLoaded: Int,
            reachedOldest: Boolean,
            hasCachedAbove: (maxLoadedId: Int) -> Boolean,
        ): ArchivePageRange? {
            val empty = maxLoaded == 0
            val lowerBound: Long
            val upperBound: Long
            when (loadType) {
                0 -> {
                    upperBound = if (maxId > 0) maxId.toLong() - 1L else Int.MAX_VALUE.toLong()
                    lowerBound = if (empty || reachedOldest) 1L else minLoaded.toLong()
                }
                1 -> {
                    lowerBound = maxId.toLong() + 1L
                    upperBound = if (empty || !hasCachedAbove(maxLoaded)) {
                        Int.MAX_VALUE.toLong()
                    } else {
                        maxLoaded.toLong()
                    }
                }
                else -> {
                    lowerBound = if (empty) 1L else minLoaded.toLong()
                    upperBound = if (empty || !hasCachedAbove(maxLoaded)) {
                        Int.MAX_VALUE.toLong()
                    } else {
                        maxLoaded.toLong()
                    }
                }
            }
            if (lowerBound > upperBound) {
                return null
            }
            val bounded = !empty && lowerBound >= minLoaded.toLong() && upperBound <= maxLoaded.toLong()
            val limit = if (bounded) BOUNDED_PAGE_LIMIT else maxOf(1, count)
            return ArchivePageRange(lowerBound, upperBound, limit)
        }

        internal fun buildMarkLocallyDeletedSql(dialogId: Long, mids: String): String {
            return if (dialogId != 0L) {
                "UPDATE message_archive SET deleted = 2 WHERE uid = $dialogId AND mid IN ($mids)"
            } else {
                "UPDATE message_archive SET deleted = 2 WHERE mid IN ($mids) AND uid IN (SELECT uid FROM messages_v2 WHERE mid IN ($mids) AND is_channel = 0)"
            }
        }

        internal fun buildMarkRemotelyDeletedSql(dialogId: Long, mids: String): String {
            return if (dialogId != 0L) {
                "UPDATE message_archive SET deleted = CASE WHEN deleted = 2 THEN 2 ELSE 1 END WHERE uid = $dialogId AND mid IN ($mids)"
            } else {
                "UPDATE message_archive SET deleted = CASE WHEN deleted = 2 THEN 2 ELSE 1 END WHERE mid IN ($mids) AND uid IN (SELECT uid FROM messages_v2 WHERE mid IN ($mids) AND is_channel = 0)"
            }
        }

        internal fun buildMarkChannelDeletedUpToSql(channelId: Long, mid: Int): String {
            return "UPDATE message_archive SET deleted = CASE WHEN deleted = 2 THEN 2 ELSE 1 END WHERE uid = ${-channelId} AND mid <= $mid"
        }

        internal fun buildArchiveQuerySql(
            dialogId: Long,
            lowerBound: Long,
            upperBound: Long,
            topicId: Long,
            limit: Int,
        ): String {
            val topicFilter = if (topicId == 0L) "" else " AND a.topic_id = $topicId"
            return "SELECT a.data FROM message_archive a WHERE a.uid = $dialogId AND a.deleted = 1 AND a.mid >= $lowerBound AND a.mid <= $upperBound$topicFilter AND a.id = (SELECT MAX(b.id) FROM message_archive b WHERE b.uid = a.uid AND b.mid = a.mid) ORDER BY a.mid DESC LIMIT $limit"
        }
    }
}
