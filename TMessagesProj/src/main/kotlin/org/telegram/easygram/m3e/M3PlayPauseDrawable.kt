/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.view.View
import org.telegram.easygram.settings.EasygramPreferences
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MusicBeatTracker
import org.telegram.ui.Components.PlayPauseDrawable

/**
 * Drop-in replacement for [PlayPauseDrawable]: with the Material 3 Expressive setting on it draws the
 * morphing [M3PlayPauseIcon] (optionally bumping in time with the music), otherwise the stock drawable.
 */
class M3PlayPauseDrawable(
    size: Int,
    private val reactToBeat: Boolean
) : PlayPauseDrawable(size) {

    private val icon = M3PlayPauseIcon()
    private val sizePx: Int = AndroidUtilities.dp(size.toFloat())
    private var parentView: View? = null
    private var drawableColor: Int = Color.WHITE
    private var drawableAlpha: Int = 255
    private var drawableColorFilter: ColorFilter? = null

    override fun setPause(pause: Boolean, animated: Boolean) {
        super.setPause(pause, animated)
        icon.setPause(pause, animated)
        parentView?.invalidate()
        invalidateSelf()
    }

    override fun setParent(parent: View?) {
        super.setParent(parent)
        parentView = parent
    }

    override fun setColor(color: Int) {
        super.setColor(color)
        drawableColor = color
    }

    override fun setAlpha(alpha: Int) {
        super.setAlpha(alpha)
        drawableAlpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        super.setColorFilter(colorFilter)
        drawableColorFilter = colorFilter
    }

    override fun draw(canvas: Canvas) {
        if (!EasygramPreferences.isMaterialExpressiveEnabled()) {
            super.draw(canvas)
            return
        }
        var animating = icon.update()
        var scale = 1f
        if (reactToBeat && icon.isPause()) {
            val tracker = MusicBeatTracker.getInstance()
            tracker.markInterest()
            scale += 0.12f * tracker.getPulse()
            animating = true
        }
        val b = bounds
        // ImageView tints arrive as a color filter (MULTIPLY on white), like the stock drawable
        icon.setColorFilter(drawableColorFilter)
        icon.drawIcon(
            canvas,
            b.centerX().toFloat(),
            b.centerY().toFloat(),
            sizePx * 0.5f * scale,
            if (drawableColorFilter != null) Color.WHITE else drawableColor,
            drawableAlpha
        )
        if (animating) {
            val cb = callback
            if (cb is View) {
                M3ExpressiveTrack.invalidateNextFrame(cb)
            } else {
                invalidateSelf()
            }
            val parent = parentView
            if (parent != null && parent !== cb) {
                M3ExpressiveTrack.invalidateNextFrame(parent)
            }
        }
    }
}
