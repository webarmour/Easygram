/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.perf.FirebasePerformance
import com.google.firebase.perf.metrics.Trace
import org.telegram.easygram.core.EasygramBuild
import org.telegram.easygram.roundvideo.RoundVideoPreferences
import org.telegram.easygram.settings.EasygramPreferences
import org.telegram.messenger.regular.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Concrete Firebase telemetry implementation (Crashlytics + NDK, Firebase Performance,
 * Firebase Analytics) wired from `:TMessagesProj_App`.
 *
 * Strictly Zero-PII: only device/SoC metadata, build channel, crash traces, and anonymous
 * technical performance metrics. Respects the user's opt-out switch in Easygram Settings.
 */
object EasygramFirebaseTelemetry {

    private const val TAG = "EasygramTelemetry"
    private val initialized = AtomicBoolean(false)

    @JvmStatic
    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        if (!isMainAppProcess(context)) return
        val appContext = context.applicationContext ?: return

        val enabled = EasygramPreferences.isDiagnosticsEnabled()
        val sink = FirebaseTelemetrySink(appContext, logToLogcat = BuildConfig.DEBUG)
        EasygramTelemetry.registerSink(sink, initiallyEnabled = enabled)

        AppExitReasonReporter.scheduleCheck(appContext)

        // In debug builds ApplicationLoader already attaches ANRDetector -> FileLog.dumpANR.
        // In release builds attach ProductionAnrMonitor so UI freezes are reported to Crashlytics.
        if (!BuildConfig.DEBUG) {
            ProductionAnrMonitor.startIfNeeded()
        }
    }

    private fun isMainAppProcess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (Process.isIsolated()) return false
            val procName = runCatching { Application.getProcessName() }.getOrNull()
            if (!procName.isNullOrEmpty() && procName != context.packageName) {
                return false
            }
        }
        return true
    }

    private fun populateStaticDeviceKeys(context: Context) {
        EasygramTelemetry.setCustomKey("eg_channel", if (EasygramBuild.isPlayStore()) "play" else "github")
        EasygramTelemetry.setCustomKey("eg_build_type", BuildConfig.BUILD_TYPE)
        EasygramTelemetry.setCustomKey("eg_soc", EasygramTelemetry.detectSocModel())
        EasygramTelemetry.setCustomKey("eg_soc_mfg", EasygramTelemetry.detectSocManufacturer())
        EasygramTelemetry.setCustomKey("eg_abi", Build.SUPPORTED_ABIS.firstOrNull().orEmpty())
        EasygramTelemetry.setCustomKey("eg_custom_rv", RoundVideoPreferences.useCustomRecorder(context))
        EasygramTelemetry.setCustomKey("eg_m3e", EasygramPreferences.isMaterialExpressiveEnabled())
        val ramGb = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mem = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mem)
                (mem.totalMem / (1024.0 * 1024.0 * 1024.0)).roundToInt()
            } else {
                0
            }
        }.getOrDefault(0)
        if (ramGb > 0) {
            EasygramTelemetry.setCustomKey("eg_ram_gb", ramGb)
        }
    }

    private class FirebaseTelemetrySink(
        private val appContext: Context,
        private val logToLogcat: Boolean,
    ) : TelemetrySink {

        private val crashlytics: FirebaseCrashlytics?
            get() = runCatching { FirebaseCrashlytics.getInstance() }.getOrNull()

        private val performance: FirebasePerformance?
            get() = runCatching { FirebasePerformance.getInstance() }.getOrNull()

        private val analytics: FirebaseAnalytics?
            get() = runCatching { FirebaseAnalytics.getInstance(appContext) }.getOrNull()

        override fun setCollectionEnabled(enabled: Boolean) {
            runCatching { crashlytics?.setCrashlyticsCollectionEnabled(enabled) }
            runCatching { performance?.setPerformanceCollectionEnabled(enabled) }
            runCatching { analytics?.setAnalyticsCollectionEnabled(enabled) }
            if (logToLogcat) {
                Log.i(TAG, "collectionEnabled=$enabled")
            }
            if (enabled) {
                populateStaticDeviceKeys(appContext)
            }
        }

        override fun logBreadcrumb(message: String) {
            runCatching { crashlytics?.log(message) }
            if (logToLogcat) {
                Log.d(TAG, "[crumb] $message")
            }
        }

        override fun setCustomKey(key: String, value: String) {
            runCatching { crashlytics?.setCustomKey(key, value) }
        }

        override fun setCustomKey(key: String, value: Int) {
            runCatching { crashlytics?.setCustomKey(key, value) }
        }

        override fun setCustomKey(key: String, value: Long) {
            runCatching { crashlytics?.setCustomKey(key, value) }
        }

        override fun setCustomKey(key: String, value: Boolean) {
            runCatching { crashlytics?.setCustomKey(key, value) }
        }

        override fun setCustomKey(key: String, value: Double) {
            runCatching { crashlytics?.setCustomKey(key, value) }
        }

        override fun recordException(throwable: Throwable) {
            runCatching { crashlytics?.recordException(throwable) }
            if (logToLogcat) {
                Log.w(TAG, "[nonfatal] ${throwable.javaClass.simpleName}: ${throwable.message}")
            }
        }

        override fun logEvent(name: String, params: Map<String, Any>) {
            val bundle = Bundle(params.size)
            for ((k, v) in params) {
                when (v) {
                    is Long -> bundle.putLong(k, v)
                    is Double -> bundle.putDouble(k, v)
                    else -> bundle.putString(k, v.toString())
                }
            }
            runCatching { analytics?.logEvent(name, bundle) }
            if (logToLogcat) {
                Log.i(TAG, "[event] $name $params")
            }
        }

        override fun startTrace(name: String): TelemetryTrace {
            val trace = runCatching {
                performance?.newTrace(name)?.also { it.start() }
            }.getOrNull() ?: return EasygramTelemetry.NoOpTrace
            return FirebaseTraceAdapter(trace)
        }
    }

    private class FirebaseTraceAdapter(private val trace: Trace) : TelemetryTrace {
        override fun putMetric(name: String, value: Long) {
            runCatching { trace.putMetric(name, value) }
        }

        override fun putAttribute(name: String, value: String) {
            runCatching { trace.putAttribute(name, value) }
        }

        override fun stop() {
            runCatching { trace.stop() }
        }
    }
}
