/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import android.os.Build
import java.util.Locale

/**
 * Handle to a live performance trace (e.g. Firebase Performance custom trace).
 * Calling [stop] more than once is a safe no-op.
 */
interface TelemetryTrace {
    fun putMetric(name: String, value: Long)
    fun putAttribute(name: String, value: String)
    fun stop()
}

/**
 * Backend-agnostic telemetry sink implemented in the app module (Firebase Crashlytics,
 * Firebase Performance, Firebase Analytics). Kept behind an interface so `:TMessagesProj`
 * and JVM unit tests remain decoupled from concrete Firebase app SDKs.
 */
interface TelemetrySink {
    fun setCollectionEnabled(enabled: Boolean)
    fun logBreadcrumb(message: String)
    fun setCustomKey(key: String, value: String)
    fun setCustomKey(key: String, value: Int)
    fun setCustomKey(key: String, value: Long)
    fun setCustomKey(key: String, value: Boolean)
    fun setCustomKey(key: String, value: Double)
    fun recordException(throwable: Throwable)
    fun logEvent(name: String, params: Map<String, Any>)
    fun startTrace(name: String): TelemetryTrace
}

/**
 * Central Zero-PII technical telemetry facade for Easygram.
 *
 * Never pass Telegram user IDs, phone numbers, usernames, chat IDs, chat titles,
 * message content, file paths containing personal names, or transcription text.
 */
object EasygramTelemetry {

    const val MAX_EVENT_NAME_LEN = 40
    const val MAX_PARAM_KEY_LEN = 40
    const val MAX_PARAM_STR_LEN = 100
    const val MAX_EVENT_PARAMS = 25
    const val MAX_TRACE_NAME_LEN = 100
    const val MAX_TRACE_ATTRIBUTES = 5
    const val MAX_TRACE_METRICS = 32
    const val MAX_BREADCRUMB_LEN = 240

    private val INVALID_IDENTIFIER_CHARS = Regex("[^a-zA-Z0-9_]")
    private val RESERVED_PREFIXES = listOf("firebase_", "google_", "ga_")

    @Volatile
    private var sink: TelemetrySink = NoOpSink

    @Volatile
    private var enabled: Boolean = true

    @JvmStatic
    fun registerSink(newSink: TelemetrySink, initiallyEnabled: Boolean) {
        sink = newSink
        enabled = initiallyEnabled
        runCatching { newSink.setCollectionEnabled(initiallyEnabled) }
    }

    @JvmStatic
    fun isEnabled(): Boolean = enabled

    @JvmStatic
    fun setEnabled(newEnabled: Boolean) {
        enabled = newEnabled
        runCatching { sink.setCollectionEnabled(newEnabled) }
    }

    @JvmStatic
    fun logBreadcrumb(message: String) {
        if (!enabled) return
        val clean = sanitizeBreadcrumb(message)
        if (clean.isEmpty()) return
        runCatching { sink.logBreadcrumb(clean) }
    }

    @JvmStatic
    fun setCustomKey(key: String, value: String) {
        if (!enabled) return
        val cleanKey = sanitizeKey(key) ?: return
        runCatching { sink.setCustomKey(cleanKey, sanitizeStringValue(value)) }
    }

    @JvmStatic
    fun setCustomKey(key: String, value: Int) {
        if (!enabled) return
        val cleanKey = sanitizeKey(key) ?: return
        runCatching { sink.setCustomKey(cleanKey, value) }
    }

    @JvmStatic
    fun setCustomKey(key: String, value: Long) {
        if (!enabled) return
        val cleanKey = sanitizeKey(key) ?: return
        runCatching { sink.setCustomKey(cleanKey, value) }
    }

    @JvmStatic
    fun setCustomKey(key: String, value: Boolean) {
        if (!enabled) return
        val cleanKey = sanitizeKey(key) ?: return
        runCatching { sink.setCustomKey(cleanKey, value) }
    }

    @JvmStatic
    fun setCustomKey(key: String, value: Double) {
        if (!enabled || !value.isFinite()) return
        val cleanKey = sanitizeKey(key) ?: return
        runCatching { sink.setCustomKey(cleanKey, value) }
    }

    @JvmStatic
    fun recordNonFatal(
        tag: String,
        throwable: Throwable,
        extras: Map<String, String> = emptyMap(),
    ) {
        if (!enabled) return
        val activeSink = sink
        runCatching {
            for ((k, v) in extras) {
                val cleanKey = sanitizeKey(k) ?: continue
                activeSink.setCustomKey(cleanKey, sanitizeStringValue(v))
            }
            val msg = sanitizeBreadcrumb("nonfatal[$tag]: ${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}")
            if (msg.isNotEmpty()) {
                activeSink.logBreadcrumb(msg)
            }
            activeSink.recordException(throwable)
        }
    }

    @JvmStatic
    fun logEvent(name: String, params: Map<String, Any> = emptyMap()) {
        if (!enabled) return
        val cleanName = sanitizeEventName(name) ?: return
        val cleanParams = sanitizeParams(params)
        runCatching { sink.logEvent(cleanName, cleanParams) }
    }

    @JvmStatic
    fun startTrace(name: String): TelemetryTrace {
        if (!enabled) return NoOpTrace
        val cleanName = sanitizeTraceName(name) ?: return NoOpTrace
        val raw = runCatching { sink.startTrace(cleanName) }.getOrElse { NoOpTrace }
        return if (raw === NoOpTrace) NoOpTrace else GuardedTrace(raw)
    }

