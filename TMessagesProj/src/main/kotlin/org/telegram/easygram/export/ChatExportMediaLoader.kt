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
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

internal class ChatExportMediaLoader(
    private val config: ChatExportConfig,
    private val cancellation: ExportCancellationSignal,
    private val onProgress: (stage: Int, current: Int, total: Int) -> Unit
) {

    fun resolveAndDownloadMedia(
        mediaList: ArrayList<ExportMediaDescriptor>,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>
    ): Int {
        val fileLoader = FileLoader.getInstance(config.currentAccount)
        val total = mediaList.size
        var exported = 0
        val usedArchiveNames = HashSet<String>()

        onProgress(ChatExportController.STAGE_MEDIA, 0, total)

        for (i in 0 until total) {
            if (cancellation.isCancelled) {
                return exported
            }
            val desc = mediaList[i]
            if (desc.isTtlMedia) {
                desc.unavailable = true
                onProgress(ChatExportController.STAGE_MEDIA, i + 1, total)
                continue
            }

            var file = findExistingMediaFile(fileLoader, desc)
            if (!isValidFile(file) && !DialogObject.isEncryptedDialog(desc.message.dialog_id)) {
                file = downloadMediaFile(fileLoader, desc, usersMap, chatsMap)
            }

            if (isValidFile(file)) {
                desc.localFile = file
                desc.archiveRelPath = "media/${ChatExportStorage.makeUniqueArchiveFileName(desc, usedArchiveNames)}"
                exported++
            } else {
                desc.unavailable = true
            }

            onProgress(ChatExportController.STAGE_MEDIA, i + 1, total)
        }

        return exported
    }

    private fun findExistingMediaFile(fileLoader: FileLoader, desc: ExportMediaDescriptor): File? {
        val attachPath = desc.message.attachPath
        if (!attachPath.isNullOrEmpty()) {
            val f = File(attachPath)
            if (isValidFile(f)) return f
        }
        val pathToMsg = fileLoader.getPathToMessage(desc.message, false)
        if (isValidFile(pathToMsg)) return pathToMsg

        desc.photoSize?.let { ps ->
            val photoPath = fileLoader.getPathToAttach(ps, true)
            if (isValidFile(photoPath)) return photoPath
        }
        desc.document?.let { doc ->
            val docPath = fileLoader.getPathToAttach(doc, true)
            if (isValidFile(docPath)) return docPath
        }
        return null
    }

    private fun downloadMediaFile(
        fileLoader: FileLoader,
        desc: ExportMediaDescriptor,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>
    ): File? {
        val expectedFileName = when {
            desc.photo != null && desc.photoSize != null -> FileLoader.getAttachFileName(desc.photoSize)
            desc.document != null -> FileLoader.getAttachFileName(desc.document)
            else -> null
        }
        if (expectedFileName.isNullOrEmpty()) {
            return null
        }

        val latch = CountDownLatch(1)
        val loadFailed = AtomicBoolean(false)
        val loadedFileRef = AtomicReference<File?>()
        cancellation.activeWaitLatch = latch
        cancellation.activeDownloadDescriptor = desc

        val notificationCenter = NotificationCenter.getInstance(config.currentAccount)
        val delegate = NotificationCenter.NotificationCenterDelegate { id, _, args ->
            if (args == null || args.isEmpty()) return@NotificationCenterDelegate
            val fn = args[0] as? String ?: return@NotificationCenterDelegate
            if (expectedFileName != fn) return@NotificationCenterDelegate
            if (id == NotificationCenter.fileLoadFailed) {
                loadFailed.set(true)
            } else if (id == NotificationCenter.fileLoaded && args.size > 1 && args[1] is File) {
                loadedFileRef.set(args[1] as File)
            }
            latch.countDown()
        }

        try {
            AndroidUtilities.runOnUIThread {
                if (cancellation.isCancelled) {
                    latch.countDown()
                    return@runOnUIThread
                }
                notificationCenter.addObserver(delegate, NotificationCenter.fileLoaded)
                notificationCenter.addObserver(delegate, NotificationCenter.fileLoadFailed)

                // Re-check right after registering observer in case download completed just before
                val already = findExistingMediaFile(fileLoader, desc)
                if (isValidFile(already)) {
                    loadedFileRef.set(already)
                    latch.countDown()
                    return@runOnUIThread
                }

                val parentObject = try {
                    MessageObject(config.currentAccount, desc.message, usersMap, chatsMap, false, false)
                } catch (_: Throwable) {
                    null
                }

                when {
                    desc.photo != null && desc.photoSize != null -> {
                        val loc = ImageLocation.getForPhoto(desc.photoSize, desc.photo)
                        if (loc != null) {
                            fileLoader.loadFile(loc, parentObject, null, FileLoader.PRIORITY_HIGH, 0)
                        } else {
                            latch.countDown()
                        }
                    }
                    desc.document != null -> {
                        fileLoader.loadFile(desc.document, parentObject, FileLoader.PRIORITY_HIGH, 0)
                    }
                    else -> latch.countDown()
                }
            }

            try {
                latch.await(MEDIA_DOWNLOAD_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
            }
        } finally {
            cancellation.activeDownloadDescriptor = null
            cancellation.activeWaitLatch = null
            AndroidUtilities.runOnUIThread {
                notificationCenter.removeObserver(delegate, NotificationCenter.fileLoaded)
                notificationCenter.removeObserver(delegate, NotificationCenter.fileLoadFailed)
            }
        }

        if (cancellation.isCancelled || loadFailed.get()) {
            return null
        }
        val direct = loadedFileRef.get()
        if (isValidFile(direct)) {
            return direct
        }
        return findExistingMediaFile(fileLoader, desc)
    }

    companion object {
        private const val MEDIA_DOWNLOAD_TIMEOUT_SECONDS = 120

        fun inspectMedia(msg: TLRPC.Message, msgKey: String): ExportMediaDescriptor? {
            val media = msg.media ?: return null
            if (media is TLRPC.TL_messageMediaEmpty) return null

            val isTtl = media.ttl_seconds > 0 || msg.ttl > 0

            if (media is TLRPC.TL_messageMediaPhoto) {
                val photo = media.photo
                if (photo !is TLRPC.TL_photo || photo.id == 0L) {
                    return null
                }
                val rawBest = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, AndroidUtilities.getPhotoSize())
                    ?: FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 1280)
                val downloadableSize = rawBest?.takeIf { isDownloadablePhotoSize(it) }
                val size = downloadableSize?.size?.toLong() ?: 0L
                return ExportMediaDescriptor(
                    message = msg,
                    messageKey = msgKey,
                    kind = ExportMediaKind.PHOTO,
                    photo = photo,
                    photoSize = downloadableSize,
                    document = null,
                    displayName = "photo_${msg.id}.jpg",
                    extension = "jpg",
                    mimeType = "image/jpeg",
                    sizeBytes = size,
                    durationSec = 0,
                    stickerEmoji = "",
                    isTtlMedia = isTtl
                )
            }

            if (media is TLRPC.TL_messageMediaDocument) {
                val doc = media.document ?: return null
                if (doc is TLRPC.TL_documentEmpty || doc.id == 0L) {
                    return null
                }
                var kind = ExportMediaKind.DOCUMENT
                var duration = 0
                val fileName = FileLoader.getDocumentFileName(doc) ?: ""
                var stickerEmoji = ""
                var audioTitle: String? = null
                var audioPerformer: String? = null

                doc.attributes?.forEach { attr ->
                    when (attr) {
                        is TLRPC.TL_documentAttributeAnimated -> kind = ExportMediaKind.GIF
                        is TLRPC.TL_documentAttributeSticker -> {
                            kind = ExportMediaKind.STICKER
                            if (!attr.alt.isNullOrEmpty()) {
                                stickerEmoji = attr.alt
                            }
                        }
                        is TLRPC.TL_documentAttributeVideo -> {
                            duration = attr.duration.roundToInt()
                            if (attr.round_message) {
                                kind = ExportMediaKind.ROUND_VIDEO
                            } else if (kind != ExportMediaKind.GIF) {
                                kind = ExportMediaKind.VIDEO
                            }
                        }
                        is TLRPC.TL_documentAttributeAudio -> {
                            duration = attr.duration.roundToInt()
                            if (attr.voice) {
                                kind = ExportMediaKind.VOICE
                            } else {
                                kind = ExportMediaKind.AUDIO
                                audioTitle = attr.title
                                audioPerformer = attr.performer
                            }
                        }
                    }
                }

                val ext = guessExtension(doc, fileName, kind)
                val displayName = when {
                    fileName.isNotEmpty() -> fileName
                    kind == ExportMediaKind.AUDIO && (!audioPerformer.isNullOrEmpty() || !audioTitle.isNullOrEmpty()) -> {
                        listOfNotNull(
                            audioPerformer?.takeIf { it.isNotBlank() },
                            audioTitle?.takeIf { it.isNotBlank() }
                        ).joinToString(" - ")
                    }
                    else -> "${kind.name.lowercase(Locale.US)}_${msg.id}.$ext"
                }
                val mime = doc.mime_type?.takeIf { it.isNotEmpty() } ?: guessMimeType(ext, kind)
                return ExportMediaDescriptor(
                    message = msg,
                    messageKey = msgKey,
                    kind = kind,
                    photo = null,
                    photoSize = null,
                    document = doc,
                    displayName = displayName,
                    extension = ext,
                    mimeType = mime,
                    sizeBytes = doc.size,
                    durationSec = duration,
                    stickerEmoji = stickerEmoji,
                    isTtlMedia = isTtl
                )
            }

            return null
        }

        private fun isDownloadablePhotoSize(size: TLRPC.PhotoSize): Boolean {
            if (size is TLRPC.TL_photoSizeEmpty ||
                size is TLRPC.TL_photoStrippedSize ||
                size is TLRPC.TL_photoCachedSize ||
                size is TLRPC.TL_photoPathSize
            ) {
                return false
            }
            return !FileLoader.getAttachFileName(size).isNullOrEmpty()
        }

        private fun isValidFile(file: File?): Boolean {
            return file != null && file.exists() && file.isFile && file.length() > 0L
        }

        private fun guessExtension(doc: TLRPC.Document?, fileName: String, kind: ExportMediaKind): String {
            if (fileName.isNotEmpty()) {
                val dot = fileName.lastIndexOf('.')
                if (dot > 0 && dot < fileName.length - 1) {
                    val ext = fileName.substring(dot + 1)
                        .lowercase(Locale.US)
                        .replace("[^a-z0-9]".toRegex(), "")
                    if (ext.isNotEmpty() && ext.length <= 8) {
                        return ext
                    }
                }
            }
            val mime = doc?.mime_type?.lowercase(Locale.US) ?: ""
            return when {
                "mp4" in mime -> "mp4"
                "webm" in mime -> "webm"
                "ogg" in mime || "opus" in mime -> "ogg"
                "mpeg" in mime || "mp3" in mime -> "mp3"
                "m4a" in mime || "aac" in mime -> "m4a"
                "webp" in mime -> "webp"
                "png" in mime -> "png"
                "jpeg" in mime || "jpg" in mime -> "jpg"
                "gif" in mime -> "gif"
                "pdf" in mime -> "pdf"
                "tgs" in mime || "tgsticker" in mime -> "tgs"
                kind == ExportMediaKind.VIDEO || kind == ExportMediaKind.ROUND_VIDEO || kind == ExportMediaKind.GIF -> "mp4"
                kind == ExportMediaKind.VOICE -> "ogg"
                kind == ExportMediaKind.AUDIO -> "mp3"
                kind == ExportMediaKind.STICKER -> "webp"
                else -> "bin"
            }
        }

        private fun guessMimeType(ext: String, kind: ExportMediaKind): String = when (kind) {
            ExportMediaKind.PHOTO -> "image/jpeg"
            ExportMediaKind.VIDEO, ExportMediaKind.ROUND_VIDEO, ExportMediaKind.GIF -> "video/mp4"
            ExportMediaKind.VOICE -> "audio/ogg"
            ExportMediaKind.AUDIO -> "audio/mpeg"
            ExportMediaKind.STICKER -> if (ext == "webp") "image/webp" else "application/octet-stream"
            ExportMediaKind.DOCUMENT -> "application/octet-stream"
        }
    }
}
