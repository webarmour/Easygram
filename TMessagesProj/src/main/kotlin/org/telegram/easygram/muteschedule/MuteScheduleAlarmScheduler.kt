/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.muteschedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.NotificationMuteScheduleReceiver
import org.telegram.messenger.UserConfig
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates multi-account mute-schedule checks, system AlarmManager scheduling,
 * and dynamic enablement of [NotificationMuteScheduleReceiver].
 */
object MuteScheduleAlarmScheduler {

    const val ACTION_CHECK_SCHEDULE = "org.telegram.messenger.ACTION_CHECK_NOTIFICATION_MUTE_SCHEDULE"
    private const val ALARM_REQUEST_CODE = 74921

    @Volatile
    private var lastReceiverEnabled: Boolean? = null

    @JvmStatic
    fun checkAllAccounts(fromBackground: Boolean, onDone: Runnable?) {
        checkAllAccountsWithResult(fromBackground) {
            onDone?.run()
        }
    }

    fun checkAllAccountsWithResult(fromBackground: Boolean, onDone: ((Boolean) -> Unit)?) {
        val activeAccounts = ArrayList<Int>()
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            if (UserConfig.getInstance(a).isClientActivated) {
                activeAccounts.add(a)
            }
        }
        if (activeAccounts.isEmpty()) {
            scheduleGlobalAlarm()
            onDone?.invoke(false)
            return
        }
        val anyActionApplied = AtomicBoolean(false)
        val remaining = AtomicInteger(activeAccounts.size + 1)
        val finishOne = Runnable {
            if (remaining.decrementAndGet() == 0) {
                onDone?.invoke(anyActionApplied.get())
            }
        }
        for (account in activeAccounts) {
            NotificationMuteScheduleController.getInstance(account)
                .checkSchedulesInternal(fromBackground, rescheduleGlobalAlarm = false) { didApply ->
                    if (didApply) {
                        anyActionApplied.set(true)
                    }
                    finishOne.run()
                }
        }
        scheduleGlobalAlarm()
        finishOne.run()
    }

    private fun setReceiverEnabled(context: Context, enabled: Boolean) {
        if (lastReceiverEnabled == enabled) return
        try {
            val pm = context.packageManager ?: return
            val component = ComponentName(context, NotificationMuteScheduleReceiver::class.java)
            val currentState = pm.getComponentEnabledSetting(component)
            // Manifest declares android:enabled="false", so DEFAULT means disabled.
            val currentlyEnabled = currentState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            if (currentlyEnabled != enabled) {
                val desiredState = if (enabled) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                pm.setComponentEnabledSetting(component, desiredState, PackageManager.DONT_KILL_APP)
            }
            lastReceiverEnabled = enabled
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    @JvmStatic
    fun scheduleGlobalAlarm() {
        val context = ApplicationLoader.applicationContext ?: return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return

        val nowMillis = System.currentTimeMillis()
        var earliest = Long.MAX_VALUE
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            if (!UserConfig.getInstance(a).isClientActivated) continue
            val next = NotificationMuteScheduleController.getInstance(a).getNearestTransitionTimeMillis(nowMillis)
            if (next > nowMillis && next < earliest) {
                earliest = next
            }
        }

        val intent = Intent(context, NotificationMuteScheduleReceiver::class.java).apply {
            action = ACTION_CHECK_SCHEDULE
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags = flags or PendingIntent.FLAG_IMMUTABLE
        }
        val pendingIntent = PendingIntent.getBroadcast(context, ALARM_REQUEST_CODE, intent, flags)

        try {
            if (earliest == Long.MAX_VALUE) {
                alarmManager.cancel(pendingIntent)
                setReceiverEnabled(context, false)
                return
            }
            setReceiverEnabled(context, true)
            val triggerAtMillis = earliest + 1000L
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (alarmManager.canScheduleExactAlarms()) {
                        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                    } else {
                        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                    }
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                }
                else -> {
                    alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                }
            }
        } catch (_: SecurityException) {
            try {
                val triggerAtMillis = earliest + 1000L
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                }
            } catch (e: Exception) {
                FileLog.e(e)
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }
}
