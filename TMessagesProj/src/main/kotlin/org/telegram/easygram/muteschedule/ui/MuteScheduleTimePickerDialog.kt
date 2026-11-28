/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.muteschedule.ui

import android.content.Context
import android.graphics.Canvas
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.NumberPicker
import org.telegram.ui.Components.Text
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import java.util.Locale

object MuteScheduleTimePickerDialog {

    fun show(
        context: Context?,
        title: String,
        initialMinute: Int,
        resourcesProvider: Theme.ResourcesProvider?,
        onPicked: (Int) -> Unit
    ) {
        if (context == null) return
        val colors = AlertsCreator.ScheduleDatePickerColors(resourcesProvider)
        val builder = BottomSheet.Builder(context, false, resourcesProvider)
        builder.setApplyBottomPadding(false)

        val initHour = Utilities.clamp(initialMinute / 60, 23, 0)
        val initMin = Utilities.clamp(initialMinute % 60, 59, 0)

        val hourPicker = object : NumberPicker(context, resourcesProvider) {
            override fun getContentDescription(value: Int): CharSequence =
                LocaleController.formatPluralString("Hours", value)
        }.apply {
            minValue = 0
            maxValue = 23
            wrapSelectorWheel = true
            setAllItemsCount(24)
            setItemCount(5)
            setTextColor(colors.textColor)
            gravity = Gravity.RIGHT
            setTextOffset(-dp(12f))
            value = initHour
            setFormatter { value ->
                if (LocaleController.is24HourFormat) {
                    String.format(Locale.US, "%02d", value)
                } else {
                    val h = value % 12
                    String.format(Locale.US, "%02d", if (h == 0) 12 else h)
                }
            }
        }

        val minutePicker = object : NumberPicker(context, resourcesProvider) {
            override fun getContentDescription(value: Int): CharSequence =
                LocaleController.formatPluralString("Minutes", value)
        }.apply {
            minValue = 0
            maxValue = 59
            wrapSelectorWheel = true
            setAllItemsCount(60)
            setItemCount(5)
            setTextColor(colors.textColor)
            gravity = Gravity.LEFT
            setTextOffset(dp(12f))
            value = initMin
            setFormatter { value -> String.format(Locale.US, "%02d", value) }
        }

        val pickerRow = object : LinearLayout(context) {
            private val separatorText = Text(":", 18f)
            private var isAM = false
            private var ampmText: Text? = null

            override fun dispatchDraw(canvas: Canvas) {
                separatorText.draw(canvas, (width - separatorText.currentWidth) / 2f, height / 2f, colors.textColor, 1f)
                if (!LocaleController.is24HourFormat) {
                    val am = hourPicker.value < 12
                    if (isAM != am || ampmText == null) {
                        isAM = am
                        ampmText = Text(if (am) "AM" else "PM", 18f)
                    }
                    ampmText?.draw(canvas, width / 2f + dp(48f), height / 2f + dp(1f), colors.textColor, 1f)
                }
                super.dispatchDraw(canvas)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 1f
            addView(hourPicker, LayoutHelper.createLinear(0, 54 * 5, 0.5f))
            addView(minutePicker, LayoutHelper.createLinear(0, 54 * 5, 0.5f))
        }
        hourPicker.setOnValueChangedListener { _, _, _ -> pickerRow.invalidate() }

        val container = object : LinearLayout(context) {
            private var ignoreLayout = false

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                ignoreLayout = true
                val count = if (AndroidUtilities.displaySize.x > AndroidUtilities.displaySize.y) 3 else 5
                hourPicker.setItemCount(count)
                minutePicker.setItemCount(count)
                hourPicker.layoutParams.height = dp(NumberPicker.DEFAULT_SIZE_PER_COUNT.toFloat()) * count
                minutePicker.layoutParams.height = dp(NumberPicker.DEFAULT_SIZE_PER_COUNT.toFloat()) * count
                ignoreLayout = false
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }

            override fun requestLayout() {
                if (ignoreLayout) return
                super.requestLayout()
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
        }

        val titleLayout = FrameLayout(context)
        val titleView = TextView(context).apply {
            text = title
            setTextColor(colors.textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            typeface = AndroidUtilities.bold()
        }
        titleLayout.addView(
            titleView,
            LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.LEFT or Gravity.TOP, 0f, 12f, 0f, 0f)
        )
        container.addView(
            titleLayout,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT or Gravity.TOP, 22, 0, 0, 4)
        )
        container.addView(
            pickerRow,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 1f, 0, 0, 12, 0, 12)
        )

        var sheet: BottomSheet? = null
        val button = ButtonWithCounterView(context, resourcesProvider).setRound().apply {
            setText(getString(R.string.Select), false)
            setOnClickListener {
                val picked = hourPicker.value * 60 + minutePicker.value
                sheet?.dismiss()
                onPicked(picked)
            }
        }
        container.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 16, 12, 16, 12))

        builder.setCustomView(container)
        sheet = builder.show().apply {
            setBackgroundColor(colors.backgroundColor)
            fixNavigationBar(colors.backgroundColor)
        }
    }
}
