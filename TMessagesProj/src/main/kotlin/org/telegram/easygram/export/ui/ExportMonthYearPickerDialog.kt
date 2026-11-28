/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export.ui

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.NumberPicker
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import java.text.DateFormatSymbols
import java.util.Locale

internal object ExportMonthYearPickerDialog {

    fun show(
        context: Context,
        resourcesProvider: Theme.ResourcesProvider?,
        displayedYear: Int,
        displayedMonth: Int,
        todayYear: Int,
        todayMonth: Int,
        onSelected: (year: Int, month: Int) -> Unit
    ) {
        val builder = BottomSheet.Builder(context, false, resourcesProvider)
        builder.setApplyBottomPadding(false)

        val textColor = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider)
        val bgColor = Theme.getColor(Theme.key_dialogBackground, resourcesProvider)

        val locale = LocaleController.getInstance().currentLocale ?: Locale.getDefault()
        val rawMonths = DateFormatSymbols(locale).months
        val months = Array(12) { i ->
            val m = rawMonths.getOrNull(i) ?: ""
            if (m.isNotEmpty()) m.substring(0, 1).uppercase(locale) + m.substring(1) else ""
        }

        val monthPicker = NumberPicker(context, resourcesProvider).apply {
            minValue = 0
            maxValue = 11
            value = displayedMonth.coerceIn(0, 11)
            wrapSelectorWheel = true
            setFormatter { value -> months.getOrNull(value) ?: "" }
        }

        val maxYear = todayYear.coerceAtLeast(ChatExportDateUtils.MIN_CALENDAR_YEAR)
        val yearPicker = NumberPicker(context, resourcesProvider).apply {
            minValue = ChatExportDateUtils.MIN_CALENDAR_YEAR
            maxValue = maxYear
            value = displayedYear.coerceIn(ChatExportDateUtils.MIN_CALENDAR_YEAR, maxYear)
            wrapSelectorWheel = false
            setFormatter { it.toString() }
        }

        val pickerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(monthPicker, LayoutHelper.createLinear(0, 180, 1.3f, 16, 0, 8, 0))
            addView(yearPicker, LayoutHelper.createLinear(0, 180, 1f, 8, 0, 16, 0))
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val titleView = TextView(context).apply {
            text = getString(R.string.ExportChatSelectMonthYear)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            typeface = AndroidUtilities.bold()
        }
        container.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 16f, 22f, 8f))
        container.addView(pickerRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 4f, 0f, 8f))

        var sheet: BottomSheet? = null
        val selectBtn = ButtonWithCounterView(context, resourcesProvider).setRound().apply {
            setText(getString(R.string.Select), false)
            setOnClickListener {
                val pickedYear = yearPicker.value
                var pickedMonth = monthPicker.value
                if (pickedYear == todayYear && pickedMonth > todayMonth) {
                    pickedMonth = todayMonth
                }
                sheet?.dismiss()
                onSelected(pickedYear, pickedMonth)
            }
        }
        container.addView(selectBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 8f, 16f, 16f))

        builder.setCustomView(container)
        sheet = builder.show().apply {
            setBackgroundColor(bgColor)
            fixNavigationBar(bgColor)
        }
    }
}
