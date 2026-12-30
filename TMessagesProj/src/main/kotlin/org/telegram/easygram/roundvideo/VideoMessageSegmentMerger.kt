/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.annotation.SuppressLint
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/** Joins consecutive MP4 recordings made by the AAR after a pause. Runs off the UI thread. */
object VideoMessageSegmentMerger {

    private const val MERGE_BUFFER_BYTES = 1024 * 1024
    internal const val SEGMENT_GAP_US = 33_333L
    private const val MIN_SEGMENT_GAP_US = 8_333L

    data class MergeResult(
        val width: Int,
        val height: Int,
        val durationMs: Long,
    )

    @JvmStatic
    @Throws(IOException::class)
    fun merge(first: File, second: File, output: File): MergeResult {
        val firstExtractor = MediaExtractor()
        val secondExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var finished = false
        try {
            firstExtractor.setDataSource(first.absolutePath)
            secondExtractor.setDataSource(second.absolutePath)
            val firstVideo = findTrack(firstExtractor, "video/")
            val firstAudio = findTrack(firstExtractor, "audio/")
            val secondVideo = findTrack(secondExtractor, "video/")
            val secondAudio = findTrack(secondExtractor, "audio/")
            if (firstVideo < 0 || secondVideo < 0 || (firstAudio < 0) != (secondAudio < 0)) {
                throw IOException("Video segments have different tracks")
            }
            val firstVideoFormat = firstExtractor.getTrackFormat(firstVideo)
            checkFormat(
                firstVideoFormat,
                secondExtractor.getTrackFormat(secondVideo),
                video = true
            )
            if (firstAudio >= 0) {
                checkFormat(
                    firstExtractor.getTrackFormat(firstAudio),
                    secondExtractor.getTrackFormat(secondAudio),
                    video = false
                )
            }
            val activeMuxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            val rotation = rotation(first, firstVideoFormat)
            if (rotation != 0) activeMuxer.setOrientationHint(rotation)
            val videoOut = activeMuxer.addTrack(firstVideoFormat)
            val audioOut = if (firstAudio < 0) -1 else activeMuxer.addTrack(firstExtractor.getTrackFormat(firstAudio))
            val gapUs = computeSegmentGapUs(firstVideoFormat)
            activeMuxer.start()
            val buffer = ByteBuffer.allocateDirect(MERGE_BUFFER_BYTES)
            val nextStartUs = copySegment(
                firstExtractor, firstVideo, firstAudio, activeMuxer,
                videoOut, audioOut, buffer, 0L, gapUs
            )
            val finalEndUs = copySegment(
                secondExtractor, secondVideo, secondAudio, activeMuxer,
                videoOut, audioOut, buffer, nextStartUs, gapUs
            )
            activeMuxer.stop()
            finished = true
            val rawW = if (firstVideoFormat.containsKey(MediaFormat.KEY_WIDTH)) {
                firstVideoFormat.getInteger(MediaFormat.KEY_WIDTH)
            } else {
                0
            }
            val rawH = if (firstVideoFormat.containsKey(MediaFormat.KEY_HEIGHT)) {
                firstVideoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            } else {
                0
            }
            val swap = rotation % 180 != 0
            return MergeResult(
                width = if (swap) rawH else rawW,
                height = if (swap) rawW else rawH,
                durationMs = max(1L, (finalEndUs - gapUs) / 1000L),
            )
        } finally {
            firstExtractor.release()
            secondExtractor.release()
            if (muxer != null) {
                if (!finished) {
                    try {
                        muxer.stop()
                    } catch (_: Exception) {
                    }
                }
                muxer.release()
            }
            if (!finished) output.delete()
        }
    }

