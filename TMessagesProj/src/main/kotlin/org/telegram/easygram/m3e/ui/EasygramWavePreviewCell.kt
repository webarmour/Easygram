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
 * Live preview of an M3E voice message (mirrored loudness wave, as in the chat bubble). Dimmed while the M3E
 * look of voice messages is turned off.
 */
class EasygramWavePreviewCell(context: Context) : View(context) {

    private val voiceTrack = M3ExpressiveTrack().apply {
        setCalm(true)
    }
    private val voiceLevels = demoLevels(48, 0.9f)
    private val path = Path()
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = AndroidUtilities.dp(13f).toFloat()
    }
    private val voiceLabel: String = LocaleController.getString(R.string.EasygramM3eVoicePreview)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(72f), MeasureSpec.EXACTLY)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton)
        val onAccent = Theme.getColor(Theme.key_featuredStickers_buttonText)
        val trackColor = Theme.multAlpha(accent, 0.3f)
        val progress = (SystemClock.uptimeMillis() % PLAY_CYCLE_MS) / PLAY_CYCLE_MS.toFloat()
        voiceTrack.update(true, voiceLevels)

        val buttonX = AndroidUtilities.dp((16 + 20).toFloat()).toFloat()
        val left = AndroidUtilities.dp((16 + 40 + 14).toFloat()).toFloat()
        val right = (width - AndroidUtilities.dp(20f)).toFloat()
        val x = left + (right - left) * progress
        textPaint.color = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2)

        // voice message: mirrored loudness envelope, played part in the accent colour
        val voiceOn = EasygramPreferences.isM3eVoiceEnabled()
        val cy = AndroidUtilities.dp(38f).toFloat()
        val saved = if (voiceOn) -1 else canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), 90)
        drawPlayButton(canvas, buttonX, cy, accent, onAccent)
        canvas.drawText(voiceLabel, left, cy - AndroidUtilities.dp(16f), textPaint)
        val waveCy = cy + AndroidUtilities.dp(4f)
        if (voiceTrack.buildMirroredLoudness(
                path, left, right, left, right, waveCy,
                AndroidUtilities.dp(9f).toFloat(), AndroidUtilities.dp(7f).toFloat(), voiceLevels, false
            )
        ) {
            val stroke = AndroidUtilities.dp(2f).toFloat()
            for (i in 0 until 2) {
                canvas.save()
                if (i == 0) {
                    canvas.clipRect(left - stroke, 0f, x, height.toFloat())
                } else {
                    canvas.clipRect(x, 0f, right + stroke, height.toFloat())
                }
                paint.color = if (i == 0) accent else trackColor
                canvas.drawPath(path, paint)
                rect.set(left - stroke / 2f, waveCy - stroke / 2f, right + stroke / 2f, waveCy + stroke / 2f)
                canvas.drawRoundRect(rect, stroke / 2f, stroke / 2f, paint)
                canvas.restore()
            }
        }
        if (saved != -1) canvas.restoreToCount(saved)

        M3ExpressiveTrack.invalidateNextFrame(this)
    }

    private fun drawPlayButton(canvas: Canvas, cx: Float, cy: Float, accent: Int, onAccent: Int) {
        paint.color = accent
        canvas.drawCircle(cx, cy, AndroidUtilities.dp(20f).toFloat(), paint)
        paint.color = onAccent
        val s = AndroidUtilities.dp(7f).toFloat()
        path.rewind()
        path.moveTo(cx - s * 0.6f, cy - s)
        path.lineTo(cx + s, cy)
        path.lineTo(cx - s * 0.6f, cy + s)
        path.close()
        canvas.drawPath(path, paint)
    }

    companion object {
        private const val PLAY_CYCLE_MS = 7000L

        /** Smooth, speech / music-like loudness envelope, the same for every run. */
        private fun demoLevels(n: Int, seed: Float): FloatArray = FloatArray(n) { i ->
            val v = abs(sin(i * 0.37 + seed) * sin(i * 0.113 + seed * 2.1)) * 0.75 +
                abs(sin(i * 0.9 + seed * 0.5)) * 0.25
            min(1.0, 0.12 + v).toFloat()
        }
    }
}
