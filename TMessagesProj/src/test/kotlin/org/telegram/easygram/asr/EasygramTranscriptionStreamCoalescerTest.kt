/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.junit.Assert.assertEquals
import org.junit.Test

class EasygramTranscriptionStreamCoalescerTest {

    private class FakeScheduler(var nowMs: Long = 1000L) : EasygramTranscriptionStreamCoalescer.Scheduler {
        private data class Task(val runAtMs: Long, val runnable: Runnable)
        private val tasks = ArrayList<Task>()

        override fun postDelayed(delayMs: Long, runnable: Runnable) {
            tasks.add(Task(nowMs + delayMs, runnable))
        }

        override fun removeCallbacks(runnable: Runnable) {
            tasks.removeAll { it.runnable === runnable }
        }

        fun advanceTo(targetMs: Long) {
            nowMs = targetMs
            while (true) {
                val next = tasks.filter { it.runAtMs <= nowMs }.minByOrNull { it.runAtMs } ?: break
                tasks.remove(next)
                next.runnable.run()
            }
        }

        fun pendingCount(): Int = tasks.size
    }

    @Test
    fun firstChunkEmitsImmediatelyAndSubsequentBurstsCoalesceToLatest() {
        val scheduler = FakeScheduler(1000L)
        val coalescer = EasygramTranscriptionStreamCoalescer(
            minIntervalMs = 350L,
            clock = { scheduler.nowMs },
            scheduler = scheduler,
        )
        val emitted = ArrayList<String>()

        coalescer.submitPartial(1, "Привет") { emitted.add("Привет") }
        assertEquals(listOf("Привет"), emitted)
        assertEquals(0, scheduler.pendingCount())

        scheduler.advanceTo(1050L)
        coalescer.submitPartial(1, "Привет как") { emitted.add("Привет как") }
        scheduler.advanceTo(1120L)
        coalescer.submitPartial(1, "Привет как дела") { emitted.add("Привет как дела") }
        scheduler.advanceTo(1200L)
        coalescer.submitPartial(1, "Привет как дела сегодня") { emitted.add("Привет как дела сегодня") }

        assertEquals(listOf("Привет"), emitted)
        assertEquals(1, scheduler.pendingCount())

        scheduler.advanceTo(1349L)
        assertEquals(listOf("Привет"), emitted)

        scheduler.advanceTo(1350L)
        assertEquals(listOf("Привет", "Привет как дела сегодня"), emitted)
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun identicalPartialTextIsDeduplicated() {
        val scheduler = FakeScheduler(2000L)
        val coalescer = EasygramTranscriptionStreamCoalescer(
            minIntervalMs = 350L,
            clock = { scheduler.nowMs },
            scheduler = scheduler,
        )
        val emitted = ArrayList<String>()

        coalescer.submitPartial(7, "hello") { emitted.add("hello") }
        scheduler.advanceTo(2500L)
        coalescer.submitPartial(7, "hello") { emitted.add("hello") }
        assertEquals(listOf("hello"), emitted)

        // Revised temporarily and then back to the already-emitted text before flush
        scheduler.advanceTo(2600L)
        coalescer.submitPartial(7, "hello world") { emitted.add("hello world") }
        assertEquals(listOf("hello", "hello world"), emitted)
        scheduler.advanceTo(2700L)
        coalescer.submitPartial(7, "hello world!") { emitted.add("hello world!") }
        scheduler.advanceTo(2750L)
        coalescer.submitPartial(7, "hello world") { emitted.add("hello world") }
        scheduler.advanceTo(3000L)
        assertEquals(listOf("hello", "hello world"), emitted)
    }

    @Test
    fun cancelDropsPendingPartialAndResetsNextSession() {
        val scheduler = FakeScheduler(5000L)
        val coalescer = EasygramTranscriptionStreamCoalescer(
            minIntervalMs = 350L,
            clock = { scheduler.nowMs },
            scheduler = scheduler,
        )
        val emitted = ArrayList<String>()

        coalescer.submitPartial(42, "one") { emitted.add("one") }
        scheduler.advanceTo(5050L)
        coalescer.submitPartial(42, "one two") { emitted.add("one two") }
        assertEquals(1, scheduler.pendingCount())

        coalescer.cancel(42)
        assertEquals(0, scheduler.pendingCount())

        scheduler.advanceTo(6000L)
        assertEquals(listOf("one"), emitted)

        // New transcription session for the same key emits immediately again
        coalescer.submitPartial(42, "fresh") { emitted.add("fresh") }
        assertEquals(listOf("one", "fresh"), emitted)
    }

    @Test
    fun emptyOrNullPartialIgnoredAndKeysAreIndependent() {
        val scheduler = FakeScheduler(100L)
        val coalescer = EasygramTranscriptionStreamCoalescer(
            minIntervalMs = 350L,
            clock = { scheduler.nowMs },
            scheduler = scheduler,
        )
        val emitted = ArrayList<String>()

        coalescer.submitPartial(1, null) { emitted.add("null") }
        coalescer.submitPartial(1, "") { emitted.add("empty") }
        assertEquals(emptyList<String>(), emitted)

        coalescer.submitPartial(1, "a") { emitted.add("1:a") }
        coalescer.submitPartial(2, "b") { emitted.add("2:b") }
        assertEquals(listOf("1:a", "2:b"), emitted)
    }
}
