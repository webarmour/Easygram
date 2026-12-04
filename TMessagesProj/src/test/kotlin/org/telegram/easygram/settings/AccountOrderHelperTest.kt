/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountOrderHelperTest {

    @Test
    fun computeReorderedLoginTimes_emptyAndSingleUnchanged() {
        assertEquals(emptyList<Int>(), AccountOrderHelper.computeReorderedLoginTimes(emptyList()))
        assertEquals(listOf(1000), AccountOrderHelper.computeReorderedLoginTimes(listOf(1000)))
    }

    @Test
    fun computeReorderedLoginTimes_sortsDistinctValuesAscending() {
        assertEquals(
            listOf(100, 200, 300),
            AccountOrderHelper.computeReorderedLoginTimes(listOf(300, 100, 200))
        )
    }

    @Test
    fun computeReorderedLoginTimes_breaksDuplicatesStrictlyIncreasing() {
        val result = AccountOrderHelper.computeReorderedLoginTimes(listOf(500, 500, 500, 501))
        assertEquals(4, result.size)
        for (i in 1 until result.size) {
            assertTrue("Expected strictly increasing times: $result", result[i] > result[i - 1])
        }
    }

    @Test
    fun computeReorderedLoginTimes_avoidsIntMaxOverflow() {
        val result = AccountOrderHelper.computeReorderedLoginTimes(
            listOf(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE - 1)
        )
        assertEquals(listOf(Int.MAX_VALUE - 2, Int.MAX_VALUE - 1, Int.MAX_VALUE), result)
    }
}
