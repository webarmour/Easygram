/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.collection.LongSparseArray
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

internal object ChatExportStorage {

    @Throws(IOException::class)
    fun writeZipExport(
        zipFile: File,
        renderer: ChatExportHtmlRenderer,
        cancellation: ExportCancellationSignal,
        messages: ArrayList<TLRPC.Message>,
        messagesByKey: Map<String, TLRPC.Message>,
        mediaByMessageKey: Map<String, ExportMediaDescriptor>,
        mediaList: ArrayList<ExportMediaDescriptor>,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>,
        exportedMediaCount: Int,
        onProgress: (stage: Int, current: Int, total: Int) -> Unit
    ) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile), 65536)).use { zos ->
            zos.setLevel(1)

            zos.putNextEntry(ZipEntry("messages.html"))
            val writer = BufferedWriter(OutputStreamWriter(zos, StandardCharsets.UTF_8), 65536)
            renderer.writeHtmlContent(writer, messages, messagesByKey, mediaByMessageKey, usersMap, chatsMap, exportedMediaCount)
            writer.flush()
            zos.closeEntry()

            val buffer = ByteArray(65536)
            var packed = 0
            for (desc in mediaList) {
                if (cancellation.isCancelled) return
                val localFile = desc.localFile ?: continue
                val relPath = desc.archiveRelPath ?: continue
                if (!localFile.exists() || !localFile.isFile) continue

                zos.putNextEntry(ZipEntry(relPath))
                FileInputStream(localFile).use { fis ->
                    while (true) {
                        if (cancellation.isCancelled) return
                        val read = fis.read(buffer)
                        if (read == -1) break
                        zos.write(buffer, 0, read)
                    }
                }
                zos.closeEntry()
                packed++
                if (packed % 10 == 0 || packed == exportedMediaCount) {
                    onProgress(ChatExportController.STAGE_BUILDING, packed, exportedMediaCount)
                }
            }
        }
    }

    @Throws(IOException::class)
    fun writeHtmlFile(
        htmlFile: File,
        renderer: ChatExportHtmlRenderer,
        messages: ArrayList<TLRPC.Message>,
        messagesByKey: Map<String, TLRPC.Message>,
        mediaByMessageKey: Map<String, ExportMediaDescriptor>,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>,
        exportedMediaCount: Int
    ) {
        BufferedWriter(OutputStreamWriter(FileOutputStream(htmlFile), StandardCharsets.UTF_8), 65536).use { writer ->
            renderer.writeHtmlContent(writer, messages, messagesByKey, mediaByMessageKey, usersMap, chatsMap, exportedMediaCount)
            writer.flush()
        }
    }

    fun buildOutputFileName(config: ChatExportConfig, ext: String): String {
        var safeTitle = sanitizeFilename(config.chatTitle)
        if (safeTitle.isEmpty()) {
            safeTitle = "chat_${abs(config.dialogId)}"
        }
        if (safeTitle.length > 36) {
            safeTitle = safeTitle.substring(0, 36)
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val rangePart = if (config.startDateSec > 0 && config.endDateSec > 0) {
            val s = fmt.format(Date(config.startDateSec * 1000L))
            val e = fmt.format(Date(config.endDateSec * 1000L))
            if (s == e) s else "${s}_$e"
        } else {
            fmt.format(Date())
        }
        return "export_${safeTitle}_$rangePart.$ext"
    }

    fun makeUniqueArchiveFileName(desc: ExportMediaDescriptor, usedNames: MutableSet<String>): String {
        var safeBase = sanitizeFilename(desc.displayName)
        if (safeBase.isEmpty()) {
            safeBase = "${desc.kind.name.lowercase(Locale.US)}_${desc.message.id}.${desc.extension}"
        }
        if (!safeBase.contains('.') && desc.extension.isNotEmpty()) {
            safeBase = "$safeBase.${desc.extension}"
        }
        var candidate = "${desc.message.id}_$safeBase"
        if (candidate.length > 80) {
            val extPart = ".${desc.extension}"
            candidate = candidate.substring(0, (80 - extPart.length).coerceAtLeast(10)) + extPart
        }
        var suffix = 1
        var unique = candidate
        while (!usedNames.add(unique.lowercase(Locale.US))) {
            val dot = candidate.lastIndexOf('.')
            unique = if (dot > 0) {
                "${candidate.substring(0, dot)}_$suffix${candidate.substring(dot)}"
            } else {
                "${candidate}_$suffix"
            }
            suffix++
        }
        return unique
    }

    fun sanitizeFilename(input: String?): String {
        if (input.isNullOrBlank()) return ""
        return input.trim()
            .replace("[\\\\/:*?\"<>|#%\\s]+".toRegex(), "_")
            .replace("_+".toRegex(), "_")
            .trim('_')
    }

    fun getExportCacheDir(): File {
        val dir = File(ApplicationLoader.applicationContext.filesDir, "cache/chat_exports")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun cleanupOldExports(dir: File) {
        try {
            val files = dir.listFiles() ?: return
            if (files.size <= 5) return
            files.sortByDescending { it.lastModified() }
            for (i in 5 until files.size) {
                files[i].delete()
            }
        } catch (_: Throwable) {
        }
    }

    fun saveCopyToDownloads(sourceFile: File, fileName: String, mimeType: String): Uri? {
        val context = ApplicationLoader.applicationContext ?: return null
        if (!sourceFile.exists()) return null
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}${File.separator}easygram${File.separator}"
                    )
                }
                val uri = context.contentResolver.insert(
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    values
                ) ?: return null
                try {
                    val out = context.contentResolver.openOutputStream(uri)
                        ?: throw IOException("Unable to open Downloads output stream")
                    out.use { outputStream ->
                        FileInputStream(sourceFile).use { inputStream ->
                            inputStream.copyTo(outputStream, bufferSize = 65536)
                        }
                        outputStream.flush()
                    }
                    uri
                } catch (e: Throwable) {
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (_: Throwable) {
                    }
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "easygram")
                if (!dir.exists()) {
                    dir.mkdirs()
                }
                var dest = File(dir, fileName)
                var idx = 1
                while (dest.exists() && idx < 50) {
                    val dot = fileName.lastIndexOf('.')
                    val alt = if (dot > 0) {
                        "${fileName.substring(0, dot)}($idx)${fileName.substring(dot)}"
                    } else {
                        "$fileName($idx)"
                    }
                    dest = File(dir, alt)
                    idx++
                }
                FileInputStream(sourceFile).use { inputStream ->
                    FileOutputStream(dest).use { outputStream ->
                        inputStream.copyTo(outputStream, bufferSize = 65536)
                        outputStream.flush()
                    }
                }
                Uri.fromFile(dest)
            }
        } catch (t: Throwable) {
            FileLog.e(t)
            null
        }
    }
}
