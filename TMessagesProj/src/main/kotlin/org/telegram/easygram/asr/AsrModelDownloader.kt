/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.os.SystemClock
import org.telegram.messenger.FileLog
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.math.min

/**
 * File storage, SHA-256 verification, and resumable HTTP download helpers for [EasygramAsrModelManager].
 */
internal object AsrModelDownloader {

    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    fun readySignature(model: EasygramAsrModels.Model): String {
        val sb = StringBuilder()
        for (f in model.files) {
            sb.append(f.name).append(' ').append(f.sha256).append('\n')
        }
        return sb.toString()
    }

    fun nextSlotDirName(modelId: String, currentDirName: String): String =
        if (currentDirName == "$modelId.a") "$modelId.b" else "$modelId.a"

    fun verifyInstalledDir(dir: File, model: EasygramAsrModels.Model): Boolean {
        val marker = File(dir, "ready")
        if (!marker.exists()) {
            return false
        }
        return try {
            val content = String(readAll(marker), StandardCharsets.UTF_8)
            if (content != readySignature(model)) {
                return false
            }
            for (f in model.files) {
                val file = File(dir, f.name)
                if (file.length() != f.size) {
                    return false
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun partialBytes(model: EasygramAsrModels.Model, dir: File): Long {
        var sum = 0L
        for (f in model.files) {
            val done = File(dir, f.name)
            sum += if (done.length() == f.size) {
                f.size
            } else {
                min(f.size, File(dir, "${f.name}.${f.sha256}.part").length())
            }
        }
        return sum
    }

    fun dirSize(dir: File): Long {
        val files = dir.listFiles() ?: return 0L
        var sum = 0L
        for (f in files) {
            sum += if (f.isDirectory) dirSize(f) else f.length()
        }
        return sum
    }

    fun deleteRecursive(file: File) {
        val children = file.listFiles()
        if (children != null) {
            for (c in children) {
                deleteRecursive(c)
            }
        }
        file.delete()
    }

    @Throws(Exception::class)
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                digest.update(buf, 0, n)
            }
        }
        val bytes = digest.digest()
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xff
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0f]
        }
        return String(chars)
    }

    @Throws(IOException::class)
    fun readAll(file: File): ByteArray {
        FileInputStream(file).use { input ->
            val data = ByteArray(file.length().toInt())
            var off = 0
            while (off < data.size) {
                val n = input.read(data, off, data.size - off)
                if (n == -1) break
                off += n
            }
            return data
        }
    }

    fun selectReadyModel(
        lang: String,
        selectedId: String,
        isReady: (EasygramAsrModels.Model) -> Boolean,
    ): EasygramAsrModels.Model? {
        val selected = EasygramAsrModels.byId(selectedId)
        if (selected != null && isReady(selected)) {
            return selected
        }
        // the chosen model is not downloaded (yet): any downloaded one of the language, best first
        var best: EasygramAsrModels.Model? = null
        for (m in EasygramAsrModels.forLang(lang)) {
            if (isReady(m) && (best == null || m.tier > best.tier)) {
                best = m
            }
        }
        return best
    }

    private const val MAX_CONSECUTIVE_RETRIES = 3
    private const val MAX_TOTAL_ATTEMPTS = 8
    private const val RETRY_POLL_STEP_MS = 250L
    private val RETRY_DELAYS_MS = longArrayOf(2000L, 5000L, 10000L)

    fun downloadFile(
        fileSpec: EasygramAsrModels.ModelFile,
        initialUrl: String,
        part: File,
        target: File,
        currentDownloaded: Long,
        isCancelled: () -> Boolean,
        shouldAbortForMeteredNetwork: () -> Boolean,
        onDownloadedUpdate: (Long) -> Unit,
        onProgressNotify: () -> Unit,
        onConnectionChanged: (HttpURLConnection?) -> Unit = {},
        clockMs: () -> Long = { SystemClock.elapsedRealtime() },
        sleepMs: (Long) -> Unit = { Thread.sleep(it) },
        logError: (String, Throwable?) -> Unit = { msg, err ->
            if (err != null) FileLog.e(err) else FileLog.e(msg)
        },
    ): Int {
        val baseline = currentDownloaded - min(fileSpec.size, part.length())
        var consecutiveRetries = 0
        var totalAttempts = 0

        while (true) {
            if (isCancelled()) {
                return EasygramAsrModelManager.ERROR_NONE
            }
            if (shouldAbortForMeteredNetwork()) {
                return EasygramAsrModelManager.ERROR_WIFI_REQUIRED
            }
            totalAttempts++
            val bytesBeforeAttempt = part.length()
            val result = downloadFileOnce(
                fileSpec = fileSpec,
                initialUrl = initialUrl,
                part = part,
                target = target,
                baseline = baseline,
                isCancelled = isCancelled,
                shouldAbortForMeteredNetwork = shouldAbortForMeteredNetwork,
                onDownloadedUpdate = onDownloadedUpdate,
                onProgressNotify = onProgressNotify,
                onConnectionChanged = onConnectionChanged,
                clockMs = clockMs,
                logError = logError,
            )
            if (result != EasygramAsrModelManager.ERROR_NETWORK || isCancelled()) {
                return if (isCancelled()) EasygramAsrModelManager.ERROR_NONE else result
            }
            // If we made forward progress during this attempt, reset the consecutive retry counter
            // so a slow/flaky background connection can resume and complete large models.
            if (part.length() > bytesBeforeAttempt) {
                consecutiveRetries = 0
            }
            if (consecutiveRetries >= MAX_CONSECUTIVE_RETRIES || totalAttempts >= MAX_TOTAL_ATTEMPTS) {
                return EasygramAsrModelManager.ERROR_NETWORK
            }
            val delayMs = RETRY_DELAYS_MS[min(consecutiveRetries, RETRY_DELAYS_MS.lastIndex)]
            consecutiveRetries++
            if (!waitWithCancellation(delayMs, isCancelled, shouldAbortForMeteredNetwork, sleepMs)) {
                return if (isCancelled()) {
                    EasygramAsrModelManager.ERROR_NONE
                } else {
                    EasygramAsrModelManager.ERROR_WIFI_REQUIRED
                }
            }
        }
    }

    private fun waitWithCancellation(
        delayMs: Long,
        isCancelled: () -> Boolean,
        shouldAbortForMeteredNetwork: () -> Boolean,
        sleepMs: (Long) -> Unit,
    ): Boolean {
        var remaining = delayMs
        while (remaining > 0L) {
            if (isCancelled() || shouldAbortForMeteredNetwork()) {
                return false
            }
            val step = min(remaining, RETRY_POLL_STEP_MS)
            try {
                sleepMs(step)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
            remaining -= step
        }
        return !isCancelled() && !shouldAbortForMeteredNetwork()
    }

    private fun downloadFileOnce(
        fileSpec: EasygramAsrModels.ModelFile,
        initialUrl: String,
        part: File,
        target: File,
        baseline: Long,
        isCancelled: () -> Boolean,
        shouldAbortForMeteredNetwork: () -> Boolean,
        onDownloadedUpdate: (Long) -> Unit,
        onProgressNotify: () -> Unit,
        onConnectionChanged: (HttpURLConnection?) -> Unit,
        clockMs: () -> Long,
        logError: (String, Throwable?) -> Unit,
    ): Int {
        var url = initialUrl
        for (redirects in 0 until 6) {
            if (isCancelled()) {
                return EasygramAsrModelManager.ERROR_NONE
            }
            var conn: HttpURLConnection? = null
            try {
                var have = part.length()
                if (have > fileSpec.size) {
                    part.delete()
                    have = 0L
                }
                if (have < fileSpec.size) {
                    conn = URL(url).openConnection() as HttpURLConnection
                    onConnectionChanged(conn)
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    conn.setRequestProperty("User-Agent", "easygram")
                    if (have > 0L) {
                        conn.setRequestProperty("Range", "bytes=$have-")
                    }
                    val code = conn.responseCode
                    if (isCancelled()) {
                        return EasygramAsrModelManager.ERROR_NONE
                    }
                    if (code in 300..399) {
                        val location = conn.getHeaderField("Location") ?: return EasygramAsrModelManager.ERROR_NETWORK
                        url = URL(URL(url), location).toString()
                        continue
                    }
                    if (code == 416 && have > 0L) {
                        // the server says the range is past the end: the part is complete or broken, check below
                    } else if (code != 200 && code != 206) {
                        logError("easygram asr: HTTP $code for $url", null)
                        return EasygramAsrModelManager.ERROR_NETWORK
                    } else {
                        val append = code == 206
                        if (!append) {
                            have = 0L
                        }
                        onDownloadedUpdate(baseline + have)
                        conn.inputStream.use { input ->
                            RandomAccessFile(part, "rw").use { out ->
                                out.setLength(have)
                                out.seek(have)
                                val buf = ByteArray(64 * 1024)
                                var lastNotify = 0L
                                var lastNetCheck = clockMs()
                                while (true) {
                                    if (isCancelled()) {
                                        return EasygramAsrModelManager.ERROR_NONE
                                    }
                                    val n = input.read(buf)
                                    if (n == -1) break
                                    if (isCancelled()) {
                                        return EasygramAsrModelManager.ERROR_NONE
                                    }
                                    out.write(buf, 0, n)
                                    have += n
                                    onDownloadedUpdate(baseline + have)
                                    val now = clockMs()
                                    if (now - lastNotify > 250L) {
                                        lastNotify = now
                                        onProgressNotify()
                                    }
                                    if (now - lastNetCheck > 5000L) {
                                        lastNetCheck = now
                                        if (shouldAbortForMeteredNetwork()) {
                                            return EasygramAsrModelManager.ERROR_WIFI_REQUIRED
                                        }
                                    }
                                }
                            }
                        }
                        if (isCancelled()) {
                            return EasygramAsrModelManager.ERROR_NONE
                        }
                        if (part.length() < fileSpec.size) {
                            // Stream ended before expected size (e.g. TCP FIN during background switch):
                            // keep the partial file so the retry loop resumes with an HTTP Range request.
                            logError("easygram asr: truncated stream for ${fileSpec.name} (${part.length()}/${fileSpec.size}) from $url", null)
                            return EasygramAsrModelManager.ERROR_NETWORK
                        }
                    }
                }
                if (isCancelled()) {
                    return EasygramAsrModelManager.ERROR_NONE
                }
                if (part.length() != fileSpec.size || sha256(part) != fileSpec.sha256) {
                    logError("easygram asr: checksum mismatch for ${fileSpec.name} from $url", null)
                    part.delete()
                    onDownloadedUpdate(baseline)
                    return EasygramAsrModelManager.ERROR_CHECKSUM
                }
                if (!part.renameTo(target)) {
                    return EasygramAsrModelManager.ERROR_NO_SPACE
                }
                onDownloadedUpdate(baseline + fileSpec.size)
                return EasygramAsrModelManager.ERROR_NONE
            } catch (e: IOException) {
                if (isCancelled()) {
                    return EasygramAsrModelManager.ERROR_NONE
                }
                logError("", e)
                return EasygramAsrModelManager.ERROR_NETWORK
            } catch (e: Exception) {
                if (isCancelled()) {
                    return EasygramAsrModelManager.ERROR_NONE
                }
                logError("", e)
                return EasygramAsrModelManager.ERROR_NETWORK
            } finally {
                onConnectionChanged(null)
                conn?.disconnect()
            }
        }
        return EasygramAsrModelManager.ERROR_NETWORK
    }
}
