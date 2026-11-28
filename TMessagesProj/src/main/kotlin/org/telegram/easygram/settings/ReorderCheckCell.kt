/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.Switch

class ReorderCheckCell(context: Context) : FrameLayout(context) {

    private val textView: TextView
    private val switchView: Switch
    val moveImageView: ImageView
    private var needDivider = false

    init {
        setWillNotDraw(false)

        moveImageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.list_reorder)
            colorFilter = PorterDuffColorFilter(Theme.getColor(Theme.key_stickers_menu), PorterDuff.Mode.MULTIPLY)
            isFocusable = false
        }
        addView(
            moveImageView,
            LayoutHelper.createFrame(
                48,
                48f,
                (if (LocaleController.isRTL) Gravity.LEFT else Gravity.RIGHT) or Gravity.CENTER_VERTICAL,
                6f,
                0f,
                6f,
                0f
            )
        )

        switchView = Switch(context).apply {
            setColors(
                Theme.key_switchTrack,
                Theme.key_switchTrackChecked,
                Theme.key_windowBackgroundWhite,
                Theme.key_windowBackgroundWhite
            )
            isFocusable = false
        }
        addView(
            switchView,
            LayoutHelper.createFrame(
                37,
                20f,
                (if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL,
                22f,
                0f,
                22f,
                0f
            )
        )

        textView = TextView(context).apply {
            setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            setLines(1)
            maxLines = 1
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = (if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL
        }
        addView(
            textView,
            LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.MATCH_PARENT.toFloat(),
                (if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL,
                (if (LocaleController.isRTL) 60 else 72).toFloat(),
                0f,
                (if (LocaleController.isRTL) 72 else 60).toFloat(),
                0f
            )
        )
    }

    fun setItem(title: String, checked: Boolean, divider: Boolean) {
        textView.text = title
        switchView.setChecked(checked, false)
        needDivider = divider
        invalidate()
    }

    fun setChecked(checked: Boolean) {
        switchView.setChecked(checked, true)
    }

    fun setCheckEnabled(enabled: Boolean) {
        switchView.isEnabled = enabled
        switchView.alpha = if (enabled) 1f else 0.5f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(50f), MeasureSpec.EXACTLY)
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (needDivider) {
            canvas.drawLine(
                if (LocaleController.isRTL) 0f else AndroidUtilities.dp(72f).toFloat(),
                (height - 1).toFloat(),
                (width - if (LocaleController.isRTL) AndroidUtilities.dp(72f) else 0).toFloat(),
                (height - 1).toFloat(),
                Theme.dividerPaint
            )
        }
    }
}
