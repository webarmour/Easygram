/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export

import android.net.Uri
import org.telegram.messenger.FileLoader
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

data class ChatExportConfig(
    val currentAccount: Int,
    val dialogId: Long,
    val mergeDialogId: Long,
    val topicId: Long,
    val isTopic: Boolean,
    val isSavedMode: Boolean,
    val chatTitle: String,
    val chatSubtitle: String,
    val startDateSec: Int,
    val endDateSec: Int,
    val periodDescription: String,
    val includeMedia: Boolean
)

data class ChatExportResult(
    val shareFile: File,
    val downloadsUri: Uri?,
    val fileName: String,
    val mimeType: String,
    val messageCount: Int,
    val mediaCount: Int,
    val fileSizeBytes: Long
)

interface ChatExportCallback {
    fun onProgress(stage: Int, current: Int, total: Int)
    fun onComplete(result: ChatExportResult)
    fun onEmpty()
    fun onError(message: String)
    fun onCancelled()
}

internal enum class ExportMediaKind {
    PHOTO,
    VIDEO,
    ROUND_VIDEO,
    VOICE,
    AUDIO,
    GIF,
    STICKER,
    DOCUMENT
}

internal class ExportMediaDescriptor(
    val message: TLRPC.Message,
    val messageKey: String,
    val kind: ExportMediaKind,
    val photo: TLRPC.Photo?,
    val photoSize: TLRPC.PhotoSize?,
    val document: TLRPC.Document?,
    val displayName: String,
    val extension: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationSec: Int,
    val stickerEmoji: String,
    val isTtlMedia: Boolean
) {
    var localFile: File? = null
    var archiveRelPath: String? = null
    var unavailable: Boolean = false
}

internal data class ExportSenderInfo(
    val name: String,
    val initials: String,
    val color: String
)

internal fun exportMessageKey(message: TLRPC.Message): String = "${message.dialog_id}_${message.id}"

internal class ExportCancellationSignal {
    private val cancelled = AtomicBoolean(false)
    val activeRequestId = AtomicInteger(0)

    @Volatile
    var activeWaitLatch: CountDownLatch? = null

    @Volatile
    var activeDownloadDescriptor: ExportMediaDescriptor? = null

    val isCancelled: Boolean
        get() = cancelled.get()

    fun cancel(currentAccount: Int) {
        if (cancelled.compareAndSet(false, true)) {
            val reqId = activeRequestId.getAndSet(0)
            if (reqId != 0) {
                ConnectionsManager.getInstance(currentAccount).cancelRequest(reqId, true)
            }
            val desc = activeDownloadDescriptor
            if (desc != null) {
                val fileLoader = FileLoader.getInstance(currentAccount)
                when {
                    desc.document != null -> fileLoader.cancelLoadFile(desc.document, false)
                    desc.photoSize != null -> fileLoader.cancelLoadFile(desc.photoSize, false)
                }
            }
            activeWaitLatch?.countDown()
        }
    }

    fun sleepCancellable(millis: Long) {
        val deadline = System.currentTimeMillis() + millis
        while (!cancelled.get()) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) break
            try {
                Thread.sleep(min(remaining, 150L))
            } catch (_: InterruptedException) {
                break
            }
        }
    }
}
