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
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import org.telegram.easygram.m3e.M3ExpressiveTrack
import org.telegram.easygram.settings.EasygramPreferences
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Both M3E mini player waves side by side: the simple wave and the detailed one (loudness line for music,
 * mirrored loudness for voice messages). The one in use is highlighted; tapping a card selects it.
 */
class EasygramMiniWavePreviewCell(
    context: Context,
    private val voice: Boolean
) : View(context) {

    fun interface Listener {
        fun onSelected(detailed: Boolean)
    }

    private val plainTrack = M3ExpressiveTrack()
    private val detailedTrack = M3ExpressiveTrack().apply {
        setCalm(voice)
    }
    private val levels = FloatArray(64) { i ->
        val v = abs(sin(i * 0.31 + 0.4) * sin(i * 0.097 + 1.7)) * 0.8 + abs(sin(i * 1.1)) * 0.2
        min(1.0, 0.1 + v).toFloat()
    }
    private val rect = RectF()
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = AndroidUtilities.dp(2f).toFloat()
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = AndroidUtilities.dp(13f).toFloat()
        textAlign = Paint.Align.CENTER
    }
    private val plainLabel: String = LocaleController.getString(R.string.EasygramM3eMiniPlain)
    private val detailedLabel: String = LocaleController.getString(R.string.EasygramM3eMiniDetailed)
    private var listener: Listener? = null

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(104f), MeasureSpec.EXACTLY)
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            return true
        }
        if (event.action == MotionEvent.ACTION_UP) {
            val detailed = event.x > width / 2f
            if (detailed != EasygramPreferences.isMiniPlayerDetailedWaveEnabled(voice) && listener != null) {
                listener?.onSelected(detailed)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton)
        val trackColor = Theme.multAlpha(accent, 0.28f)
        val detailedSelected = EasygramPreferences.isMiniPlayerDetailedWaveEnabled(voice)
        val progress = (SystemClock.uptimeMillis() % PLAY_CYCLE_MS) / PLAY_CYCLE_MS.toFloat()
        plainTrack.update(true, null)
        detailedTrack.update(true, levels)

        val pad = AndroidUtilities.dp(16f).toFloat()
        val between = AndroidUtilities.dp(12f).toFloat()
        val cardW = (width - pad * 2f - between) / 2f
        val top = AndroidUtilities.dp(8f).toFloat()
        val cardH = AndroidUtilities.dp(64f).toFloat()
        val gap = AndroidUtilities.dp(5f).toFloat()
        val radius14 = AndroidUtilities.dp(14f).toFloat()
        val radius13 = AndroidUtilities.dp(13f).toFloat()
        val inset1 = AndroidUtilities.dp(1f).toFloat()
        val innerPad = AndroidUtilities.dp(14f).toFloat()

        for (i in 0 until 2) {
            val detailed = i == 1
            val selected = detailed == detailedSelected
            val l = pad + i * (cardW + between)
            rect.set(l, top, l + cardW, top + cardH)
            paint.color = Theme.getColor(Theme.key_windowBackgroundGray)
            canvas.drawRoundRect(rect, radius14, radius14, paint)
            if (selected) {
                borderPaint.color = accent
                rect.inset(inset1, inset1)
                canvas.drawRoundRect(rect, radius13, radius13, borderPaint)
            }

            val left = l + innerPad
            val right = l + cardW - innerPad
            val cy = top + cardH / 2f
            val x = left + (right - left) * progress
            if (detailed && voice) {
                // voice: mirrored loudness envelope, as in the mini player and the chat bubble
                if (detailedTrack.buildMirroredLoudness(
                        path, left, right, left, right, cy,
                        AndroidUtilities.dp(10f).toFloat(), AndroidUtilities.dp(7f).toFloat(), levels, false
                    )
                ) {
                    val stroke = AndroidUtilities.dp(2f).toFloat()
                    for (k in 0 until 2) {
                        canvas.save()
                        if (k == 0) {
                            canvas.clipRect(left - stroke, 0f, x - gap, height.toFloat())
                        } else {
                            canvas.clipRect(x + gap, 0f, right + stroke, height.toFloat())
                        }
                        paint.color = if (k == 0) accent else trackColor
                        canvas.drawPath(path, paint)
                        AndroidUtilities.rectTmp.set(left - stroke / 2f, cy - stroke / 2f, right + stroke / 2f, cy + stroke / 2f)
                        canvas.drawRoundRect(AndroidUtilities.rectTmp, stroke / 2f, stroke / 2f, paint)
                        canvas.restore()
                    }
                }
            } else if (detailed) {
                detailedTrack.drawLoudness(
                    canvas, left, x - gap, left, right, cy,
                    AndroidUtilities.dp(2f).toFloat(), AndroidUtilities.dp(8f).toFloat(), AndroidUtilities.dp(10f).toFloat(),
                    levels, accent
                )
                detailedTrack.drawLoudness(
                    canvas, x + gap, right, left, right, cy,
                    AndroidUtilities.dp(2f).toFloat(), AndroidUtilities.dp(8f).toFloat(), AndroidUtilities.dp(10f).toFloat(),
                    levels, trackColor
                )
            } else {
                plainTrack.drawLine(canvas, x + gap, right, cy, AndroidUtilities.dp(2f).toFloat(), trackColor)
                plainTrack.drawWavy(
                    canvas, left, x - gap, cy,
                    AndroidUtilities.dp(2f).toFloat(), AndroidUtilities.dp(3f).toFloat(), AndroidUtilities.dp(20f).toFloat(),
                    accent
                )
            }
            paint.color = accent
            M3ExpressiveTrack.drawThumb(canvas, x, cy, AndroidUtilities.dp(1.5f).toFloat(), AndroidUtilities.dp(7f).toFloat(), paint)

            textPaint.color = if (selected) accent else Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2)
            textPaint.isFakeBoldText = selected
            canvas.drawText(
                if (detailed) detailedLabel else plainLabel,
                l + cardW / 2f,
                top + cardH + AndroidUtilities.dp(22f),
                textPaint
            )
        }
        M3ExpressiveTrack.invalidateNextFrame(this)
    }

    companion object {
        private const val PLAY_CYCLE_MS = 7000L
    }
}
