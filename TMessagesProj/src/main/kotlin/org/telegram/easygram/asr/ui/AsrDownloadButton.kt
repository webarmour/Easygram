/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import org.telegram.easygram.asr.EasygramAsrModelManager
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.easygram.m3e.M3ExpressiveLoader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * The round M3E button on the right of [EasygramAsrModelCell]:
 * download / morphing loader / growing progress shape / bouncing check / delete.
 */
internal class AsrDownloadButton(context: Context) : View(context) {

    private var state = -1
    private var progress = 0f
    private var successStart = -1L
    private var bounceStart = -1L
    private var mixLast = 0L
    private var mix = 0f // 0 round button, 1 progress shape (eased when drawn)
    private var press = 0f // 0..1 pressed scale-down
    private var isTouchPressed = false

    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val glyph = Path()
    private val segment = Path()
    private val measure = PathMeasure()
    private val tmp = RectF()
    private val morph = M3ExpressiveLoader.Morph()
    private val trash: Drawable? = ContextCompat.getDrawable(context, R.drawable.msg_delete)?.mutate()
    private var lastTrashColor = 0
    private var hasTrashColor = false

    init {
        icon.style = Paint.Style.STROKE
        icon.strokeCap = Paint.Cap.ROUND
        icon.strokeJoin = Paint.Join.ROUND
        icon.strokeWidth = dp(2f).toFloat()
        background = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP)
    }

    fun setState(newState: Int, animated: Boolean) {
        val old = state
        state = newState
        if (!animated || old == -1) {
            successStart = -1L
            mix = if (isLoadingState(newState)) 1f else 0f
            morph.reset()
        } else if (old != newState) {
            if (isLoadingState(old) && newState == EasygramAsrModelManager.STATE_READY) {
                successStart = SystemClock.uptimeMillis()
                bounceStart = successStart
                try {
                    performHapticFeedback(
                        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP,
                        HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
                    )
                } catch (_: Exception) {
                }
            } else {
                bounceStart = SystemClock.uptimeMillis() // a small bounce on every change: start, cancel, delete
                if (old == EasygramAsrModelManager.STATE_NONE) {
                    morph.reset()
                }
            }
        }
        invalidate()
    }

    fun setProgress(progress: Float) {
        if (abs(this.progress - progress) > 0.0005f) {
            this.progress = progress
            invalidate()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            isTouchPressed = true
            invalidate()
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            isTouchPressed = false
            if (action == MotionEvent.ACTION_UP) {
                bounceStart = SystemClock.uptimeMillis()
            }
            invalidate()
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (mixLast == 0L) 16f else min(48L, now - mixLast).toFloat()
        mixLast = now
        var animating = false

        press += (if (isTouchPressed) 1f else -1f) * dt / PRESS_MS
        press = max(0f, min(1f, press))
        animating = animating || (press > 0f && press < 1f)

        val loading = isLoadingState(state)
        val mixTarget = if (loading || (successStart >= 0L && now - successStart < SUCCESS_MS)) 1f else 0f
        mix += sign(mixTarget - mix) * min(abs(mixTarget - mix), dt / MIX_MS)
        animating = animating || (mix != mixTarget)
        val mixE = CubicBezierInterpolator.EASE_BOTH.getInterpolation(mix)

        var bounce = 1f
        if (bounceStart >= 0L) {
            val t = (now - bounceStart) / if (successStart == bounceStart) 650f else 420f
            if (t >= 1f) {
                bounceStart = -1L
            } else {
                bounce = M3ExpressiveLoader.bounce(t, if (successStart == bounceStart) 0.28f else 0.14f)
                animating = true
            }
        }
        val scale = bounce * (1f - 0.1f * CubicBezierInterpolator.EASE_OUT.getInterpolation(press))

        val cx = width / 2f
        val cy = height / 2f
        val r = dp(19f).toFloat()
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton)
        val onAccent = Theme.getColor(Theme.key_featuredStickers_buttonText)
        canvas.save()
        canvas.scale(scale, scale, cx, cy)

        if (successStart >= 0L) {
            val t = (now - successStart).toFloat()
            if (t >= SUCCESS_MS + SUCCESS_FADE_MS) {
                successStart = -1L
                drawTrash(canvas, cx, cy, 1f, 1f)
            } else {
                val fade = max(0f, (t - SUCCESS_MS) / SUCCESS_FADE_MS)
                val fadeE = CubicBezierInterpolator.EASE_BOTH.getInterpolation(fade)
                // the progress shape has grown into a full accent circle; a check draws itself in it
                fill.color = Theme.multAlpha(accent, 1f - fadeE)
                canvas.drawCircle(cx, cy, r * (1f - 0.35f * fadeE), fill)
                val draw = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(min(1f, t / 380f))
                icon.color = Theme.multAlpha(onAccent, 1f - fadeE)
                drawCheck(canvas, cx, cy, dp(8f) * (1f - 0.35f * fadeE), draw)
                if (fade > 0f) {
                    drawTrash(canvas, cx, cy, fadeE, 0.6f + 0.4f * M3ExpressiveLoader.springIn(fade))
                }
                animating = true
            }
        } else if (state == EasygramAsrModelManager.STATE_UPDATE) {
            icon.color = accent
            val rIcon = dp(8f).toFloat()
            tmp.set(cx - rIcon, cy - rIcon, cx + rIcon, cy + rIcon)
            canvas.drawArc(tmp, 0f, 300f, false, icon)
            canvas.drawLine(cx + rIcon / 2f, cy - rIcon, cx + rIcon / 2f, cy - dp(3f), icon)
            canvas.drawLine(cx + rIcon / 2f, cy - dp(3f), cx - dp(1f), cy - dp(4f), icon)
        } else if (state == EasygramAsrModelManager.STATE_READY && mix <= 0f) {
            drawTrash(canvas, cx, cy, 1f, 1f)
        } else {
            val m3 = M3ExpressiveLoader.enabled()
            disc.color = Theme.multAlpha(accent, .16f)
            canvas.drawCircle(cx, cy, r, disc)
            val shown = if (state == EasygramAsrModelManager.STATE_QUEUED) 0f else progress
            if (state == EasygramAsrModelManager.STATE_QUEUED) {
                // waiting in the queue: the shape-morphing loader
                val s = mixE
                if (m3) {
                    morph.draw(canvas, cx, cy, r * 0.62f * s, Theme.multAlpha(accent, s))
                } else {
                    drawSpinner(canvas, cx, cy, r * 0.6f, accent, s)
                }
                animating = true
            } else if (mixE > 0f) {
                fill.color = accent
                if (m3) {
                    M3ExpressiveLoader.buildGrowingShape(shape, cx, cy, r, shown, mixE)
                    canvas.save()
                    canvas.scale(mixE, mixE, cx, cy)
                    canvas.drawPath(shape, fill)
                    canvas.restore()
                } else {
                    icon.color = accent
                    tmp.set(cx - r + dp(2f), cy - r + dp(2f), cx + r - dp(2f), cy + r - dp(2f))
                    canvas.drawArc(tmp, -90f, 360f * shown * mixE, false, icon)
                }
                // stop glyph while it downloads
                fill.color = Theme.multAlpha(if (m3) onAccent else accent, mixE)
                val stopScale = if (m3) M3ExpressiveLoader.growingStopScale(shown) else 1f
                M3ExpressiveLoader.drawStop(canvas, tmp, cx, cy, dp(5f) * mixE * stopScale, fill)
                animating = true
            }
            if (mixE < 1f && !loading) {
                // download arrow, sliding up into place as the shape leaves
                val a = 1f - mixE
                icon.color = Theme.multAlpha(accent, a)
                drawArrow(canvas, cx, cy + dp(6f) * mixE, dp(9f).toFloat())
            }
        }
        canvas.restore()
        if (animating) {
            invalidate()
        } else {
            mixLast = 0L
        }
    }

    private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        glyph.rewind()
        glyph.moveTo(cx, cy - s * 0.75f)
        glyph.lineTo(cx, cy + s * 0.25f)
        glyph.moveTo(cx - s * 0.45f, cy - s * 0.15f)
        glyph.lineTo(cx, cy + s * 0.3f)
        glyph.lineTo(cx + s * 0.45f, cy - s * 0.15f)
        glyph.moveTo(cx - s * 0.55f, cy + s * 0.75f)
        glyph.lineTo(cx + s * 0.55f, cy + s * 0.75f)
        canvas.drawPath(glyph, icon)
    }

    private fun drawCheck(canvas: Canvas, cx: Float, cy: Float, s: Float, drawn: Float) {
        glyph.rewind()
        glyph.moveTo(cx - s * 0.75f, cy + s * 0.02f)
        glyph.lineTo(cx - s * 0.2f, cy + s * 0.55f)
        glyph.lineTo(cx + s * 0.8f, cy - s * 0.5f)
        measure.setPath(glyph, false)
        segment.rewind()
        measure.getSegment(0f, measure.length * drawn, segment, true)
        val w = icon.strokeWidth
        icon.strokeWidth = dp(2.4f).toFloat()
        canvas.drawPath(segment, icon)
        icon.strokeWidth = w
    }

    private fun drawTrash(canvas: Canvas, cx: Float, cy: Float, alpha: Float, scale: Float) {
        val drawable = trash ?: return
        val w = drawable.intrinsicWidth
        val h = drawable.intrinsicHeight
        val color = Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon)
        if (!hasTrashColor || lastTrashColor != color) {
            lastTrashColor = color
            hasTrashColor = true
            drawable.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }
        drawable.alpha = (255 * alpha).toInt()
        canvas.save()
        canvas.scale(scale, scale, cx, cy)
        drawable.setBounds((cx - w / 2f).toInt(), (cy - h / 2f).toInt(), (cx + w / 2f).toInt(), (cy + h / 2f).toInt())
        drawable.draw(canvas)
        canvas.restore()
    }

    private fun drawSpinner(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Float) {
        val angle = (SystemClock.uptimeMillis() % 1100L) / 1100f * 360f
        icon.color = Theme.multAlpha(color, alpha)
        tmp.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(tmp, angle, 270f, false, icon)
    }

    companion object {
        private const val SUCCESS_MS = 1500L
        private const val SUCCESS_FADE_MS = 320L
        private const val MIX_MS = 340L
        private const val PRESS_MS = 140L

        internal fun isLoadingState(state: Int): Boolean =
            state == EasygramAsrModelManager.STATE_DOWNLOADING || state == EasygramAsrModelManager.STATE_QUEUED
    }
}
