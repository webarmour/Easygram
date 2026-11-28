/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e

import android.os.SystemClock
import org.telegram.messenger.MediaController
import org.telegram.ui.Components.VideoPlayer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Drum-hit / energy follower for the currently playing audio (used by the Material 3 Expressive UI).
 *
 * Fed from the audio player's FFT tap (`VideoPlayer.VisualizerBufferSink`) through
 * [DrumOnsetDetector]: separate kick / snare / hat hits plus a continuous bass + loudness level.
 * Results are queued with their media time and applied when the player actually plays that moment.
 *
 * [pulse] is the combined "bump": a kick pushes hardest and longest, a snare clearly but shorter,
 * hats only add a light flicker. [energy] lets elements breathe with the loudness.
 *
 * The analysis only runs while some M3E element is visible and asks for it ([markInterest]).
 * All public methods are called on the main thread.
 */
class MusicBeatTracker internal constructor(
    private val timeSource: TimeSource
) {

    constructor() : this(SystemTimeSource)

    @Volatile
    private var lastInterestTime: Long = 0L

    private var currentEnergy: Float = 0f
    private var lastFrameTime: Long = 0L
    private val hitTime = LongArray(INSTRUMENTS)
    private val hitStrength = FloatArray(INSTRUMENTS)

    // analysis results waiting for their moment in the audible playback timeline
    private val qTime = LongArray(QUEUE_MAX)
    private val qLevel = FloatArray(QUEUE_MAX)
    private val qBass = FloatArray(QUEUE_MAX)
    private var currentBass: Float = 0f
    private val qHits = Array(QUEUE_MAX) { FloatArray(INSTRUMENTS) }
    private var qHead: Int = 0
    private var qSize: Int = 0
    private var generation: Int = -1
    private var basePositionMs: Long = -1L

    /** UI elements call this every frame they want beat data; keeps the analysis enabled. */
    fun markInterest() {
        lastInterestTime = timeSource.elapsedRealtime()
    }

    /** Whether the audio thread should spend time feeding us. Any thread. */
    fun isActive(): Boolean =
        timeSource.elapsedRealtime() - lastInterestTime < INTEREST_TIMEOUT_MS

    /** Main thread: the audio stream was flushed (start / seek); anchor the timeline to the player position. */
    fun onStreamReset(source: VideoPlayer?, generation: Int) {
        if (!MediaController.getInstance().isCurrentAudioPlayer(source)) {
            return // flush of a released / previous player
        }
        resetTimeline(generation, timeSource.audioPositionMs())
    }

    internal fun resetTimeline(generation: Int, positionMs: Long) {
        this.generation = generation
        this.basePositionMs = max(0L, positionMs)
        qHead = 0
        qSize = 0
    }

    /** Main thread: an analysis window at [offsetMs] of media time since the last stream reset. */
    fun enqueue(
        generation: Int,
        offsetMs: Long,
        level: Float,
        bassLevel: Float,
        kick: Float,
        snare: Float,
        hat: Float
    ) {
        if (generation != this.generation || basePositionMs < 0L) {
            return
        }
        if (qSize == QUEUE_MAX) { // drop oldest
            qHead = (qHead + 1) % QUEUE_MAX
            qSize--
        }
        val i = (qHead + qSize) % QUEUE_MAX
        qTime[i] = basePositionMs + offsetMs
        qLevel[i] = level
        qBass[i] = bassLevel
        val hits = qHits[i]
        hits[0] = kick
        hits[1] = snare
        hits[2] = hat
        qSize++
    }

    /** Applies every queued window whose media time has been reached by the audible playback position. */
    private fun pump() {
        if (qSize == 0) return
        val position = timeSource.audioPositionMs()
        if (position < 0L) return
        // Self-heal: the decoder is never more than ~1-2 s ahead of what is heard. A head far in the future
        // means the anchor is wrong (player switched / position read too early) -> re-anchor to "now".
        val ahead = qTime[qHead] - position
        if (ahead > 2500L) {
            var i = qHead
            for (k in 0 until qSize) {
                qTime[i] -= ahead
                i = (i + 1) % QUEUE_MAX
            }
            basePositionMs -= ahead
        }
        val now = timeSource.elapsedRealtime()
        while (qSize > 0 && qTime[qHead] <= position) {
            val late = position - qTime[qHead]
            lastFrameTime = now
            // fast attack, slower release
            val level = qLevel[qHead]
            currentEnergy += (level - currentEnergy) * if (level > currentEnergy) 0.5f else 0.15f
            val b = qBass[qHead]
            currentBass += (b - currentBass) * if (b > currentBass) 0.35f else 0.2f
            if (late <= 250L) { // too late to show a hit -> keep only the level
                val hits = qHits[qHead]
                for (k in 0 until INSTRUMENTS) {
                    if (hits[k] > 0f) {
                        // the hit happened `late` ms ago in the audio; age the pulse accordingly
                        hitTime[k] = now - late
                        hitStrength[k] = hits[k]
                    }
                }
            }
            qHead = (qHead + 1) % QUEUE_MAX
            qSize--
        }
    }

    /** 0..1 pulse of one instrument ([DrumOnsetDetector.KICK], [DrumOnsetDetector.SNARE], [DrumOnsetDetector.HAT]). */
    fun getHit(instrument: Int): Float {
        pump()
        return hitValue(instrument, timeSource.elapsedRealtime())
    }

    private fun hitValue(k: Int, now: Long): Float {
        if (hitTime[k] == 0L) return 0f
        var t = now - hitTime[k]
        if (t < 0L) t = 0L
        if (t > 1000L) return 0f
        return hitStrength[k] * exp((-t / DECAY_MS[k]).toDouble()).toFloat()
    }

    /** 0..1 combined bump: kick strongest, snare medium, hats a light flicker. */
    val pulse: Float
        get() {
            pump()
            val now = timeSource.elapsedRealtime()
            var sum = 0f
            for (k in 0 until INSTRUMENTS) {
                sum += WEIGHT[k] * hitValue(k, now)
            }
            return min(1f, sum)
        }

    /**
     * 0..1 "bass buzz": how heavy the low end (40..160 Hz) is right now, by absolute level, so only a really
     * heavy bass (sustained 808, saw bass) makes elements tremble and a quiet intro bass doesn't.
     */
    val bassTremble: Float
        get() {
            pump()
            val stale = timeSource.elapsedRealtime() - lastFrameTime
            var v = max(0f, min(1f, currentBass)) // already gated by absolute bass level on the audio thread
            if (stale > 300L) {
                v *= max(0f, 1f - (stale - 300L) / 300f)
            }
            return v
        }

    /** 0..1: smoothed loudness relative to the recent peak; fades out when no audio is analysed. */
    val energy: Float
        get() {
            pump()
            val stale = timeSource.elapsedRealtime() - lastFrameTime
            if (stale > 300L) {
                return max(0f, currentEnergy * (1f - (stale - 300L) / 500f))
            }
            return currentEnergy
        }

    internal interface TimeSource {
        fun elapsedRealtime(): Long
        fun audioPositionMs(): Long
    }

    private object SystemTimeSource : TimeSource {
        override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
        override fun audioPositionMs(): Long = MediaController.getInstance().audioPlayerPositionMs
    }

    companion object {
        private val instance = MusicBeatTracker()

        @JvmStatic
        fun getInstance(): MusicBeatTracker = instance

        private const val INTEREST_TIMEOUT_MS = 1500L

        // per instrument: weight in the combined pulse and decay time
        private val WEIGHT = floatArrayOf(1.0f, 0.65f, 0.2f) // kick, snare, hat
        private val DECAY_MS = floatArrayOf(170f, 120f, 70f)
        private const val INSTRUMENTS = 3
        private const val QUEUE_MAX = 512
    }
}
