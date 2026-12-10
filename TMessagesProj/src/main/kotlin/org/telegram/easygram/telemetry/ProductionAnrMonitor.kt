/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import android.os.Looper
import org.telegram.messenger.ANRDetector
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight production UI-freeze monitor built on top of Telegram's [ANRDetector]
 * (which sleeps completely while the app is in background, 0% background CPU).
 *
 * Captures the main-thread stack trace when the UI thread blocks for >= 5s and reports
 * it to Crashlytics (rate-limited per process launch) and Analytics with round-video context.
 */
object ProductionAnrMonitor {

    private const val MAX_REPORTS_PER_PROCESS = 2

    private val started = AtomicBoolean(false)
    private val reportedCount = AtomicInteger(0)
    private val seenTopFrames: MutableSet<String> = Collections.synchronizedSet(HashSet())

    @Volatile
    private var detector: ANRDetector? = null

    @JvmStatic
    fun startIfNeeded() {
        if (!started.compareAndSet(false, true)) return
        runCatching {
            detector = ANRDetector { onUiFreezeDetected() }
        }
    }

    private fun onUiFreezeDetected() {
        if (!EasygramTelemetry.isEnabled()) return
        val stack = Looper.getMainLooper().thread.stackTrace
        val topFrame = findMeaningfulTopFrame(stack)
        if (!seenTopFrames.add(topFrame)) return
        if (reportedCount.incrementAndGet() > MAX_REPORTS_PER_PROCESS) return

        val inRoundVideo = RoundVideoSessionMetrics.isAnySessionActive()
        val soc = EasygramTelemetry.detectSocModel()

        EasygramTelemetry.logEvent(
            "app_ui_freeze",
            mapOf(
                "in_round_video" to inRoundVideo,
                "top_frame" to topFrame,
                "soc" to soc,
            ),
        )
        EasygramTelemetry.recordNonFatal(
            tag = "ui_freeze",
            throwable = EasygramUiFreezeException(
                message = "Main thread blocked >=5s (rv=$inRoundVideo) at $topFrame",
                mainThreadStack = stack,
            ),
            extras = mapOf(
                "freeze_in_rv" to inRoundVideo.toString(),
                "freeze_top_frame" to topFrame,
                "freeze_soc" to soc,
            ),
        )
    }

    internal fun findMeaningfulTopFrame(stack: Array<StackTraceElement>): String {
        val candidate = stack.firstOrNull { frame ->
            val cls = frame.className
            !cls.startsWith("java.lang.") &&
                !cls.startsWith("dalvik.") &&
                !cls.startsWith("android.os.MessageQueue")
        } ?: stack.firstOrNull()
        if (candidate == null) return "unknown"
        val simpleClass = candidate.className.substringAfterLast('.')
        return EasygramTelemetry.sanitizeStringValue("$simpleClass.${candidate.methodName}", 80)
    }
}
