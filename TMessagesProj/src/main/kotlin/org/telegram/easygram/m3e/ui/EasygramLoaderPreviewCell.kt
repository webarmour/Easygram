/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.core.graphics.ColorUtils
import org.telegram.easygram.m3e.M3ExpressiveLoader
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import kotlin.math.min
import kotlin.math.pow

/** Live preview of the Material 3 Expressive loaders, shown under the M3E switch in "Other settings". */
class EasygramLoaderPreviewCell(context: Context) : View(context) {

    private val bigMorph = M3ExpressiveLoader.Morph()
    private val buttonMorph = M3ExpressiveLoader.Morph()
    private val path = Path()
    private val rect = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = AndroidUtilities.dp(13f).toFloat()
        textAlign = Paint.Align.CENTER
    }
    private val captions = arrayOf(
        LocaleController.getString(R.string.EasygramLoaderPreviewLoading),
        LocaleController.getString(R.string.EasygramLoaderPreviewButton),
        LocaleController.getString(R.string.EasygramLoaderPreviewDownload)
    )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(108f), MeasureSpec.EXACTLY)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton)
        val onAccent = Theme.getColor(Theme.key_featuredStickers_buttonText)
        val column = width / 3f
        val cy = AndroidUtilities.dp(44f).toFloat()

        // 1. indeterminate spinner (RadialProgressView, dialogs, screens)
        bigMorph.draw(canvas, column * 0.5f, cy, AndroidUtilities.dp(20f).toFloat(), accent)

        // 2. spinner inside a button (CircularProgressDrawable)
        val bx = column * 1.5f
        val halfBtnW = AndroidUtilities.dp(44f).toFloat()
        val halfBtnH = AndroidUtilities.dp(20f).toFloat()
        rect.set(bx - halfBtnW, cy - halfBtnH, bx + halfBtnW, cy + halfBtnH)
        fillPaint.color = accent
        canvas.drawRoundRect(rect, halfBtnH, halfBtnH, fillPaint)
        buttonMorph.draw(canvas, bx, cy, AndroidUtilities.dp(10f).toFloat(), onAccent)

        // 3. download button in chats (RadialProgress2): growing shape, stop square, bounce when done
        drawDownloadButton(canvas, column * 2.5f, cy, accent, onAccent)

        textPaint.color = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2)
        val maxWidth = column - AndroidUtilities.dp(8f)
        val textY = AndroidUtilities.dp(94f).toFloat()
        for (i in captions.indices) {
            val text = TextUtils.ellipsize(captions[i], textPaint, maxWidth, TextUtils.TruncateAt.END)
            canvas.drawText(text, 0, text.length, column * (i + 0.5f), textY, textPaint)
        }

        postInvalidateOnAnimation()
    }

    private fun drawDownloadButton(canvas: Canvas, cx: Float, cy: Float, accent: Int, onAccent: Int) {
        val outer = AndroidUtilities.dp(22f).toFloat()
        val t = SystemClock.uptimeMillis() % DOWNLOAD_CYCLE_MS
        var progress = min(1f, t / DOWNLOAD_FILL_MS.toFloat())
        progress = (1.0 - (1.0 - progress).pow(2.0)).toFloat() // ease out, like a download slowing down near the end

        // same success bounce as the chat button once the download is complete
        val sinceDone = t - DOWNLOAD_FILL_MS
        val bounce = if (sinceDone in 0 until BOUNCE_MS) {
            M3ExpressiveLoader.bounce(sinceDone / BOUNCE_MS.toFloat(), 0.25f)
        } else {
            1f
        }
        canvas.save()
        canvas.scale(bounce, bounce, cx, cy)
        fillPaint.color = ColorUtils.setAlphaComponent(accent, 0x38)
        canvas.drawCircle(cx, cy, outer, fillPaint)
        fillPaint.color = accent
        M3ExpressiveLoader.drawGrowingShape(canvas, path, cx, cy, outer, progress, fillPaint)
        fillPaint.color = onAccent
        M3ExpressiveLoader.drawStop(
            canvas,
            rect,
            cx,
            cy,
            AndroidUtilities.dp(5f) * M3ExpressiveLoader.growingStopScale(progress),
            fillPaint
        )
        canvas.restore()
    }

    companion object {
        private const val DOWNLOAD_CYCLE_MS = 3600L
        private const val DOWNLOAD_FILL_MS = 2800L
        private const val BOUNCE_MS = 600L
    }
}
