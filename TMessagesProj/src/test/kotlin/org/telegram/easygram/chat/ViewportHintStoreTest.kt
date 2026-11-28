/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportHintStoreTest {

    private class FakeStorage(initial: Map<String, Any?> = emptyMap()) :
        ViewportHintStore.EntryStorage {
        val map = HashMap<String, Any?>(initial)

        override fun loadAll(): Map<String, Any?> = HashMap(map)

        override fun putLong(key: String, value: Long) {
            map[key] = value
        }

        override fun remove(key: String) {
            map.remove(key)
        }

        override fun removeAll(keys: Collection<String>) {
            for (key in keys) {
                map.remove(key)
            }
        }
    }

    @Test
    fun keysIsolateAccountsAndScopes() {
        assertEquals("d_0_-100123", ViewportHintStore.scopeKey(0, -100123L))
        assertEquals("d_1_-100123", ViewportHintStore.scopeKey(1, -100123L))
        assertEquals("s_2", ViewportHintStore.queryKey(2))
    }

    @Test
    fun markAndExpireRemovesEntryFromMapAndStorage() {
        val storage = FakeStorage()
        val entries = ViewportHintStore.TimedEntryMap(storage)
        val key = ViewportHintStore.scopeKey(0, -100555L)
        val start = 1_000_000L

        assertFalse(entries.isActive(key, start))
        entries.mark(key, start)
        assertTrue(entries.isActive(key, start + ViewportHintStore.WINDOW_MS - 1L))
        assertEquals(start + ViewportHintStore.WINDOW_MS, storage.map[key])

        assertFalse(entries.isActive(key, start + ViewportHintStore.WINDOW_MS))
        assertFalse(storage.map.containsKey(key))
    }

    @Test
    fun backwardClockJumpClampsExpirationToWindow() {
        val storage = FakeStorage()
        val entries = ViewportHintStore.TimedEntryMap(storage)
        val key = ViewportHintStore.queryKey(0)
        val futureNow = 10_000_000_000L
        entries.mark(key, futureNow)

        val jumpedBackNow = futureNow - ViewportHintStore.DRIFT_TOLERANCE_MS - 10_000L
        assertTrue(entries.isActive(key, jumpedBackNow))
        assertEquals(jumpedBackNow + ViewportHintStore.WINDOW_MS, storage.map[key])
    }

    @Test
    fun initialLoadPrunesExpiredEntriesAndKeepsActiveOnes() {
        val now = 5_000_000L
        val expiredKey = ViewportHintStore.scopeKey(0, 1L)
        val activeKey = ViewportHintStore.scopeKey(0, 2L)
        val storage = FakeStorage(
            mapOf(
                expiredKey to (now - 1L),
                activeKey to (now + 60_000L),
                "corrupted" to "not-a-long"
            )
        )
        val entries = ViewportHintStore.TimedEntryMap(storage)

        assertTrue(entries.isActive(activeKey, now))
        assertFalse(entries.isActive(expiredKey, now))
        assertFalse(storage.map.containsKey(expiredKey))
        assertEquals(now + 60_000L, storage.map[activeKey])
    }
}
