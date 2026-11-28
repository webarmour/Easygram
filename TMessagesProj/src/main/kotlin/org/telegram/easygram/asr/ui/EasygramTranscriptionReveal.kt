/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr.ui

import android.graphics.Canvas
import android.os.Build
import android.os.SystemClock
import android.text.Layout
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.graphics.ColorUtils
import org.telegram.easygram.asr.EasygramAsrSettings
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.BuildVars
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessageObject
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.M3ExpressiveLoader
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * M3E "decoding" reveal of a freshly made voice transcription: the words first flicker through random
 * characters of the same script on a gently travelling wave, then, from left to right, settle into the real
 * text with a springy pop and an accent tint that fades into the text colour.
 *
 * Drawn instead of a caption block of `ChatMessageCell` while it runs; the text layout itself is the final
 * one, so the bubble never changes size during the animation.
 *
 * Cost per frame is kept small for long transcriptions: the geometry of every word is measured once, the
 * part of a line that has already settled is drawn with a single call, the random characters are regenerated
 * only when they change (every [FLICKER_MS]), and there is one draw call per word that is still moving.
 */
object EasygramTranscriptionReveal {

    internal const val PENDING_TIMEOUT_MS = 15_000L // started but never drawn: the chat was closed
    internal const val SETTLE_MS = 420L // spring of one word
    internal const val FLICKER_MS = 70L
    private const val TICK_EVERY_WORDS = 2
    private const val TICK_MIN_INTERVAL_MS = 60L

    private const val CYRILLIC_LOWER = "абвгдежзийклмнопрстуфхцчшщъыьэюя"
    private const val CYRILLIC_UPPER = "АБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЭЮЯ"
    private const val LATIN_LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val LATIN_UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val DIGITS = "0123456789"

    /** Words of one caption block with their measured positions; built on the first frame. */
    private class Geometry {
        var rtl = false
        var words = 0
        var start = IntArray(0)
        var end = IntArray(0)
        var line = IntArray(0)
        var x = FloatArray(0)
        var width = FloatArray(0)
        var order = FloatArray(0) // 0..1 position of the word in the whole transcription
        var jitter = IntArray(0)
        // flickering characters: regenerated when the step changes
        var noise = CharArray(0)
        var noiseWidth = FloatArray(0)
        var noiseStep = -1L
    }

    private class Run {
        val created = SystemClock.uptimeMillis()
        var start = -1L
        var duration = 0L
        val geometry = WeakHashMap<Layout, Geometry>()
        // haptics
        var lastFrame = -1L
        var lastTick = 0L
        var tickedWords = 0
        var finishedHaptic = false
        var totalWords = -1
        // cost of the reveal on the UI thread, logged when it ends
        var frames = 0
        var drawNanos = 0L
        var maxFrameNanos = 0L
        var frameNanos = 0L
    }

    private val runs = HashMap<String, Run>()

    private fun key(m: MessageObject): String = "${m.currentAccount}_${m.dialogId}_${m.id}"

    @JvmStatic
    fun enabled(): Boolean = M3ExpressiveLoader.enabled()

    /** Called when a transcription has just been made: the next time it is drawn it is revealed. */
    @JvmStatic
    fun start(m: MessageObject?) {
        if (m == null || !enabled()) {
            return
        }
        runs[key(m)] = Run()
    }

    internal fun computeRevealDuration(totalChars: Int): Long =
        max(650L, min(2100L, 420L + totalChars * 14L))

    internal fun isRunExpired(created: Long, start: Long, duration: Long, now: Long): Boolean =
        if (start < 0L) now - created > PENDING_TIMEOUT_MS else now - start > duration + SETTLE_MS

    internal fun computeWordProgress(elapsed: Float, span: Float, order: Float, jitter: Int): Float {
        val resolveAt = 120f + span * order + jitter
        return (elapsed - resolveAt) / SETTLE_MS
    }

