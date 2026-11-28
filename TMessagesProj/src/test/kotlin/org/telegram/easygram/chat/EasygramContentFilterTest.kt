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

class EasygramContentFilterTest {

    private class FakeBackend(initial: Map<String, Any?> = emptyMap()) :
        EasygramContentFilter.KeyValueBackend {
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
    fun keysIsolateAccountsAndDialogs() {
        assertEquals("d_0_-100123", EasygramContentFilter.dialogKey(0, -100123L))
        assertEquals("d_1_-100123", EasygramContentFilter.dialogKey(1, -100123L))
        assertEquals("s_2", EasygramContentFilter.searchKey(2))
    }

    @Test
    fun markAndExpireRemovesKeyFromStoreAndBackend() {
        val backend = FakeBackend()
        val store = EasygramContentFilter.FilterStateStore(backend)
        val key = EasygramContentFilter.dialogKey(0, -100555L)
        val start = 1_000_000L

        assertFalse(store.isKeyActive(key, start))
        store.markKey(key, start)
        assertTrue(store.isKeyActive(key, start + EasygramContentFilter.TTL_MS - 1L))
        assertEquals(start + EasygramContentFilter.TTL_MS, backend.map[key])

        assertFalse(store.isKeyActive(key, start + EasygramContentFilter.TTL_MS))
        assertFalse(backend.map.containsKey(key))
    }

    @Test
    fun backwardClockJumpClampsExpirationToTtl() {
        val backend = FakeBackend()
        val store = EasygramContentFilter.FilterStateStore(backend)
        val key = EasygramContentFilter.searchKey(0)
        val futureNow = 10_000_000_000L
        store.markKey(key, futureNow)

        val jumpedBackNow = futureNow - EasygramContentFilter.CLOCK_TOLERANCE_MS - 10_000L
        assertTrue(store.isKeyActive(key, jumpedBackNow))
        assertEquals(jumpedBackNow + EasygramContentFilter.TTL_MS, backend.map[key])
    }

    @Test
    fun initialLoadPrunesExpiredEntriesAndKeepsActiveOnes() {
        val now = 5_000_000L
        val expiredKey = EasygramContentFilter.dialogKey(0, 1L)
        val activeKey = EasygramContentFilter.dialogKey(0, 2L)
        val backend = FakeBackend(
            mapOf(
                expiredKey to (now - 1L),
                activeKey to (now + 60_000L),
                "corrupted" to "not-a-long"
            )
        )
        val store = EasygramContentFilter.FilterStateStore(backend)

        assertTrue(store.isKeyActive(activeKey, now))
        assertFalse(store.isKeyActive(expiredKey, now))
        assertFalse(backend.map.containsKey(expiredKey))
        assertEquals(now + 60_000L, backend.map[activeKey])
    }
}
