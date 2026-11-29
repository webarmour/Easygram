/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference

class AsrModelDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sha256VerifyInstalledDirPartialBytesAndSlots() {
        val dir = tempFolder.newFolder("model")
        val f1 = File(dir, "a.bin").apply { writeBytes("hello world".toByteArray(StandardCharsets.UTF_8)) }
        val hash1 = AsrModelDownloader.sha256(f1)
        assertEquals("b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9", hash1)

        val f2Content = "second file".toByteArray(StandardCharsets.UTF_8)
        val f2Tmp = File(dir, "tmp.bin").apply { writeBytes(f2Content) }
        val hash2 = AsrModelDownloader.sha256(f2Tmp)
        f2Tmp.delete()

        val model = EasygramAsrModels.Model(
            "test-id",
            EasygramAsrModels.LANG_EN,
            EasygramAsrModels.TIER_LITE,
            EasygramAsrModels.ENGINE_NEMO_CTC,
            "Test",
            true,
            "MIT",
            EasygramAsrModels.ModelFile("a.bin", f1.length(), hash1, "http://unused"),
            EasygramAsrModels.ModelFile("b.bin", f2Content.size.toLong(), hash2, "http://unused"),
        )

        // Partial .part file for b.bin counts toward partialBytes
        File(dir, "b.bin.$hash2.part").writeBytes(f2Content.copyOf(4))
        assertEquals(f1.length() + 4L, AsrModelDownloader.partialBytes(model, dir))
        assertFalse(AsrModelDownloader.verifyInstalledDir(dir, model))

        // Write b.bin and ready marker -> verified
        File(dir, "b.bin").writeBytes(f2Content)
        File(dir, "ready").writeText(AsrModelDownloader.readySignature(model), StandardCharsets.UTF_8)
        assertTrue(AsrModelDownloader.verifyInstalledDir(dir, model))

        // Corrupt size -> fails verification
        File(dir, "b.bin").writeBytes(f2Content.copyOf(3))
        assertFalse(AsrModelDownloader.verifyInstalledDir(dir, model))

