/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export.ui

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalRecyclerView
import java.text.DateFormatSymbols
import java.util.Locale

class ExportCalendarRangeCell(
    context: Context,
    private val resourcesProvider: Theme.ResourcesProvider?
) : LinearLayout(context) {

    private val prevButton: ImageView
    private val nextButton: ImageView
    private val monthTitleView: TextView
    private val gridView: ExportCalendarMonthGridView
    private val summaryTextView: TextView
    private val resetTextView: TextView
    private var listener: ExportCalendarListener? = null

    init {
        orientation = VERTICAL
        setPadding(dp(8f), dp(6f), dp(8f), dp(10f))

        // Top bar: <   Month Year ▾   >
        val headerBar = FrameLayout(context)

        prevButton = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.ic_ab_back)
            setOnClickListener { listener?.onPrevMonth() }
        }
        headerBar.addView(prevButton, LayoutHelper.createFrame(40, 40f, Gravity.LEFT or Gravity.CENTER_VERTICAL, 4f, 0f, 0f, 0f))

        nextButton = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.ic_ab_back)
            rotation = 180f
            setOnClickListener { listener?.onNextMonth() }
        }
        headerBar.addView(nextButton, LayoutHelper.createFrame(40, 40f, Gravity.RIGHT or Gravity.CENTER_VERTICAL, 0f, 0f, 4f, 0f))

        monthTitleView = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            typeface = AndroidUtilities.bold()
            setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
            setOnClickListener { listener?.onMonthTitleClick() }
        }
        headerBar.addView(monthTitleView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER))
        addView(headerBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44))

        // Calendar month grid
        gridView = ExportCalendarMonthGridView(context, resourcesProvider).apply {
            onDayClickListener = { dayKey -> listener?.onDayClick(dayKey) }
        }
        addView(gridView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4f, 2f, 4f, 4f))

        // Selection summary footer
        val footer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(4f))
        }

        summaryTextView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            typeface = AndroidUtilities.bold()
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        footer.addView(summaryTextView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))

        resetTextView = TextView(context).apply {
            text = getString(R.string.ExportChatResetRange)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            typeface = AndroidUtilities.bold()
            setPadding(dp(10f), dp(4f), dp(4f), dp(4f))
            setOnClickListener { listener?.onResetClick() }
        }
        footer.addView(resetTextView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
        addView(footer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
    }

    private fun bind(state: ExportCalendarState, listener: ExportCalendarListener?) {
        this.listener = listener

        val textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider)
        val accentColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider)
        val selector = Theme.getColor(Theme.key_listSelector, resourcesProvider)

        val locale = LocaleController.getInstance().currentLocale ?: Locale.getDefault()
        val rawMonths = DateFormatSymbols(locale).months
        var monthName = rawMonths.getOrNull(state.month) ?: ""
        if (monthName.isNotEmpty()) {
            monthName = monthName.substring(0, 1).uppercase(locale) + monthName.substring(1)
        }
        monthTitleView.text = "$monthName ${state.year} ▾"
        monthTitleView.setTextColor(textColor)
        monthTitleView.background = Theme.createSimpleSelectorRoundRectDrawable(dp(16f), Color.TRANSPARENT, selector)

        val canPrev = state.year > ChatExportDateUtils.MIN_CALENDAR_YEAR || state.month > 0
        prevButton.setColorFilter(if (canPrev) textColor else Theme.multAlpha(textColor, 0.25f))
        prevButton.isEnabled = canPrev
        prevButton.background = Theme.createSelectorDrawable(selector, Theme.RIPPLE_MASK_CIRCLE_20DP)

        val canNext = state.year < state.todayYear || (state.year == state.todayYear && state.month < state.todayMonth)
        nextButton.setColorFilter(if (canNext) textColor else Theme.multAlpha(textColor, 0.25f))
        nextButton.isEnabled = canNext
        nextButton.background = Theme.createSelectorDrawable(selector, Theme.RIPPLE_MASK_CIRCLE_20DP)

        summaryTextView.text = state.summaryLabel
        summaryTextView.setTextColor(
            if (state.startKey != 0) accentColor else Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider)
        )

        resetTextView.setTextColor(accentColor)
        resetTextView.visibility = if (state.startKey != 0) VISIBLE else GONE

        gridView.setState(state)
    }

    class Factory : UItem.UItemFactory<ExportCalendarRangeCell>() {
        override fun createView(
            context: Context,
            listView: RecyclerListView,
            currentAccount: Int,
            classGuid: Int,
            resourcesProvider: Theme.ResourcesProvider?
        ): ExportCalendarRangeCell = ExportCalendarRangeCell(context, resourcesProvider)

        override fun bindView(
            view: View,
            item: UItem,
            divider: Boolean,
            adapter: UniversalAdapter,
            listView: UniversalRecyclerView
        ) {
            val state = item.`object` as? ExportCalendarState ?: return
            val listener = item.object2 as? ExportCalendarListener
            (view as ExportCalendarRangeCell).bind(state, listener)
        }

        override fun isClickable(): Boolean = false

        override fun equals(a: UItem, b: UItem): Boolean = a.id == b.id

        override fun contentsEquals(a: UItem, b: UItem): Boolean = a.`object` == b.`object`

        companion object {
            init {
                setup(Factory())
            }

            internal fun of(id: Int, state: ExportCalendarState, listener: ExportCalendarListener): UItem {
                return UItem.ofFactory(Factory::class.java).apply {
                    this.id = id
                    this.`object` = state
                    this.object2 = listener
                }
            }
        }
    }
}
