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
import android.text.Spanned
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.graphics.ColorUtils
import org.telegram.easygram.asr.EasygramAsrSettings
import org.telegram.easygram.m3e.M3ExpressiveLoader
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.BuildVars
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessageObject
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.TranscribeButton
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
 * Supports both single-shot reveals ([start]) and incremental chunked streaming ([onChunk]) used uniformly
 * by both Easygram on-device models and Telegram's native on-device models: already-settled prefix chunks
 * stay steady while newly appended chunks animate in with the same spring reveal and haptic ticks.
 *
 * Cost per frame is kept small for long transcriptions: the geometry of every word is measured once, the
 * part of a line that has already settled is drawn with a single call, the random characters are regenerated
 * only when they change (every [FLICKER_MS]), and there is one draw call per word that is still moving.
 */
object EasygramTranscriptionReveal {

    internal const val PENDING_TIMEOUT_MS = 15_000L // started but never drawn: the chat was closed
    internal const val STREAMING_TIMEOUT_MS = 60_000L // waiting between chunks on a slow device
    internal const val SETTLE_MS = 420L // spring of one word
    internal const val FLICKER_MS = 70L
    private const val DOTS_FRAME_INTERVAL_MS = 40L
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

    internal class Segment(
        val startChar: Int,
        var endChar: Int, // Int.MAX_VALUE for single-shot start()
        val created: Long,
        var start: Long = -1L,
        var duration: Long = 0L,
        var totalWords: Int = 1,
        var tickedWords: Int = 0,
    )

    private class Run {
        val created = SystemClock.uptimeMillis()
        var lastUpdate = created
        val segments = ArrayList<Segment>()
        var maxEndChar = 0
        var isFinal = false
        val geometry = WeakHashMap<Layout, Geometry>()
        // haptics
        var lastFrame = -1L
        var lastTick = 0L
        var finishedHaptic = false
        var lastDotSchedule = 0L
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

    /** Called when a full transcription has just arrived at once: the next time it is drawn it is revealed. */
    @JvmStatic
    fun start(m: MessageObject?) {
        if (m == null || !enabled()) {
            return
        }
        val now = SystemClock.uptimeMillis()
        val run = Run().apply {
            isFinal = true
            segments.add(Segment(0, Int.MAX_VALUE, now))
        }
        runs[key(m)] = run
    }

    /**
     * Called as local transcription emits chunks (partial and final). Already-revealed prefix words stay
     * settled while newly appended characters animate in with the Easygram decoding reveal and haptics.
     */
    @JvmStatic
    fun onChunk(m: MessageObject?, textLength: Int, isFinal: Boolean) {
        if (m == null || !enabled()) {
            return
        }
        val k = key(m)
        val now = SystemClock.uptimeMillis()
        val existing = runs[k]
        if (textLength <= 0) {
            if (isFinal && existing != null) {
                existing.isFinal = true
                existing.lastUpdate = now
            }
            return
        }
        val run = if (existing == null || isRunFinished(existing, now)) {
            Run().also { runs[k] = it }
        } else {
            existing
        }
        run.lastUpdate = now
        if (textLength > run.maxEndChar) {
            if (run.segments.size == 1 && run.segments[0].endChar == Int.MAX_VALUE) {
                run.segments[0].endChar = textLength
            } else {
                run.segments.add(Segment(run.maxEndChar, textLength, now))
            }
            run.maxEndChar = textLength
            run.geometry.clear()
        }
        if (isFinal) {
            run.isFinal = true
        }
    }

    /** Cancels an active reveal run (e.g. if a streaming transcription fails or is aborted). */
    @JvmStatic
    fun cancel(m: MessageObject?) {
        if (m == null) {
            return
        }
        runs.remove(key(m))
    }

    /** Returns true while an Easygram reveal run is active for [m] (used to suppress upstream fade animation). */
    @JvmStatic
    fun isActive(m: MessageObject?): Boolean {
        if (m == null || !enabled() || runs.isEmpty()) {
            return false
        }
        val k = key(m)
        val run = runs[k] ?: return false
        val now = SystemClock.uptimeMillis()
        if (isRunFinished(run, now)) {
            runs.remove(k)
            return false
        }
        return true
    }

