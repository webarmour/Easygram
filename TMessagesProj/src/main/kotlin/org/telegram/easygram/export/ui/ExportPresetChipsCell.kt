/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export.ui

import android.content.Context
import android.graphics.Canvas
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalRecyclerView

class ExportPresetChipsCell(
    context: Context,
    private val resourcesProvider: Theme.ResourcesProvider?
) : HorizontalScrollView(context) {

    private val chipViews = ArrayList<TextView>(4)
    private var needDivider: Boolean = false
    private var onPresetSelected: Utilities.Callback<Int>? = null

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        setWillNotDraw(false)

        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        }
        addView(chipsRow, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT.toFloat()))

        val titles = intArrayOf(
            R.string.ExportChatAllTime,
            R.string.ExportChatLast7Days,
            R.string.ExportChatLast30Days,
            R.string.ExportChatThisMonth
        )
        titles.forEachIndexed { presetId, titleRes ->
            val chip = TextView(context).apply {
                gravity = Gravity.CENTER
                isSingleLine = true
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                typeface = AndroidUtilities.bold()
                setPadding(dp(14f), 0, dp(14f), 0)
                text = getString(titleRes)
                setOnClickListener { onPresetSelected?.run(presetId) }
            }
            chipViews.add(chip)
            val lp = LinearLayout.LayoutParams(LayoutHelper.WRAP_CONTENT, dp(34f))
            if (presetId > 0) lp.leftMargin = dp(8f)
            chipsRow.addView(chip, lp)
        }
    }

    fun bind(activePreset: Int, divider: Boolean, listener: Utilities.Callback<Int>?) {
        needDivider = divider
        onPresetSelected = listener

        val activeBg = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
        val activePressed = Theme.getColor(Theme.key_featuredStickers_addButtonPressed, resourcesProvider)
        val activeText = Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider)
        val grayText = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider)
        val inactiveBg = Theme.multAlpha(grayText, 0.14f)
        val inactivePressed = Theme.multAlpha(grayText, 0.24f)
        val inactiveText = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider)

        chipViews.forEachIndexed { i, chip ->
            val selected = (i == activePreset)
            chip.setTextColor(if (selected) activeText else inactiveText)
            chip.background = Theme.createSimpleSelectorRoundRectDrawable(
                dp(17f),
                if (selected) activeBg else inactiveBg,
                if (selected) activePressed else inactivePressed
            )
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(54f), MeasureSpec.EXACTLY)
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

    class Factory : UItem.UItemFactory<ExportPresetChipsCell>() {
        override fun createView(
            context: Context,
            listView: RecyclerListView,
            currentAccount: Int,
            classGuid: Int,
            resourcesProvider: Theme.ResourcesProvider?
        ): ExportPresetChipsCell = ExportPresetChipsCell(context, resourcesProvider)

        override fun bindView(
            view: View,
            item: UItem,
            divider: Boolean,
            adapter: UniversalAdapter,
            listView: UniversalRecyclerView
        ) {
            (view as ExportPresetChipsCell).bind(item.intValue, divider, item.intCallback)
        }

        override fun isClickable(): Boolean = false

        override fun equals(a: UItem, b: UItem): Boolean = a.id == b.id

        override fun contentsEquals(a: UItem, b: UItem): Boolean = a.intValue == b.intValue

        companion object {
            init {
                setup(Factory())
            }

            fun of(id: Int, activePreset: Int, onSelected: Utilities.Callback<Int>): UItem {
                return UItem.ofFactory(Factory::class.java).apply {
                    this.id = id
                    this.intValue = activePreset
                    this.intCallback = onSelected
                }
            }
        }
    }
}
