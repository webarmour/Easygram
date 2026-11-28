/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.util.LruCache
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DispatchQueue
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessageObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.util.Arrays
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Builds a loudness waveform for music / audio files (Telegram only ships waveforms for voice messages).
 *
 * The file must already be fully downloaded. Instead of decoding the whole track, the decoder seeks to
 * [BUCKETS] evenly spaced points and measures the RMS loudness of a short window at each one, which
 * takes well under a second for a typical song. Levels are mapped to dB and stretched between the quiet and
 * loud percentiles of the track, so dynamics (quiet intro, loud chorus) stay clearly visible even on heavily
 * mastered music. Results are cached in memory and on disk.
 */
object AudioWaveformGenerator {

    const val BUCKETS = 150

    private const val WINDOW_SAMPLES = 4096
    private const val TOTAL_TIMEOUT_MS = 8000L
    private const val DEQUEUE_TIMEOUT_US = 5000L
    private const val NOT_READY_RETRY_MS = 3000L

    private val queue = DispatchQueue("easygramWaveformQueue")
    private val memoryCache = LruCache<String, FloatArray>(64)
    private val pending = HashSet<String>()
    private val failed = HashSet<String>()
    private val retryAfter = HashMap<String, Long>()

    /** Cached levels (0..1, [BUCKETS] values) or null. Main thread. */
    @JvmStatic
    fun get(messageObject: MessageObject?): FloatArray? {
        val key = key(messageObject) ?: return null
        return memoryCache.get(key)
    }

    /**
     * Starts generation if the file is downloaded and nothing is cached yet; [onReady] runs on the
     * main thread once levels are available. Main thread.
     */
    @JvmStatic
    fun request(messageObject: MessageObject?, onReady: Runnable?) {
        val key = key(messageObject) ?: return
        if (memoryCache.get(key) != null || pending.contains(key) || failed.contains(key)) {
            return
        }
        val retry = retryAfter[key]
        if (retry != null && SystemClock.elapsedRealtime() < retry) {
            return // file was not fully downloaded recently; check again a bit later
        }
        val msgObj = messageObject ?: return
        val document = msgObj.document ?: return
        val message = msgObj.messageOwner ?: return
        pending.add(key)
        val account = msgObj.currentAccount
        val expectedSize = document.size
        val durationUs = (msgObj.duration * 1_000_000L).toLong()
        queue.postRunnable {
            var levels = readDiskCache(key)
            var fileReady = levels != null
            if (levels == null) {
                var file: File? = null
                val attachPath = message.attachPath
                if (!attachPath.isNullOrEmpty()) {
                    val f = File(attachPath)
                    if (f.exists()) file = f
                }
                if (file == null) {
                    file = FileLoader.getInstance(account).getPathToMessage(message)
                }
                if (file != null && file.exists() && (expectedSize <= 0L || file.length() >= expectedSize)) {
                    fileReady = true
                    try {
                        levels = generate(file.absolutePath, durationUs)
                    } catch (e: Throwable) {
                        FileLog.e(e)
                    }
                    if (levels != null) {
                        writeDiskCache(key, levels)
                    }
                }
            }
            val result = levels
            val triedFile = fileReady
            AndroidUtilities.runOnUIThread {
                pending.remove(key)
                if (result != null) {
                    memoryCache.put(key, result)
                    onReady?.run()
                } else if (triedFile) {
                    failed.add(key) // decoding failed: don't retry on every frame
                } else {
                    retryAfter[key] = SystemClock.elapsedRealtime() + NOT_READY_RETRY_MS
                }
                // file not fully downloaded yet: a later draw will request again
            }
        }
    }

    private fun key(messageObject: MessageObject?): String? {
        if (messageObject == null) return null
        val document = messageObject.document
        if (document == null || document.id == 0L) return null
        return "${document.id}_${document.size}"
    }