    internal fun computeRevealDuration(totalChars: Int): Long =
        max(650L, min(2100L, 420L + totalChars * 14L))

    internal fun computeChunkDuration(chunkChars: Int): Long =
        max(480L, min(1400L, 300L + chunkChars * 12L))

    internal fun isRunExpired(created: Long, start: Long, duration: Long, now: Long): Boolean =
        if (start < 0L) now - created > PENDING_TIMEOUT_MS else now - start > duration + SETTLE_MS

    internal fun computeWordProgress(elapsed: Float, span: Float, order: Float, jitter: Int): Float {
        val resolveAt = 120f + span * order + jitter
        return (elapsed - resolveAt) / SETTLE_MS
    }

    private fun isRunFinished(run: Run, now: Long): Boolean {
        if (!run.isFinal) {
            return now - run.lastUpdate > STREAMING_TIMEOUT_MS
        }
        if (run.segments.isEmpty()) {
            return true
        }
        for (i in run.segments.indices) {
            val seg = run.segments[i]
            if (!isRunExpired(seg.created, seg.start, seg.duration, now)) {
                return false
            }
        }
        return true
    }

    private fun areAllCurrentSegmentsSettled(run: Run, now: Long): Boolean {
        if (run.segments.isEmpty()) {
            return true
        }
        for (i in run.segments.indices) {
            val seg = run.segments[i]
            if (seg.start < 0L || now - seg.start <= seg.duration + SETTLE_MS) {
                return false
            }
        }
        return true
    }

    private fun segmentForOffset(run: Run, globalPos: Int): Segment {
        val segs = run.segments
        for (i in segs.indices) {
            if (globalPos < segs[i].endChar) {
                return segs[i]
            }
        }
        return segs[segs.size - 1]
    }

    private fun ensureSegmentStarted(run: Run, seg: Segment, totalChars: Int, now: Long) {
        if (seg.start >= 0L) {
            return
        }
        seg.start = now
        if (seg.endChar == Int.MAX_VALUE) {
            seg.duration = computeRevealDuration(totalChars)
            seg.totalWords = max(1, totalChars / 6)
        } else {
            val segLen = max(1, seg.endChar - seg.startChar)
            seg.duration = if (run.segments.size == 1 && run.isFinal) {
                computeRevealDuration(segLen)
            } else {
                computeChunkDuration(segLen)
            }
            seg.totalWords = max(1, segLen / 6)
        }
    }

