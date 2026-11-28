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
import java.io.File
import java.nio.file.Files

class RoundVideoTelemetryWriterTest {

    @Test
    fun save_nullCsvIsNoOp() {
        val dir = Files.createTempDirectory("rv_telemetry_noop").toFile()
        try {
            assertFalse(RoundVideoTelemetryWriter.save(dir, null, timestampMs = 12345L))
            assertEquals(0, dir.listFiles()?.size ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun save_writesBothTimestampedAndLatestCsvFiles() {
        val dir = Files.createTempDirectory("rv_telemetry_write").toFile()
        try {
            val csv = "frame,pts_ms,fps\n1,0,30.0\n2,33,30.0\n"
            assertTrue(RoundVideoTelemetryWriter.save(dir, csv, timestampMs = 1_700_000_000_000L))
            val sessionFile = File(dir, "camera_pipeline_1700000000000.csv")
            val latestFile = File(dir, RoundVideoTelemetryWriter.LATEST_FILE_NAME)
            assertTrue(sessionFile.exists())
            assertTrue(latestFile.exists())
            assertEquals(csv, sessionFile.readText(Charsets.UTF_8))
            assertEquals(csv, latestFile.readText(Charsets.UTF_8))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun adapterClampZoom_boundsRatioWithinCameraRange() {
        assertEquals(0.5f, VideoMessageRecorderAdapter.clampZoom(0.1f, 0.5f, 8.0f), 1e-6f)
        assertEquals(2.5f, VideoMessageRecorderAdapter.clampZoom(2.5f, 0.5f, 8.0f), 1e-6f)
        assertEquals(8.0f, VideoMessageRecorderAdapter.clampZoom(15.0f, 0.5f, 8.0f), 1e-6f)
    }
}
