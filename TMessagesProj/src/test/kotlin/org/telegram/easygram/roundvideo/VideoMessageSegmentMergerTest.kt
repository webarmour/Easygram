/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class VideoMessageSegmentMergerTest {

    @Test
    fun sameByteBuffers_comparesContentWithoutMutatingPositions() {
        assertTrue(VideoMessageSegmentMerger.sameByteBuffers(null, null))
        assertFalse(VideoMessageSegmentMerger.sameByteBuffers(ByteBuffer.wrap(byteArrayOf(1)), null))
        assertFalse(VideoMessageSegmentMerger.sameByteBuffers(null, ByteBuffer.wrap(byteArrayOf(1))))

        val a = ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x67))
        val b = ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x67))
        val c = ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x68))
        assertTrue(VideoMessageSegmentMerger.sameByteBuffers(a, b))
        assertFalse(VideoMessageSegmentMerger.sameByteBuffers(a, c))
        assertEquals(0, a.position())
        assertEquals(0, b.position())
    }

    @Test
    fun timestampOffsetAndRotationParsing_matchExpectedBehavior() {
        val t0 = VideoMessageSegmentMerger.computeSampleTimeUs(startUs = 0L, sampleTimeUs = 120_000L, firstUs = 120_000L)
        val t1 = VideoMessageSegmentMerger.computeSampleTimeUs(startUs = 0L, sampleTimeUs = 153_333L, firstUs = 120_000L)
        assertEquals(0L, t0)
        assertEquals(33_333L, t1)

        val nextStart = VideoMessageSegmentMerger.nextSegmentStartUs(t1)
        assertEquals(66_666L, nextStart)
        assertEquals(
            66_666L,
            VideoMessageSegmentMerger.computeSampleTimeUs(nextStart, sampleTimeUs = 500_000L, firstUs = 500_000L)
        )

        assertEquals(0, VideoMessageSegmentMerger.parseRotation(null))
        assertEquals(0, VideoMessageSegmentMerger.parseRotation("bad"))
        assertEquals(90, VideoMessageSegmentMerger.parseRotation("90"))
        assertEquals(270, VideoMessageSegmentMerger.parseRotation("270"))

        assertEquals(16_666L, VideoMessageSegmentMerger.computeSegmentGapUsForFps(60f))
        assertEquals(33_333L, VideoMessageSegmentMerger.computeSegmentGapUsForFps(30f))
        assertEquals(33_333L, VideoMessageSegmentMerger.computeSegmentGapUsForFps(0f))
        assertEquals(8_333L, VideoMessageSegmentMerger.computeSegmentGapUsForFps(240f))
    }
}
