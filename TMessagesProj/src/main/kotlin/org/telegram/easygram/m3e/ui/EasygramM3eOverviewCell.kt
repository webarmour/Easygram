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
import android.os.SystemClock
import android.text.TextPaint
import android.view.View
import org.telegram.easygram.m3e.M3ExpressiveTrack
import org.telegram.easygram.m3e.M3PlayPauseIcon
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * What the main M3E switch turns on, as live previews drawn with the same code as the app: the song in a chat
 * (morphing play / pause button + loudness wave), the full-screen player, the mini player and the video player.
 * The loaders and the download button follow in [EasygramLoaderPreviewCell].
 */
class EasygramM3eOverviewCell(context: Context) : View(context) {

    private val chatTrack = M3ExpressiveTrack()
    private val playerTrack = M3ExpressiveTrack()
    private val miniTrack = M3ExpressiveTrack()
    private val videoTrack = M3ExpressiveTrack()
    private val playPause = M3PlayPauseIcon()
    private val levels = FloatArray(64) { i ->
        val v = abs(sin(i * 0.33 + 2.3) * sin(i * 0.105 + 4.8)) * 0.8 + abs(sin(i * 0.95)) * 0.2
        min(1.0, 0.1 + v).toFloat()
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = AndroidUtilities.dp(13f).toFloat()
    }
    private val labels = arrayOf(
        LocaleController.getString(R.string.EasygramM3eOverviewChatMusic),
        LocaleController.getString(R.string.EasygramM3eOverviewPlayer),
        LocaleController.getString(R.string.EasygramM3eOverviewMiniPlayer),
        LocaleController.getString(R.string.EasygramM3eOverviewVideo)
    )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(AndroidUtilities.dp((ROW_DP * 4 + 12).toFloat()), MeasureSpec.EXACTLY)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton)
        val onAccent = Theme.getColor(Theme.key_featuredStickers_buttonText)
        val trackColor = Theme.multAlpha(accent, 0.28f)
        val now = SystemClock.uptimeMillis()
        val progress = (now % PLAY_CYCLE_MS) / PLAY_CYCLE_MS.toFloat()
        val playing = (now / PLAY_PAUSE_TOGGLE_MS) % 2L == 0L
        chatTrack.update(playing, levels)
        playerTrack.update(true, levels)
        miniTrack.update(true, null)
        videoTrack.update(true, null)
        playPause.setPause(playing, true)
        playPause.update()

        val pad = AndroidUtilities.dp(20f).toFloat()
        val gap = AndroidUtilities.dp(5f).toFloat()
        textPaint.color = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2)

        // 1. song in a chat: morphing play / pause button + loudness wave with a bar thumb
        var top = AndroidUtilities.dp(6f).toFloat()
        var cy = top + AndroidUtilities.dp(34f)
        val bx = pad + AndroidUtilities.dp(18f)
        val buttonRadius = AndroidUtilities.dp(18f).toFloat()
        paint.color = accent
        playPause.drawContainer(canvas, bx, cy, buttonRadius, 1f, paint)
        playPause.drawIcon(canvas, bx, cy, buttonRadius * 0.46f, onAccent, 255)
        var left = bx + AndroidUtilities.dp((18 + 14).toFloat())
        val right = width - pad
        canvas.drawText(labels[0], left, top + AndroidUtilities.dp(14f), textPaint)
        var x = left + (right - left) * progress
        chatTrack.drawLoudness(
            canvas, left, x - gap, left, right, cy,
            AndroidUtilities.dp(2.2f).toFloat(), AndroidUtilities.dp(6f).toFloat(), AndroidUtilities.dp(9f).toFloat(),
            levels, accent
        )
        chatTrack.drawLoudness(
            canvas, x + gap, right, left, right, cy,
            AndroidUtilities.dp(2.2f).toFloat(), AndroidUtilities.dp(6f).toFloat(), AndroidUtilities.dp(9f).toFloat(),
            levels, trackColor
        )
        M3ExpressiveTrack.drawThumb(canvas, x, cy, AndroidUtilities.dp(2f).toFloat(), AndroidUtilities.dp(9f).toFloat(), paint)

        // 2. full-screen player: the bigger loudness wave
        top += AndroidUtilities.dp(ROW_DP.toFloat())
        left = pad
        canvas.drawText(labels[1], left, top + AndroidUtilities.dp(14f), textPaint)
        cy = top + AndroidUtilities.dp(36f)
        x = left + (right - left) * progress
        playerTrack.drawLoudness(
            canvas, left, x - gap, left, right, cy,
            AndroidUtilities.dp(2.5f).toFloat(), AndroidUtilities.dp(8f).toFloat(), AndroidUtilities.dp(10f).toFloat(),
            levels, accent
        )
        playerTrack.drawLoudness(
            canvas, x + gap, right, left, right, cy,
            AndroidUtilities.dp(2.5f).toFloat(), AndroidUtilities.dp(8f).toFloat(), AndroidUtilities.dp(10f).toFloat(),
            levels, trackColor
        )
        M3ExpressiveTrack.drawThumb(canvas, x, cy, AndroidUtilities.dp(2f).toFloat(), AndroidUtilities.dp(11f).toFloat(), paint)

        // 3. mini player at the top of chats: a thin wave under the title
        top += AndroidUtilities.dp(ROW_DP.toFloat())
        canvas.drawText(labels[2], left, top + AndroidUtilities.dp(14f), textPaint)
        cy = top + AndroidUtilities.dp(36f)
        miniTrack.drawLine(canvas, x + gap, right, cy, AndroidUtilities.dp(2f).toFloat(), trackColor)
        miniTrack.drawWavy(
            canvas, left, x - gap, cy,
            AndroidUtilities.dp(2f).toFloat(), AndroidUtilities.dp(1.5f).toFloat(), AndroidUtilities.dp(18f).toFloat(),
            accent
        )
        M3ExpressiveTrack.drawThumb(canvas, x, cy, AndroidUtilities.dp(1.5f).toFloat(), AndroidUtilities.dp(4.5f).toFloat(), paint)

        // 4. video player: wavy played part, flat rest
        top += AndroidUtilities.dp(ROW_DP.toFloat())
        canvas.drawText(labels[3], left, top + AndroidUtilities.dp(14f), textPaint)
        cy = top + AndroidUtilities.dp(36f)
        videoTrack.drawLine(canvas, x + gap, right, cy, AndroidUtilities.dp(3f).toFloat(), trackColor)
        videoTrack.drawWavy(
            canvas, left, x - gap, cy,
            AndroidUtilities.dp(3f).toFloat(), AndroidUtilities.dp(2.5f).toFloat(), AndroidUtilities.dp(20f).toFloat(),
            accent
        )
        M3ExpressiveTrack.drawThumb(canvas, x, cy, AndroidUtilities.dp(2f).toFloat(), AndroidUtilities.dp(8f).toFloat(), paint)

        M3ExpressiveTrack.invalidateNextFrame(this)
    }

    companion object {
        private const val PLAY_CYCLE_MS = 8000L
        private const val PLAY_PAUSE_TOGGLE_MS = 2200L
        private const val ROW_DP = 58
    }
}