    private fun generate(path: String, fallbackDurationUs: Long): FloatArray? {
        val startTime = SystemClock.elapsedRealtime()
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(path)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    track = i
                    format = f
                    break
                }
            }
            if (track < 0 || format == null) return null
            extractor.selectTrack(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                fallbackDurationUs
            }
            if (durationUs <= 0L) return null

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            var floatPcm = false
            val info = MediaCodec.BufferInfo()

            val rms = DoubleArray(BUCKETS)
            for (b in 0 until BUCKETS) {
                if (SystemClock.elapsedRealtime() - startTime > TOTAL_TIMEOUT_MS) {
                    return null
                }
                val t = (durationUs * (b + 0.5) / BUCKETS).toLong()
                extractor.seekTo(t, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.flush()

                var sumSquares = 0.0
                var collected = 0
                var inputDone = false
                var iterations = 0
                while (collected < WINDOW_SAMPLES && iterations++ < 200) {
                    if (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                        if (inIndex >= 0) {
                            val inputBuf = codec.getInputBuffer(inIndex)
                            val size = if (inputBuf == null) -1 else extractor.readSampleData(inputBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIndex = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFormat = codec.outputFormat
                        floatPcm = outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    } else if (outIndex >= 0) {
                        val out = codec.getOutputBuffer(outIndex)
                        if (out != null && info.size > 0) {
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            val pcm = out.slice().order(ByteOrder.nativeOrder())
                            if (floatPcm) {
                                while (pcm.remaining() >= 4 && collected < WINDOW_SAMPLES) {
                                    val v = pcm.float.toDouble()
                                    sumSquares += v * v
                                    collected++
                                }
                            } else {
                                while (pcm.remaining() >= 2 && collected < WINDOW_SAMPLES) {
                                    val v = pcm.short / 32768.0
                                    sumSquares += v * v
                                    collected++
                                }
                            }
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIndex, false)
                        if (eos) break
                    }
                }
                rms[b] = if (collected > 0) sqrt(sumSquares / collected) else 0.0
            }
            return normalize(rms)
        } finally {
            if (codec != null) {
                try { codec.stop() } catch (_: Throwable) {}
                try { codec.release() } catch (_: Throwable) {}
            }
            extractor.release()
        }
    }

    internal fun normalize(rms: DoubleArray): FloatArray {
        val silence = 1e-4 // ~ -80 dBFS
        val db = DoubleArray(rms.size)
        var valid = 0
        for (i in rms.indices) {
            if (rms[i] > silence) {
                db[i] = 20.0 * log10(rms[i])
                valid++
            } else {
                db[i] = Double.NaN
            }
        }
        val sorted = DoubleArray(valid)
        var idx = 0
        for (v in db) {
            if (!v.isNaN()) sorted[idx++] = v
        }
        Arrays.sort(sorted)
        val levels = FloatArray(rms.size)
        if (sorted.isEmpty()) {
            return levels // all silence
        }
        // Stretch between the quiet (10th pct) and loud (97th pct) parts of the track, then apply a contrast
        // curve so quiet passages become clearly flat and loud ones clearly tall.
        var lo = sorted[(sorted.size * 0.10).toInt()]
        val hi = sorted[min(sorted.size - 1, (sorted.size * 0.97).toInt())]
        // keep at least a 9 dB span so a uniformly loud track does not turn into noise
        lo = min(lo, hi - 9.0)
        for (i in rms.indices) {
            if (db[i].isNaN()) {
                levels[i] = 0f
            } else {
                val v = max(0f, min(1f, ((db[i] - lo) / (hi - lo)).toFloat()))
                levels[i] = max(0.04f, v.toDouble().pow(1.7).toFloat())
            }
        }
        return levels
    }

    internal fun encodeCacheBytes(levels: FloatArray): ByteArray {
        val data = ByteArray(levels.size)
        for (i in levels.indices) {
            data[i] = (max(0f, min(1f, levels[i])) * 255f).roundToInt().toByte()
        }
        return data
    }

    internal fun decodeCacheBytes(data: ByteArray): FloatArray {
        val levels = FloatArray(data.size)
        for (i in data.indices) {
            levels[i] = (data[i].toInt() and 0xff) / 255f
        }
        return levels
    }

    private fun cacheFile(key: String): File {
        val dir = File(ApplicationLoader.applicationContext.cacheDir, "easygram_waveforms_v2")
        dir.mkdirs()
        return File(dir, "$key.wf")
    }

    private fun readDiskCache(key: String): FloatArray? {
        val file = cacheFile(key)
        if (!file.exists() || file.length() != BUCKETS.toLong()) return null
        val data = ByteArray(BUCKETS)
        try {
            FileInputStream(file).use { input ->
                var offset = 0
                while (offset < BUCKETS) {
                    val n = input.read(data, offset, BUCKETS - offset)
                    if (n <= 0) return null
                    offset += n
                }
            }
        } catch (_: Exception) {
            return null
        }
        return decodeCacheBytes(data)
    }

    private fun writeDiskCache(key: String, levels: FloatArray) {
        val data = encodeCacheBytes(levels)
        try {
            FileOutputStream(cacheFile(key)).use { out ->
                out.write(data)
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }
}
