/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import org.telegram.easygram.settings.EasygramPreferences
import org.telegram.messenger.AndroidUtilities
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Material 3 Expressive loaders, drawn in place of the stock Telegram ones when the M3E setting is on:
 * - [Morph]: the shape-morphing LoadingIndicator, used for indeterminate spinners;
 * - [drawWavyArc]: the wavy circular progress indicator, used for determinate progress arcs.
 */
object M3ExpressiveLoader {

    @JvmStatic
    fun enabled(): Boolean = EasygramPreferences.isMaterialExpressiveEnabled()

    // ---------------------------------------------------------------- shape-morphing indicator

    internal const val SAMPLES = 96

    /** Shape sequence of the M3 LoadingIndicator: soft burst, 9-sided cookie, pentagon, pill, sunny, 4-sided cookie, oval. */
    internal val SHAPES: Array<FloatArray> = arrayOf(
        polar(10, 0.16f, 0.75f, 0f),   // soft burst
        polar(9, 0.10f, 1.4f, 0f),     // 9-sided cookie
        polar(5, 0.16f, 0.6f, 0f),     // rounded pentagon
        superEllipse(0.6f, 3f),        // pill
        polar(8, 0.09f, 0.8f, 0f),     // sunny
        polar(4, 0.14f, 1.3f, 0f),     // 4-sided cookie
        superEllipse(0.82f, 2f)        // oval
    )

    private const val MORPH_MS = 650L
    private const val ROTATION_MS = 4666L

    /** r(θ) = 1 - a·((1 - cos(nθ)) / 2)^p: p < 1 gives rounded corners with flat-ish sides, p > 1 scallops. */
    internal fun polar(n: Int, a: Float, p: Float, offset: Float): FloatArray {
        val r = FloatArray(SAMPLES)
        for (i in 0 until SAMPLES) {
            val theta = 2.0 * Math.PI * i / SAMPLES + offset
            val g = (1.0 - cos(n * theta)) / 2.0
            r[i] = (1.0 - a * g.pow(p.toDouble())).toFloat()
        }
        return normalize(r)
    }

    /** |x|^p + |y / b|^p = 1, tilted by 45° like the M3 pill and oval. */
    internal fun superEllipse(b: Float, p: Float): FloatArray {
        val r = FloatArray(SAMPLES)
        val pDouble = p.toDouble()
        for (i in 0 until SAMPLES) {
            val theta = 2.0 * Math.PI * i / SAMPLES - Math.PI / 4.0
            val c = abs(cos(theta))
            val s = abs(sin(theta)) / b
            r[i] = (c.pow(pDouble) + s.pow(pDouble)).pow(-1.0 / pDouble).toFloat()
        }
        return normalize(r)
    }

    private fun normalize(r: FloatArray): FloatArray {
        var maxVal = 0f
        for (i in r.indices) {
            if (r[i] > maxVal) maxVal = r[i]
        }
        for (i in r.indices) {
            r[i] /= maxVal
        }
        return r
    }

    /** Spring-like easing with a small overshoot, close to the M3 expressive spatial spring. */
    private fun spring(t: Float): Float {
        if (t >= 1f) return 1f
        val damping = exp(-6.5 * t)
        return (1.0 - damping * cos(t * Math.PI * 1.15)).toFloat()
    }

    /** One running shape-morphing indicator. Keeps its own clock so every spinner starts from the first shape. */
    class Morph {
        private val path = Path()
        private val xs = FloatArray(SAMPLES)
        private val ys = FloatArray(SAMPLES)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private var start: Long = -1L

        fun reset() {
            start = -1L
        }

