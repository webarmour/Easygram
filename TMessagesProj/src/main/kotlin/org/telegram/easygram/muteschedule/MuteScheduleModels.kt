/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.muteschedule

import org.json.JSONArray
import org.json.JSONObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.TreeSet

object MuteScheduleModels {
    const val DAY_MON = 1 shl 0
    const val DAY_TUE = 1 shl 1
    const val DAY_WED = 1 shl 2
    const val DAY_THU = 1 shl 3
    const val DAY_FRI = 1 shl 4
    const val DAY_SAT = 1 shl 5
    const val DAY_SUN = 1 shl 6
    const val DAYS_ALL = 0x7F
    const val DAYS_WEEKDAYS = DAY_MON or DAY_TUE or DAY_WED or DAY_THU or DAY_FRI
    const val DAYS_WEEKENDS = DAY_SAT or DAY_SUN
    const val MAX_INTERVALS = 10

    @JvmStatic
    fun getDayIndex(cal: Calendar): Int {
        // Calendar.SUNDAY = 1 -> 6, MONDAY = 2 -> 0, ..., SATURDAY = 7 -> 5
        return (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
    }

    @JvmStatic
    fun getShortDayName(dayIdx: Int): String {
        val locale = LocaleController.getInstance().currentLocale ?: Locale.getDefault()
        var name = DayOfWeek.of(dayIdx.coerceIn(0, 6) + 1).getDisplayName(TextStyle.SHORT, locale)
        if (name.endsWith(".")) {
            name = name.dropLast(1)
        }
        if (name.isNotEmpty()) {
            name = name.substring(0, 1).uppercase(locale) + name.substring(1)
        }
        return name
    }

    @JvmStatic
    fun formatDays(daysMask: Int): String {
        val masked = daysMask and DAYS_ALL
        return when (masked) {
            0 -> LocaleController.getString(R.string.NotificationMuteScheduleNoDays)
            DAYS_ALL -> LocaleController.getString(R.string.NotificationMuteScheduleEveryDay)
            DAYS_WEEKDAYS -> LocaleController.getString(R.string.NotificationMuteScheduleWeekdays)
            DAYS_WEEKENDS -> LocaleController.getString(R.string.NotificationMuteScheduleWeekends)
            else -> (0 until 7)
                .filter { (masked and (1 shl it)) != 0 }
                .joinToString(", ") { getShortDayName(it) }
        }
    }

    internal fun formatMinute24h(minuteOfDay: Int): String {
        val normalized = ((minuteOfDay % (24 * 60)) + (24 * 60)) % (24 * 60)
        val hours = normalized / 60
        val minutes = normalized % 60
        return String.format(Locale.US, "%02d:%02d", hours, minutes)
    }

    @JvmStatic
    fun formatMinute(minuteOfDay: Int): String {
        val normalized = ((minuteOfDay % (24 * 60)) + (24 * 60)) % (24 * 60)
        val hours = normalized / 60
        val minutes = normalized % 60
        if (LocaleController.is24HourFormat) {
            return String.format(Locale.US, "%02d:%02d", hours, minutes)
        }
        // Fixed non-DST date prevents 02:xx shifting on spring-forward days in 12-hour format
        val cal = Calendar.getInstance().apply {
            clear()
            set(2020, Calendar.JANUARY, 1, hours, minutes, 0)
        }
        return LocaleController.getInstance().formatterConstDay.format(cal.time)
    }

    @JvmStatic
    fun formatTransitionTime(targetMillis: Long, nowMillis: Long): String {
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val targetCal = Calendar.getInstance().apply { timeInMillis = targetMillis }

        val minuteOfDay = targetCal.get(Calendar.HOUR_OF_DAY) * 60 + targetCal.get(Calendar.MINUTE)
        val timeStr = formatMinute(minuteOfDay)

        val sameDay = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
            nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
        if (sameDay) {
            return LocaleController.formatString(R.string.NotificationMuteScheduleTodayAt, timeStr)
        }

        val tomorrowCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val isTomorrow = tomorrowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
            tomorrowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
        if (isTomorrow) {
            return LocaleController.formatString(R.string.NotificationMuteScheduleTomorrowAt, timeStr)
        }

        val dayName = getShortDayName(getDayIndex(targetCal))
        return LocaleController.formatString(R.string.NotificationMuteScheduleDayAt, dayName, timeStr)
    }

    internal fun serializeScheduleListJson(schedules: Collection<DialogSchedule>): String {
        val arr = JSONArray()
        for (s in schedules) {
            arr.put(s.toJson())
        }
        return arr.toString()
    }

    internal fun parseScheduleListJson(json: String?): List<DialogSchedule> {
        if (json.isNullOrEmpty()) return emptyList()
        val arr = JSONArray(json)
        val result = ArrayList<DialogSchedule>(arr.length())
        for (i in 0 until arr.length()) {
            DialogSchedule.fromJson(arr.optJSONObject(i))?.let { result.add(it) }
        }
        return result
    }

    internal fun hasScheduleChanges(initial: DialogSchedule?, working: DialogSchedule): Boolean {
        if (initial == null) return true
        if (initial.enabled != working.enabled) return true
        if (initial.intervals.size != working.intervals.size) return true
        for (i in initial.intervals.indices) {
            if (initial.intervals[i] != working.intervals[i]) return true
        }
        return false
    }

    internal fun cleanIntervalsForSave(intervals: List<MuteInterval>): List<MuteInterval> {
        return intervals.filter { it.daysMask != 0 }.map { it.copy() }
    }

    internal fun createNextInterval(existingIntervals: List<MuteInterval>): MuteInterval {
        var usedMask = 0
        for (interval in existingIntervals) {
            usedMask = usedMask or interval.daysMask
        }
        val remaining = DAYS_ALL and usedMask.inv()
        return if (remaining != 0) {
            MuteInterval(remaining, true, 0, 0)
        } else {
            MuteInterval(DAYS_ALL, false, 9 * 60, 18 * 60)
        }
    }
}

class MuteInterval @JvmOverloads constructor(
    daysMask: Int = MuteScheduleModels.DAYS_ALL,
    @JvmField var allDay: Boolean = false,
    startMinute: Int = 22 * 60,
    endMinute: Int = 8 * 60
) {
    @JvmField
    var daysMask: Int = daysMask and MuteScheduleModels.DAYS_ALL

    @JvmField
    var startMinute: Int = startMinute.coerceIn(0, 24 * 60 - 1)

    @JvmField
    var endMinute: Int = endMinute.coerceIn(0, 24 * 60 - 1)

    fun copy(): MuteInterval = MuteInterval(daysMask, allDay, startMinute, endMinute)

    fun isEffectivelyAllDay(): Boolean = allDay || startMinute == endMinute

    fun isOvernight(): Boolean = !allDay && startMinute > endMinute

    fun isActiveAt(dayIdx: Int, minuteOfDay: Int): Boolean {
        if (daysMask == 0) return false
        if (isEffectivelyAllDay()) {
            return (daysMask and (1 shl dayIdx)) != 0
        }
        return if (startMinute < endMinute) {
            (daysMask and (1 shl dayIdx)) != 0 && minuteOfDay in startMinute until endMinute
        } else {
            val prevDayIdx = (dayIdx + 6) % 7
            val eveningPart = (daysMask and (1 shl dayIdx)) != 0 && minuteOfDay >= startMinute
            val morningPart = (daysMask and (1 shl prevDayIdx)) != 0 && minuteOfDay < endMinute
            eveningPart || morningPart
        }
    }

    fun formatTimeRange(): String {
        if (isEffectivelyAllDay()) {
            return LocaleController.getString(R.string.NotificationMuteScheduleAllDay)
        }
        return "${MuteScheduleModels.formatMinute(startMinute)} – ${MuteScheduleModels.formatMinute(endMinute)}"
    }

    fun formatSummary(): String = "${MuteScheduleModels.formatDays(daysMask)} · ${formatTimeRange()}"

    fun toJson(): JSONObject = JSONObject().apply {
        try {
            put("days", daysMask)
            put("allDay", allDay)
            put("start", startMinute)
            put("end", endMinute)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MuteInterval) return false
        return daysMask == other.daysMask &&
            allDay == other.allDay &&
            startMinute == other.startMinute &&
            endMinute == other.endMinute
    }

    override fun hashCode(): Int {
        var result = daysMask
        result = 31 * result + allDay.hashCode()
        result = 31 * result + startMinute
        result = 31 * result + endMinute
        return result
    }

    companion object {
        @JvmStatic
        fun fromJson(obj: JSONObject?): MuteInterval? {
            if (obj == null) return null
            val days = obj.optInt("days", MuteScheduleModels.DAYS_ALL) and MuteScheduleModels.DAYS_ALL
            val allDay = obj.optBoolean("allDay", false)
            val start = obj.optInt("start", 22 * 60)
            val end = obj.optInt("end", 8 * 60)
            return MuteInterval(days, allDay, start, end)
        }
    }
}

class DialogSchedule(
    @JvmField var dialogId: Long,
    @JvmField var topicId: Long
) {
    @JvmField
    var enabled: Boolean = true

    @JvmField
    val intervals: ArrayList<MuteInterval> = ArrayList()

    @JvmField
    var appliedMutedBySchedule: Boolean = false

    @JvmField
    var appliedMuteUntil: Int = 0

    @JvmField
    var skipUntilMillis: Long = 0L

    fun getKey(): String = NotificationsController.getSharedPrefKey(dialogId, topicId, true)

    fun copy(): DialogSchedule = DialogSchedule(dialogId, topicId).also { c ->
        c.enabled = enabled
        c.appliedMutedBySchedule = appliedMutedBySchedule
        c.appliedMuteUntil = appliedMuteUntil
        c.skipUntilMillis = skipUntilMillis
        for (interval in intervals) {
            c.intervals.add(interval.copy())
        }
    }

    fun hasValidIntervals(): Boolean = intervals.any { it.daysMask != 0 }

    fun isMutedAt(cal: Calendar): Boolean {
        if (!enabled || intervals.isEmpty()) return false
        val dayIdx = MuteScheduleModels.getDayIndex(cal)
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return intervals.any { it.isActiveAt(dayIdx, minuteOfDay) }
    }

    @JvmOverloads
    fun isMutedAtMillis(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): Boolean {
        val cal = Calendar.getInstance(timeZone)
        cal.timeInMillis = millis
        return isMutedAt(cal)
    }

    @JvmOverloads
    fun isEffectivelyMutedNow(nowMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Boolean {
        return isMutedAtMillis(nowMillis, timeZone) && nowMillis >= skipUntilMillis
    }

    /**
     * Returns the exact wall-clock timestamp (ms) when the schedule's muted state next changes
     * (true -> false or false -> true), or -1 if the schedule never changes state (e.g. disabled,
     * no days selected, or muted 24/7).
     */
    @JvmOverloads
    fun getNextTransitionTimeMillis(nowMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long {
        if (!enabled || !hasValidIntervals()) return -1L
        val currentlyMuted = isMutedAtMillis(nowMillis, timeZone)

        val dayStart = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val candidates = TreeSet<Long>()
        for (d in 0..8) {
            val dayCal = (dayStart.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, d)
            }
            val dayIdx = MuteScheduleModels.getDayIndex(dayCal)
            val prevDayIdx = (dayIdx + 6) % 7

            for (interval in intervals) {
                if (interval.daysMask == 0) continue
                when {
                    interval.isEffectivelyAllDay() -> {
                        if ((interval.daysMask and (1 shl dayIdx)) != 0) {
                            addCandidate(candidates, dayCal, 0, nowMillis)
                            val nextDay = (dayCal.clone() as Calendar).apply {
                                add(Calendar.DAY_OF_YEAR, 1)
                            }
                            addCandidate(candidates, nextDay, 0, nowMillis)
                        }
                    }
                    interval.startMinute < interval.endMinute -> {
                        if ((interval.daysMask and (1 shl dayIdx)) != 0) {
                            addCandidate(candidates, dayCal, interval.startMinute, nowMillis)
                            addCandidate(candidates, dayCal, interval.endMinute, nowMillis)
                        }
                    }
                    else -> {
                        if ((interval.daysMask and (1 shl dayIdx)) != 0) {
                            addCandidate(candidates, dayCal, interval.startMinute, nowMillis)
                        }
                        if ((interval.daysMask and (1 shl prevDayIdx)) != 0) {
                            addCandidate(candidates, dayCal, interval.endMinute, nowMillis)
                        }
                    }
                }
            }
        }

        val probe = Calendar.getInstance(timeZone)
        for (ts in candidates) {
            probe.timeInMillis = ts
            if (isMutedAt(probe) != currentlyMuted) {
                return ts
            }
        }
        return -1L
    }

    fun formatSummary(): String {
        if (intervals.isEmpty()) {
            return LocaleController.getString(R.string.NotificationMuteScheduleOff)
        }
        val first = intervals[0].formatSummary()
        if (intervals.size == 1) return first
        return "$first (${LocaleController.formatString(R.string.NotificationMuteScheduleMoreIntervals, intervals.size - 1)})"
    }

    fun formatStatusText(nowMillis: Long): String {
        if (!enabled) {
            return LocaleController.getString(R.string.NotificationMuteScheduleStatusDisabled)
        }
        if (!hasValidIntervals()) {
            return LocaleController.getString(R.string.NotificationMuteScheduleNoDays)
        }
        val inWindow = isMutedAtMillis(nowMillis)
        val nextTransition = getNextTransitionTimeMillis(nowMillis)
        return if (inWindow) {
            if (nowMillis < skipUntilMillis) {
                if (skipUntilMillis < Long.MAX_VALUE - 1000L) {
                    val nextStart = getNextTransitionTimeMillis(skipUntilMillis + 1000L)
                    if (nextStart > 0) {
                        return LocaleController.formatString(
                            R.string.NotificationMuteScheduleStatusManualUnmute,
                            MuteScheduleModels.formatTransitionTime(nextStart, nowMillis)
                        )
                    }
                } else {
                    // Manually unmuted during a 24/7 schedule: do not falsely claim "Muted 24/7"
                    return LocaleController.getString(R.string.NotificationMuteScheduleStatusDisabled)
                }
            }
            if (nextTransition < 0) {
                LocaleController.getString(R.string.NotificationMuteScheduleStatusMuted247)
            } else {
                LocaleController.formatString(
                    R.string.NotificationMuteScheduleStatusMutedUntil,
                    MuteScheduleModels.formatTransitionTime(nextTransition, nowMillis)
                )
            }
        } else {
            if (nextTransition < 0) {
                LocaleController.getString(R.string.NotificationMuteScheduleStatusDisabled)
            } else {
                LocaleController.formatString(
                    R.string.NotificationMuteScheduleStatusActiveUntil,
                    MuteScheduleModels.formatTransitionTime(nextTransition, nowMillis)
                )
            }
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        try {
            put("dialogId", dialogId)
            put("topicId", topicId)
            put("enabled", enabled)
            put("appliedMuted", appliedMutedBySchedule)
            put("appliedUntil", appliedMuteUntil)
            put("skipUntil", skipUntilMillis)
            val arr = JSONArray()
            for (interval in intervals) {
                arr.put(interval.toJson())
            }
            put("intervals", arr)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    companion object {
        private fun addCandidate(candidates: TreeSet<Long>, dayCal: Calendar, minuteOfDay: Int, nowMillis: Long) {
            val c = (dayCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
                set(Calendar.MINUTE, minuteOfDay % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val millis = c.timeInMillis
            if (millis > nowMillis) {
                candidates.add(millis)
            }
        }

        @JvmStatic
        fun fromJson(obj: JSONObject?): DialogSchedule? {
            if (obj == null) return null
            val dialogId = obj.optLong("dialogId", 0L)
            val topicId = obj.optLong("topicId", 0L)
            if (dialogId == 0L) return null
            return DialogSchedule(dialogId, topicId).apply {
                enabled = obj.optBoolean("enabled", true)
                appliedMutedBySchedule = obj.optBoolean("appliedMuted", false)
                appliedMuteUntil = obj.optInt("appliedUntil", 0)
                skipUntilMillis = obj.optLong("skipUntil", 0L)
                val arr = obj.optJSONArray("intervals")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        MuteInterval.fromJson(arr.optJSONObject(i))?.let { intervals.add(it) }
                    }
                }
            }
        }
    }
}
