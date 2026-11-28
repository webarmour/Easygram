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
import android.os.SystemClock
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MusicBeatTracker
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Shared Material 3 Expressive track renderer: a travelling wavy line (constant amplitude, flattens when
 * inactive) or a loudness wave (amplitude follows per-track levels), plus the vertical bar thumb.
 */
class M3ExpressiveTrack {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private var amplitudeFactor: Float = 0f
    private var phase: Float = 0f
    private var lastFrameTime: Long = 0L
    private var levelsAppear: Float = 1f
    private var lastLevels: FloatArray? = null
    /** 0..1 current beat pulse, for thumbs / buttons. */
    var beatPulse: Float = 0f
        private set

    private var beatEnergy: Float = 1f
    private var reactToBeat: Boolean = false
    private var smoothedBoost: Float = 1f

    // "calm" response (voice messages only): small, slow amplitude changes and a steady drift instead of
    // beat-driven jumps. Music / player / widget keep the default (lively) response.
    private var calm: Boolean = false
    private var calmSpeed: Float = 0.5f
    private var calmThumbDrive: Float = 0f // calm mode: fast drive for the thumb only (voice loudness + onsets)

    // bass "buzz": a small sawtooth ripple riding on the wave, running fast, sized by the bass level
    private var bassTremble: Float = 0f
    private var ripplePhase: Float = 0f
    private var mirrorBuf: FloatArray? = null

    /** Makes the wave and thumb react to the playing audio (kick / percussion bumps, tempo of the wave). */
    fun setReactToBeat(react: Boolean) {
        reactToBeat = react
        if (!react) {
            beatPulse = 0f
            beatEnergy = 1f
        }
    }

    /** Calm mode: 0..~1 fast-reacting drive meant for the thumb, so it visibly follows the voice. */
    val thumbDrive: Float
        get() = if (calm) calmThumbDrive else beatPulse

    fun setCalm(calm: Boolean) {
        this.calm = calm
    }

    /** Sawtooth ripple offset at x, in px (0 when there is no heavy bass). */
    private fun ripple(x: Float, wavelength: Float, maxPx: Float): Float =
        computeRipple(x, wavelength, maxPx, bassTremble, ripplePhase)

    private fun amplitudeBoost(): Float = smoothedBoost

    /** Advances animations; returns true if another frame is needed. */
    fun update(active: Boolean, levels: FloatArray?): Boolean {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastFrameTime == 0L) 16L else min(64L, now - lastFrameTime)
        lastFrameTime = now
        var needInvalidate = false

        if (levels !== lastLevels) {
            if (lastLevels == null) {
                levelsAppear = 0f
            }
            lastLevels = levels
        }
        if (levelsAppear < 1f) {
            levelsAppear = min(1f, levelsAppear + dt / 300f)
            needInvalidate = true
        }

        if (reactToBeat && active) {
            val tracker = MusicBeatTracker.getInstance()
            tracker.markInterest()
            if (calm) {
                // heavily low-passed: syllables / plosives no longer make the wave jump
                val rawPulse = tracker.getPulse()
                val rawEnergy = tracker.getEnergy()
                val drive = min(1f, 0.55f * rawEnergy + 0.6f * rawPulse)
                calmThumbDrive += (drive - calmThumbDrive) * if (drive > calmThumbDrive) 0.5f else 0.25f
                beatPulse += (rawPulse * 0.35f - beatPulse) * 0.12f
                beatEnergy += (tracker.getEnergy() - beatEnergy) * 0.06f
                smoothedBoost += ((1f + 0.06f * beatEnergy + 0.034f * beatPulse) - smoothedBoost) * 0.05f // never shrinks
                bassTremble += (tracker.getBassTremble() * 0.255f - bassTremble) * 0.1f
            } else {
                beatPulse = tracker.getPulse()
                beatEnergy = tracker.getEnergy()
                smoothedBoost += (audioBoost(beatEnergy, beatPulse) - smoothedBoost) * 0.35f
                bassTremble += (tracker.getBassTremble() - bassTremble) * 0.4f
            }
            needInvalidate = true
        } else {
            bassTremble += (0f - bassTremble) * 0.25f
            calmThumbDrive += (0f - calmThumbDrive) * 0.25f
            beatPulse += (0f - beatPulse) * 0.2f
            beatEnergy += (1f - beatEnergy) * 0.2f
            smoothedBoost += (1f - smoothedBoost) * 0.2f
        }