        /**
         * Draws the indicator inscribed in a circle of [radius] around ([cx], [cy]).
         * The caller keeps invalidating, as it did for the stock spinner.
         */
        fun draw(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
            val now = SystemClock.uptimeMillis()
            if (start < 0L) start = now
            val elapsed = now - start
            val step = elapsed / MORPH_MS
            val t = spring((elapsed % MORPH_MS) / MORPH_MS.toFloat())
            val from = SHAPES[(step % SHAPES.size).toInt()]
            val to = SHAPES[((step + 1L) % SHAPES.size).toInt()]
            // Constant spin plus an extra quarter turn per morph, as in the M3 LoadingIndicator.
            val rotation = Math.toRadians(
                360.0 * (elapsed % ROTATION_MS) / ROTATION_MS + 90.0 * ((step % 4L) + t)
            )

            for (i in 0 until SAMPLES) {
                val r = radius * max(0.4f, from[i] + (to[i] - from[i]) * t)
                val theta = 2.0 * Math.PI * i / SAMPLES + rotation
                xs[i] = cx + (r * cos(theta)).toFloat()
                ys[i] = cy + (r * sin(theta)).toFloat()
            }
            path.rewind()
            path.moveTo((xs[SAMPLES - 1] + xs[0]) / 2f, (ys[SAMPLES - 1] + ys[0]) / 2f)
            for (i in 0 until SAMPLES) {
                val j = (i + 1) % SAMPLES
                path.quadTo(xs[i], ys[i], (xs[i] + xs[j]) / 2f, (ys[i] + ys[j]) / 2f)
            }
            path.close()
            fill.color = color
            canvas.drawPath(path, fill)
        }
    }

    // ---------------------------------------------------------------- wavy circular progress

    private const val WAVE_PERIOD_MS = 1600L

    /** Wave amplitude matching the stroke of a stock arc; smaller circles get a smaller wave. */
    @JvmStatic
    fun amplitudeFor(radius: Float, strokeWidth: Float): Float {
        val a = max(AndroidUtilities.dp(0.8f).toFloat(), min(AndroidUtilities.dp(1.4f).toFloat(), strokeWidth * 0.45f))
        return a * min(1f, radius / AndroidUtilities.dp(14f))
    }