    private fun wordProgress(
        run: Run,
        g: Geometry,
        w: Int,
        charOffset: Int,
        totalChars: Int,
        now: Long,
    ): Float {
        val globalPos = charOffset + g.start[w]
        val seg = segmentForOffset(run, globalPos)
        ensureSegmentStarted(run, seg, totalChars, now)
        val elapsed = (now - seg.start).toFloat()
        val span = max(1f, (seg.duration - 260L).toFloat())
        val order = if (seg.endChar == Int.MAX_VALUE) {
            g.order[w]
        } else {
            val segLen = max(1, seg.endChar - seg.startChar)
            if (segLen <= 1) 0f else ((globalPos - seg.startChar) / (segLen - 1).toFloat()).coerceIn(0f, 1f)
        }
        return computeWordProgress(elapsed, span, order, g.jitter[w])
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
        val k = key(m)
        val run = runs[k] ?: return false
        val now = SystemClock.uptimeMillis()
        if (isRunFinished(run, now)) {
            if (run.isFinal && !run.finishedHaptic && EasygramAsrSettings.isRevealHaptic()) {
                run.finishedHaptic = true
                perform(parent, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
            }
            if (BuildVars.LOGS_ENABLED && run.frames > 0) {
                FileLog.d(
                    "easygram asr: reveal $totalChars chars, ${run.frames} frames, draw avg " +
                        "${run.drawNanos / run.frames / 1000} us, max ${run.maxFrameNanos / 1000} us per frame",
                )
            }
            runs.remove(k)
            val it = runs.entries.iterator()
            while (it.hasNext()) {
                val r = it.next().value
                if (isRunFinished(r, now)) {
                    it.remove()
                }
            }
            return false
        }
        if (run.segments.isEmpty()) {
            return false
        }
        // Start any pending segment whose characters appear in this layout (or the latest segment if text trimmed).
        val blockEnd = charOffset + layout.text.length
        for (i in run.segments.indices) {
            val seg = run.segments[i]
            if (seg.start < 0L && (seg.startChar < blockEnd || seg.endChar == Int.MAX_VALUE)) {
                ensureSegmentStarted(run, seg, totalChars, now)
            }
        }

        // Fast path while streaming between chunks: all words received so far have already settled,
        // so draw the layout directly in a single call and throttle redraws for the loading dots.
        if (!run.isFinal && areAllCurrentSegmentsSettled(run, now)) {
            layout.draw(canvas)
            if (hasLoadingPointsSpan(layout.text)) {
                scheduleDotsInvalidate(parent, run, now)
            }
            return true
        }

        var g = run.geometry[layout]
        if (g == null) {
            g = measure(layout, charOffset, totalChars)
            run.geometry[layout] = g
        }
        if (g.rtl) {
            if (run.segments.all { it.start < 0L }) {
                runs.remove(k)
            }
            return false // RTL text simply appears
        }
        val t0 = System.nanoTime()
        if (run.lastFrame != now) {
            run.lastFrame = now // once per frame, however many blocks the text has
            run.frames++
            run.frameNanos = 0L
            haptics(parent, run, now)
        }

        val text = layout.text
        val paint = layout.paint
        val textColor = paint.color
        val accent = if (paint.linkColor != 0) paint.linkColor else textColor
        val noiseColor = ColorUtils.blendARGB(textColor, accent, 0.55f)
        val baseAlpha = paint.alpha
        val firstStart = run.segments[0].start.takeIf { it >= 0L } ?: now
        val globalElapsed = (now - firstStart).toFloat()
        val step = (globalElapsed / FLICKER_MS).toLong()
        if (step != g.noiseStep) {
            regenerateNoise(run, g, text, paint, step, charOffset, totalChars, now)
        }
        val wavePhase = globalElapsed / 1000f * 7f
        val waveAmp = dp(1.6f).toFloat()

        var w = 0
        var hasMovingWords = false
        val lines = layout.lineCount
        for (line in 0 until lines) {
            val baseline = layout.getLineBaseline(line).toFloat()
            val lineStart = layout.getLineStart(line)
            // settled prefix of the line: one call
            var prefixEnd = lineStart
            while (w < g.words && g.line[w] == line && wordProgress(run, g, w, charOffset, totalChars, now) >= 1f) {
                prefixEnd = g.end[w]
                w++
            }
            if (prefixEnd > lineStart) {
                paint.color = textColor
                paint.alpha = baseAlpha
                canvas.drawText(text, lineStart, prefixEnd, layout.getLineLeft(line), baseline, paint)
            }
            while (w < g.words && g.line[w] == line) {
                val t = wordProgress(run, g, w, charOffset, totalChars, now)
                val x = g.x[w]
                val width = g.width[w]
                if (t >= 1f) {
                    paint.color = textColor
                    paint.alpha = baseAlpha
                    canvas.drawText(text, g.start[w], g.end[w], x, baseline, paint)
                } else if (t >= 0f) {
                    hasMovingWords = true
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
                    hasMovingWords = true
                    // still decoding: random characters of the same kind, riding the wave
                    val seg = segmentForOffset(run, charOffset + g.start[w])
                    val segElapsed = max(0f, (now - (seg.start.takeIf { it >= 0L } ?: now)).toFloat())
                    val appear = min(1f, segElapsed / 180f)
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
        val hasLoadingPoints = drawLoadingPoints(canvas, layout, text, paint)
        if (hasMovingWords || run.isFinal) {
            parent.postInvalidateOnAnimation()
        } else if (hasLoadingPoints) {
            scheduleDotsInvalidate(parent, run, now)
        }
        val spent = System.nanoTime() - t0
        run.drawNanos += spent
        run.frameNanos += spent
        run.maxFrameNanos = max(run.maxFrameNanos, run.frameNanos)
        return true
    }

    private fun scheduleDotsInvalidate(parent: View, run: Run, now: Long) {
        if (now - run.lastDotSchedule >= DOTS_FRAME_INTERVAL_MS) {
            run.lastDotSchedule = now
            parent.postInvalidateDelayed(DOTS_FRAME_INTERVAL_MS)
        }
    }

    private fun hasLoadingPointsSpan(text: CharSequence): Boolean {
        if (text !is Spanned || text.isEmpty()) {
            return false
        }
        val spans = text.getSpans(0, text.length, TranscribeButton.LoadingPointsSpan::class.java)
        return !spans.isNullOrEmpty()
    }

    /** Renders ChatMessageCell's trailing animated loading dots span while streaming (!voiceTranscriptionFinal). */
    private fun drawLoadingPoints(canvas: Canvas, layout: Layout, text: CharSequence, paint: TextPaint): Boolean {
        if (text !is Spanned || text.isEmpty()) {
            return false
        }
        val spans = text.getSpans(0, text.length, TranscribeButton.LoadingPointsSpan::class.java)
        if (spans.isNullOrEmpty()) {
            return false
        }
        var drawn = false
        for (span in spans) {
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            if (start < 0 || end <= start || start >= text.length) {
                continue
            }
            val line = layout.getLineForOffset(start)
            val x = layout.getPrimaryHorizontal(start)
            span.draw(
                canvas,
                text,
                start,
                end,
                x,
                layout.getLineTop(line),
                layout.getLineBaseline(line),
                layout.getLineBottom(line),
                paint,
            )
            drawn = true
        }
        return drawn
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
        var charWidths = FloatArray(0)
        for (line in 0 until lines) {
            if (layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT) {
                g.rtl = true
                return g
            }
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            val lineLen = lineEnd - lineStart
            if (lineLen <= 0) continue
            if (charWidths.size < lineLen) {
                charWidths = FloatArray(lineLen)
            }
            paint.getTextWidths(text, lineStart, lineEnd, charWidths)
            var cursorX = layout.getLineLeft(line)
            var i = lineStart
            while (i < lineEnd) {
                while (i < lineEnd && Character.isWhitespace(text[i])) {
                    cursorX += charWidths[i - lineStart]
                    i++
                }
                val s = i
                val wordStartX = cursorX
                while (i < lineEnd && !Character.isWhitespace(text[i])) {
                    cursorX += charWidths[i - lineStart]
                    i++
                }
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
                g.x[g.words] = wordStartX
                g.width[g.words] = cursorX - wordStartX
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
    private fun regenerateNoise(
        run: Run,
        g: Geometry,
        text: CharSequence,
        paint: TextPaint,
        step: Long,
        charOffset: Int,
        totalChars: Int,
        now: Long,
    ) {
        g.noiseStep = step
        if (g.words == 0) return
        val base = g.start[0]
        for (w in 0 until g.words) {
            if (wordProgress(run, g, w, charOffset, totalChars, now) >= 0f) {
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
     * Light ticks as words settle in each chunk (one per [TICK_EVERY_WORDS], never closer than
     * [TICK_MIN_INTERVAL_MS]), and a stronger confirmation tick right after the final chunk has settled.
     */
    private fun haptics(parent: View, run: Run, now: Long) {
        if (run.finishedHaptic || !EasygramAsrSettings.isRevealHaptic()) {
            return
        }
        val segs = run.segments
        if (segs.isEmpty()) {
            return
        }
        if (run.isFinal) {
            val lastSeg = segs[segs.size - 1]
            if (lastSeg.start >= 0L) {
                val lastSpan = max(1f, (lastSeg.duration - 260L).toFloat())
                val lastElapsed = (now - lastSeg.start).toFloat()
                if (lastElapsed >= 120f + lastSpan + 70f + 140f) {
                    run.finishedHaptic = true
                    perform(parent, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
                    return
                }
            }
        }
        for (i in segs.indices) {
            val seg = segs[i]
            if (seg.start < 0L || seg.tickedWords >= seg.totalWords) {
                continue
            }
            val span = max(1f, (seg.duration - 260L).toFloat())
            val elapsed = (now - seg.start).toFloat()
            val settled = max(0f, min(seg.totalWords.toFloat(), (elapsed - 155f) / span * seg.totalWords)).toInt()
            if (settled - seg.tickedWords >= TICK_EVERY_WORDS && now - run.lastTick >= TICK_MIN_INTERVAL_MS) {
                seg.tickedWords = settled
                run.lastTick = now
                perform(parent, if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
                return
            }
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
