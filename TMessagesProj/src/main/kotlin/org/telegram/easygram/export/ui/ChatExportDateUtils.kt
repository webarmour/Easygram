/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export.ui

import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToLong

internal object ChatExportDateUtils {
    const val MIN_CALENDAR_YEAR = 2013

    const val PRESET_NONE = -1
    const val PRESET_ALL_TIME = 0
    const val PRESET_7_DAYS = 1
    const val PRESET_30_DAYS = 2
    const val PRESET_THIS_MONTH = 3

    fun toDayKey(year: Int, month0Based: Int, dayOfMonth: Int): Int {
        return year * 10000 + (month0Based + 1) * 100 + dayOfMonth
    }

    fun dayKeyToCalendar(dayKey: Int, endOfDay: Boolean): Calendar {
        val year = dayKey / 10000
        val month0 = ((dayKey / 100) % 100) - 1
        val day = dayKey % 100
        return Calendar.getInstance().apply {
            clear()
            if (endOfDay) {
                set(year, month0, day, 23, 59, 59)
                set(Calendar.MILLISECOND, 999)
            } else {
                set(year, month0, day, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
        }
    }

    /**
     * Computes inclusive calendar day count between two midnight timestamps.
     * Uses roundToLong() to stay accurate across 23-hour spring DST transitions.
     */
    fun computeInclusiveDayCount(startMidnightMillis: Long, endMidnightMillis: Long): Long {
        return 1L + ((endMidnightMillis - startMidnightMillis) / 86_400_000.0).roundToLong().coerceAtLeast(0L)
    }

    fun formatSelectedPeriodLabel(startKey: Int, endKey: Int): String {
        if (startKey == 0 || endKey == 0) {
            return getString(R.string.ExportChatSelectedAllTime)
        }
        val locale = LocaleController.getInstance().currentLocale ?: Locale.getDefault()
        val fmt = SimpleDateFormat("d MMM yyyy", locale)
        val startDate = dayKeyToCalendar(startKey, endOfDay = false).time
        if (startKey == endKey) {
            return LocaleController.formatString(R.string.ExportChatSelectedSingleDay, fmt.format(startDate))
        }
        val endDate = dayKeyToCalendar(endKey, endOfDay = false).time
        val days = computeInclusiveDayCount(startDate.time, endDate.time)
        return LocaleController.formatString(
            R.string.ExportChatSelectedRange,
            fmt.format(startDate),
            fmt.format(endDate),
            days.toInt()
        )
    }
}
