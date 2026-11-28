/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Persists optional per-session round-video capture telemetry CSV files into the app cache directory.
 * Only writes when diagnostics are enabled (`csv != null`); runs on the recorder's background thread.
 */
object RoundVideoTelemetryWriter {

    private const val TAG = "RoundVideoTelemetry"
    internal const val LATEST_FILE_NAME = "camera_pipeline_last.csv"

    internal fun sessionFileName(timestampMs: Long): String = "camera_pipeline_$timestampMs.csv"

    @JvmStatic
    fun save(cacheDir: File, csv: String?) {
        save(cacheDir, csv, System.currentTimeMillis()) { error ->
            Log.w(TAG, "Could not save recording diagnostics", error)
        }
    }

    internal fun save(
        cacheDir: File,
        csv: String?,
        timestampMs: Long,
        onError: (IOException) -> Unit = {}
    ): Boolean {
        if (csv == null) return false
        val data = csv.toByteArray(StandardCharsets.UTF_8)
        val sessionFile = File(cacheDir, sessionFileName(timestampMs))
        val latestFile = File(cacheDir, LATEST_FILE_NAME)
        return try {
            writeBytes(sessionFile, data)
            writeBytes(latestFile, data)
            true
        } catch (e: IOException) {
            onError(e)
            false
        }
    }

    @Throws(IOException::class)
    private fun writeBytes(file: File, data: ByteArray) {
        FileOutputStream(file).use { output ->
            output.write(data)
        }
    }
}
