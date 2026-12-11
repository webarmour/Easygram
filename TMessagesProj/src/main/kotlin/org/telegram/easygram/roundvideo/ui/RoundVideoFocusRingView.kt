/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import org.telegram.messenger.AndroidUtilities
import kotlin.math.roundToInt

/**
 * Animated circular focus indicator shared by the Settings live preview and chat video-note
 * recording preview when tap-to-focus is triggered.
 */
class RoundVideoFocusRingView(context: Context) : View(context) {

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.BLACK
        strokeWidth = AndroidUtilities.dp(3.5f).toFloat()
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = AndroidUtilities.dp(2f).toFloat()
    }

    private val baseRadiusPx: Float = AndroidUtilities.dp(24f).toFloat()
    private var normX: Float = -1f
    private var normY: Float = -1f
    private var animProgress: Float = 1f
    private var animator: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun showAt(nx: Float, ny: Float) {
        normX = nx.coerceIn(0f, 1f)
        normY = ny.coerceIn(0f, 1f)
        animator?.cancel()
        animProgress = 0f
        invalidate()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ANIMATION_DURATION_MS
            addUpdateListener {
                animProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun clear() {
        animator?.cancel()
        animator = null
        normX = -1f
        normY = -1f
        animProgress = 1f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (normX < 0f || animProgress >= 1f || width <= 0 || height <= 0) return
        val cx = normX * width
        val cy = normY * height
        val scale = if (animProgress < 0.25f) {
            1.35f - (animProgress / 0.25f) * 0.35f
        } else {
            1f
        }
        val alphaFraction = when {
            animProgress < 0.2f -> animProgress / 0.2f
            animProgress > 0.7f -> (1f - animProgress) / 0.3f
            else -> 1f
        }.coerceIn(0f, 1f)
        val radius = baseRadiusPx * scale
        shadowPaint.alpha = (alphaFraction * 90f).roundToInt()
        ringPaint.alpha = (alphaFraction * 240f).roundToInt()
        canvas.drawCircle(cx, cy, radius, shadowPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    companion object {
        private const val ANIMATION_DURATION_MS = 900L
    }
}
