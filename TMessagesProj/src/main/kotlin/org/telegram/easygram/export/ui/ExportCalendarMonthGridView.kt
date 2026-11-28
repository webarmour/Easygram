/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ceil

internal interface ExportCalendarListener {
    fun onPrevMonth()
    fun onNextMonth()
    fun onMonthTitleClick()
    fun onDayClick(dayKey: Int)
    fun onResetClick()
}

internal data class ExportCalendarState(
    val year: Int,
    val month: Int,
    val todayKey: Int,
    val todayYear: Int,
    val todayMonth: Int,
    val startKey: Int,
    val endKey: Int,
    val summaryLabel: String
)

internal class ExportCalendarMonthGridView(
    context: Context,
    private val resourcesProvider: Theme.ResourcesProvider?
) : View(context) {

    private val weekdayPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(11.5f).toFloat()
        textAlign = Paint.Align.CENTER
        typeface = AndroidUtilities.bold()
    }
    private val dayPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(15f).toFloat()
        textAlign = Paint.Align.CENTER
    }
    private val daySelectedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(15f).toFloat()
        textAlign = Paint.Align.CENTER
        typeface = AndroidUtilities.bold()
    }
    private val rangeStripPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectedCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val todayRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f).toFloat()
    }
    private val stripRect = RectF()
    private val weekdays = arrayOf(
        getString(R.string.CalendarWeekNameShortMonday),
        getString(R.string.CalendarWeekNameShortTuesday),
        getString(R.string.CalendarWeekNameShortWednesday),
        getString(R.string.CalendarWeekNameShortThursday),
        getString(R.string.CalendarWeekNameShortFriday),
        getString(R.string.CalendarWeekNameShortSaturday),
        getString(R.string.CalendarWeekNameShortSunday)
    )

    private var state: ExportCalendarState? = null
    private var daysInMonth: Int = 31
    private var firstDayOffset: Int = 0 // 0 = Monday .. 6 = Sunday
    private var rowCount: Int = 6
    private var downDayKey: Int = 0
    private var downX: Float = 0f
    private var downY: Float = 0f

    var onDayClickListener: ((Int) -> Unit)? = null

    fun setState(newState: ExportCalendarState) {
        state = newState
        val cal = Calendar.getInstance().apply {
            clear()
            set(newState.year, newState.month, 1)
        }
        daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        firstDayOffset = if (dow == Calendar.SUNDAY) 6 else (dow - Calendar.MONDAY)
        val newRowCount = ceil((firstDayOffset + daysInMonth) / 7.0).toInt()
        if (newRowCount != rowCount) {
            rowCount = newRowCount
            requestLayout()
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = dp(28f) + rowCount * dp(42f) + dp(4f)
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val st = state ?: return
        if (width == 0) return

        val textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider)
        val grayColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider)
        val accentColor = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
        val accentText = Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider)

        weekdayPaint.color = grayColor
        daySelectedPaint.color = accentText
        selectedCirclePaint.color = accentColor
        rangeStripPaint.color = ColorUtils.setAlphaComponent(accentColor, (255 * 0.18f).toInt())
        todayRingPaint.color = accentColor

        val colW = width / 7f
        val headerH = dp(28f).toFloat()
        val rowH = dp(42f).toFloat()
        val circleR = dp(17f).toFloat()

        // Draw weekday headers
        val headerBaseline = headerH / 2f - (weekdayPaint.ascent() + weekdayPaint.descent()) / 2f
        for (c in 0 until 7) {
            canvas.drawText(weekdays[c], colW * c + colW / 2f, headerBaseline, weekdayPaint)
        }

        // Pass 1: draw continuous range strips per row
        if (st.startKey != 0 && st.endKey != 0 && st.startKey != st.endKey) {
            for (r in 0 until rowCount) {
                var rowFirstCol = -1
                var rowLastCol = -1
                var rowStartsRange = false
                var rowEndsRange = false

                for (c in 0 until 7) {
                    val dayNum = r * 7 + c - firstDayOffset + 1
                    if (dayNum < 1 || dayNum > daysInMonth) continue
                    val key = ChatExportDateUtils.toDayKey(st.year, st.month, dayNum)
                    if (key in st.startKey..st.endKey) {
                        if (rowFirstCol == -1) {
                            rowFirstCol = c
                            rowStartsRange = (key == st.startKey)
                        }
                        rowLastCol = c
                        rowEndsRange = (key == st.endKey)
                    }
                }

                if (rowFirstCol != -1) {
                    val cy = headerH + r * rowH + rowH / 2f
                    val left = if (rowStartsRange) {
                        colW * rowFirstCol + colW / 2f
                    } else {
                        colW * rowFirstCol + dp(4f)
                    }
                    val right = if (rowEndsRange) {
                        colW * rowLastCol + colW / 2f
                    } else {
                        colW * (rowLastCol + 1) - dp(4f)
                    }
                    if (right > left) {
                        stripRect.set(left, cy - circleR, right, cy + circleR)
                        canvas.drawRoundRect(stripRect, circleR, circleR, rangeStripPaint)
                    }
                }
            }
        }

        // Pass 2: draw day circles and numbers
        val textOffsetY = -(dayPaint.ascent() + dayPaint.descent()) / 2f
        for (dayNum in 1..daysInMonth) {
            val idx = firstDayOffset + dayNum - 1
            val r = idx / 7
            val c = idx % 7
            val cx = colW * c + colW / 2f
            val cy = headerH + r * rowH + rowH / 2f

            val key = ChatExportDateUtils.toDayKey(st.year, st.month, dayNum)
            val isFuture = key > st.todayKey
            val isToday = key == st.todayKey
            val isEndpoint = st.startKey != 0 && (key == st.startKey || key == st.endKey)

            if (isEndpoint) {
                canvas.drawCircle(cx, cy, circleR, selectedCirclePaint)
                canvas.drawText(dayNum.toString(), cx, cy + textOffsetY, daySelectedPaint)
            } else {
                if (isToday) {
                    canvas.drawCircle(cx, cy, circleR - dp(1f), todayRingPaint)
                }
                dayPaint.color = if (isFuture) Theme.multAlpha(textColor, 0.28f) else textColor
                canvas.drawText(dayNum.toString(), cx, cy + textOffsetY, dayPaint)
            }
        }
    }

    private fun hitTestDayKey(x: Float, y: Float): Int {
        val st = state ?: return 0
        if (width == 0) return 0
        val headerH = dp(28f).toFloat()
        val rowH = dp(42f).toFloat()
        if (y < headerH) return 0
        val r = ((y - headerH) / rowH).toInt()
        val c = (x / (width / 7f)).toInt()
        if (r !in 0 until rowCount || c !in 0 until 7) return 0
        val dayNum = r * 7 + c - firstDayOffset + 1
        if (dayNum !in 1..daysInMonth) return 0
        val key = ChatExportDateUtils.toDayKey(st.year, st.month, dayNum)
        return if (key <= st.todayKey) key else 0
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downDayKey = hitTestDayKey(downX, downY)
                return downDayKey != 0
            }
            MotionEvent.ACTION_UP -> {
                if (downDayKey != 0) {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    if (dx < dp(20f) && dy < dp(20f)) {
                        val upKey = hitTestDayKey(event.x, event.y)
                        if (upKey == downDayKey) {
                            try {
                                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            } catch (_: Exception) {
                            }
                            onDayClickListener?.invoke(upKey)
                        }
                    }
                    downDayKey = 0
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                downDayKey = 0
            }
        }
        return super.onTouchEvent(event)
    }
}
