/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import org.junit.Assert.assertEquals
import org.junit.Test
import org.telegram.easygram.settings.EasygramPreferences
import org.telegram.easygram.settings.MainTabsConfigHelper

class PhotoMenuAndMainTabsTest {

    @Test
    fun photoMenuCustomizer_findsFirstMatchingCustomViewByIdentity() {
        val header = Any()
        val itemA = Any()
        val itemB = Any()
        val footer = Any()

        assertEquals(
            1,
            PhotoMenuCustomizer.findFirstCustomChildIndex(
                children = listOf(header, itemA, itemB, footer),
                customViews = listOf(itemB, itemA),
            ),
        )
        assertEquals(
            -1,
            PhotoMenuCustomizer.findFirstCustomChildIndex(
                children = listOf(header, footer),
                customViews = listOf(itemA),
            ),
        )
    }

    @Test
    fun photoMenuCustomizer_resolvesOrderedAvailableMenuIds() {
        val order = listOf(7, 0, 3, 2, 1)
        val available = setOf(100, 102, 107)
        val ordered = PhotoMenuCustomizer.resolveOrderedMenuIds(order, available) { idx -> 100 + idx }
        assertEquals(listOf(107, 100, 102), ordered)
    }

    @Test
    fun mainTabsConfigHelper_computeActiveTabsFiltersAndFallsBackToChats() {
        val order = listOf(
            EasygramPreferences.INDEX_PROFILE,
            EasygramPreferences.INDEX_CHATS,
            EasygramPreferences.INDEX_CALLS,
            EasygramPreferences.INDEX_SETTINGS,
        )
        val enabled = setOf(EasygramPreferences.INDEX_PROFILE, EasygramPreferences.INDEX_SETTINGS)
        assertEquals(
            listOf(EasygramPreferences.INDEX_PROFILE, EasygramPreferences.INDEX_SETTINGS),
            MainTabsConfigHelper.computeActiveTabs(order) { it in enabled },
        )

        // All disabled falls back to Chats
        assertEquals(
            listOf(EasygramPreferences.INDEX_CHATS),
            MainTabsConfigHelper.computeActiveTabs(order) { false },
        )
    }

    @Test
    fun mainTabsConfigHelper_resolvesStartAndRebuildPositions() {
        val active = listOf(
            EasygramPreferences.INDEX_CONTACTS,
            EasygramPreferences.INDEX_CHATS,
            EasygramPreferences.INDEX_SETTINGS,
        )
        assertEquals(1, MainTabsConfigHelper.resolveStartPosition(active))
        assertEquals(EasygramPreferences.INDEX_SETTINGS, MainTabsConfigHelper.resolveSelectedTabIndex(active, 2))
        assertEquals(EasygramPreferences.INDEX_CHATS, MainTabsConfigHelper.resolveSelectedTabIndex(active, 99))
        assertEquals(EasygramPreferences.INDEX_CHATS, MainTabsConfigHelper.resolveSelectedTabIndex(active, -1))

        // Previously selected tab still present -> keeps its new position
        assertEquals(2, MainTabsConfigHelper.resolvePositionAfterRebuild(active, EasygramPreferences.INDEX_SETTINGS))
        // Previously selected tab hidden -> falls back to start position (Chats at index 1)
        assertEquals(1, MainTabsConfigHelper.resolvePositionAfterRebuild(active, EasygramPreferences.INDEX_CALLS))
        // Chats itself hidden -> falls back to position 0
        val noChats = listOf(EasygramPreferences.INDEX_CONTACTS, EasygramPreferences.INDEX_SETTINGS)
        assertEquals(0, MainTabsConfigHelper.resolveStartPosition(noChats))
        assertEquals(0, MainTabsConfigHelper.resolvePositionAfterRebuild(noChats, EasygramPreferences.INDEX_CALLS))
    }
}
