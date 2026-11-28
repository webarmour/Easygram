/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.muteschedule

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class MuteScheduleModelsTest {

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long {
        return tzMillis(TimeZone.getTimeZone("UTC"), year, month, day, hour, minute, second)
    }

    private fun tzMillis(
        tz: TimeZone,
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0
    ): Long {
        return Calendar.getInstance(tz).apply {
            clear()
            set(year, month, day, hour, minute, second)
        }.timeInMillis
    }

    @Test
    fun muteInterval_clampsInputsAndMasksDays() {
        val interval = MuteInterval(
            daysMask = 0xFF,
            allDay = false,
            startMinute = -50,
            endMinute = 5000
        )
        assertEquals(MuteScheduleModels.DAYS_ALL, interval.daysMask)
        assertEquals(0, interval.startMinute)
        assertEquals(24 * 60 - 1, interval.endMinute)
    }

    @Test
    fun muteInterval_sameDayWindowBoundaries() {
        // Mon–Fri 09:00..17:00
        val interval = MuteInterval(
            daysMask = MuteScheduleModels.DAYS_WEEKDAYS,
            allDay = false,
            startMinute = 9 * 60,
            endMinute = 17 * 60
        )
        assertFalse(interval.isOvernight())
        assertFalse(interval.isEffectivelyAllDay())

        // Monday (0)
        assertFalse(interval.isActiveAt(0, 8 * 60 + 59))
        assertTrue(interval.isActiveAt(0, 9 * 60))
        assertTrue(interval.isActiveAt(0, 16 * 60 + 59))
        assertFalse(interval.isActiveAt(0, 17 * 60))

        // Saturday (5) — excluded
        assertFalse(interval.isActiveAt(5, 12 * 60))
    }

    @Test
    fun muteInterval_overnightWindowCrossesMidnightAndWeekBoundary() {
        // Sunday-only overnight: Sun 22:00 -> Mon 08:00
        val sundayNight = MuteInterval(
            daysMask = MuteScheduleModels.DAY_SUN,
            allDay = false,
            startMinute = 22 * 60,
            endMinute = 8 * 60
        )
        assertTrue(sundayNight.isOvernight())

        // Sunday evening (dayIdx = 6)
        assertFalse(sundayNight.isActiveAt(6, 21 * 60 + 59))
        assertTrue(sundayNight.isActiveAt(6, 22 * 60))
        assertTrue(sundayNight.isActiveAt(6, 23 * 60 + 59))

        // Monday morning (dayIdx = 0, prevDayIdx = 6)
        assertTrue(sundayNight.isActiveAt(0, 0))
        assertTrue(sundayNight.isActiveAt(0, 7 * 60 + 59))
        assertFalse(sundayNight.isActiveAt(0, 8 * 60))

        // Tuesday morning (dayIdx = 1) — not active
        assertFalse(sundayNight.isActiveAt(1, 2 * 60))
    }

    @Test
    fun muteInterval_allDayAndEqualStartEnd() {
        val explicitAllDay = MuteInterval(MuteScheduleModels.DAY_SAT, allDay = true, startMinute = 9 * 60, endMinute = 10 * 60)
        assertTrue(explicitAllDay.isEffectivelyAllDay())
        assertTrue(explicitAllDay.isActiveAt(5, 0))
        assertTrue(explicitAllDay.isActiveAt(5, 23 * 60 + 59))
        assertFalse(explicitAllDay.isActiveAt(6, 12 * 60))

        val equalTimes = MuteInterval(MuteScheduleModels.DAY_MON, allDay = false, startMinute = 10 * 60, endMinute = 10 * 60)
        assertTrue(equalTimes.isEffectivelyAllDay())
        assertFalse(equalTimes.isOvernight())
        assertTrue(equalTimes.isActiveAt(0, 3 * 60))
        assertFalse(equalTimes.isActiveAt(1, 3 * 60))
    }

    @Test
    fun getDayIndex_mapsMondayToZeroAndSundayToSix() {
        val tz = TimeZone.getTimeZone("UTC")
        // 2026-03-02 is Monday
        for (offset in 0..6) {
            val cal = Calendar.getInstance(tz).apply {
                clear()
                set(2026, Calendar.MARCH, 2 + offset, 12, 0, 0)
            }
            assertEquals(offset, MuteScheduleModels.getDayIndex(cal))
        }
    }

    @Test
    fun dialogSchedule_disabledOrEmptyOr247HasNoNextTransition() {
        val tz = TimeZone.getTimeZone("UTC")
        val now = utcMillis(2026, Calendar.MARCH, 2, 12, 0)

        val disabled = DialogSchedule(123L, 0L).apply {
            enabled = false
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_ALL, false, 22 * 60, 8 * 60))
        }
        assertFalse(disabled.isMutedAtMillis(now, tz))
        assertEquals(-1L, disabled.getNextTransitionTimeMillis(now, tz))

        val muted247 = DialogSchedule(123L, 0L).apply {
            enabled = true
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_ALL, allDay = true))
        }
        assertTrue(muted247.isMutedAtMillis(now, tz))
        assertEquals(-1L, muted247.getNextTransitionTimeMillis(now, tz))
    }

    @Test
    fun dialogSchedule_weekdaysAllDayTransitionsAtSaturdayMidnightAndMondayMidnight() {
        val tz = TimeZone.getTimeZone("UTC")
        val schedule = DialogSchedule(100L, 0L).apply {
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_WEEKDAYS, allDay = true))
        }

        // Wednesday 2026-03-04 15:00 UTC -> muted until Saturday 2026-03-07 00:00 UTC
        val wedAfternoon = utcMillis(2026, Calendar.MARCH, 4, 15, 0)
        assertTrue(schedule.isMutedAtMillis(wedAfternoon, tz))
        assertEquals(
            utcMillis(2026, Calendar.MARCH, 7, 0, 0),
            schedule.getNextTransitionTimeMillis(wedAfternoon, tz)
        )

        // Saturday 2026-03-07 10:00 UTC -> unmuted until Monday 2026-03-09 00:00 UTC
        val satMorning = utcMillis(2026, Calendar.MARCH, 7, 10, 0)
        assertFalse(schedule.isMutedAtMillis(satMorning, tz))
        assertEquals(
            utcMillis(2026, Calendar.MARCH, 9, 0, 0),
            schedule.getNextTransitionTimeMillis(satMorning, tz)
        )
    }

    @Test
    fun dialogSchedule_skipUntilRespectsManualUnmute() {
        val tz = TimeZone.getTimeZone("UTC")
        val schedule = DialogSchedule(555L, 0L).apply {
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_ALL, false, 22 * 60, 8 * 60))
        }

        val at2300 = utcMillis(2026, Calendar.MARCH, 2, 23, 0)
        val windowEnd = utcMillis(2026, Calendar.MARCH, 3, 8, 0)
        schedule.skipUntilMillis = windowEnd

        assertTrue(schedule.isMutedAtMillis(at2300, tz))
        assertFalse(schedule.isEffectivelyMutedNow(at2300, tz))

        // Next evening after skipUntil expired
        val nextEvening = utcMillis(2026, Calendar.MARCH, 3, 22, 30)
        assertTrue(schedule.isEffectivelyMutedNow(nextEvening, tz))
    }

    @Test
    fun dialogSchedule_dstSpringForwardTransitionUsesWallClockTime() {
        // America/New_York springs forward on Sunday 2026-03-08 (02:00 -> 03:00, 23-hour day)
        val ny = TimeZone.getTimeZone("America/New_York")
        val schedule = DialogSchedule(777L, 0L).apply {
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_ALL, false, 22 * 60, 8 * 60))
        }

        val sat2300Est = tzMillis(ny, 2026, Calendar.MARCH, 7, 23, 0)
        val sun0800Edt = tzMillis(ny, 2026, Calendar.MARCH, 8, 8, 0)

        assertTrue(schedule.isMutedAtMillis(sat2300Est, ny))
        val transition = schedule.getNextTransitionTimeMillis(sat2300Est, ny)
        assertEquals(sun0800Edt, transition)
        // Elapsed wall-clock duration is 8 hours (23:00 EST -> 08:00 EDT skips 02:00..03:00)
        assertEquals(8L * 60L * 60L * 1000L, transition - sat2300Est)
    }

    @Test
    fun dialogSchedule_dstFallBackTransitionUsesWallClockTime() {
        // America/New_York falls back on Sunday 2026-11-01 (02:00 -> 01:00, 25-hour day)
        val ny = TimeZone.getTimeZone("America/New_York")
        val schedule = DialogSchedule(777L, 0L).apply {
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_ALL, false, 22 * 60, 8 * 60))
        }

        val sat2300Edt = tzMillis(ny, 2026, Calendar.OCTOBER, 31, 23, 0)
        val sun0800Est = tzMillis(ny, 2026, Calendar.NOVEMBER, 1, 8, 0)

        assertTrue(schedule.isMutedAtMillis(sat2300Edt, ny))
        val transition = schedule.getNextTransitionTimeMillis(sat2300Edt, ny)
        assertEquals(sun0800Est, transition)
        // Elapsed wall-clock duration is 10 hours (23:00 EDT -> 08:00 EST includes extra DST hour)
        assertEquals(10L * 60L * 60L * 1000L, transition - sat2300Edt)
    }

    @Test
    fun formatMinute24h_normalizesBoundariesAndNegatives() {
        assertEquals("00:00", MuteScheduleModels.formatMinute24h(0))
        assertEquals("08:05", MuteScheduleModels.formatMinute24h(8 * 60 + 5))
        assertEquals("23:59", MuteScheduleModels.formatMinute24h(23 * 60 + 59))
        assertEquals("00:00", MuteScheduleModels.formatMinute24h(24 * 60))
        assertEquals("23:59", MuteScheduleModels.formatMinute24h(-1))
    }

    @Test
    fun jsonSerialization_roundTripAndInvalidEntries() {
        val original = DialogSchedule(dialogId = -1001234567890L, topicId = 42L).apply {
            enabled = true
            appliedMutedBySchedule = true
            appliedMuteUntil = 1770000000
            skipUntilMillis = 1770003600000L
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_WEEKDAYS, false, 22 * 60, 7 * 60 + 30))
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_WEEKENDS, true, 0, 0))
        }

        val serialized = MuteScheduleModels.serializeScheduleListJson(listOf(original))
        val parsedList = MuteScheduleModels.parseScheduleListJson(serialized)
        assertEquals(1, parsedList.size)

        val restored = parsedList[0]
        assertEquals(original.dialogId, restored.dialogId)
        assertEquals(original.topicId, restored.topicId)
        assertEquals(original.enabled, restored.enabled)
        assertEquals(original.appliedMutedBySchedule, restored.appliedMutedBySchedule)
        assertEquals(original.appliedMuteUntil, restored.appliedMuteUntil)
        assertEquals(original.skipUntilMillis, restored.skipUntilMillis)
        assertEquals(original.intervals, restored.intervals)

        // Invalid entries (null / missing dialogId) are safely skipped
        assertNull(DialogSchedule.fromJson(null))
        assertNull(DialogSchedule.fromJson(JSONObject("""{"dialogId":0,"topicId":1}""")))
        assertNull(MuteInterval.fromJson(null))

        val defaultInterval = MuteInterval.fromJson(JSONObject("{}"))
        assertNotNull(defaultInterval)
        assertEquals(MuteInterval(MuteScheduleModels.DAYS_ALL, false, 22 * 60, 8 * 60), defaultInterval)
    }

    @Test
    fun hasScheduleChanges_detectsEnabledAndIntervalDifferences() {
        val base = DialogSchedule(1L, 0L).apply {
            enabled = true
            intervals.add(MuteInterval(MuteScheduleModels.DAYS_WEEKDAYS, false, 22 * 60, 8 * 60))
        }
        assertTrue(MuteScheduleModels.hasScheduleChanges(null, base))
        assertFalse(MuteScheduleModels.hasScheduleChanges(base, base.copy()))

        val toggled = base.copy().apply { enabled = false }
        assertTrue(MuteScheduleModels.hasScheduleChanges(base, toggled))

        val changedInterval = base.copy().apply { intervals[0].endMinute = 9 * 60 }
        assertTrue(MuteScheduleModels.hasScheduleChanges(base, changedInterval))

        val addedInterval = base.copy().apply { intervals.add(MuteInterval(MuteScheduleModels.DAYS_WEEKENDS, true, 0, 0)) }
        assertTrue(MuteScheduleModels.hasScheduleChanges(base, addedInterval))
    }

    @Test
    fun createNextInterval_picksRemainingDaysOrDefaultWorkHours() {
        val weekdaysOnly = listOf(MuteInterval(MuteScheduleModels.DAYS_WEEKDAYS, false, 22 * 60, 8 * 60))
        assertEquals(
            MuteInterval(MuteScheduleModels.DAYS_WEEKENDS, true, 0, 0),
            MuteScheduleModels.createNextInterval(weekdaysOnly)
        )

        val allDaysCovered = listOf(
            MuteInterval(MuteScheduleModels.DAYS_WEEKDAYS, false, 22 * 60, 8 * 60),
            MuteInterval(MuteScheduleModels.DAYS_WEEKENDS, true, 0, 0)
        )
        assertEquals(
            MuteInterval(MuteScheduleModels.DAYS_ALL, false, 9 * 60, 18 * 60),
            MuteScheduleModels.createNextInterval(allDaysCovered)
        )
    }

    @Test
    fun cleanIntervalsForSave_dropsEmptyIntervalsAndCopiesRemaining() {
        val empty = MuteInterval(0, false, 10 * 60, 12 * 60)
        val valid = MuteInterval(MuteScheduleModels.DAY_MON, false, 22 * 60, 8 * 60)
        val cleaned = MuteScheduleModels.cleanIntervalsForSave(listOf(empty, valid))
        assertEquals(listOf(valid), cleaned)
        assertTrue(cleaned[0] !== valid)
    }
}
