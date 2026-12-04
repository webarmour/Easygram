/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Coalesces high-frequency partial transcription chunks (from Telegram's DictationAsr native loop or
 * streaming Easygram models) so the chat list updates smoothly without thrashing RecyclerView layout
 * or interrupting ChatListItemAnimator transitions.
 *
 * - The first non-empty partial chunk for a message key is emitted immediately (0 ms delay) so opening
 *   a transcription feels instant.
 * - Subsequent partial chunks are coalesced to at most one UI dispatch per [minIntervalMs] (default
 *   350 ms — safely above ChatListItemAnimator's 250 ms move animation duration).
 * - Consecutive identical partial texts are deduplicated.
 * - [cancel] immediately discards any queued partial chunk (called on finalization, stop, or failure)
 *   so a delayed partial update can never overwrite a final or cancelled transcription.
 */
class EasygramTranscriptionStreamCoalescer @JvmOverloads constructor(
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    private val clock: () -> Long = { SystemClock.uptimeMillis() },
    private val scheduler: Scheduler = MainThreadScheduler,
) {
    interface Scheduler {
        fun postDelayed(delayMs: Long, runnable: Runnable)
        fun removeCallbacks(runnable: Runnable)
    }

    private object MainThreadScheduler : Scheduler {
        private val handler by lazy { Handler(Looper.getMainLooper()) }
        override fun postDelayed(delayMs: Long, runnable: Runnable) {
            handler.postDelayed(runnable, delayMs)
        }

        override fun removeCallbacks(runnable: Runnable) {
            handler.removeCallbacks(runnable)
        }
    }

    private class Entry(
        var lastEmitTimeMs: Long = Long.MIN_VALUE,
        var lastEmittedText: String? = null,
        var pendingText: String? = null,
        var pendingDispatch: Runnable? = null,
        var scheduledRunnable: Runnable? = null,
    )

    private val entries = HashMap<Int, Entry>()

    /**
     * Submits a partial transcription update for [key]. Must be invoked on the UI thread.
     */
    fun submitPartial(key: Int, text: String?, dispatch: Runnable) {
        if (text.isNullOrEmpty()) {
            return
        }
        val now = clock()
        val entry = entries.getOrPut(key) { Entry() }

        if (entry.scheduledRunnable != null) {
            if (text == entry.pendingText) {
                return
            }
            entry.pendingText = text
            entry.pendingDispatch = dispatch
            return
        }
        if (text == entry.lastEmittedText) {
            return
        }

        val elapsed = if (entry.lastEmitTimeMs == Long.MIN_VALUE) minIntervalMs else now - entry.lastEmitTimeMs
        if (elapsed >= minIntervalMs) {
            entry.lastEmitTimeMs = now
            entry.lastEmittedText = text
            dispatch.run()
            return
        }

        val delay = (minIntervalMs - elapsed).coerceAtLeast(1L)
        entry.pendingText = text
        entry.pendingDispatch = dispatch
        val fire = Runnable {
            val current = entries[key] ?: return@Runnable
            val toRun = current.pendingDispatch
            val emittedText = current.pendingText
            current.scheduledRunnable = null
            current.pendingDispatch = null
            current.pendingText = null
            if (toRun != null && emittedText != null && emittedText != current.lastEmittedText) {
                current.lastEmitTimeMs = clock()
                current.lastEmittedText = emittedText
                toRun.run()
            }
        }
        entry.scheduledRunnable = fire
        scheduler.postDelayed(delay, fire)
    }

    /**
     * Cancels any queued partial dispatch and clears coalescing state for [key].
     */
    fun cancel(key: Int) {
        val entry = entries.remove(key) ?: return
        entry.scheduledRunnable?.let { scheduler.removeCallbacks(it) }
        entry.scheduledRunnable = null
        entry.pendingDispatch = null
        entry.pendingText = null
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 350L

        @JvmField
        val shared = EasygramTranscriptionStreamCoalescer()
    }
}