        val target = if (active) 1f else 0f
        if (amplitudeFactor != target) {
            val step = dt / AMPLITUDE_ANIM_MS.toFloat()
            amplitudeFactor = if (target > amplitudeFactor) {
                min(target, amplitudeFactor + step)
            } else {
                max(target, amplitudeFactor - step)
            }
        }
        if (amplitudeFactor > 0f) {
            // the wave travels faster in loud passages and gets a kick on every beat
            val speed: Float
            if (reactToBeat && calm) {
                // steady drift that only slowly follows the loudness
                calmSpeed += ((0.3f + 0.3f * beatEnergy) - calmSpeed) * 0.04f
                speed = calmSpeed
            } else {
                speed = if (reactToBeat) audioSpeed(beatEnergy, beatPulse) else 1f
            }
            phase = (phase + WAVE_SPEED_RAD_PER_SEC * speed * dt / 1000f) % TWO_PI_F
            ripplePhase = (ripplePhase + RIPPLE_HZ * dt / 1000f) % 1f
            needInvalidate = true
        } else if (!active && !needInvalidate) {
            lastFrameTime = 0L
        }
        return needInvalidate
    }

    /** Straight rounded line. */
    fun drawLine(canvas: Canvas, left: Float, right: Float, centerY: Float, thickness: Float, color: Int) {
        if (right - left < 0.5f) return
        val half = thickness / 2f
        strokePaint.color = color
        strokePaint.strokeWidth = thickness
        if (right - left <= thickness) {
            strokePaint.style = Paint.Style.FILL
            canvas.drawCircle((left + right) / 2f, centerY, half, strokePaint)
            strokePaint.style = Paint.Style.STROKE
            return
        }
        canvas.drawLine(left + half, centerY, right - half, centerY, strokePaint)
    }

    /** Wavy progress with constant amplitude (scaled by the play/pause animation). */
    fun drawWavy(
        canvas: Canvas,
        left: Float,
        right: Float,
        centerY: Float,
        thickness: Float,
        maxAmplitude: Float,
        wavelength: Float,
        color: Int
    ) {
        val smooth = amplitudeFactor * amplitudeFactor * (3f - 2f * amplitudeFactor)
        val amplitude = maxAmplitude * smooth * amplitudeBoost()
        val half = thickness / 2f
        val startX = left + half
        val endX = right - half
        if (amplitude < 0.1f || endX - startX < 1f) {
            drawLine(canvas, left, right, centerY, thickness, color)
            return
        }
        val k = (Math.PI * 2.0 / wavelength).toFloat()
        val taper = wavelength / 2f
        val step = AndroidUtilities.dp(1.5f).toFloat()
        val buzzMaxPx = AndroidUtilities.dp(0.9f).toFloat()
        path.rewind()
        path.moveTo(startX, centerY)
        var x = startX + step
        while (true) {
            if (x > endX) x = endX
            val edge = min(1f, min(x - startX, endX - x) / taper)
            val buzz = ripple(x - startX, wavelength, buzzMaxPx)
            path.lineTo(x, centerY + amplitude * edge * sin((k * (x - startX) - phase).toDouble()).toFloat() + buzz * edge)
            if (x >= endX) break
            x += step
        }
        strokePaint.color = color
        strokePaint.strokeWidth = thickness
        canvas.drawPath(path, strokePaint)
    }

    /** Segment `[from, to]` of a track `[trackLeft, trackRight]` whose wave amplitude follows [levels]. */
    fun drawLoudness(
        canvas: Canvas,
        from: Float,
        to: Float,
        trackLeft: Float,
        trackRight: Float,
        centerY: Float,
        thickness: Float,
        maxAmplitude: Float,
        wavelength: Float,
        levels: FloatArray?,
        color: Int
    ) {
        val half = thickness / 2f
        if (!buildLoudnessLine(
                path,
                max(from, trackLeft) + half,
                min(to, trackRight) - half,
                trackLeft,
                trackRight,
                centerY,
                maxAmplitude,
                wavelength,
                levels
            )
        ) {
            return
        }
        strokePaint.color = color
        strokePaint.strokeWidth = thickness
        canvas.drawPath(path, strokePaint)
    }

    /**
     * Writes the centre line of the loudness wave for `[from, to]` of the track `[trackLeft, trackRight]` into
     * [out] (amplitude follows [levels], plus the audio-driven boost / phase / bass buzz).
     * Callers that need custom colouring can stroke or clip it themselves. Returns false if nothing to draw.
     */
    fun buildLoudnessLine(
        out: Path,
        from: Float,
        to: Float,
        trackLeft: Float,
        trackRight: Float,
        centerY: Float,
        maxAmplitude: Float,
        wavelength: Float,
        levels: FloatArray?
    ): Boolean {
        out.rewind()
        if (to - from < 1f || levels == null || levels.size < 2) return false
        val n = levels.size
        val maxAmp = maxAmplitude * levelsAppear * amplitudeBoost()
        val minAmp = AndroidUtilities.dp(0.5f).toFloat()
        val k = (Math.PI * 2.0 / wavelength).toFloat()
        val taper = wavelength / 2f
        val step = min(AndroidUtilities.dp(1f).toFloat(), wavelength / 10f)
        val buzzBasePx = AndroidUtilities.dp(0.6f).toFloat()
        val trackSpan = trackRight - trackLeft
        var x = from
        while (true) {
            if (x > to) x = to
            val pos = (x - trackLeft) / trackSpan * (n - 1)
            val i0 = max(0, min(n - 1, pos.toInt()))
            val i1 = min(n - 1, i0 + 1)
            val f = pos - i0
            val level = levels[i0] * (1f - f) + levels[i1] * f
            val amp = if (level > 0.01f) max(minAmp, level * maxAmp) else 0f
            val edge = min(1f, min(x - from, to - x) / taper)
            // the buzz follows the local loudness too: loud parts tremble more, silence stays calm
            val buzz = ripple(x - trackLeft, wavelength, buzzBasePx + 0.25f * amp)
            val y = centerY +
                amp * edge * sin((k * (x - trackLeft) - phase).toDouble()).toFloat() +
                buzz * edge * if (level > 0.01f) 1f else 0f
            if (x == from) out.moveTo(x, y) else out.lineTo(x, y)
            if (x >= to) break
            x += step
        }
        return true
    }

    /**
     * Mirrored variant of [buildLoudnessLine]: a closed, filled shape symmetric around [centerY] whose
     * half-height is `amp * |sin|` (when [carrier] is true) or the plain mirrored loudness envelope
     * (when [carrier] is false, used for voice messages).
     * [out] gets the shape; callers usually union it with a thin baseline for silent parts.
     */
    @JvmOverloads
    fun buildMirroredLoudness(
        out: Path,
        from: Float,
        to: Float,
        trackLeft: Float,
        trackRight: Float,
        centerY: Float,
        maxAmplitude: Float,
        wavelength: Float,
        levels: FloatArray?,
        carrier: Boolean = true
    ): Boolean {
        out.rewind()
        if (to - from < 1f || levels == null || levels.size < 2) return false
        val n = levels.size
        val maxAmp = maxAmplitude * levelsAppear * amplitudeBoost()
        val minAmp = AndroidUtilities.dp(0.5f).toFloat()
        // |sin| repeats every half period: use the full wavelength for the carrier so bead spacing = wavelength / 2
        val k = (Math.PI * 2.0 / wavelength).toFloat()
        val taper = wavelength / 4f
        val step = min(AndroidUtilities.dp(0.75f).toFloat(), wavelength / 16f)
        val count = ceil(((to - from) / step).toDouble()).toInt() + 1
        var buf = mirrorBuf
        if (buf == null || buf.size < count * 2) {
            buf = FloatArray(count * 2 + 16)
            mirrorBuf = buf
        }
        val buzzBasePx = AndroidUtilities.dp(0.4f).toFloat()
        val trackSpan = trackRight - trackLeft
        var m = 0
        for (i in 0 until count) {
            val x = min(to, from + i * step)
            val pos = (x - trackLeft) / trackSpan * (n - 1)
            val i0 = max(0, min(n - 1, pos.toInt()))
            val i1 = min(n - 1, i0 + 1)
            val f = pos - i0
            val level = levels[i0] * (1f - f) + levels[i1] * f
            val amp = if (level > 0.01f) max(minAmp, level * maxAmp) else 0f
            val edge = min(1f, min(x - from, to - x) / taper)
            var d = if (carrier) {
                amp * edge * abs(sin((k * (x - trackLeft) - phase).toDouble()).toFloat())
            } else {
                amp * edge
            }
            if (carrier && level > 0.01f) {
                // the bass buzz shimmers the bead outline (kept positive so the shape never inverts)
                d += abs(ripple(x - trackLeft, wavelength, buzzBasePx + 0.15f * amp)) * edge
            }
            buf[m++] = x
            buf[m++] = d
        }
        val points = m / 2
        out.moveTo(buf[0], centerY - buf[1])
        for (i in 1 until points) {
            out.lineTo(buf[i * 2], centerY - buf[i * 2 + 1])
        }
        for (i in points - 1 downTo 0) {
            out.lineTo(buf[i * 2], centerY + buf[i * 2 + 1])
        }
        out.close()
        return true
    }

    companion object {
        private const val TWO_PI_F = (Math.PI * 2.0).toFloat()
        private const val WAVE_SPEED_RAD_PER_SEC = (Math.PI * 2.0 * 0.8).toFloat()
        private const val AMPLITUDE_ANIM_MS = 300L
        private const val RIPPLE_HZ = 9f

        /** M3E animations run at ~60 fps even on 90/120 Hz screens: they are subtle and this halves the redraw cost. */
        private const val FRAME_DELAY_MS = 16L

        /**
         * Audio-driven look shared by all M3E tracks: the whole wave widens slightly with loudness and bass hits,
         * and only travels while there is sound (faster on beats). Returns the phase speed multiplier.
         */
        @JvmStatic
        internal fun audioSpeed(energy: Float, pulse: Float): Float =
            0.12f + 0.7f * energy + 2.2f * pulse

        @JvmStatic
        internal fun audioBoost(energy: Float, pulse: Float): Float =
            0.88f + 0.14f * energy + 0.25f * pulse

        /** Pure sawtooth ripple computation (px offset, 0 when bassTremble <= 0.01). */
        @JvmStatic
        internal fun computeRipple(
            x: Float,
            wavelength: Float,
            maxPx: Float,
            bassTremble: Float,
            ripplePhase: Float
        ): Float {
            if (bassTremble <= 0.01f) return 0f
            val rw = wavelength / 3f                      // three ripple teeth per wave period
            var u = (x / rw + ripplePhase) % 1f           // 0..1 along a tooth
            if (u < 0f) u += 1f
            val saw = 2f * u - 1f                         // -1..1 rising saw
            return saw * maxPx * bassTremble
        }

        @JvmStatic
        fun invalidateNextFrame(view: View?) {
            view?.postInvalidateDelayed(FRAME_DELAY_MS)
        }

        /** M3E slider thumb: vertical rounded bar. */
        @JvmStatic
        fun drawThumb(
            canvas: Canvas,
            centerX: Float,
            centerY: Float,
            halfWidth: Float,
            halfHeight: Float,
            paint: Paint
        ) {
            AndroidUtilities.rectTmp.set(
                centerX - halfWidth,
                centerY - halfHeight,
                centerX + halfWidth,
                centerY + halfHeight
            )
            canvas.drawRoundRect(AndroidUtilities.rectTmp, halfWidth, halfWidth, paint)
        }
    }
}
