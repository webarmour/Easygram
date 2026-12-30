/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export

import androidx.collection.LongSparseArray
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*
import java.io.File

class ChatExportController(
    private val config: ChatExportConfig,
    private val callback: ChatExportCallback
) {

    private val cancellation = ExportCancellationSignal()

    fun start() {
        Thread({ runExport() }, "ChatExportWorker").start()
    }

    fun cancel() {
        cancellation.cancel(config.currentAccount)
    }

    private fun postProgress(stage: Int, current: Int, total: Int) {
        if (cancellation.isCancelled) return
        AndroidUtilities.runOnUIThread {
            if (!cancellation.isCancelled) {
                callback.onProgress(stage, current, total)
            }
        }
    }

    private fun runExport() {
        var outputFile: File? = null
        try {
            val usersMap = LongSparseArray<TLGen_User>()
            val chatsMap = LongSparseArray<TLGen_Chat>()

            // Seed current user and current peer
            val userConfig = UserConfig.getInstance(config.currentAccount)
            userConfig.currentUser?.let { usersMap.put(it.id, it) }

            val messagesController = MessagesController.getInstance(config.currentAccount)
            if (config.dialogId > 0) {
                messagesController.getUser(config.dialogId)?.let { usersMap.put(it.id, it) }
            } else if (config.dialogId < 0 && !DialogObject.isEncryptedDialog(config.dialogId)) {
                messagesController.getChat(-config.dialogId)?.let { chatsMap.put(it.id, it) }
            }

            postProgress(STAGE_MESSAGES, 0, 0)
            val fetcher = ChatExportMessageFetcher(config, cancellation, ::postProgress)
            val messages = fetcher.fetchAllMessages(usersMap, chatsMap)
            if (cancellation.isCancelled) {
                AndroidUtilities.runOnUIThread { callback.onCancelled() }
                return
            }
            if (messages.isEmpty()) {
                AndroidUtilities.runOnUIThread { callback.onEmpty() }
                return
            }

            // Sort oldest -> newest
            messages.sortWith(compareBy<TLRPC.Message>({ it.date }, { it.id }))

            // Build collision-safe lookup for reply references (important for migrated supergroups)
            val messagesByKey = HashMap<String, TLRPC.Message>(messages.size)
            for (m in messages) {
                messagesByKey[exportMessageKey(m)] = m
            }

            // Collect media descriptors
            val mediaByMessageKey = HashMap<String, ExportMediaDescriptor>()
            val mediaList = ArrayList<ExportMediaDescriptor>()
            for (m in messages) {
                val desc = ChatExportMediaLoader.inspectMedia(m, exportMessageKey(m))
                if (desc != null) {
                    mediaByMessageKey[desc.messageKey] = desc
                    mediaList.add(desc)
                }
            }

            var exportedMediaCount = 0
            if (config.includeMedia && mediaList.isNotEmpty()) {
                val mediaLoader = ChatExportMediaLoader(config, cancellation, ::postProgress)
                exportedMediaCount = mediaLoader.resolveAndDownloadMedia(mediaList, usersMap, chatsMap)
                if (cancellation.isCancelled) {
                    AndroidUtilities.runOnUIThread { callback.onCancelled() }
                    return
                }
            }

            postProgress(STAGE_BUILDING, 0, if (config.includeMedia) exportedMediaCount else 0)

            val exportDir = ChatExportStorage.getExportCacheDir()
            ChatExportStorage.cleanupOldExports(exportDir)

            val writeZip = config.includeMedia && exportedMediaCount > 0
            val baseFileName = ChatExportStorage.buildOutputFileName(config, if (writeZip) "zip" else "html")
            val targetFile = File(exportDir, baseFileName)
            outputFile = targetFile
            if (targetFile.exists()) {
                targetFile.delete()
            }

            val renderer = ChatExportHtmlRenderer(config, cancellation)
            if (writeZip) {
                ChatExportStorage.writeZipExport(
                    zipFile = targetFile,
                    renderer = renderer,
                    cancellation = cancellation,
                    messages = messages,
                    messagesByKey = messagesByKey,
                    mediaByMessageKey = mediaByMessageKey,
                    mediaList = mediaList,
                    usersMap = usersMap,
                    chatsMap = chatsMap,
                    exportedMediaCount = exportedMediaCount,
                    onProgress = ::postProgress
                )
            } else {
                ChatExportStorage.writeHtmlFile(
                    htmlFile = targetFile,
                    renderer = renderer,
                    messages = messages,
                    messagesByKey = messagesByKey,
                    mediaByMessageKey = mediaByMessageKey,
                    usersMap = usersMap,
                    chatsMap = chatsMap,
                    exportedMediaCount = 0
                )
            }

            if (cancellation.isCancelled) {
                targetFile.delete()
                AndroidUtilities.runOnUIThread { callback.onCancelled() }
                return
            }

            postProgress(STAGE_SAVING, 0, 0)
            val mimeType = if (writeZip) "application/zip" else "text/html"
            val savedUri = ChatExportStorage.saveCopyToDownloads(targetFile, baseFileName, mimeType)

            val result = ChatExportResult(
                shareFile = targetFile,
                downloadsUri = savedUri,
                fileName = baseFileName,
                mimeType = mimeType,
                messageCount = messages.size,
                mediaCount = exportedMediaCount,
                fileSizeBytes = targetFile.length()
            )
            AndroidUtilities.runOnUIThread { callback.onComplete(result) }
        } catch (t: Throwable) {
            FileLog.e(t)
            outputFile?.let {
                try {
                    if (it.exists()) it.delete()
                } catch (_: Throwable) {
                }
            }
            if (cancellation.isCancelled) {
                AndroidUtilities.runOnUIThread { callback.onCancelled() }
            } else {
                val err = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                AndroidUtilities.runOnUIThread { callback.onError(err) }
            }
        }
    }

    companion object {
        const val STAGE_MESSAGES = 0
        const val STAGE_MEDIA = 1
        const val STAGE_BUILDING = 2
        const val STAGE_SAVING = 3
    }
}
