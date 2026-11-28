/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import java.util.Arrays
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Per-instrument onset detector for the Material 3 Expressive UI. Pure Kotlin, runs on the audio thread.
 *
 * Reacts only to what is actually in the audio (no tempo grid). Input: the log-magnitude spectrum of each
 * 1024-sample window. For every band it computes the per-bin positive spectral flux (sum over bins of the
 * rise since the previous window) - unlike a band average this still shows a kick on top of a loud,
 * sustained 808 - and fires on local flux peaks that exceed a robust adaptive threshold
 * (median + k * mean absolute deviation over the last ~1.5 s).
 *
 * - kick:  40..250 Hz (fundamental + punch)
 * - snare: crack 1.5..6 kHz and body 180..400 Hz rising together (geometric mean)
 * - clap:  a 1..6 kHz burst on its own (claps have no body), unless the rise is hat-dominated;
 *          reported on the SNARE channel
 * - hat:   6..12 kHz
 *
 * Peak picking needs one window of look-ahead, so results describe the previous window:
 * [process] returns hits for the window passed in the call before.
 */
class DrumOnsetDetector {

    private val kick = Band(4.5f, 110L)
    private val snare = Band(4.0f, 110L)
    private val hat = Band(4.0f, 65L)
    // clap: a bright noise burst with no body - detected on the mid band alone, rejected if it is hat-dominated
    private val clap = Band(4.5f, 110L)

    private val out = FloatArray(3)
    private var prev: FloatArray? = null
    private var binHz: Float = 0f

    fun reset() {
        kick.reset()
        snare.reset()
        hat.reset()
        clap.reset()
        prev = null
    }

    /**
     * @param timeMs media time of this window
     * @param logMag log1p magnitude per FFT bin of this window (not retained)
     * @param binHz  width of one bin
     * @return strengths `{kick, snare, hat}` of the PREVIOUS window, each 0 or 0.3..1 (reused array)
     */
    fun process(timeMs: Long, logMag: FloatArray, binHz: Float): FloatArray {
        out[0] = 0f
        out[1] = 0f
        out[2] = 0f
        val prevArr = prev
        if (prevArr == null || prevArr.size != logMag.size) {
            prev = logMag.clone()
            this.binHz = binHz
            return out
        }
        this.binHz = binHz
        val fk = flux(logMag, prevArr, 40f, 250f)
        val fs = sqrt((flux(logMag, prevArr, 1500f, 6000f) * flux(logMag, prevArr, 180f, 400f)).toDouble()).toFloat()
        val fh = flux(logMag, prevArr, 6000f, 12000f)
        val fm = flux(logMag, prevArr, 1000f, 6000f)
        // per-bin normalisation: the hat band has fewer bins than the clap band
        val hatDominance =
            (fh / max(1, binsOf(6000f, 12000f, logMag.size))) /
                (fm / max(1, binsOf(1000f, 6000f, logMag.size)) + 1e-4f)
        System.arraycopy(logMag, 0, prevArr, 0, logMag.size)

        out[KICK] = kick.push(timeMs, fk)
        val snareHit = snare.push(timeMs, fs)
        val clapHit = clap.push(timeMs, if (hatDominance > 1.5f) 0f else fm)
        out[SNARE] = max(snareHit, clapHit) // snare and clap share the "backbeat" reaction
        out[HAT] = hat.push(timeMs, fh)
        return out
    }

    private fun binsOf(fromHz: Float, toHz: Float, length: Int): Int {
        val from = max(1, (fromHz / binHz).roundToInt())
        val to = min(length - 1, (toHz / binHz).roundToInt())
        return to - from + 1
    }

    private fun flux(m: FloatArray, prevArr: FloatArray, fromHz: Float, toHz: Float): Float {
        val from = max(1, (fromHz / binHz).roundToInt())
        val to = min(m.size - 1, (toHz / binHz).roundToInt())
        var s = 0f
        for (i in from..to) {
            val d = m[i] - prevArr[i]
            if (d > 0f) s += d
        }
        return s
    }

    private class Band(
        private val k: Float,
        private val refractoryMs: Long
    ) {
        private val history = FloatArray(HISTORY)
        private val sorted = FloatArray(HISTORY)
        private var count: Int = 0
        private var pos: Int = 0

        // the candidate (previous window) waiting for its right neighbour
        private var candFlux: Float = 0f
        private var beforeCand: Float = 0f
        private var candTime: Long = 0L
        private var hasCand: Boolean = false
        private var lastOnset: Long = -100000L

        fun reset() {
            count = 0
            pos = 0
            hasCand = false
            beforeCand = 0f
            lastOnset = -100000L
        }

        /** Adds this window's flux; decides whether the previous window was an onset. */
        fun push(time: Long, flux: Float): Float {
            var result = 0f
            if (hasCand && count >= HISTORY / 2) {
                // threshold from the history before the candidate
                val n = count
                System.arraycopy(history, 0, sorted, 0, n)
                Arrays.sort(sorted, 0, n)
                val median = sorted[n / 2]
                var mad = 0f
                for (i in 0 until n) {
                    mad += abs(sorted[i] - median)
                }
                mad = mad / n + 1e-4f
                val isPeak = candFlux >= beforeCand && candFlux >= flux
                if (isPeak && candFlux > median + k * mad && candTime - lastOnset >= refractoryMs) {
                    lastOnset = candTime
                    result = max(0.3f, min(1f, (candFlux - median) / (2f * k * mad)))
                }
            }
            if (hasCand) {
                history[pos] = candFlux
                pos = (pos + 1) % HISTORY
                if (count < HISTORY) count++
                beforeCand = candFlux
            }
            candFlux = flux
            candTime = time
            hasCand = true
            return result
        }
    }

    companion object {
        const val KICK = 0
        const val SNARE = 1
        const val HAT = 2

        private const val HISTORY = 65 // ~1.5 s of windows
    }
}