    /**
     * Drop-in for `canvas.drawArc(oval, startAngle, sweepAngle, false, paint)` with a stroke paint:
     * the arc becomes a travelling wave around the same circle; its ends flatten out so caps stay clean.
     */
    @JvmStatic
    fun drawWavyArc(
        canvas: Canvas,
        path: Path,
        oval: RectF,
        startAngle: Float,
        sweepAngle: Float,
        paint: Paint
    ) {
        val radius = min(oval.width(), oval.height()) / 2f
        val amplitude = amplitudeFor(radius, paint.strokeWidth)
        val sweep = abs(sweepAngle)
        if (sweep < 2f || amplitude <= 0f || radius <= 0f) {
            canvas.drawArc(oval, startAngle, sweepAngle, false, paint)
            return
        }
        val cx = oval.centerX()
        val cy = oval.centerY()
        val waves = max(5, ((2.0 * Math.PI * radius).toFloat() / AndroidUtilities.dp(10f)).roundToInt())
        val taper = 180f / waves // half a wavelength, in degrees
        val phase = 2.0 * Math.PI * (SystemClock.uptimeMillis() % WAVE_PERIOD_MS) / WAVE_PERIOD_MS
        val steps = max(8, ceil((sweep / 2.5f).toDouble()).toInt())
        val sign = Math.signum(sweepAngle)

        path.rewind()
        for (i in 0..steps) {
            val along = sweep * i / steps
            val angle = Math.toRadians((startAngle + sign * along).toDouble())
            val k = min(1f, min(along, sweep - along) / taper)
            val r = radius + amplitude * k * sin(waves * angle - phase)
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }

    /**
     * M3 wavy circular progress: the wavy active arc plus a flat track for the rest of the circle, separated
     * from it by small gaps on both sides. The track uses the same paint at [trackAlpha] of its alpha.
     */
    @JvmStatic
    fun drawWavyProgress(
        canvas: Canvas,
        path: Path,
        oval: RectF,
        startAngle: Float,
        sweepAngle: Float,
        paint: Paint,
        trackAlpha: Float
    ) {
        drawWavyArc(canvas, path, oval, startAngle, sweepAngle, paint)
        val radius = min(oval.width(), oval.height()) / 2f
        if (radius <= 0f || trackAlpha <= 0f) return
        val gap = Math.toDegrees(((AndroidUtilities.dp(3f) + paint.strokeWidth) / radius).toDouble()).toFloat()
        val trackSweep = 360f - abs(sweepAngle) - 2f * gap
        if (trackSweep <= 0f) return
        val alpha = paint.alpha
        paint.alpha = (alpha * trackAlpha).toInt()
        canvas.drawArc(oval, startAngle + sweepAngle + gap, trackSweep, false, paint)
        paint.alpha = alpha
    }

    // ---------------------------------------------------------------- wavy linear progress

    private const val LINEAR_WAVE_PERIOD_MS = 1300L

    /**
     * M3 wavy linear progress indicator between [left] and [right] on the line [cy]: a travelling
     * wave up to [progress] (its amplitude tapers in at the start and next to the head), a gap, the flat track
     * and the stop dot at its end. [paint] must be a round-capped stroke; its colour is replaced.
     */
    @JvmStatic
    fun drawWavyLinear(
        canvas: Canvas,
        path: Path,
        left: Float,
        right: Float,
        cy: Float,
        progress: Float,
        paint: Paint,
        activeColor: Int,
        trackColor: Int,
        amplitude: Float
    ) {
        val clamped = max(0f, min(1f, progress))
        val width = right - left
        if (width <= 0f) return
        val stroke = paint.strokeWidth
        val head = left + width * clamped
        val gap = AndroidUtilities.dp(4f) + stroke

        // track and the stop dot
        if (head + gap < right) {
            paint.color = trackColor
            canvas.drawLine(head + gap, cy, right, cy, paint)
        }
        paint.color = activeColor
        val style = paint.style
        paint.style = Paint.Style.FILL
        canvas.drawCircle(right - stroke / 2f, cy, stroke / 2f, paint)
        paint.style = style

        if (head - left < 1f) return
        val wavelength = AndroidUtilities.dp(20f).toFloat()
        val phase = 2.0 * Math.PI * (SystemClock.uptimeMillis() % LINEAR_WAVE_PERIOD_MS) / LINEAR_WAVE_PERIOD_MS
        val taper = wavelength / 2f
        val steps = max(4, ((head - left) / AndroidUtilities.dp(1.5f)).toInt())
        path.rewind()
        for (i in 0..steps) {
            val x = left + (head - left) * i / steps
            val k = min(1f, min(x - left, head - x) / taper)
            val y = cy + amplitude * k * sin(2.0 * Math.PI * (x - left) / wavelength - phase).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }

    /** Overshooting spring 0 -> 1 (M3 expressive spatial spring), for bounces of buttons and glyphs. */
    @JvmStatic
    fun springIn(t: Float): Float = spring(t)

    /** Success bounce scale: a quick overshoot that settles back with a small undershoot; 1 at t >= 1. */
    @JvmStatic
    fun bounce(t: Float, strength: Float): Float {
        if (t <= 0f || t >= 1f) return 1f
        return 1f + strength * (exp(-4.0 * t) * sin(2.5 * Math.PI * t)).toFloat()
    }

    /** M3 "stop" glyph (rounded square) used in place of the cancel cross while something downloads. */
    @JvmStatic
    fun drawStop(canvas: Canvas, tmp: RectF, cx: Float, cy: Float, halfSize: Float, fillPaint: Paint) {
        tmp.set(cx - halfSize, cy - halfSize, cx + halfSize, cy + halfSize)
        canvas.drawRoundRect(tmp, halfSize * 0.4f, halfSize * 0.4f, fillPaint)
    }

    // ---------------------------------------------------------------- growing-shape download button

    private const val GROW_SAMPLES = 180
    private const val GROW_WAVES = 7
    private const val GROW_SPIN_MS = 4500L

    /**
     * Download progress as the button itself: a small, deeply scalloped shape spinning clockwise that grows and
     * smooths out with [progress] until it is the plain round button of radius [outer] at 100%
     * (the spin is invisible then, so it just stops). The caller draws the light "not downloaded" disc below.
     */
    @JvmStatic
    fun drawGrowingShape(
        canvas: Canvas,
        path: Path,
        cx: Float,
        cy: Float,
        outer: Float,
        progress: Float,
        fill: Paint
    ) {
        buildGrowingShape(path, cx, cy, outer, progress, 1f)
        canvas.drawPath(path, fill)
    }

    private const val GROW_MIN_RADIUS_FRACTION = 0.46f
    private const val GROW_MAX_DEPTH_FRACTION = 0.085f
    private const val GROW_STOP_MIN_SCALE = 0.62f
    private const val GROW_STOP_RADIUS_FRACTION = 5f / 22f

    /**
     * Outer peak radius fraction (relative to `outer`) of the growing download shape for [progress] in `0..1`.
     * Starts compact around the stop glyph (~17% disc area at 0%) and grows linearly in radius so 50% progress
     * visually fills ~50% of the disc area and clearly shows how much remains.
     */
    internal fun growingShapeRadiusFraction(progress: Float): Float {
        val clampedProgress = max(0f, min(1f, progress))
        return GROW_MIN_RADIUS_FRACTION + (1f - GROW_MIN_RADIUS_FRACTION) * clampedProgress
    }

    /** Scallop depth fraction (relative to `outer`) of the growing download shape for [progress] in `0..1`. */
    internal fun growingShapeDepthFraction(progress: Float): Float {
        val clampedProgress = max(0f, min(1f, progress))
        return GROW_MAX_DEPTH_FRACTION * (1f - clampedProgress)
    }

    /**
     * Scale factor (`0.62..1.0`) for the stop glyph inside the growing download shape so it stays optically
     * balanced with the compact scalloped background at 0% and expands smoothly alongside it to full size at 100%.
     */
    @JvmStatic
    fun growingStopScale(progress: Float): Float {
        val clampedProgress = max(0f, min(1f, progress))
        return GROW_STOP_MIN_SCALE + (1f - GROW_STOP_MIN_SCALE) * clampedProgress
    }

    /**
     * Half-size (in px) of the stop square inside a growing download shape of outer radius [outerRadius]
     * at [progress] in `0..1`. Keeps the exact same optical proportion for both standard 44dp buttons
     * (`outerRadius = 22dp`) and compact/mini buttons such as the 22dp update bar icon (`outerRadius = 11dp`).
     */
    @JvmStatic
    fun growingStopHalfSize(outerRadius: Float, progress: Float): Float {
        if (outerRadius <= 0f) return 0f
        return outerRadius * GROW_STOP_RADIUS_FRACTION * growingStopScale(progress)
    }

    /**
     * Builds the growing shape into [path]. [mix] blends it with the plain round button
     * (0 = round button of radius [outer], 1 = the progress shape), for smooth enter / leave transitions.
     */
    @JvmStatic
    fun buildGrowingShape(
        path: Path,
        cx: Float,
        cy: Float,
        outer: Float,
        progress: Float,
        mix: Float
    ) {
        val clampedMix = max(0f, min(1f, mix))
        val shapeRadius = outer * growingShapeRadiusFraction(progress)
        val radius = outer + (shapeRadius - outer) * clampedMix
        val depth = outer * growingShapeDepthFraction(progress) * clampedMix // soft, rounded scallops
        path.rewind()
        if (depth < 0.5f) {
            path.addCircle(cx, cy, radius, Path.Direction.CW)
            return
        }
        val spin = 2.0 * Math.PI * (SystemClock.uptimeMillis() % GROW_SPIN_MS) / GROW_SPIN_MS
        for (i in 0 until GROW_SAMPLES) {
            val theta = 2.0 * Math.PI * i / GROW_SAMPLES // clockwise from 12 o'clock
            val g = (1.0 - cos((theta - spin) * GROW_WAVES)) / 2.0
            val r = radius - depth * g.toFloat()
            val x = cx + (r * sin(theta)).toFloat()
            val y = cy - (r * cos(theta)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }
}
