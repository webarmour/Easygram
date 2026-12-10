/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import android.app.ApplicationExitInfo
import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppExitReasonReporterTest {

    private lateinit var sink: RecordingTelemetrySink
    private lateinit var prefs: InMemorySharedPreferences

    @Before
    fun setUp() {
        sink = RecordingTelemetrySink()
        EasygramTelemetry.registerSink(sink, initiallyEnabled = true)
        prefs = InMemorySharedPreferences()
    }

    @After
    fun tearDown() {
        EasygramTelemetry.resetForTest()
    }

    @Test
    fun lmkDuringRoundVideo_emitsAnalyticsEventAndNonFatalOnce() {
        prefs.edit().putInt(RoundVideoSessionMetrics.KEY_ACTIVE_RV_PID, 4242).apply()
        val record = AppExitReasonReporter.ExitRecord(
            pid = 4242,
            timestamp = 1_700_000_000_000L,
            reason = ApplicationExitInfo.REASON_LOW_MEMORY,
            status = 9,
            importance = 100,
            pssKb = 450 * 1024L,
            rssKb = 600 * 1024L,
            description = "lowmemorykiller",
        )

        AppExitReasonReporter.processExitRecords(listOf(record), prefs)
        // Re-running with the same record must be deduplicated.
        AppExitReasonReporter.processExitRecords(listOf(record), prefs)

        assertEquals(1, sink.events.size)
        val (name, params) = sink.events.single()
        assertEquals("app_process_exit", name)
        assertEquals("low_memory", params["reason"])
        assertEquals(450L, params["pss_mb"])
        assertEquals(600L, params["rss_mb"])
        assertEquals(1L, params["had_rv_active"])

        assertEquals(1, sink.exceptions.size)
        val ex = sink.exceptions.single() as HistoricalProcessExitException
        assertEquals("low_memory", ex.exitReason)
        assertTrue(ex.hadRoundVideoActive)
        assertEquals("low_memory_during_round_video", ex.stackTrace.first().methodName)
    }

    @Test
    fun nativeCrash_logsAnalyticsEventWithoutDuplicatingCrashlyticsNonFatal() {
        val record = AppExitReasonReporter.ExitRecord(
            pid = 5151,
            timestamp = 1_700_000_001_000L,
            reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
            status = 11,
            importance = 100,
            pssKb = 200 * 1024L,
            rssKb = 300 * 1024L,
            description = "SIGSEGV",
        )

        AppExitReasonReporter.processExitRecords(listOf(record), prefs)

        assertEquals(1, sink.events.size)
        assertEquals("crash_native", sink.events.single().second["reason"])
        assertEquals(0L, sink.events.single().second["had_rv_active"])
        assertTrue("Native crashes are already captured by Crashlytics NDK", sink.exceptions.isEmpty())
    }

    @Test
    fun userRequestedExit_isIgnored() {
        val record = AppExitReasonReporter.ExitRecord(
            pid = 6161,
            timestamp = 1_700_000_002_000L,
            reason = ApplicationExitInfo.REASON_USER_REQUESTED,
            status = 0,
            importance = 100,
            pssKb = 100 * 1024L,
            rssKb = 150 * 1024L,
            description = "swipe from recents",
        )

        AppExitReasonReporter.processExitRecords(listOf(record), prefs)

        assertTrue(sink.events.isEmpty())
        assertTrue(sink.exceptions.isEmpty())
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            map[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) map.clear()
                for ((k, v) in pending) {
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }
}