    @JvmStatic
    fun detectSocModel(): String {
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL
        } else {
            null
        }
        val candidate = soc?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            ?: Build.HARDWARE?.takeIf { it.isNotBlank() }
            ?: "unknown"
        return sanitizeStringValue(candidate, 40)
    }

    @JvmStatic
    fun detectSocManufacturer(): String {
        val mfg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER
        } else {
            null
        }
        val candidate = mfg?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            ?: Build.MANUFACTURER?.takeIf { it.isNotBlank() }
            ?: "unknown"
        return sanitizeStringValue(candidate, 40)
    }

    internal fun sanitizeEventName(raw: String): String? = sanitizeIdentifier(raw, MAX_EVENT_NAME_LEN)

    internal fun sanitizeKey(raw: String): String? = sanitizeIdentifier(raw, MAX_PARAM_KEY_LEN)

    internal fun sanitizeTraceName(raw: String): String? {
        val trimmed = raw.trim().replace(INVALID_IDENTIFIER_CHARS, "_").trimStart('_')
        if (trimmed.isEmpty()) return null
        val clipped = trimmed.take(MAX_TRACE_NAME_LEN)
        val lower = clipped.lowercase(Locale.US)
        if (RESERVED_PREFIXES.any { lower.startsWith(it) }) return null
        return clipped
    }

    internal fun sanitizeStringValue(raw: String, maxLen: Int = MAX_PARAM_STR_LEN): String {
        val singleLine = raw
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace('\t', ' ')
            .trim()
        return if (singleLine.length <= maxLen) singleLine else singleLine.substring(0, maxLen)
    }

    internal fun sanitizeBreadcrumb(raw: String): String = sanitizeStringValue(raw, MAX_BREADCRUMB_LEN)

    internal fun sanitizeParams(params: Map<String, Any>): Map<String, Any> {
        if (params.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Any>(minOf(params.size, MAX_EVENT_PARAMS))
        for ((k, v) in params) {
            if (result.size >= MAX_EVENT_PARAMS) break
            val cleanKey = sanitizeKey(k) ?: continue
            val cleanValue: Any = when (v) {
                is Long -> v
                is Int -> v.toLong()
                is Short -> v.toLong()
                is Byte -> v.toLong()
                is Boolean -> if (v) 1L else 0L
                is Double -> if (v.isFinite()) v else continue
                is Float -> if (v.isFinite()) v.toDouble() else continue
                else -> sanitizeStringValue(v.toString(), MAX_PARAM_STR_LEN)
            }
            result[cleanKey] = cleanValue
        }
        return result
    }

    internal fun resetForTest() {
        sink = NoOpSink
        enabled = true
    }

    private fun sanitizeIdentifier(raw: String, maxLen: Int): String? {
        val cleaned = raw.trim().replace(INVALID_IDENTIFIER_CHARS, "_")
        if (cleaned.isEmpty()) return null
        val started = if (cleaned[0].isLetter()) cleaned else "e_$cleaned"
        val clipped = started.take(maxLen)
        val lower = clipped.lowercase(Locale.US)
        if (RESERVED_PREFIXES.any { lower.startsWith(it) }) return null
        return clipped
    }

    private class GuardedTrace(private val delegate: TelemetryTrace) : TelemetryTrace {
        private var stopped = false
        private val attributes = HashSet<String>(MAX_TRACE_ATTRIBUTES)
        private val metrics = HashSet<String>(MAX_TRACE_METRICS)

        @Synchronized
        override fun putMetric(name: String, value: Long) {
            if (stopped) return
            val cleanName = sanitizeTraceName(name) ?: return
            if (cleanName !in metrics && metrics.size >= MAX_TRACE_METRICS) return
            metrics.add(cleanName)
            runCatching { delegate.putMetric(cleanName, value) }
        }

        @Synchronized
        override fun putAttribute(name: String, value: String) {
            if (stopped) return
            val cleanKey = sanitizeKey(name) ?: return
            if (cleanKey !in attributes && attributes.size >= MAX_TRACE_ATTRIBUTES) return
            attributes.add(cleanKey)
            runCatching { delegate.putAttribute(cleanKey, sanitizeStringValue(value, MAX_PARAM_STR_LEN)) }
        }

        @Synchronized
        override fun stop() {
            if (stopped) return
            stopped = true
            runCatching { delegate.stop() }
        }
    }

    object NoOpTrace : TelemetryTrace {
        override fun putMetric(name: String, value: Long) = Unit
        override fun putAttribute(name: String, value: String) = Unit
        override fun stop() = Unit
    }

    internal object NoOpSink : TelemetrySink {
        override fun setCollectionEnabled(enabled: Boolean) = Unit
        override fun logBreadcrumb(message: String) = Unit
        override fun setCustomKey(key: String, value: String) = Unit
        override fun setCustomKey(key: String, value: Int) = Unit
        override fun setCustomKey(key: String, value: Long) = Unit
        override fun setCustomKey(key: String, value: Boolean) = Unit
        override fun setCustomKey(key: String, value: Double) = Unit
        override fun recordException(throwable: Throwable) = Unit
        override fun logEvent(name: String, params: Map<String, Any>) = Unit
        override fun startTrace(name: String): TelemetryTrace = NoOpTrace
    }
}
