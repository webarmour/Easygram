/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Material 3 Expressive play/pause: the play triangle splits into two halves that morph into two rounded
 * pause bars (and back) with a springy overshoot, and the container morphs between a circle (paused) and a
 * rounded square (playing). [getMorph] goes `0 = play .. 1 = pause`.
 */
class M3PlayPauseIcon {

    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val path = Path()
    private val containerPath = Path()
    private val spring = SpringState()
    private var lastFrame: Long = 0L

    private val px = FloatArray(4)
    private val py = FloatArray(4)
    private val pr = FloatArray(4)

    fun setColorFilter(filter: ColorFilter?) {
        if (iconPaint.colorFilter !== filter) {
            iconPaint.colorFilter = filter
        }
    }

    fun setPause(pause: Boolean, animated: Boolean) {
        spring.setPause(pause, animated)
    }

    fun isPause(): Boolean = spring.target == 1f

    /** Steps the spring; returns true while animating. */
    fun update(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastFrame == 0L) 0.016f else min(0.032f, (now - lastFrame) / 1000f)
        lastFrame = now
        val animating = spring.step(dt)
        if (!animating) {
            lastFrame = 0L
        }
        return animating
    }

    val morph: Float
        get() = spring.morph

    /**
     * Container: a circle while paused that softly swells into a gentle squircle (superellipse) while playing.
     * During the toggle it squashes and springs back like jelly, driven by the spring's velocity.
     */
    fun drawContainer(canvas: Canvas, cx: Float, cy: Float, radius: Float, scale: Float, paint: Paint) {
        canvas.drawPath(buildContainerPath(cx, cy, radius, scale), paint)
    }

    /** The current container outline (reused instance; valid until the next call). */
    fun buildContainerPath(cx: Float, cy: Float, radius: Float, scale: Float): Path {
        val m = max(0f, min(1f, spring.morph))
        val n = 2f + 0.75f * m // 2 = circle, ~2.75 = soft squircle
        val vn = max(-1f, min(1f, spring.velocity / 9f))
        val rx = radius * scale * (1f + 0.045f * vn)
        val ry = radius * scale * (1f - 0.045f * vn)
        val e = (2f / n).toDouble()
        containerPath.rewind()
        val steps = 72
        for (i in 0 until steps) {
            val t = Math.PI * 2.0 * i / steps
            val c = cos(t)
            val sn = sin(t)
            val x = cx + rx * (Math.signum(c) * abs(c).pow(e)).toFloat()
            val y = cy + ry * (Math.signum(sn) * abs(sn).pow(e)).toFloat()
            if (i == 0) containerPath.moveTo(x, y) else containerPath.lineTo(x, y)
        }
        containerPath.close()
        return containerPath
    }

    /** Icon fitting a box of half-size [size]. */
    fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int, alpha: Int) {
        val m = spring.morph // may overshoot slightly, which gives the springy look
        iconPaint.color = color
        iconPaint.alpha = alpha

        // play: a single soft triangle (two halves fused along the middle, inner corners kept sharp)
        val hh = size * 0.80f               // half height
        val tw = hh * 2f * 0.88f            // width
        val pl = cx - tw * 0.40f
        val prx = cx + tw * 0.60f           // optical centring
        val pm = (pl + prx) / 2f
        val midHalf = hh * (prx - pm) / (prx - pl)
        val outer = size * 0.20f            // rounding of the triangle's corners

        // pause: two rounded bars
        val barW = size * 0.40f
        val barGap = size * 0.30f
        val bh = size * 0.74f
        val barR = barW * 0.42f
        val l1 = cx - barGap / 2f - barW
        val r1 = cx - barGap / 2f
        val l2 = cx + barGap / 2f
        val r2 = cx + barGap / 2f + barW

        val inner = max(0f, lerp(0f, barR, m))
        val outerR = max(0f, lerp(outer, barR, m))
        val tipHalf = lerp(size * 0.06f, bh, m)

        path.rewind()
        // left half of the triangle <-> left bar
        set(0, lerp(pl, l1, m), lerp(cy - hh, cy - bh, m), outerR)
        set(1, lerp(pm, r1, m), lerp(cy - midHalf, cy - bh, m), inner)
        set(2, lerp(pm, r1, m), lerp(cy + midHalf, cy + bh, m), inner)
        set(3, lerp(pl, l1, m), lerp(cy + hh, cy + bh, m), outerR)
        addRounded()
        // right half (tip) <-> right bar
        set(0, lerp(pm, l2, m), lerp(cy - midHalf, cy - bh, m), inner)
        set(1, lerp(prx, r2, m), cy - tipHalf, outerR)
        set(2, lerp(prx, r2, m), cy + tipHalf, outerR)
        set(3, lerp(pm, l2, m), lerp(cy + midHalf, cy + bh, m), inner)
        addRounded()
        canvas.drawPath(path, iconPaint)
    }

    private fun set(i: Int, x: Float, y: Float, r: Float) {
        px[i] = x
        py[i] = y
        pr[i] = r
    }

    /** Adds the quad ([px], [py]) to [path] with per-corner rounding radii [pr]. */
    private fun addRounded() {
        val n = 4
        for (i in 0..n) {
            val v = i % n
            val prev = (v + n - 1) % n
            val next = (v + 1) % n
            val vx = px[v]
            val vy = py[v]
            val dpx = px[prev] - vx
            val dpy = py[prev] - vy
            val dnx = px[next] - vx
            val dny = py[next] - vy
            val lp = hypot(dpx.toDouble(), dpy.toDouble()).toFloat()
            val ln = hypot(dnx.toDouble(), dny.toDouble()).toFloat()
            val r = pr[v]
            val tp = if (lp > 0f) min(0.5f, r / lp) else 0f
            val tn = if (ln > 0f) min(0.5f, r / ln) else 0f
            val ax = vx + dpx * tp
            val ay = vy + dpy * tp
            val bx = vx + dnx * tn
            val by = vy + dny * tn
            if (i == 0) {
                path.moveTo(bx, by)
            } else {
                path.lineTo(ax, ay)
                path.quadTo(vx, vy, bx, by)
            }
        }
        path.close()
    }

    /** Pure spring physics for play/pause morph (zero allocations, JVM-testable). */
    internal class SpringState {
        var morph: Float = 0f
        var velocity: Float = 0f
        var target: Float = 0f

        fun setPause(pause: Boolean, animated: Boolean) {
            target = if (pause) 1f else 0f
            if (!animated) {
                morph = target
                velocity = 0f
            }
        }

        fun step(dt: Float): Boolean {
            if (abs(target - morph) < 0.001f && abs(velocity) < 0.01f) {
                morph = target
                velocity = 0f
                return false
            }
            // two half-steps for stability
            val h = dt / 2f
            repeat(2) {
                val force = STIFFNESS * (target - morph) - DAMPING * velocity
                velocity += force * h
                morph += velocity * h
            }
            return true
        }
    }

    companion object {
        private const val STIFFNESS = 420f // spring constant
        private const val DAMPING = 24f    // a bit under critical -> small overshoot

        private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    }
}
