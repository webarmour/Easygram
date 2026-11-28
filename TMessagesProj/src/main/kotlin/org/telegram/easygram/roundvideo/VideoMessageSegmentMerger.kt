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

    private const val MERGE_BUFFER_BYTES = 4 * 1024 * 1024
    internal const val SEGMENT_GAP_US = 33_333L

    @JvmStatic
    @Throws(IOException::class)
    fun merge(first: File, second: File, output: File) {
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
            checkFormat(
                firstExtractor.getTrackFormat(firstVideo),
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
            val rotation = rotation(first)
            if (rotation != 0) activeMuxer.setOrientationHint(rotation)
            val videoOut = activeMuxer.addTrack(firstExtractor.getTrackFormat(firstVideo))
            val audioOut = if (firstAudio < 0) -1 else activeMuxer.addTrack(firstExtractor.getTrackFormat(firstAudio))
            activeMuxer.start()
            val buffer = ByteBuffer.allocateDirect(MERGE_BUFFER_BYTES)
            val nextStartUs = copySegment(
                firstExtractor, firstVideo, firstAudio, activeMuxer,
                videoOut, audioOut, buffer, 0L
            )
            copySegment(
                secondExtractor, secondVideo, secondAudio, activeMuxer,
                videoOut, audioOut, buffer, nextStartUs
            )
            activeMuxer.stop()
            finished = true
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
        startUs: Long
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
        return nextSegmentStartUs(lastUs)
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

    internal fun nextSegmentStartUs(lastUs: Long): Long = lastUs + SEGMENT_GAP_US

    internal fun parseRotation(raw: String?): Int {
        if (raw == null) return 0
        return try {
            raw.toInt()
        } catch (_: Exception) {
            0
        }
    }

    private fun rotation(file: File): Int {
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
