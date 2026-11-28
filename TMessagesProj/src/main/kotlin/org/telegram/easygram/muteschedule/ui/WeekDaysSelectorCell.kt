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
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.easygram.muteschedule.MuteInterval
import org.telegram.easygram.muteschedule.MuteScheduleModels
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalRecyclerView

class WeekDaysSelectorCell(
    context: Context,
    private val resourcesProvider: Theme.ResourcesProvider?
) : LinearLayout(context) {

    private val dayViews = ArrayList<TextView>(7)
    private var daysMask: Int = 0
    private var needDivider: Boolean = false
    private var onMaskChanged: Utilities.Callback<Int>? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        setWillNotDraw(false)

        for (dayIdx in 0 until 7) {
            val tv = TextView(context).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                typeface = AndroidUtilities.bold()
                isSingleLine = true
                text = MuteScheduleModels.getShortDayName(dayIdx)
                setOnClickListener {
                    daysMask = daysMask xor (1 shl dayIdx)
                    updateButtons()
                    onMaskChanged?.run(daysMask)
                }
            }
            dayViews.add(tv)
            val lp = LayoutParams(0, dp(36f), 1f).apply {
                leftMargin = dp(3f)
                rightMargin = dp(3f)
            }
            addView(tv, lp)
        }
    }

    fun bind(mask: Int, divider: Boolean, listener: Utilities.Callback<Int>?) {
        daysMask = mask
        needDivider = divider
        onMaskChanged = listener
        updateButtons()
        invalidate()
    }

    private fun updateButtons() {
        val activeBg = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
        val activePressed = Theme.getColor(Theme.key_featuredStickers_addButtonPressed, resourcesProvider)
        val activeText = Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider)
        val grayText = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider)
        val inactiveBg = Theme.multAlpha(grayText, 0.14f)
        val inactivePressed = Theme.multAlpha(grayText, 0.24f)
        val inactiveText = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider)

        for (i in 0 until 7) {
            val selected = (daysMask and (1 shl i)) != 0
            val tv = dayViews[i]
            tv.text = MuteScheduleModels.getShortDayName(i)
            tv.setTextColor(if (selected) activeText else inactiveText)
            tv.background = Theme.createSimpleSelectorRoundRectDrawable(
                dp(18f),
                if (selected) activeBg else inactiveBg,
                if (selected) activePressed else inactivePressed
            )
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(56f), MeasureSpec.EXACTLY)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (needDivider) {
            canvas.drawLine(
                if (LocaleController.isRTL) 0f else dp(20f).toFloat(),
                (measuredHeight - 1).toFloat(),
                (measuredWidth - if (LocaleController.isRTL) dp(20f) else 0).toFloat(),
                (measuredHeight - 1).toFloat(),
                Theme.dividerPaint
            )
        }
    }

    class Factory : UItem.UItemFactory<WeekDaysSelectorCell>() {
        override fun createView(
            context: Context,
            listView: RecyclerListView,
            currentAccount: Int,
            classGuid: Int,
            resourcesProvider: Theme.ResourcesProvider?
        ): WeekDaysSelectorCell = WeekDaysSelectorCell(context, resourcesProvider)

        override fun bindView(
            view: View,
            item: UItem,
            divider: Boolean,
            adapter: UniversalAdapter,
            listView: UniversalRecyclerView
        ) {
            (view as WeekDaysSelectorCell).bind(item.intValue, divider, item.intCallback)
        }

        override fun isClickable(): Boolean = false

        override fun equals(a: UItem, b: UItem): Boolean = a.id == b.id

        // Compare owning MuteInterval identity too so removing an earlier interval rebinds the callback
        override fun contentsEquals(a: UItem, b: UItem): Boolean =
            a.intValue == b.intValue && a.`object` === b.`object`

        companion object {
            init {
                setup(Factory())
            }

            fun of(id: Int, ownerInterval: MuteInterval, daysMask: Int, onChanged: Utilities.Callback<Int>): UItem {
                return UItem.ofFactory(Factory::class.java).apply {
                    this.id = id
                    this.`object` = ownerInterval
                    this.intValue = daysMask
                    this.intCallback = onChanged
                }
            }
        }
    }
}
