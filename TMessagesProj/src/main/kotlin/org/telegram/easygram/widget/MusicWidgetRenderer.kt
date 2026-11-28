/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.widget

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import androidx.palette.graphics.Palette
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.ui.Components.M3ExpressiveTrack
import org.telegram.ui.Components.M3PlayPauseIcon
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders alpha-mask bitmaps for the music widget's wave/play button, album cover with motion margin,
 * and vinyl disc placeholder.
 */
internal class MusicWidgetRenderer {

    class BitmapPair(val first: Bitmap, val second: Bitmap)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** @return {played part + thumb, rest of the track} */
    fun renderWave(
        track: M3ExpressiveTrack,
        widthDp: Int,
        heightDp: Int,
        progress: Float,
        levels: FloatArray?,
    ): BitmapPair {
        val w = (widthDp * MASK_SCALE).roundToInt()
        val h = (heightDp * MASK_SCALE).roundToInt()
        val played = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val rest = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val s = MASK_SCALE / AndroidUtilities.density // draw in device px (AndroidUtilities.dp) units
        val fullW = w / s
        val fullH = h / s
        val left = AndroidUtilities.dp(4f).toFloat()
        val right = fullW - AndroidUtilities.dp(4f)
        val cy = fullH / 2f
        val x = left + (right - left) * max(0f, min(1f, progress))
        val gap = AndroidUtilities.dp(5f).toFloat()

        val cp = Canvas(played)
        cp.scale(s, s)
        val cr = Canvas(rest)
        cr.scale(s, s)
        if (levels != null) {
            val stroke = AndroidUtilities.dp(2.2f).toFloat()
            val amp = min(AndroidUtilities.dp(10f).toFloat(), fullH / 2f / 1.35f)
            val wl = AndroidUtilities.dp(8f).toFloat()
            track.drawLoudness(cp, left, x - gap, left, right, cy, stroke, amp, wl, levels, Color.WHITE)
            track.drawLoudness(cr, x + gap, right, left, right, cy, stroke, amp, wl, levels, Color.WHITE)
        } else {
            track.drawLine(cr, x + gap, right, cy, AndroidUtilities.dp(3f).toFloat(), Color.WHITE)
            if (x - gap > left) {
                track.drawWavy(
                    cp,
                    left,
                    x - gap,
                    cy,
                    AndroidUtilities.dp(3f).toFloat(),
                    AndroidUtilities.dp(3f).toFloat(),
                    AndroidUtilities.dp(22f).toFloat(),
                    Color.WHITE,
                )
            }
        }
        paint.color = Color.WHITE
        val halfH = min(fullH / 2f, AndroidUtilities.dp(11f) * (1f + 0.45f * track.beatPulse))
        M3ExpressiveTrack.drawThumb(cp, x, cy, AndroidUtilities.dp(2f).toFloat(), halfH, paint)
        return BitmapPair(played, rest)
    }

    /** @return {container, icon} */
    fun renderPlay(playIcon: M3PlayPauseIcon, sizeDp: Int, pulse: Float): BitmapPair {
        val size = (sizeDp * MASK_SCALE).roundToInt()
        val bg = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
        val icon = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
        val s = MASK_SCALE / AndroidUtilities.density
        val scaledSize = size / s
        val c = scaledSize / 2f
        val scale = 1f + 0.08f * pulse
        val radius = scaledSize / 2f / 1.1f
        val cb = Canvas(bg)
        cb.scale(s, s)
        paint.color = Color.WHITE
        playIcon.drawContainer(cb, c, c, radius, scale, paint)
        val ci = Canvas(icon)
        ci.scale(s, s)
        playIcon.setColorFilter(null)
        playIcon.drawIcon(ci, c, c, radius * 0.46f * scale, Color.WHITE, 255)
        return BitmapPair(bg, icon)
    }

