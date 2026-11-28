/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.muteschedule

import android.app.Activity
import android.content.SharedPreferences
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.BaseController
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.UserConfig
import java.util.Calendar
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class NotificationMuteScheduleController(num: Int) : BaseController(num) {

    private data class PendingAction(
        val dialogId: Long,
        val topicId: Long,
        val mute: Boolean,
        val muteDurationSeconds: Int
    )

    private val lock = Any()
    private val schedules = LinkedHashMap<String, DialogSchedule>()
    private val preferences: SharedPreferences = ApplicationLoader.applicationContext.getSharedPreferences(
        "notification_mute_schedules_$currentAccount",
        Activity.MODE_PRIVATE
    )
    private val inAppCheckRunnable = Runnable { checkSchedules(false, null) }

    init {
        loadFromPrefs()
    }

    private fun loadFromPrefs() {
        synchronized(lock) {
            schedules.clear()
            val json = preferences.getString(PREFS_KEY_SCHEDULES, null)
            if (json.isNullOrEmpty()) return
            try {
                for (s in MuteScheduleModels.parseScheduleListJson(json)) {
                    schedules[s.getKey()] = s
                }
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }

    private fun saveToPrefsLocked() {
        val json = MuteScheduleModels.serializeScheduleListJson(schedules.values)
        preferences.edit().putString(PREFS_KEY_SCHEDULES, json).apply()
    }

    fun getSchedule(dialogId: Long, topicId: Long): DialogSchedule? {
        val key = NotificationsController.getSharedPrefKey(dialogId, topicId, true)
        synchronized(lock) {
            return schedules[key]?.copy()
        }
    }

    fun getScheduleSummary(dialogId: Long, topicId: Long): String? {
        val key = NotificationsController.getSharedPrefKey(dialogId, topicId, true)
        synchronized(lock) {
            val s = schedules[key]
            if (s == null || !s.enabled || !s.hasValidIntervals()) return null
            return s.formatSummary()
        }
    }

    fun getAllSchedules(): ArrayList<DialogSchedule> {
        synchronized(lock) {
            val result = ArrayList<DialogSchedule>(schedules.size)
            for (s in schedules.values) {
                result.add(s.copy())
            }
            return result
        }
    }

    fun getEnabledSchedulesCount(): Int {
        synchronized(lock) {
            return schedules.values.count { it.enabled && it.hasValidIntervals() }
        }
    }

    /**
     * Fast check used by NotificationsController.getNotifyOverride() as defense-in-depth
     * in case an incoming push arrives during a muted interval before the server mute sync completed.
     */
    fun isDialogScheduledMutedNow(dialogId: Long, topicId: Long): Boolean {
        if (!userConfig.isClientActivated) return false
        val key = NotificationsController.getSharedPrefKey(dialogId, topicId, true)
        var mutedNow = false
        var needsSync = false
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val s = schedules[key]
            if (s != null && s.enabled && s.hasValidIntervals()) {
                mutedNow = s.isEffectivelyMutedNow(now)
                if (mutedNow && !s.appliedMutedBySchedule) {
                    needsSync = true
                }
            }
        }
        if (needsSync) {
            AndroidUtilities.runOnUIThread { checkSchedules(true, null) }
        }
        return mutedNow
    }

    fun saveSchedule(updated: DialogSchedule) {
        saveSchedules(listOf(updated))
    }

    fun saveSchedules(updatedList: List<DialogSchedule>) {
        if (updatedList.isEmpty()) return
        val toUnmute = ArrayList<Pair<Long, Long>>()
        var anySaved = false
        synchronized(lock) {
            for (updated in updatedList) {
                if (updated.dialogId == 0L) continue
                val key = updated.getKey()
                val existing = schedules[key]
                val stored = updated.copy()
                if (existing != null) {
                    stored.appliedMutedBySchedule = existing.appliedMutedBySchedule
                    stored.appliedMuteUntil = existing.appliedMuteUntil
                }
                stored.skipUntilMillis = 0L
                if (!stored.enabled && stored.appliedMutedBySchedule) {
                    toUnmute.add(updated.dialogId to updated.topicId)
                    stored.appliedMutedBySchedule = false
                    stored.appliedMuteUntil = 0
                }
                schedules[key] = stored
                anySaved = true
            }
            if (anySaved) {
                saveToPrefsLocked()
            }
        }
        if (!anySaved) return
        for ((did, tid) in toUnmute) {
            applyUnmuteAsync(did, tid, null)
        }
        checkSchedules(false, null)
        AndroidUtilities.runOnUIThread {
            notificationCenter.postNotificationName(NotificationCenter.notificationsSettingsUpdated)
        }
    }

    fun setScheduleEnabled(dialogId: Long, topicId: Long, enabled: Boolean) {
        val key = NotificationsController.getSharedPrefKey(dialogId, topicId, true)
        var needUnmuteNow = false
        synchronized(lock) {
            val s = schedules[key] ?: return
            if (s.enabled == enabled) return
            s.enabled = enabled
            if (enabled) {
                s.skipUntilMillis = 0L
            } else if (s.appliedMutedBySchedule) {
                s.appliedMutedBySchedule = false
                s.appliedMuteUntil = 0
                needUnmuteNow = true
            }
            saveToPrefsLocked()
        }
        if (needUnmuteNow) {
            applyUnmuteAsync(dialogId, topicId, null)
        }
        checkSchedules(false, null)
        AndroidUtilities.runOnUIThread {
            notificationCenter.postNotificationName(NotificationCenter.notificationsSettingsUpdated)
        }
    }

    fun removeSchedule(dialogId: Long, topicId: Long) {
        val key = NotificationsController.getSharedPrefKey(dialogId, topicId, true)
        val needUnmuteNow: Boolean
        synchronized(lock) {
            val removed = schedules.remove(key) ?: return
            needUnmuteNow = removed.appliedMutedBySchedule
            saveToPrefsLocked()
        }
        if (needUnmuteNow) {
            applyUnmuteAsync(dialogId, topicId, null)
        }
        rescheduleTimersAndAlarms()
        AndroidUtilities.runOnUIThread {
            notificationCenter.postNotificationName(NotificationCenter.notificationsSettingsUpdated)
        }
    }

    /**
     * Called by NotificationsController when the user manually changes a dialog's mute state.
     * If the user manually unmutes during an active quiet window, we pause re-muting until the
     * end of the current quiet window so we don't fight the user's explicit action.
     */
    fun onManualMuteChange(dialogId: Long, topicId: Long, muted: Boolean) {
        if (isApplyingSchedule()) return
        val key = NotificationsController.getSharedPrefKey(dialogId, topicId, true)
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val s = schedules[key] ?: return
            if (!s.enabled || !s.hasValidIntervals()) return
            if (!muted) {
                if (s.isMutedAtMillis(now)) {
                    val windowEnd = s.getNextTransitionTimeMillis(now)
                    s.skipUntilMillis = if (windowEnd > now) windowEnd else Long.MAX_VALUE
                }
                s.appliedMutedBySchedule = false
                s.appliedMuteUntil = 0
                saveToPrefsLocked()
            } else {
                if (s.skipUntilMillis > 0L && s.isMutedAtMillis(now)) {
                    s.skipUntilMillis = 0L
                    saveToPrefsLocked()
                }
            }
        }
    }

    fun checkSchedules(fromBackground: Boolean, onDone: Runnable?) {
        checkSchedulesInternal(fromBackground, rescheduleGlobalAlarm = true) {
            onDone?.run()
        }
    }

    internal fun checkSchedulesInternal(
        fromBackground: Boolean,
        rescheduleGlobalAlarm: Boolean,
        onDone: ((Boolean) -> Unit)?
    ) {
        if (!userConfig.isClientActivated) {
            onDone?.invoke(false)
            return
        }

        val nowMillis = System.currentTimeMillis()
        val actions = ArrayList<PendingAction>()
        var prefsDirty = false

        synchronized(lock) {
            for (s in schedules.values) {
                if (!s.enabled || !s.hasValidIntervals()) {
                    if (s.appliedMutedBySchedule) {
                        s.appliedMutedBySchedule = false
                        s.appliedMuteUntil = 0
                        prefsDirty = true
                        actions.add(PendingAction(s.dialogId, s.topicId, false, 0))
                    }
                    continue
                }

                if (s.skipUntilMillis > 0L && nowMillis >= s.skipUntilMillis) {
                    s.skipUntilMillis = 0L
                    prefsDirty = true
                }

                val inWindow = s.isMutedAtMillis(nowMillis)
                val shouldMute = inWindow && nowMillis >= s.skipUntilMillis

                if (shouldMute) {
                    val nextEndMillis = s.getNextTransitionTimeMillis(nowMillis)
                    val muteDurationSec: Int
                    val expectedServerUntilSec: Int
                    if (nextEndMillis < 0) {
                        muteDurationSec = Int.MAX_VALUE
                        expectedServerUntilSec = Int.MAX_VALUE
                    } else {
                        val remainingSec = max(1L, ceil((nextEndMillis - nowMillis) / 1000.0).toLong())
                        muteDurationSec = min((Int.MAX_VALUE - 1).toLong(), remainingSec).toInt()
                        expectedServerUntilSec = connectionsManager.currentTime + muteDurationSec
                    }

                    val alreadyMuted = messagesController.isDialogMuted(s.dialogId, s.topicId)
                    val sameWindow = s.appliedMutedBySchedule && alreadyMuted && (
                        (expectedServerUntilSec == Int.MAX_VALUE && s.appliedMuteUntil == Int.MAX_VALUE) ||
                            (expectedServerUntilSec != Int.MAX_VALUE && abs(s.appliedMuteUntil - expectedServerUntilSec) <= 90)
                        )

                    if (!sameWindow) {
                        s.appliedMutedBySchedule = true
                        s.appliedMuteUntil = expectedServerUntilSec
                        prefsDirty = true
                        actions.add(PendingAction(s.dialogId, s.topicId, true, muteDurationSec))
                    }
                } else {
                    if (s.appliedMutedBySchedule) {
                        s.appliedMutedBySchedule = false
                        s.appliedMuteUntil = 0
                        prefsDirty = true
                        actions.add(PendingAction(s.dialogId, s.topicId, false, 0))
                    }
                }
            }
            if (prefsDirty) {
                saveToPrefsLocked()
            }
        }

        rescheduleTimersAndAlarms(rescheduleGlobalAlarm)

        if (actions.isEmpty()) {
            onDone?.invoke(false)
            return
        }

        if (fromBackground) {
            connectionsManager.resumeNetworkMaybe()
        }

        val remaining = AtomicInteger(actions.size)
        val actionFinished = Runnable {
            if (remaining.decrementAndGet() == 0) {
                onDone?.invoke(true)
            }
        }

        for (action in actions) {
            if (action.mute) {
                applyMuteAsync(action.dialogId, action.topicId, action.muteDurationSeconds, actionFinished)
            } else {
                applyUnmuteAsync(action.dialogId, action.topicId, actionFinished)
            }
        }
    }

    private fun ensurePeerLoadedAndRun(dialogId: Long, uiAction: Runnable) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            AndroidUtilities.runOnUIThread(uiAction)
            return
        }
        val needChat = DialogObject.isChatDialog(dialogId) && messagesController.getChat(-dialogId) == null
        val needUser = DialogObject.isUserDialog(dialogId) &&
            dialogId != userConfig.clientUserId &&
            messagesController.getUser(dialogId) == null
        if (!needChat && !needUser) {
            AndroidUtilities.runOnUIThread(uiAction)
            return
        }
        messagesStorage.storageQueue.postRunnable {
            if (needChat) {
                messagesStorage.getChat(-dialogId)?.let { messagesController.putChat(it, true) }
            } else {
                messagesStorage.getUser(dialogId)?.let { messagesController.putUser(it, true) }
            }
            AndroidUtilities.runOnUIThread(uiAction)
        }
    }

    private fun applyMuteAsync(dialogId: Long, topicId: Long, durationSeconds: Int, onDone: Runnable?) {
        ensurePeerLoadedAndRun(dialogId) {
            enterApplying()
            try {
                notificationsController.muteUntil(dialogId, topicId, durationSeconds)
            } catch (e: Exception) {
                FileLog.e(e)
            } finally {
                exitApplying()
            }
            onDone?.run()
        }
    }

    private fun applyUnmuteAsync(dialogId: Long, topicId: Long, onDone: Runnable?) {
        ensurePeerLoadedAndRun(dialogId) {
            enterApplying()
            try {
                val prefs = MessagesController.getNotificationsSettings(currentAccount)
                val key = NotificationsController.getSharedPrefKey(dialogId, topicId)
                prefs.edit().remove("notifyuntil_$key").apply()
                notificationsController.muteDialog(dialogId, topicId, false)
            } catch (e: Exception) {
                FileLog.e(e)
            } finally {
                exitApplying()
            }
            onDone?.run()
        }
    }

    fun getNearestTransitionTimeMillis(nowMillis: Long): Long {
        var nearest = Long.MAX_VALUE
        synchronized(lock) {
            for (s in schedules.values) {
                if (!s.enabled || !s.hasValidIntervals()) continue
                val next = s.getNextTransitionTimeMillis(nowMillis)
                if (next > nowMillis && next < nearest) {
                    nearest = next
                }
            }
        }
        return if (nearest == Long.MAX_VALUE) -1L else nearest
    }

    private fun rescheduleTimersAndAlarms(rescheduleGlobalAlarm: Boolean = true) {
        val nowMillis = System.currentTimeMillis()
        val nearest = getNearestTransitionTimeMillis(nowMillis)
        AndroidUtilities.cancelRunOnUIThread(inAppCheckRunnable)
        if (nearest > nowMillis) {
            val delay = min(MAX_IN_APP_DELAY_MS, max(1000L, nearest - nowMillis + 1000L))
            AndroidUtilities.runOnUIThread(inAppCheckRunnable, delay)
        }
        if (rescheduleGlobalAlarm) {
            MuteScheduleAlarmScheduler.scheduleGlobalAlarm()
        }
    }

    companion object {
        const val ACTION_CHECK_SCHEDULE = MuteScheduleAlarmScheduler.ACTION_CHECK_SCHEDULE
        private const val PREFS_KEY_SCHEDULES = "schedules_json_v1"
        private const val MAX_IN_APP_DELAY_MS = 24L * 60L * 60L * 1000L

        const val DAY_MON = MuteScheduleModels.DAY_MON
        const val DAY_TUE = MuteScheduleModels.DAY_TUE
        const val DAY_WED = MuteScheduleModels.DAY_WED
        const val DAY_THU = MuteScheduleModels.DAY_THU
        const val DAY_FRI = MuteScheduleModels.DAY_FRI
        const val DAY_SAT = MuteScheduleModels.DAY_SAT
        const val DAY_SUN = MuteScheduleModels.DAY_SUN
        const val DAYS_ALL = MuteScheduleModels.DAYS_ALL
        const val DAYS_WEEKDAYS = MuteScheduleModels.DAYS_WEEKDAYS
        const val DAYS_WEEKENDS = MuteScheduleModels.DAYS_WEEKENDS
        const val MAX_INTERVALS = MuteScheduleModels.MAX_INTERVALS

        @Volatile
        private var instances = arrayOfNulls<NotificationMuteScheduleController>(UserConfig.MAX_ACCOUNT_COUNT)
        private val lockObjects = Array(UserConfig.MAX_ACCOUNT_COUNT) { Any() }

        private val applyingDepth = object : ThreadLocal<Int>() {
            override fun initialValue(): Int = 0
        }

        @JvmStatic
        fun getInstance(num: Int): NotificationMuteScheduleController {
            var localInstance = instances[num]
            if (localInstance == null) {
                synchronized(lockObjects[num]) {
                    localInstance = instances[num]
                    if (localInstance == null) {
                        localInstance = NotificationMuteScheduleController(num)
                        instances[num] = localInstance
                    }
                }
            }
            return localInstance!!
        }

        @JvmStatic
        fun isApplyingSchedule(): Boolean = (applyingDepth.get() ?: 0) > 0

        private fun enterApplying() {
            applyingDepth.set((applyingDepth.get() ?: 0) + 1)
        }

        private fun exitApplying() {
            applyingDepth.set(max(0, (applyingDepth.get() ?: 0) - 1))
        }

        @JvmStatic
        fun checkAllAccounts(fromBackground: Boolean, onDone: Runnable?) {
            MuteScheduleAlarmScheduler.checkAllAccounts(fromBackground, onDone)
        }

        @JvmStatic
        fun scheduleGlobalAlarm() {
            MuteScheduleAlarmScheduler.scheduleGlobalAlarm()
        }

        @JvmStatic
        fun getDayIndex(cal: Calendar): Int = MuteScheduleModels.getDayIndex(cal)

        @JvmStatic
        fun getShortDayName(dayIdx: Int): String = MuteScheduleModels.getShortDayName(dayIdx)

        @JvmStatic
        fun formatDays(daysMask: Int): String = MuteScheduleModels.formatDays(daysMask)

        @JvmStatic
        fun formatMinute(minuteOfDay: Int): String = MuteScheduleModels.formatMinute(minuteOfDay)

        @JvmStatic
        fun formatTransitionTime(targetMillis: Long, nowMillis: Long): String =
            MuteScheduleModels.formatTransitionTime(targetMillis, nowMillis)
    }
}
