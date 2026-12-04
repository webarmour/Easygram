/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.settings

import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.UserConfig
import kotlin.math.max
import kotlin.math.min

/**
 * Persists custom ordering of activated Telegram accounts by reassigning strictly increasing
 * [UserConfig.loginTime] values, which every upstream account selector sorts by.
 */
object AccountOrderHelper {

    /**
     * Given the current `loginTime` values of a set of accounts, returns strictly increasing values
     * of the same size so assigning them in the new account order preserves ascending order across
     * all selectors without overflowing [Int.MAX_VALUE].
     */
    internal fun computeReorderedLoginTimes(currentTimes: List<Int>): List<Int> {
        val count = currentTimes.size
        if (count <= 1) {
            return currentTimes.toList()
        }
        val sorted = currentTimes.sorted()
        val maxStart = Int.MAX_VALUE - (count - 1)
        val result = ArrayList<Int>(count)
        var prev = min(sorted[0], maxStart)
        result.add(prev)
        for (i in 1 until count) {
            val maxAllowed = Int.MAX_VALUE - (count - 1 - i)
            val candidate = min(sorted[i], maxAllowed)
            val next = max(candidate, prev + 1)
            result.add(next)
            prev = next
        }
        return result
    }

    /**
     * Applies [orderedAccounts] as the persistent order of activated accounts.
     */
    @JvmStatic
    fun applyOrder(orderedAccounts: List<Int>) {
        if (orderedAccounts.size <= 1) {
            return
        }
        val currentTimes = orderedAccounts.map { UserConfig.getInstance(it).loginTime }
        val newTimes = computeReorderedLoginTimes(currentTimes)
        var changed = false
        for (i in orderedAccounts.indices) {
            val config = UserConfig.getInstance(orderedAccounts[i])
            if (config.loginTime != newTimes[i]) {
                config.loginTime = newTimes[i]
                config.saveConfig(false)
                changed = true
            }
        }
        if (changed) {
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.mainUserInfoChanged)
        }
    }
}
