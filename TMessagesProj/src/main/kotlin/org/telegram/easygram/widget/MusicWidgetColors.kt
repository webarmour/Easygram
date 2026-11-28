/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.widget

import android.content.Context
import android.os.Build
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The whole music widget palette derived from one seed colour (the cover's, else the system accent):
 * tones of the same hue for surface / chips / accent / track / text, dark or light with the system theme.
 */
internal class MusicWidgetColors private constructor(
    val surface: Int,
    val container: Int,
    val accent: Int,
    val onAccent: Int,
    val accentContainer: Int,
    val track: Int,
    val text: Int,
    val textSecondary: Int,
    val discBody: Int,
    val discEdge: Int,
    val discGroove: Int,
    val discSheen: Int,
    val discRim: Int,
    val labelTo: Int,
    val labelInk: Int,
) {
    companion object {
        const val DEFAULT_SEED_COLOR: Int = 0xff2f7dd6.toInt()

        fun fromContext(context: Context, night: Boolean, seed: Int): MusicWidgetColors {
            val resolvedSeed = if (seed != 0) {
                seed
            } else if (Build.VERSION.SDK_INT >= 31) {
                context.getColor(android.R.color.system_accent1_500)
            } else {
                DEFAULT_SEED_COLOR
            }
            return fromSeed(resolvedSeed, night)
        }

        fun fromSeed(seed: Int, night: Boolean): MusicWidgetColors {
            val hsl = FloatArray(3)
            colorToHsl(seed, hsl)
            val h = hsl[0]
            val sat = hsl[1]
            val grey = sat < 0.12f || hsl[2] < 0.06f || hsl[2] > 0.96f // b/w covers: stay neutral
            val sMain = if (grey) 0.06f else max(0.45f, min(0.8f, sat))
            val sSoft = if (grey) 0.04f else max(0.18f, min(0.4f, sat * 0.6f))
            return if (night) {
                val accent = hsl(h, sMain, 0.76f)
                val onAccent = hsl(h, sMain, 0.16f)
                MusicWidgetColors(
                    surface = hsl(h, sSoft, 0.12f),
                    container = hsl(h, sSoft, 0.2f),
                    accent = accent,
                    onAccent = onAccent,
                    accentContainer = hsl(h, sMain * 0.8f, 0.3f),
                    track = hsl(h, sSoft, 0.34f),
                    text = hsl(h, sSoft * 0.5f, 0.95f),
                    textSecondary = hsl(h, sSoft * 0.6f, 0.72f),
                    discBody = hsl(h, sSoft * 0.7f, 0.07f),
                    discEdge = hsl(h, sSoft * 0.7f, 0.11f),
                    discGroove = 0x14ffffff,
                    discSheen = 0x2effffff,
                    discRim = setAlpha(accent, 0x70),
                    labelTo = hsl(h + 38f, sMain, 0.62f),
                    labelInk = onAccent,
                )
            } else {
                val accent = hsl(h, sMain, 0.4f)
                MusicWidgetColors(
                    surface = hsl(h, sSoft, 0.94f),
                    container = hsl(h, sSoft, 0.86f),
                    accent = accent,
                    onAccent = 0xffffffff.toInt(),
                    accentContainer = hsl(h, sMain * 0.8f, 0.84f),
                    track = hsl(h, sSoft, 0.76f),
                    text = hsl(h, sSoft * 0.6f, 0.12f),
                    textSecondary = hsl(h, sSoft * 0.6f, 0.36f),
                    discBody = hsl(h, sSoft * 0.8f, 0.15f),
                    discEdge = hsl(h, sSoft * 0.8f, 0.2f),
                    discGroove = 0x18ffffff,
                    discSheen = 0x38ffffff,
                    discRim = setAlpha(accent, 0x55),
                    labelTo = hsl(h + 38f, sMain, 0.5f),
                    labelInk = 0xffffffff.toInt(),
                )
            }
        }

        /** Prefer the vibrant swatch only if it is reasonably present on the cover. */
        fun selectPaletteSeed(
            vibrantRgb: Int?,
            vibrantPopulation: Int,
            dominantRgb: Int?,
            dominantPopulation: Int,
        ): Int {
            val useDominant = vibrantRgb == null || (dominantRgb != null && vibrantPopulation < dominantPopulation / 6)
            return if (useDominant) dominantRgb ?: 0 else vibrantRgb
        }

        internal fun colorToHsl(color: Int, outHsl: FloatArray) {
            val rf = ((color ushr 16) and 0xFF) / 255f
            val gf = ((color ushr 8) and 0xFF) / 255f
            val bf = (color and 0xFF) / 255f

            val maxVal = max(rf, max(gf, bf))
            val minVal = min(rf, min(gf, bf))
            val deltaMaxMin = maxVal - minVal

            var h: Float
            val s: Float
            val l = (maxVal + minVal) / 2f

            if (maxVal == minVal) {
                h = 0f
                s = 0f
            } else {
                h = when (maxVal) {
                    rf -> ((gf - bf) / deltaMaxMin) % 6f
                    gf -> ((bf - rf) / deltaMaxMin) + 2f
                    else -> ((rf - gf) / deltaMaxMin) + 4f
                }
                s = deltaMaxMin / (1f - abs(2f * l - 1f))
            }

            h = (h * 60f) % 360f
            if (h < 0f) {
                h += 360f
            }

            outHsl[0] = h.coerceIn(0f, 360f)
            outHsl[1] = s.coerceIn(0f, 1f)
            outHsl[2] = l.coerceIn(0f, 1f)
        }

        internal fun hsl(h: Float, s: Float, l: Float): Int {
            val hue = ((h % 360f) + 360f) % 360f
            val sat = s.coerceIn(0f, 1f)
            val lit = l.coerceIn(0f, 1f)

            val c = (1f - abs(2f * lit - 1f)) * sat
            val m = lit - 0.5f * c
            val x = c * (1f - abs((hue / 60f) % 2f - 1f))

            val hueSegment = (hue / 60f).toInt()
            var r = 0
            var g = 0
            var b = 0
            when (hueSegment) {
                0 -> {
                    r = (255f * (c + m)).roundToInt()
                    g = (255f * (x + m)).roundToInt()
                    b = (255f * m).roundToInt()
                }
                1 -> {
                    r = (255f * (x + m)).roundToInt()
                    g = (255f * (c + m)).roundToInt()
                    b = (255f * m).roundToInt()
                }
                2 -> {
                    r = (255f * m).roundToInt()
                    g = (255f * (c + m)).roundToInt()
                    b = (255f * (x + m)).roundToInt()
                }
                3 -> {
                    r = (255f * m).roundToInt()
                    g = (255f * (x + m)).roundToInt()
                    b = (255f * (c + m)).roundToInt()
                }
                4 -> {
                    r = (255f * (x + m)).roundToInt()
                    g = (255f * m).roundToInt()
                    b = (255f * (c + m)).roundToInt()
                }
                5, 6 -> {
                    r = (255f * (c + m)).roundToInt()
                    g = (255f * m).roundToInt()
                    b = (255f * (x + m)).roundToInt()
                }
            }

            r = r.coerceIn(0, 255)
            g = g.coerceIn(0, 255)
            b = b.coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        internal fun setAlpha(color: Int, alpha: Int): Int {
            require(alpha in 0..255) { "alpha must be between 0 and 255." }
            return (color and 0x00FFFFFF) or (alpha shl 24)
        }
    }
}
