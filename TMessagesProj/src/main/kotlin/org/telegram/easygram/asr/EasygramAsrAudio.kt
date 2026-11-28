/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import org.telegram.messenger.FileLog
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Decodes a voice message (Ogg/Opus, through the opusfile reader in libtmessages) or a round video (its audio
 * track, through MediaCodec) into 16 kHz mono float PCM, the input of every recognizer.
 */
object EasygramAsrAudio {

    const val SAMPLE_RATE = 16000

    /** Longest audio transcribed locally; 10 minutes of 16 kHz float PCM take 38 MB. */
    const val MAX_SECONDS = 10 * 60

    @JvmStatic
    external fun nOpenOpus(path: String): Long

    @JvmStatic
    external fun nTotalOpusSamples(handle: Long): Long

    @JvmStatic
    external fun nReadOpus(handle: Long, out: FloatArray): Int

    @JvmStatic
    external fun nCloseOpus(handle: Long)

    class TooLongException : Exception()

    /** Returns null when the file cannot be decoded or decoding was cancelled. */
    @JvmStatic
    @Throws(TooLongException::class)
    fun decode(file: File, cancelled: AtomicBoolean): FloatArray? {
        val opus = nOpenOpus(file.absolutePath)
        if (opus != 0L) {
            return try {
                decodeOpus(opus, cancelled)
            } finally {
                nCloseOpus(opus)
            }
        }
        return decodeWithMediaCodec(file, cancelled)
    }

    @Throws(TooLongException::class)
    private fun decodeOpus(handle: Long, cancelled: AtomicBoolean): FloatArray? {
        val total = nTotalOpusSamples(handle)
        if (total > 48000L * MAX_SECONDS) {
            throw TooLongException()
        }
        val out = Output(48000, if (total > 0) (total / 3).toInt() + 16 else SAMPLE_RATE * 30)
        val buf = FloatArray(48000)
        while (true) {
            if (cancelled.get()) {
                return null
            }
            val n = nReadOpus(handle, buf)
            if (n < 0) {
                FileLog.e("easygram asr: opus decode error $n")
                return if (out.size > 0) out.finish() else null
            }
            if (n == 0) {
                break
            }
            out.write(buf, n)
            if (out.size > SAMPLE_RATE * MAX_SECONDS) {
                throw TooLongException()
            }
        }
        return out.finish()
    }

    @Throws(TooLongException::class)
    private fun decodeWithMediaCodec(file: File, cancelled: AtomicBoolean): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var track = -1
            var format: MediaFormat? = null
            var selectedMime: String? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    track = i
                    format = f
                    selectedMime = mime
                    break
                }
            }
            if (track < 0 || format == null || selectedMime == null) {
                return null
            }
            if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) > MAX_SECONDS * 1_000_000L) {
                throw TooLongException()
            }
            extractor.selectTrack(track)
            codec = MediaCodec.createDecoderByType(selectedMime)
            codec.configure(format, null, null, 0)
            codec.start()

            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            var out: Output? = null
            var mono = FloatArray(0)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                if (cancelled.get()) {
                    return null
                }
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex)
                        val size = if (buffer == null) -1 else extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (Build.VERSION.SDK_INT >= 24 && of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        floatPcm = of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    if (out != null && out.size == 0) {
                        out = null // recreated below with the real rate
                    }
                } else if (outIndex >= 0) {
                    val buffer = codec.getOutputBuffer(outIndex)
                    if (buffer != null && info.size > 0) {
                        if (out == null) {
                            out = Output(rate, SAMPLE_RATE * 30)
                        }
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val pcm = buffer.slice().order(ByteOrder.nativeOrder())
                        val frames = info.size / ((if (floatPcm) 4 else 2) * maxOf(1, channels))
                        if (mono.size < frames) {
                            mono = FloatArray(frames)
                        }
                        for (i in 0 until frames) {
                            var sum = 0f
                            for (c in 0 until channels) {
                                sum += if (floatPcm) pcm.float else pcm.short / 32768f
                            }
                            mono[i] = sum / channels
                        }
                        out.write(mono, frames)
                        if (out.size > SAMPLE_RATE * MAX_SECONDS) {
                            throw TooLongException()
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
            return out?.finish()
        } catch (e: TooLongException) {
            throw e
        } catch (e: Exception) {
            FileLog.e(e)
            return null
        } finally {
            if (codec != null) {
                try {
                    codec.stop()
                } catch (_: Exception) {
                }
                codec.release()
            }
            extractor.release()
        }
    }

    /** Resamples to 16 kHz (windowed-sinc low-pass + linear interpolation) into a growing buffer. */
    internal class Output(inRate: Int, capacity: Int) {
        private val resampler = Resampler(inRate, SAMPLE_RATE)
        var data = FloatArray(maxOf(1024, capacity))
        var size = 0

        fun write(input: FloatArray, count: Int) {
            resampler.process(input, count, this)
        }

        fun put(sample: Float) {
            if (size == data.size) {
                val grown = FloatArray(data.size + maxOf(SAMPLE_RATE * 10, data.size / 2))
                System.arraycopy(data, 0, grown, 0, size)
                data = grown
            }
            data[size++] = sample
        }

        fun finish(): FloatArray {
            // Avoid duplicating a huge 20–38 MB float[] just to trim <= 16 ms of zero-padded slack at the tail.
            if (size == data.size || (size > 0 && data.size - size <= 256)) {
                return data
            }
            val exact = FloatArray(size)
            System.arraycopy(data, 0, exact, 0, size)
            return exact
        }
    }

    internal class Resampler(inRate: Int, outRate: Int) {
        private val passthrough = inRate == outRate
        private val step = inRate / outRate.toDouble() // input samples per output sample
        private val taps: FloatArray
        private val history: FloatArray
        private var historyPos = 0
        private var pos = 0.0 // position of the next output sample, in input samples since the start
        private var inputIndex = 0L
        private var prevFiltered = 0f
        private var curFiltered = 0f

        init {
            val n = 63
            taps = FloatArray(n)
            val cutoff = 0.45 * min(inRate, outRate) / inRate // relative to the input rate
            var sum = 0.0
            for (i in 0 until n) {
                val k = i - n / 2
                val sinc = if (k == 0) 2.0 * cutoff else sin(2.0 * PI * cutoff * k) / (PI * k)
                val window = 0.42 - 0.5 * cos(2.0 * PI * i / (n - 1)) + 0.08 * cos(4.0 * PI * i / (n - 1))
                taps[i] = (sinc * window).toFloat()
                sum += taps[i]
            }
            val sumFloat = sum.toFloat()
            for (i in 0 until n) {
                taps[i] /= sumFloat
            }
            history = FloatArray(n)
        }

        fun process(input: FloatArray, count: Int, out: Output) {
            if (passthrough) {
                for (i in 0 until count) {
                    out.put(input[i])
                }
                return
            }
            val n = taps.size
            for (i in 0 until count) {
                history[historyPos] = input[i]
                historyPos = (historyPos + 1) % n
                var acc = 0f
                var h = historyPos
                for (t in 0 until n) {
                    acc += taps[t] * history[h]
                    h = if (h + 1 == n) 0 else h + 1
                }
                prevFiltered = curFiltered
                curFiltered = acc
                // output samples falling between input samples inputIndex - 1 and inputIndex
                while (pos <= inputIndex) {
                    val frac = pos - (inputIndex - 1)
                    out.put((prevFiltered + (curFiltered - prevFiltered) * frac).toFloat())
                    pos += step
                }
                inputIndex++
            }
        }
    }
}