    fun renderCover(coverBitmap: Bitmap?, colors: MusicWidgetColors, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val inset = if (Build.VERSION.SDK_INT >= 31) size * COVER_MOTION_MARGIN else 0f // no motion below 12
        val r = RectF(inset, inset, size - inset, size - inset)
        val content = size - 2f * inset
        val corner = content * 0.2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (coverBitmap != null && !coverBitmap.isRecycled) {
            val shader = BitmapShader(coverBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = max(content / coverBitmap.width.toFloat(), content / coverBitmap.height.toFloat())
            val m = Matrix()
            m.setScale(scale, scale)
            m.postTranslate(
                (size - coverBitmap.width * scale) / 2f,
                (size - coverBitmap.height * scale) / 2f,
            )
            shader.setLocalMatrix(m)
            p.shader = shader
            canvas.drawRoundRect(r, corner, corner, p)
        } else {
            // no artwork / nothing playing: a vinyl record in the widget's palette (spins while playing)
            drawVinyl(canvas, r, colors)
        }
        return out
    }

    companion object {
        const val MASK_SCALE: Float = 1.4f // px per dp of the frames
        const val COMPACT_MAX_HEIGHT_DP: Int = 200

        /**
         * Transparent margin around the cover inside its bitmap: the audio motion scales the cover up to ~1.095x,
         * shifts it by ~1.6 dp and tilts it ~1.2 deg. With 6 % on each side the moving cover always stays inside its
         * own ImageView, so the widget's padding never clips it: (1 - 2 * 0.06) * 1.095 = 0.96 < 1.
         */
        const val COVER_MOTION_MARGIN: Float = 0.06f

        fun isCompactLayout(heightDp: Int): Boolean = heightDp <= 0 || heightDp < COMPACT_MAX_HEIGHT_DP

        fun computeWaveWidthDp(widthDp: Int, compact: Boolean): Int {
            val effectiveWidth = if (widthDp <= 0) 300 else widthDp
            return (effectiveWidth - if (compact) 24 else 32).coerceIn(120, 600)
        }

        fun computeCoverSizePx(compact: Boolean, heightDp: Int): Int = if (compact) {
            160
        } else {
            ((max(120, heightDp - 190)) * 2.2f).toInt().coerceIn(240, 600)
        }

        fun computeSeekProgress(zoneIndex: Int, totalZones: Int): Float =
            (zoneIndex + 0.5f) / totalZones.toFloat()

        /** The cover's most characteristic colour (vibrant, else dominant), or 0. */
        fun seedFrom(bitmap: Bitmap): Int = try {
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()
            val vibrant = palette.vibrantSwatch
            val dominant = palette.dominantSwatch
            MusicWidgetColors.selectPaletteSeed(
                vibrantRgb = vibrant?.rgb,
                vibrantPopulation = vibrant?.population ?: 0,
                dominantRgb = dominant?.rgb,
                dominantPopulation = dominant?.population ?: 0,
            )
        } catch (e: Throwable) {
            FileLog.e(e)
            0
        }

        /**
         * Placeholder for tracks without artwork and for the empty state: a vinyl record in the widget's palette.
         * Dark body with fine concentric grooves (rotation-invariant), a soft sheen, an accent label with an inner
         * ring and two short "print" arcs (so the spin is visible) and a spindle hole in the surface colour.
         * Round with a transparent outside, so the widget can spin it with a plain view rotation.
         */
        fun drawVinyl(canvas: Canvas, r: RectF, c: MusicWidgetColors) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val cx = r.centerX()
            val cy = r.centerY()
            val radius = r.width() / 2f
            // body
            p.shader = RadialGradient(
                cx,
                cy,
                radius,
                intArrayOf(c.discBody, c.discBody, c.discEdge),
                floatArrayOf(0f, 0.82f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, radius * 0.985f, p)
            p.shader = null
            // rim: a thin accent-tinted edge so the disc separates from a dark widget surface
            val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1.5f, radius * 0.03f)
                color = c.discRim
            }
            canvas.drawCircle(cx, cy, radius * 0.985f - rim.strokeWidth / 2f, rim)
            // grooves
            val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, radius * 0.008f)
            }
            var k = 0.42f
            while (k < 0.95f) {
                groove.color = c.discGroove
                groove.alpha = (Color.alpha(c.discGroove) * (0.6f + 0.4f * sin((k * 37f).toDouble()).toFloat())).toInt()
                canvas.drawCircle(cx, cy, radius * k, groove)
                k += 0.045f
            }
            // sheen: two soft opposite highlights
            p.shader = SweepGradient(
                cx,
                cy,
                intArrayOf(0x00ffffff, c.discSheen, 0x00ffffff, 0x00ffffff, c.discSheen, 0x00ffffff, 0x00ffffff),
                floatArrayOf(0.04f, 0.12f, 0.22f, 0.54f, 0.62f, 0.72f, 1f),
            )
            canvas.drawCircle(cx, cy, radius * 0.96f, p)
            p.shader = null
            // label
            val labelRadius = radius * 0.36f
            p.shader = LinearGradient(
                cx - labelRadius,
                cy - labelRadius,
                cx + labelRadius,
                cy + labelRadius,
                c.accent,
                c.labelTo,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, labelRadius, p)
            p.shader = null
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = c.labelInk
                alpha = 110
                strokeWidth = max(1f, labelRadius * 0.05f)
            }
            canvas.drawCircle(cx, cy, labelRadius * 0.72f, ring)
            ring.alpha = 170
            ring.strokeCap = Paint.Cap.ROUND
            ring.strokeWidth = max(1.5f, labelRadius * 0.09f)
            val arc = RectF(
                cx - labelRadius * 0.52f,
                cy - labelRadius * 0.52f,
                cx + labelRadius * 0.52f,
                cy + labelRadius * 0.52f,
            )
            canvas.drawArc(arc, 200f, 70f, false, ring)
            ring.strokeWidth = max(1f, labelRadius * 0.06f)
            canvas.drawArc(arc, 290f, 25f, false, ring)
            // spindle hole
            p.color = c.surface
            canvas.drawCircle(cx, cy, labelRadius * 0.13f, p)
        }
    }
}