    @SuppressLint("WrongConstant")
    @Throws(IOException::class)
    private fun copySegment(
        extractor: MediaExtractor,
        videoTrack: Int,
        audioTrack: Int,
        muxer: MediaMuxer,
        videoOut: Int,
        audioOut: Int,
        buffer: ByteBuffer,
        startUs: Long,
        gapUs: Long = SEGMENT_GAP_US,
    ): Long {
        var firstUs = Long.MAX_VALUE
        for (pass in 0..1) {
            val track = if (pass == 0) videoTrack else audioTrack
            if (track < 0) continue
            extractor.selectTrack(track)
            extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val sampleTime = extractor.sampleTime
            if (sampleTime >= 0L) firstUs = min(firstUs, sampleTime)
            extractor.unselectTrack(track)
        }
        if (firstUs == Long.MAX_VALUE) throw IOException("Empty video segment")
        var lastUs = startUs
        val info = MediaCodec.BufferInfo()
        for (pass in 0..1) {
            val track = if (pass == 0) videoTrack else audioTrack
            if (track < 0) continue
            val outTrack = if (track == videoTrack) videoOut else audioOut
            extractor.selectTrack(track)
            extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            while (extractor.sampleTime >= 0L) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                if (size > buffer.capacity()) throw IOException("MP4 sample exceeds merge buffer")
                val timeUs = computeSampleTimeUs(startUs, extractor.sampleTime, firstUs)
                info.set(0, size, timeUs, extractor.sampleFlags)
                muxer.writeSampleData(outTrack, buffer, info)
                lastUs = max(lastUs, timeUs)
                extractor.advance()
            }
            extractor.unselectTrack(track)
        }
        return nextSegmentStartUs(lastUs, gapUs)
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith(prefix)) return i
        }
        return -1
    }

    @Throws(IOException::class)
    private fun checkFormat(a: MediaFormat, b: MediaFormat, video: Boolean) {
        val mimeA = a.getString(MediaFormat.KEY_MIME)
        val mimeB = b.getString(MediaFormat.KEY_MIME)
        if (mimeA == null || mimeA != mimeB ||
            (video && (a.getInteger(MediaFormat.KEY_WIDTH) != b.getInteger(MediaFormat.KEY_WIDTH) ||
                a.getInteger(MediaFormat.KEY_HEIGHT) != b.getInteger(MediaFormat.KEY_HEIGHT))) ||
            (!video && (a.getInteger(MediaFormat.KEY_SAMPLE_RATE) != b.getInteger(MediaFormat.KEY_SAMPLE_RATE) ||
                a.getInteger(MediaFormat.KEY_CHANNEL_COUNT) != b.getInteger(MediaFormat.KEY_CHANNEL_COUNT))) ||
            !sameCodecData(a, b, "csd-0") ||
            (video && !sameCodecData(a, b, "csd-1"))
        ) {
            throw IOException("Video segment format changed after pause")
        }
    }

    private fun sameCodecData(a: MediaFormat, b: MediaFormat, key: String): Boolean =
        sameByteBuffers(a.getByteBuffer(key), b.getByteBuffer(key))

    internal fun sameByteBuffers(left: ByteBuffer?, right: ByteBuffer?): Boolean {
        if (left == null || right == null) return left === right
        return left.asReadOnlyBuffer() == right.asReadOnlyBuffer()
    }

    internal fun computeSampleTimeUs(startUs: Long, sampleTimeUs: Long, firstUs: Long): Long =
        startUs + sampleTimeUs - firstUs

    internal fun nextSegmentStartUs(lastUs: Long, gapUs: Long = SEGMENT_GAP_US): Long = lastUs + gapUs

    internal fun computeSegmentGapUsForFps(fps: Float): Long {
        if (!fps.isFinite() || fps <= 0f) return SEGMENT_GAP_US
        return (1_000_000.0 / fps).toLong().coerceIn(MIN_SEGMENT_GAP_US, SEGMENT_GAP_US)
    }

    private fun computeSegmentGapUs(videoFormat: MediaFormat): Long {
        val fps = try {
            if (videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
            } else {
                0f
            }
        } catch (_: Exception) {
            try {
                videoFormat.getFloat(MediaFormat.KEY_FRAME_RATE)
            } catch (_: Exception) {
                0f
            }
        }
        return computeSegmentGapUsForFps(fps)
    }

    internal fun parseRotation(raw: String?): Int {
        if (raw == null) return 0
        return try {
            raw.toInt()
        } catch (_: Exception) {
            0
        }
    }

    private fun rotation(file: File, videoFormat: MediaFormat): Int {
        try {
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                return videoFormat.getInteger(MediaFormat.KEY_ROTATION)
            }
        } catch (_: Exception) {
        }
        val metadata = MediaMetadataRetriever()
        return try {
            metadata.setDataSource(file.absolutePath)
            parseRotation(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION))
        } catch (_: Exception) {
            0
        } finally {
            try {
                metadata.release()
            } catch (_: Exception) {
            }
        }
    }
}