    /**
     * Draws [layout] (one caption block, canvas already translated to it) with the reveal.
     * [charOffset] is the index of the block's first character in the whole text, [totalChars] the
     * text length. Returns false when there is nothing to animate (the caller then draws the layout normally).
     */
    @JvmStatic
    fun draw(parent: View, canvas: Canvas, m: MessageObject?, layout: Layout?, charOffset: Int, totalChars: Int): Boolean {
        if (layout == null || m == null || runs.isEmpty()) {
            return false
        }
        val key = key(m)
        val run = runs[key] ?: return false
        val now = SystemClock.uptimeMillis()
        if (isRunExpired(run.created, run.start, run.duration, now)) {
            if (BuildVars.LOGS_ENABLED && run.frames > 0) {
                FileLog.d(
                    "easygram asr: reveal $totalChars chars, ${run.frames} frames, draw avg " +
                        "${run.drawNanos / run.frames / 1000} us, max ${run.maxFrameNanos / 1000} us per frame",
                )
            }
            runs.remove(key)
            val it = runs.entries.iterator()
            while (it.hasNext()) {
                val r = it.next().value
                if (isRunExpired(r.created, r.start, r.duration, now)) {
                    it.remove()
                }
            }
            return false
        }
        var g = run.geometry[layout]
        if (g == null) {
            g = measure(layout, charOffset, totalChars)
            run.geometry[layout] = g
        }
        if (g.rtl) {
            if (run.start < 0L) {
                runs.remove(key)
            }
            return false // RTL text simply appears
        }
        if (run.start < 0L) {
            run.start = now
            // longer texts take a little longer, but never drag on
            run.duration = computeRevealDuration(totalChars)
            run.totalWords = max(1, totalChars / 6)
        }
        val elapsed = (now - run.start).toFloat()
        val t0 = System.nanoTime()
        if (run.lastFrame != now) {
            run.lastFrame = now // once per frame, however many blocks the text has
            run.frames++
            run.frameNanos = 0L
            haptics(parent, run, elapsed, now)
        }

        val text = layout.text
        val paint = layout.paint
        val textColor = paint.color
        val accent = if (paint.linkColor != 0) paint.linkColor else textColor
        val noiseColor = ColorUtils.blendARGB(textColor, accent, 0.55f)
        val baseAlpha = paint.alpha
        val span = (run.duration - 260L).toFloat()
        val step = (elapsed / FLICKER_MS).toLong()
        if (step != g.noiseStep) {
            regenerateNoise(g, text, paint, step, elapsed, span)
        }
        val wavePhase = elapsed / 1000f * 7f
        val waveAmp = dp(1.6f).toFloat()
        val appear = min(1f, elapsed / 180f)

        var w = 0
        val lines = layout.lineCount
        for (line in 0 until lines) {
            val baseline = layout.getLineBaseline(line).toFloat()
            val lineStart = layout.getLineStart(line)
            // settled prefix of the line: one call
            var prefixEnd = lineStart
            while (w < g.words && g.line[w] == line && computeWordProgress(elapsed, span, g.order[w], g.jitter[w]) >= 1f) {
                prefixEnd = g.end[w]
                w++
            }
            if (prefixEnd > lineStart) {
                paint.color = textColor
                paint.alpha = baseAlpha
                canvas.drawText(text, lineStart, prefixEnd, layout.getLineLeft(line), baseline, paint)
            }
            while (w < g.words && g.line[w] == line) {
                val t = computeWordProgress(elapsed, span, g.order[w], g.jitter[w])
                val x = g.x[w]
                val width = g.width[w]
                if (t >= 1f) {
                    paint.color = textColor
                    paint.alpha = baseAlpha
                    canvas.drawText(text, g.start[w], g.end[w], x, baseline, paint)
                } else if (t >= 0f) {
                    // settling: spring scale-up from the baseline, accent tint fading into the text colour
                    val s = 0.6f + 0.4f * M3ExpressiveLoader.springIn(t)
                    val tint = 1f - CubicBezierInterpolator.EASE_OUT.getInterpolation(min(1f, t * 1.6f))
                    paint.color = ColorUtils.blendARGB(textColor, accent, tint)
                    paint.alpha = (baseAlpha * min(1f, 0.45f + t * 2f)).toInt()
                    canvas.save()
                    canvas.scale(s, s, x + width / 2f, baseline)
                    canvas.drawText(text, g.start[w], g.end[w], x, baseline, paint)
                    canvas.restore()
                } else {
                    // still decoding: random characters of the same kind, riding the wave
                    val dy = waveAmp * sin((wavePhase - g.order[w] * 40f).toDouble()).toFloat()
                    paint.color = noiseColor
                    paint.alpha = (baseAlpha * 0.42f * appear).toInt()
                    val len = g.end[w] - g.start[w]
                    val nw = g.noiseWidth[w]
                    if (nw > 0f && abs(nw - width) > width * 0.04f) {
                        canvas.save()
                        canvas.scale(width / nw, 1f, x, baseline)
                        canvas.drawText(g.noise, g.start[w] - g.start[0], len, x, baseline + dy, paint)
                        canvas.restore()
                    } else {
                        canvas.drawText(g.noise, g.start[w] - g.start[0], len, x, baseline + dy, paint)
                    }
                }
                w++
            }
        }
        paint.color = textColor
        paint.alpha = baseAlpha
        parent.invalidate()
        val spent = System.nanoTime() - t0
        run.drawNanos += spent
        run.frameNanos += spent
        run.maxFrameNanos = max(run.maxFrameNanos, run.frameNanos)
        return true
    }

