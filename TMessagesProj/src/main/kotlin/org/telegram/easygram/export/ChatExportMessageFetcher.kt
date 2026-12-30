/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export

import androidx.collection.LongSparseArray
import org.telegram.SQLite.SQLiteCursor
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.RequestDelegate
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

internal class ChatExportMessageFetcher(
    private val config: ChatExportConfig,
    private val cancellation: ExportCancellationSignal,
    private val onProgress: (stage: Int, current: Int, total: Int) -> Unit
) {

    @Throws(Exception::class)
    fun fetchAllMessages(
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>
    ): ArrayList<TLRPC.Message> {
        if (DialogObject.isEncryptedDialog(config.dialogId)) {
            return fetchEncryptedLocalMessages(usersMap)
        }

        val collected = ArrayList<TLRPC.Message>()
        val seenKeys = HashSet<String>()

        val reachedStart = fetchCloudMessagesForDialog(
            targetDialogId = config.dialogId,
            isTopic = config.isTopic,
            isSavedMode = config.isSavedMode,
            topicId = config.topicId,
            collected = collected,
            seenKeys = seenKeys,
            usersMap = usersMap,
            chatsMap = chatsMap
        )

        // If migrated supergroup has an older basic group history, continue fetching from mergeDialogId
        if (!cancellation.isCancelled && !reachedStart && config.mergeDialogId != 0L && !config.isTopic && !config.isSavedMode) {
            fetchCloudMessagesForDialog(
                targetDialogId = config.mergeDialogId,
                isTopic = false,
                isSavedMode = false,
                topicId = 0L,
                collected = collected,
                seenKeys = seenKeys,
                usersMap = usersMap,
                chatsMap = chatsMap
            )
        }

        return collected
    }

    private fun fetchEncryptedLocalMessages(usersMap: LongSparseArray<TLGen_User>): ArrayList<TLRPC.Message> {
        val result = ArrayList<TLRPC.Message>()
        val latch = CountDownLatch(1)
        cancellation.activeWaitLatch = latch

        val storage = MessagesStorage.getInstance(config.currentAccount)
        val selfId = UserConfig.getInstance(config.currentAccount).clientUserId
        val encChat = MessagesController.getInstance(config.currentAccount)
            .getEncryptedChat(DialogObject.getEncryptedChatId(config.dialogId))
        if (encChat != null) {
            MessagesController.getInstance(config.currentAccount).getUser(encChat.user_id)
                ?.let { usersMap.put(it.id, it) }
        }

        storage.storageQueue.postRunnable {
            var cursor: SQLiteCursor? = null
            try {
                val db = storage.database ?: return@postRunnable
                cursor = if (config.startDateSec > 0 && config.endDateSec > 0) {
                    db.queryFinalized(
                        "SELECT data, mid, date, out, replydata FROM messages_v2 WHERE uid = ? AND date >= ? AND date <= ? ORDER BY date ASC, mid ASC",
                        config.dialogId, config.startDateSec, config.endDateSec
                    )
                } else {
                    db.queryFinalized(
                        "SELECT data, mid, date, out, replydata FROM messages_v2 WHERE uid = ? ORDER BY date ASC, mid ASC",
                        config.dialogId
                    )
                }
                while (cursor.next()) {
                    if (cancellation.isCancelled) break
                    val data = cursor.byteBufferValue(0) ?: continue
                    try {
                        val message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false)
                        if (message != null) {
                            message.readAttachPath(data, selfId)
                            message.id = cursor.intValue(1)
                            message.date = cursor.intValue(2)
                            message.out = cursor.intValue(3) != 0
                            message.dialog_id = config.dialogId
                            if (message.from_id == null) {
                                message.from_id = TLGen_Peer_peerUser().apply {
                                    user_id = if (message.out) selfId else (encChat?.user_id ?: 0L)
                                }
                            }
                            if (!cursor.isNull(4)) {
                                val replyData = cursor.byteBufferValue(4)
                                if (replyData != null) {
                                    try {
                                        message.replyMessage = TLRPC.Message.TLdeserialize(
                                            replyData,
                                            replyData.readInt32(false),
                                            false
                                        )
                                        message.replyMessage?.readAttachPath(replyData, selfId)
                                    } finally {
                                        replyData.reuse()
                                    }
                                }
                            }
                            if (message !is TLRPC.TL_messageEmpty) {
                                result.add(message)
                                if (result.size % 50 == 0) {
                                    onProgress(ChatExportController.STAGE_MESSAGES, result.size, 0)
                                }
                            }
                        }
                    } finally {
                        data.reuse()
                    }
                }
            } catch (e: Exception) {
                FileLog.e(e)
            } finally {
                cursor?.dispose()
                latch.countDown()
            }
        }

        try {
            latch.await()
        } catch (_: InterruptedException) {
        } finally {
            cancellation.activeWaitLatch = null
        }
        onProgress(ChatExportController.STAGE_MESSAGES, result.size, 0)
        return result
    }

    /**
     * Fetches cloud messages backwards in pages of 100.
     * @return true if pagination stopped because we passed config.startDateSec
     */
    @Throws(Exception::class)
    private fun fetchCloudMessagesForDialog(
        targetDialogId: Long,
        isTopic: Boolean,
        isSavedMode: Boolean,
        topicId: Long,
        collected: ArrayList<TLRPC.Message>,
        seenKeys: MutableSet<String>,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>
    ): Boolean {
        val messagesController = MessagesController.getInstance(config.currentAccount)
        val connectionsManager = ConnectionsManager.getInstance(config.currentAccount)

        val peerTargetId = if (isSavedMode && topicId != 0L) topicId else targetDialogId
        val inputPeer = messagesController.getInputPeer(peerTargetId)
        if (inputPeer == null || inputPeer is TLGen_InputPeer_inputPeerEmpty) {
            return false
        }

        var offsetId = 0
        // +60s safely covers MTProto strict `< offset_date` semantics and minor clock skew without scanning an extra day
        var offsetDate = if (config.endDateSec > 0) config.endDateSec + 60 else 0
        val pageSize = 100
        var emptyPages = 0

        while (!cancellation.isCancelled) {
            val request: org.telegram.tgnet.TLMethod<*> = when {
                isTopic && topicId != 0L -> TLMethod_messages_getReplies().apply {
                    peer = inputPeer
                    msg_id = topicId.toInt()
                    offset_id = offsetId
                    offset_date = if (offsetId == 0) offsetDate else 0
                    limit = pageSize
                }
                isSavedMode && topicId != 0L -> TLMethod_messages_getSavedHistory().apply {
                    peer = inputPeer
                    offset_id = offsetId
                    offset_date = if (offsetId == 0) offsetDate else 0
                    limit = pageSize
                }
                else -> TLMethod_messages_getHistory().apply {
                    peer = inputPeer
                    offset_id = offsetId
                    offset_date = if (offsetId == 0) offsetDate else 0
                    limit = pageSize
                }
            }

            val responseRef = AtomicReference<TLObject?>()
            val errorRef = AtomicReference<TLRPC.TL_error?>()
            val latch = CountDownLatch(1)
            cancellation.activeWaitLatch = latch

            val reqId = connectionsManager.sendRequest(request, RequestDelegate { response, error ->
                responseRef.set(response)
                errorRef.set(error)
                latch.countDown()
            })
            cancellation.activeRequestId.set(reqId)

            try {
                latch.await()
            } catch (_: InterruptedException) {
            } finally {
                cancellation.activeRequestId.set(0)
                cancellation.activeWaitLatch = null
            }

            if (cancellation.isCancelled) {
                return false
            }

            val error = errorRef.get()
            if (error != null) {
                val errText = error.text
                if (errText != null && errText.startsWith("FLOOD_WAIT_")) {
                    val waitSec = errText.removePrefix("FLOOD_WAIT_").toIntOrNull() ?: 3
                    if (waitSec > 30) {
                        throw IOException(errText)
                    }
                    cancellation.sleepCancellable(waitSec * 1000L + 200L)
                    continue
                }
                throw IOException(errText ?: "RPC error ${error.code}")
            }

            val res = responseRef.get() as? TLGen_messages_Messages ?: break

            res.users?.let { users ->
                for (u in users) {
                    if (u != null) usersMap.put(u.id, u)
                }
                messagesController.putUsers(users, true)
            }
            res.chats?.let { chats ->
                for (c in chats) {
                    if (c != null) chatsMap.put(c.id, c)
                }
                messagesController.putChats(chats, true)
            }

            val batch = res.messages
            if (batch == null || batch.isEmpty()) {
                break
            }

            var minIdInBatch = Int.MAX_VALUE
            var addedInBatch = 0
            var passedStartDate = false

            for (msg in batch) {
                if (msg == null) continue
                if (msg.id < minIdInBatch) {
                    minIdInBatch = msg.id
                }
                if (msg is TLRPC.TL_messageEmpty) {
                    continue
                }
                if (config.endDateSec > 0 && msg.date > config.endDateSec) {
                    continue
                }
                if (config.startDateSec > 0 && msg.date < config.startDateSec) {
                    passedStartDate = true
                    continue
                }
                msg.dialog_id = targetDialogId
                val key = exportMessageKey(msg)
                if (seenKeys.add(key)) {
                    collected.add(msg)
                    addedInBatch++
                }
            }

            onProgress(ChatExportController.STAGE_MESSAGES, collected.size, 0)

            if (passedStartDate) {
                return true
            }
            if (minIdInBatch == Int.MAX_VALUE || minIdInBatch <= 1 || (offsetId != 0 && minIdInBatch >= offsetId)) {
                break
            }
            if (addedInBatch == 0 && config.endDateSec == 0) {
                emptyPages++
                if (emptyPages >= 3) break
            } else {
                emptyPages = 0
            }

            offsetId = minIdInBatch
            offsetDate = 0

            if (batch.size < pageSize && res is TLGen_messages_Messages_messages) {
                break
            }

            cancellation.sleepCancellable(60)
        }
        return false
    }
}
