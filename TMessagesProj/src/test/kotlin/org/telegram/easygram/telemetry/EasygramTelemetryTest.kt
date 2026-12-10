/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EasygramTelemetryTest {

    @After
    fun tearDown() {
        EasygramTelemetry.resetForTest()
    }

    @Test
    fun sanitizeIdentifiers_enforcesFirebaseRulesAndReservedPrefixes() {
        assertEquals("round_video_session", EasygramTelemetry.sanitizeEventName("round_video_session"))
        assertEquals("e_123_abc", EasygramTelemetry.sanitizeEventName("123-abc"))
        assertNull(EasygramTelemetry.sanitizeEventName("firebase_custom"))
        assertNull(EasygramTelemetry.sanitizeEventName("google_event"))
        assertNull(EasygramTelemetry.sanitizeEventName("ga_session"))
        assertNull(EasygramTelemetry.sanitizeEventName("   "))

        val longKey = "a".repeat(80)
        assertEquals(EasygramTelemetry.MAX_PARAM_KEY_LEN, EasygramTelemetry.sanitizeKey(longKey)?.length)
    }

    @Test
    fun sanitizeParams_capsCountFiltersNonFiniteAndConvertsTypes() {
        val raw = LinkedHashMap<String, Any>()
        raw["flag_true"] = true
        raw["flag_false"] = false
        raw["int_val"] = 42
        raw["nan_val"] = Double.NaN
        raw["inf_val"] = Double.POSITIVE_INFINITY
        raw["multiline"] = "line1\nline2\t" + "x".repeat(150)
        raw["firebase_bad"] = "blocked"
        for (i in 0 until 40) {
            raw["k_$i"] = i
        }

        val cleaned = EasygramTelemetry.sanitizeParams(raw)
        assertEquals(EasygramTelemetry.MAX_EVENT_PARAMS, cleaned.size)
        assertEquals(1L, cleaned["flag_true"])
        assertEquals(0L, cleaned["flag_false"])
        assertEquals(42L, cleaned["int_val"])
        assertFalse(cleaned.containsKey("nan_val"))
        assertFalse(cleaned.containsKey("inf_val"))
        assertFalse(cleaned.containsKey("firebase_bad"))
        val strVal = cleaned["multiline"] as String
        assertEquals(EasygramTelemetry.MAX_PARAM_STR_LEN, strVal.length)
        assertFalse(strVal.contains('\n'))
        assertFalse(strVal.contains('\t'))
    }

    @Test
    fun guardedTrace_enforcesAttributeAndMetricLimitsAndIdempotentStop() {
        val sink = RecordingTelemetrySink()
        EasygramTelemetry.registerSink(sink, initiallyEnabled = true)

        val trace = EasygramTelemetry.startTrace("rv_session")
        for (i in 1..8) {
            trace.putAttribute("attr_$i", "v$i")
        }
        for (i in 1..40) {
            trace.putMetric("metric_$i", i.toLong())
        }
        trace.stop()
        trace.putAttribute("after_stop", "ignored")
        trace.putMetric("after_stop", 99L)
        trace.stop()

        val recorded = sink.traces.single()
        assertEquals("rv_session", recorded.name)
        assertEquals(EasygramTelemetry.MAX_TRACE_ATTRIBUTES, recorded.attributes.size)
        assertEquals(EasygramTelemetry.MAX_TRACE_METRICS, recorded.metrics.size)
        assertEquals(1, recorded.stopCount)
    }

    @Test
    fun disabledTelemetry_blocksAllDispatches() {
        val sink = RecordingTelemetrySink()
        EasygramTelemetry.registerSink(sink, initiallyEnabled = false)

        assertFalse(EasygramTelemetry.isEnabled())
        EasygramTelemetry.logBreadcrumb("should not log")
        EasygramTelemetry.setCustomKey("k", "v")
        EasygramTelemetry.logEvent("ev", mapOf("a" to 1))
        EasygramTelemetry.recordNonFatal("tag", RuntimeException("boom"))
        val trace = EasygramTelemetry.startTrace("t")
        trace.putMetric("m", 1L)
        trace.stop()

        assertTrue(sink.breadcrumbs.isEmpty())
        assertTrue(sink.customKeys.isEmpty())
        assertTrue(sink.events.isEmpty())
        assertTrue(sink.exceptions.isEmpty())
        assertTrue(sink.traces.isEmpty())
    }
}

internal class RecordingTelemetrySink : TelemetrySink {
    class RecordedTrace(val name: String) : TelemetryTrace {
        val metrics = LinkedHashMap<String, Long>()
        val attributes = LinkedHashMap<String, String>()
        var stopCount = 0

        override fun putMetric(name: String, value: Long) {
            metrics[name] = value
        }

        override fun putAttribute(name: String, value: String) {
            attributes[name] = value
        }

        override fun stop() {
            stopCount++
        }
    }

    var collectionEnabledHistory = mutableListOf<Boolean>()
    val breadcrumbs = mutableListOf<String>()
    val customKeys = LinkedHashMap<String, Any>()
    val exceptions = mutableListOf<Throwable>()
    val events = mutableListOf<Pair<String, Map<String, Any>>>()
    val traces = mutableListOf<RecordedTrace>()

    override fun setCollectionEnabled(enabled: Boolean) {
        collectionEnabledHistory.add(enabled)
    }

    override fun logBreadcrumb(message: String) {
        breadcrumbs.add(message)
    }

    override fun setCustomKey(key: String, value: String) {
        customKeys[key] = value
    }

    override fun setCustomKey(key: String, value: Int) {
        customKeys[key] = value
    }

    override fun setCustomKey(key: String, value: Long) {
        customKeys[key] = value
    }

    override fun setCustomKey(key: String, value: Boolean) {
        customKeys[key] = value
    }

    override fun setCustomKey(key: String, value: Double) {
        customKeys[key] = value
    }

    override fun recordException(throwable: Throwable) {
        exceptions.add(throwable)
    }

    override fun logEvent(name: String, params: Map<String, Any>) {
        events.add(name to params)
    }

    override fun startTrace(name: String): TelemetryTrace {
        val t = RecordedTrace(name)
        traces.add(t)
        return t
    }
}
