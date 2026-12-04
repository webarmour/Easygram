/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.TextPaint
import androidx.core.content.ContextCompat
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.R
import kotlin.math.ceil

/**
 * "easygram" wordmark drawn as text, sized like the Telegram logo vector (same height and baseline,
 * matching x-height) so it sits in the ActionBar / DialogStoriesCell title exactly where the logo did.
 * Pure white, tinted by a ColorFilter just like `R.drawable.telegram_logo_2`.
 */
class EasygramLogoDrawable(logoHeight: Int) : Drawable() {

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = AndroidUtilities.bold()
        // The logo's lowercase letters are ~57% of its height tall; Roboto's x-height is ~0.53 of the text size.
        textSize = logoHeight * 1.08f
    }

    private val heightPx: Int = logoHeight
    private val baseline: Float = logoHeight * 0.787f
    private val widthPx: Int = ceil(paint.measureText(TEXT).toDouble()).toInt()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val y = b.top + (b.height() - heightPx) / 2f + baseline
        val x = b.left + (b.width() - widthPx) / 2f
        canvas.drawText(TEXT, x, y, paint)
    }

    override fun getIntrinsicWidth(): Int = widthPx

    override fun getIntrinsicHeight(): Int = heightPx

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        const val TEXT = "easygram"

        @JvmStatic
        fun create(context: Context): EasygramLogoDrawable {
            val refHeight = ContextCompat.getDrawable(context, R.drawable.telegram_logo_2)?.intrinsicHeight
                ?.takeIf { it > 0 }
                ?: AndroidUtilities.dp(20.4f)
            return EasygramLogoDrawable(refHeight)
        }
    }
}
