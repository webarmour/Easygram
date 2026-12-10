/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

/**
 * Typed non-fatal exceptions with deterministic synthetic top frames so Firebase Crashlytics
 * groups round-video failures, performance degradations, UI freezes, and historical process exits
 * into clean, actionable issues rather than merging everything under one generic call site.
 */

class RoundVideoFailureException(
    val code: String,
    message: String,
    cause: Throwable? = null,
) : Exception("[$code] $message", cause) {
    init {
        if (cause == null) {
            stackTrace = arrayOf(
                StackTraceElement(
                    "org.telegram.easygram.roundvideo.Failure",
                    sanitizeMethodName(code),
                    "RoundVideoPipeline.kt",
                    1,
                ),
            ) + stackTrace.take(8)
        }
    }
}

class RoundVideoDegradationException(
    val anomalyType: String,
    message: String,
) : Exception("[$anomalyType] $message") {
    init {
        stackTrace = arrayOf(
            StackTraceElement(
                "org.telegram.easygram.roundvideo.Performance",
                sanitizeMethodName(anomalyType),
                "RoundVideoSessionMetrics.kt",
                1,
            ),
        )
    }
}

class EasygramUiFreezeException(
    message: String,
    mainThreadStack: Array<StackTraceElement>,
) : Exception(message) {
    init {
        if (mainThreadStack.isNotEmpty()) {
            stackTrace = mainThreadStack
        }
    }
}

class HistoricalProcessExitException(
    val exitReason: String,
    val hadRoundVideoActive: Boolean,
    message: String,
) : Exception("[$exitReason] $message") {
    init {
        val method = if (hadRoundVideoActive) "${exitReason}_during_round_video" else exitReason
        stackTrace = arrayOf(
            StackTraceElement(
                "org.telegram.easygram.telemetry.ProcessExit",
                sanitizeMethodName(method),
                "AppExitReasonReporter.kt",
                1,
            ),
        )
    }
}

private fun sanitizeMethodName(raw: String): String {
    val clean = raw.replace(Regex("[^a-zA-Z0-9_]"), "_").trim('_')
    return if (clean.isEmpty()) "unknown" else clean
}