    private fun measure(layout: Layout, charOffset: Int, totalChars: Int): Geometry {
        val g = Geometry()
        val text = layout.text
        val paint = layout.paint
        val lines = layout.lineCount
        var capacity = 8
        g.start = IntArray(capacity)
        g.end = IntArray(capacity)
        g.line = IntArray(capacity)
        g.x = FloatArray(capacity)
        g.width = FloatArray(capacity)
        for (line in 0 until lines) {
            if (layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT) {
                g.rtl = true
                return g
            }
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            val left = layout.getLineLeft(line)
            var i = lineStart
            while (i < lineEnd) {
                while (i < lineEnd && Character.isWhitespace(text[i])) i++
                val s = i
                while (i < lineEnd && !Character.isWhitespace(text[i])) i++
                if (s == i) continue
                if (g.words == capacity) {
                    capacity *= 2
                    g.start = g.start.copyOf(capacity)
                    g.end = g.end.copyOf(capacity)
                    g.line = g.line.copyOf(capacity)
                    g.x = g.x.copyOf(capacity)
                    g.width = g.width.copyOf(capacity)
                }
                g.start[g.words] = s
                g.end[g.words] = i
                g.line[g.words] = line
                g.x[g.words] = left + paint.measureText(text, lineStart, s)
                g.width[g.words] = paint.measureText(text, s, i)
                g.words++
            }
        }
        g.order = FloatArray(g.words)
        g.jitter = IntArray(g.words)
        for (w in 0 until g.words) {
            g.order[w] = if (totalChars <= 1) 0f else min(1f, (charOffset + g.start[w]) / (totalChars - 1).toFloat())
            g.jitter[w] = revealHash(charOffset + g.start[w]) % 70
        }
        g.noiseWidth = FloatArray(g.words)
        g.noise = if (g.words == 0) CharArray(0) else CharArray(g.end[g.words - 1] - g.start[0])
        return g
    }

    /** New random characters for the words still decoding (and their widths, to fit them into the real ones). */
    private fun regenerateNoise(g: Geometry, text: CharSequence, paint: TextPaint, step: Long, elapsed: Float, span: Float) {
        g.noiseStep = step
        if (g.words == 0) return
        val base = g.start[0]
        for (w in 0 until g.words) {
            if (computeWordProgress(elapsed, span, g.order[w], g.jitter[w]) >= 0f) {
                continue // already settling or settled: noise is no longer drawn
            }
            for (i in g.start[w] until g.end[w]) {
                val c = text[i]
                g.noise[i - base] = if (Character.isLetterOrDigit(c) && !Character.isSurrogate(c)) scrambleChar(c, i, step) else c
            }
            g.noiseWidth[w] = paint.measureText(g.noise, g.start[w] - base, g.end[w] - g.start[w])
        }
    }

    /**
     * Light ticks as the words settle (one per [TICK_EVERY_WORDS], never closer than
     * [TICK_MIN_INTERVAL_MS]), and a stronger one right after the last word has settled.
     */
    private fun haptics(parent: View, run: Run, elapsed: Float, now: Long) {
        if (run.finishedHaptic || !EasygramAsrSettings.isRevealHaptic()) {
            return
        }
        val span = max(1f, (run.duration - 260L).toFloat())
        if (elapsed >= 120f + span + 70f + 140f) {
            run.finishedHaptic = true
            perform(parent, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
            return
        }
        val settled = max(0f, min(run.totalWords.toFloat(), (elapsed - 155f) / span * run.totalWords)).toInt()
        if (settled - run.tickedWords >= TICK_EVERY_WORDS && now - run.lastTick >= TICK_MIN_INTERVAL_MS) {
            run.tickedWords = settled
            run.lastTick = now
            perform(parent, if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun perform(parent: View, constant: Int) {
        try {
            parent.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
        } catch (_: Exception) {
        }
    }

    internal fun scrambleChar(real: Char, index: Int, step: Long): Char {
        val set = when {
            real in 'а'..'я' || real == 'ё' -> CYRILLIC_LOWER
            real in 'А'..'Я' || real == 'Ё' -> CYRILLIC_UPPER
            real in 'a'..'z' -> LATIN_LOWER
            real in 'A'..'Z' -> LATIN_UPPER
            real in '0'..'9' -> DIGITS
            Character.isUpperCase(real) -> LATIN_UPPER
            Character.UnicodeBlock.of(real) == Character.UnicodeBlock.CYRILLIC -> CYRILLIC_LOWER
            else -> LATIN_LOWER
        }
        return set[revealHash(index * 31 + step.toInt() * 7919) % set.length]
    }

    internal fun revealHash(input: Int): Int {
        var x = input
        x = x xor (x ushr 16)
        x *= 0x7feb352d
        x = x xor (x ushr 15)
        x *= 0x846ca68b.toInt()
        x = x xor (x ushr 16)
        return x and 0x7fffffff
    }
}
