/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class ChatExportDateUtilsTest {

    @Test
    fun toDayKey_encodesYyyyMmDd() {
        assertEquals(20240229, ChatExportDateUtils.toDayKey(2024, Calendar.FEBRUARY, 29))
        assertEquals(20261231, ChatExportDateUtils.toDayKey(2026, Calendar.DECEMBER, 31))
        assertEquals(20130101, ChatExportDateUtils.toDayKey(2013, Calendar.JANUARY, 1))
    }

    @Test
    fun dayKeyToCalendar_preservesExactStartAndEndOfDayWithoutRollover() {
        val start = ChatExportDateUtils.dayKeyToCalendar(20240229, endOfDay = false)
        assertEquals(2024, start.get(Calendar.YEAR))
        assertEquals(Calendar.FEBRUARY, start.get(Calendar.MONTH))
        assertEquals(29, start.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, start.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, start.get(Calendar.MINUTE))
        assertEquals(0, start.get(Calendar.SECOND))
        assertEquals(0, start.get(Calendar.MILLISECOND))

        val end = ChatExportDateUtils.dayKeyToCalendar(20240229, endOfDay = true)
        assertEquals(2024, end.get(Calendar.YEAR))
        assertEquals(Calendar.FEBRUARY, end.get(Calendar.MONTH))
        assertEquals(29, end.get(Calendar.DAY_OF_MONTH))
        assertEquals(23, end.get(Calendar.HOUR_OF_DAY))
        assertEquals(59, end.get(Calendar.MINUTE))
        assertEquals(59, end.get(Calendar.SECOND))
        assertEquals(999, end.get(Calendar.MILLISECOND))
    }

    @Test
    fun computeInclusiveDayCount_handlesNormalSpringAndFallDstTransitions() {
        val base = 1_700_000_000_000L
        val normalDay = 86_400_000L
        val springDstDay = 23 * 3_600_000L // 23 hours
        val fallDstDay = 25 * 3_600_000L   // 25 hours

        assertEquals(1L, ChatExportDateUtils.computeInclusiveDayCount(base, base))
        assertEquals(2L, ChatExportDateUtils.computeInclusiveDayCount(base, base + normalDay))
        assertEquals(2L, ChatExportDateUtils.computeInclusiveDayCount(base, base + springDstDay))
        assertEquals(2L, ChatExportDateUtils.computeInclusiveDayCount(base, base + fallDstDay))
        assertEquals(1L, ChatExportDateUtils.computeInclusiveDayCount(base + normalDay, base))
    }
}
