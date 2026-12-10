/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reports historical process termination reasons (Android 11 / API 30+) once per PID:
 * LMK (`REASON_LOW_MEMORY`), `REASON_ANR`, `REASON_CRASH_NATIVE`, `REASON_CRASH`,
 * `REASON_EXCESSIVE_RESOURCE_USAGE`, etc.
 *
 * Also correlates whether the terminated PID had an active round-video camera session,
 * which makes LMK kills and native camera/encoder crashes during video-note recording
 * immediately visible in production dashboards.
 */
object AppExitReasonReporter {

    private const val PREFS_NAME = RoundVideoSessionMetrics.TELEMETRY_PREFS_NAME
    private const val KEY_LAST_REPORTED_PID = "last_exit_pid"
    private const val KEY_LAST_REPORTED_TS = "last_exit_ts"
    private const val STARTUP_DELAY_MS = 4_000L
    private const val MAX_HISTORY_ENTRIES = 5

    private val scheduled = AtomicBoolean(false)

    internal data class ExitRecord(
        val pid: Int,
        val timestamp: Long,
        val reason: Int,
        val status: Int,
        val importance: Int,
        val pssKb: Long,
        val rssKb: Long,
        val description: String,
    )

    @JvmStatic
    fun scheduleCheck(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (!scheduled.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        Thread({
            try {
                Thread.sleep(STARTUP_DELAY_MS)
                if (!EasygramTelemetry.isEnabled()) return@Thread
                checkNow(appContext)
            } catch (_: InterruptedException) {
                // App shutting down.
            } catch (_: Throwable) {
                // Telemetry must never crash the app.
            }
        }, "EasygramExitReporter").apply {
            isDaemon = true
            start()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun checkNow(context: Context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val myPackage = context.packageName
        val myPid = Process.myPid()
        val infos = runCatching {
            am.getHistoricalProcessExitReasons(myPackage, 0, MAX_HISTORY_ENTRIES)
        }.getOrNull() ?: return
        if (infos.isEmpty()) return

        val mainProcessRecords = infos
            .filter { it.processName == myPackage && it.pid != myPid }
            .map { info ->
                ExitRecord(
                    pid = info.pid,
                    timestamp = info.timestamp,
                    reason = info.reason,
                    status = info.status,
                    importance = info.importance,
                    pssKb = info.pss,
                    rssKb = info.rss,
                    description = info.description.orEmpty(),
                )
            }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        processExitRecords(mainProcessRecords, prefs)
    }

    internal fun processExitRecords(records: List<ExitRecord>, prefs: SharedPreferences) {
        if (records.isEmpty()) return
        val lastPid = prefs.getInt(KEY_LAST_REPORTED_PID, -1)
        val lastTs = prefs.getLong(KEY_LAST_REPORTED_TS, 0L)
        val lastActiveRvPid = prefs.getInt(RoundVideoSessionMetrics.KEY_ACTIVE_RV_PID, 0)

        // Most recent exit first (same ordering as Android's getHistoricalProcessExitReasons).
        val newest = records.maxByOrNull { it.timestamp } ?: return
        if (newest.pid == lastPid && newest.timestamp == lastTs) {
            return
        }

        // Persist marker first so we never re-report the same process death.
        prefs.edit()
            .putInt(KEY_LAST_REPORTED_PID, newest.pid)
            .putLong(KEY_LAST_REPORTED_TS, newest.timestamp)
            .apply()

        if (!isInterestingExitReason(newest.reason)) {
            return
        }

        val reasonName = exitReasonName(newest.reason)
        val hadRvActive = lastActiveRvPid != 0 && lastActiveRvPid == newest.pid
        val pssMb = newest.pssKb / 1024L
        val rssMb = newest.rssKb / 1024L

        EasygramTelemetry.logEvent(
            "app_process_exit",
            mapOf(
                "reason" to reasonName,
                "status" to newest.status,
                "importance" to newest.importance,
                "pss_mb" to pssMb,
                "rss_mb" to rssMb,
                "had_rv_active" to hadRvActive,
                "soc" to EasygramTelemetry.detectSocModel(),
            ),
        )

        // Report LMK / excessive-resource kills as Crashlytics non-fatals (Crashlytics already
        // captures Java crashes, NDK crashes, and Android 11+ ANRs natively).
        if (shouldReportAsNonFatal(newest.reason)) {
            val cleanDesc = EasygramTelemetry.sanitizeStringValue(newest.description, 80)
            EasygramTelemetry.recordNonFatal(
                tag = "process_exit",
                throwable = HistoricalProcessExitException(
                    exitReason = reasonName,
                    hadRoundVideoActive = hadRvActive,
                    message = "pss=${pssMb}MB rss=${rssMb}MB importance=${newest.importance} rv=$hadRvActive desc=$cleanDesc",
                ),
                extras = mapOf(
                    "exit_reason" to reasonName,
                    "exit_pss_mb" to pssMb.toString(),
                    "exit_rss_mb" to rssMb.toString(),
                    "exit_importance" to newest.importance.toString(),
                    "exit_had_rv" to hadRvActive.toString(),
                ),
            )
        }
    }

    internal fun isInterestingExitReason(reason: Int): Boolean = when (reason) {
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_SIGNALED,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> true
        else -> false
    }

    internal fun shouldReportAsNonFatal(reason: Int): Boolean = when (reason) {
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> true
        else -> false
    }

    internal fun exitReasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "exit_self"
        ApplicationExitInfo.REASON_SIGNALED -> "signaled"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash_native"
        ApplicationExitInfo.REASON_ANR -> "anr"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "init_failure"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission_change"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive_resource"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "user_requested"
        ApplicationExitInfo.REASON_USER_STOPPED -> "user_stopped"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency_died"
        ApplicationExitInfo.REASON_OTHER -> "other"
        else -> "reason_$reason"
    }
}