        // Slot alternation
        assertEquals("ru-t-one.a", AsrModelDownloader.nextSlotDirName("ru-t-one", "ru-t-one"))
        assertEquals("ru-t-one.b", AsrModelDownloader.nextSlotDirName("ru-t-one", "ru-t-one.a"))
        assertEquals("ru-t-one.a", AsrModelDownloader.nextSlotDirName("ru-t-one", "ru-t-one.b"))
    }

    @Test
    fun selectReadyModelPrefersSelectedThenHighestTier() {
        val lite = EasygramAsrModels.byId("en-moonshine-tiny")!!
        val optimal = EasygramAsrModels.byId("en-moonshine-base")!!
        val max = EasygramAsrModels.byId("en-parakeet-v2")!!

        // Selected is ready -> returned even if higher tier is ready
        assertEquals(
            lite,
            AsrModelDownloader.selectReadyModel(EasygramAsrModels.LANG_EN, lite.id) { it == lite || it == max },
        )
        // Selected not ready -> picks highest tier ready model
        assertEquals(
            max,
            AsrModelDownloader.selectReadyModel(EasygramAsrModels.LANG_EN, optimal.id) { it == lite || it == max },
        )
        // None ready -> null
        assertNull(
            AsrModelDownloader.selectReadyModel(EasygramAsrModels.LANG_EN, optimal.id) { false },
        )
    }

    @Test
    fun downloadFileResumesWithRangeAndRejectsChecksumMismatch() {
        val payload = ByteArray(4096) { (it % 251).toByte() }
        val tmpHashFile = tempFolder.newFile("payload.bin").apply { writeBytes(payload) }
        val validHash = AsrModelDownloader.sha256(tmpHashFile)

        val serverSocket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val sawRangeHeader = AtomicReference<String?>()
        val serverThread = Thread {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                socket.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII))
                    var range: String? = null
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Range:", ignoreCase = true)) {
                            range = line.substringAfter(':').trim()
                        }
                    }
                    sawRangeHeader.set(range)
                    val out = s.getOutputStream()
                    if (range != null && range.startsWith("bytes=")) {
                        val start = range.removePrefix("bytes=").removeSuffix("-").toInt()
                        val slice = payload.copyOfRange(start, payload.size)
                        val header = "HTTP/1.1 206 Partial Content\r\nContent-Length: ${slice.size}\r\nConnection: close\r\n\r\n"
                        out.write(header.toByteArray(StandardCharsets.US_ASCII))
                        out.write(slice)
                    } else {
                        val header = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                        out.write(header.toByteArray(StandardCharsets.US_ASCII))
                        out.write(payload)
                    }
                    out.flush()
                }
            }
        }
        serverThread.isDaemon = true
        serverThread.start()
        try {
            val port = serverSocket.localPort
            val dir = tempFolder.newFolder("dl")
            val part = File(dir, "model.bin.$validHash.part").apply { writeBytes(payload.copyOf(1024)) }
            val target = File(dir, "model.bin")
            val spec = EasygramAsrModels.ModelFile("model.bin", payload.size.toLong(), validHash, "http://127.0.0.1:$port/file")

            var reportedBytes = 1024L
            val result = AsrModelDownloader.downloadFile(
                fileSpec = spec,
                initialUrl = spec.urls[0],
                part = part,
                target = target,
                currentDownloaded = reportedBytes,
                isCancelled = { false },
                shouldAbortForMeteredNetwork = { false },
                onDownloadedUpdate = { reportedBytes = it },
                onProgressNotify = {},
                clockMs = { 0L },
                logError = { _, _ -> },
            )
            assertEquals(EasygramAsrModelManager.ERROR_NONE, result)
            assertEquals("bytes=1024-", sawRangeHeader.get())
            assertEquals(payload.size.toLong(), reportedBytes)
            assertTrue(target.exists())
            assertFalse(part.exists())
            assertEquals(validHash, AsrModelDownloader.sha256(target))

            // Checksum mismatch deletes .part and resets downloaded bytes to baseline
            val badSpec = EasygramAsrModels.ModelFile("bad.bin", payload.size.toLong(), "0".repeat(64), "http://127.0.0.1:$port/file")
            val badPart = File(dir, "bad.bin.part")
            val badTarget = File(dir, "bad.bin")
            var badBytes = 500L
            val badResult = AsrModelDownloader.downloadFile(
                fileSpec = badSpec,
                initialUrl = badSpec.urls[0],
                part = badPart,
                target = badTarget,
                currentDownloaded = badBytes,
                isCancelled = { false },
                shouldAbortForMeteredNetwork = { false },
                onDownloadedUpdate = { badBytes = it },
                onProgressNotify = {},
                clockMs = { 0L },
                logError = { _, _ -> },
            )
            assertEquals(EasygramAsrModelManager.ERROR_CHECKSUM, badResult)
            assertFalse(badPart.exists())
            assertFalse(badTarget.exists())
            assertEquals(500L, badBytes)
        } finally {
            serverSocket.close()
        }
    }

    @Test
    fun downloadFileRetriesMidStreamDropAndHonorsCancelAndMeteredDuringBackoff() {
        val payload = ByteArray(8192) { ((it * 7) % 251).toByte() }
        val tmpHashFile = tempFolder.newFile("retry_payload.bin").apply { writeBytes(payload) }
        val validHash = AsrModelDownloader.sha256(tmpHashFile)

        val serverSocket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val requestCount = java.util.concurrent.atomic.AtomicInteger(0)
        val failAllRequests = java.util.concurrent.atomic.AtomicBoolean(false)
        val serverThread = Thread {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                socket.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII))
                    var range: String? = null
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Range:", ignoreCase = true)) {
                            range = line.substringAfter(':').trim()
                        }
                    }
                    val attempt = requestCount.incrementAndGet()
                    val out = s.getOutputStream()
                    if (failAllRequests.get()) {
                        out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                        out.flush()
                        return@use
                    }
                    if (attempt == 1) {
                        // Claim full Content-Length, send half, then drop the socket mid-stream.
                        val header = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                        out.write(header.toByteArray(StandardCharsets.US_ASCII))
                        out.write(payload, 0, payload.size / 2)
                        out.flush()
                        return@use
                    }
                    val start = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                    val slice = payload.copyOfRange(start, payload.size)
                    val status = if (start > 0) "206 Partial Content" else "200 OK"
                    val header = "HTTP/1.1 $status\r\nContent-Length: ${slice.size}\r\nConnection: close\r\n\r\n"
                    out.write(header.toByteArray(StandardCharsets.US_ASCII))
                    out.write(slice)
                    out.flush()
                }
            }
        }
        serverThread.isDaemon = true
        serverThread.start()
        try {
            val port = serverSocket.localPort
            val dir = tempFolder.newFolder("retry_dl")
            val part = File(dir, "model.bin.$validHash.part")
            val target = File(dir, "model.bin")
            val spec = EasygramAsrModels.ModelFile("model.bin", payload.size.toLong(), validHash, "http://127.0.0.1:$port/file")

            var reportedBytes = 0L
            var sleepCalls = 0
            val result = AsrModelDownloader.downloadFile(
                fileSpec = spec,
                initialUrl = spec.urls[0],
                part = part,
                target = target,
                currentDownloaded = 0L,
                isCancelled = { false },
                shouldAbortForMeteredNetwork = { false },
                onDownloadedUpdate = { reportedBytes = it },
                onProgressNotify = {},
                clockMs = { 0L },
                sleepMs = { sleepCalls++ },
                logError = { _, _ -> },
            )
            assertEquals(EasygramAsrModelManager.ERROR_NONE, result)
            assertEquals(2, requestCount.get())
            assertTrue(sleepCalls > 0)
            assertEquals(payload.size.toLong(), reportedBytes)
            assertTrue(target.exists())
            assertEquals(validHash, AsrModelDownloader.sha256(target))

            // Switching to metered network during retry backoff aborts with ERROR_WIFI_REQUIRED.
            failAllRequests.set(true)
            var metered = false
            val wifiResult = AsrModelDownloader.downloadFile(
                fileSpec = spec,
                initialUrl = spec.urls[0],
                part = File(dir, "wifi.part"),
                target = File(dir, "wifi.bin"),
                currentDownloaded = 0L,
                isCancelled = { false },
                shouldAbortForMeteredNetwork = { metered },
                onDownloadedUpdate = {},
                onProgressNotify = {},
                clockMs = { 0L },
                sleepMs = { metered = true },
                logError = { _, _ -> },
            )
            assertEquals(EasygramAsrModelManager.ERROR_WIFI_REQUIRED, wifiResult)

            // Cancelling during retry backoff stops immediately with ERROR_NONE.
            var cancelled = false
            val cancelResult = AsrModelDownloader.downloadFile(
                fileSpec = spec,
                initialUrl = spec.urls[0],
                part = File(dir, "cancel.part"),
                target = File(dir, "cancel.bin"),
                currentDownloaded = 0L,
                isCancelled = { cancelled },
                shouldAbortForMeteredNetwork = { false },
                onDownloadedUpdate = {},
                onProgressNotify = {},
                clockMs = { 0L },
                sleepMs = { cancelled = true },
                logError = { _, _ -> },
            )
            assertEquals(EasygramAsrModelManager.ERROR_NONE, cancelResult)
        } finally {
            serverSocket.close()
        }
    }
}
