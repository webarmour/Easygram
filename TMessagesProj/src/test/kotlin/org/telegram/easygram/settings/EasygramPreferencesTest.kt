/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EasygramPreferencesTest {

    @Test
    fun parseOrder_defaultTabOrder() {
        val result = EasygramPreferences.parseOrder(
            EasygramPreferences.DEFAULT_TAB_ORDER,
            EasygramPreferences.MAX_TAB_INDEX
        )
        assertEquals(listOf(0, 1, 2, 3, 4, 5), result)
    }

    @Test
    fun parseOrder_legacyTabOrderAppendsNews() {
        val result = EasygramPreferences.parseOrder("4,2,0,3,1", EasygramPreferences.MAX_TAB_INDEX)
        assertEquals(listOf(4, 2, 0, 3, 1, 5), result)
    }

    @Test
    fun parseOrder_customOrderPreserved() {
        val result = EasygramPreferences.parseOrder("4,2,0,3,1", EasygramPreferences.INDEX_PROFILE)
        assertEquals(listOf(4, 2, 0, 3, 1), result)
    }

    @Test
    fun parseOrder_nullOrEmptyReturnsDefaultAscending() {
        assertEquals(listOf(0, 1, 2, 3, 4), EasygramPreferences.parseOrder(null, 4))
        assertEquals(listOf(0, 1, 2, 3, 4), EasygramPreferences.parseOrder("", 4))
    }

    @Test
    fun parseOrder_handlesWhitespaceDuplicatesOutOfRangeAndGarbage() {
        val result = EasygramPreferences.parseOrder(" 3 , -1, abc, 3, 99, , 1 ", 4)
        assertEquals(listOf(3, 1, 0, 2, 4), result)
    }

    @Test
    fun parseOrder_partialPhotoMenuAppendsMissingInOrder() {
        val result = EasygramPreferences.parseOrder("7,0,5", EasygramPreferences.INDEX_PHOTO_MENU_DELETE)
        assertEquals(listOf(7, 0, 5, 1, 2, 3, 4, 6), result)
    }

    @Test
    fun serializeOrder_andRoundTrip() {
        assertEquals("", EasygramPreferences.serializeOrder(emptyList()))
        assertEquals("3", EasygramPreferences.serializeOrder(listOf(3)))

        val customPhotoOrder = listOf(7, 6, 5, 4, 3, 2, 1, 0)
        val serialized = EasygramPreferences.serializeOrder(customPhotoOrder)
        assertEquals("7,6,5,4,3,2,1,0", serialized)
        assertEquals(
            customPhotoOrder,
            EasygramPreferences.parseOrder(serialized, EasygramPreferences.INDEX_PHOTO_MENU_DELETE)
        )
    }

    @Test
    fun getMenuIdForPhotoIndex_matchesExpectedMapping() {
        assertEquals(2, EasygramPreferences.getMenuIdForPhotoIndex(EasygramPreferences.INDEX_PHOTO_MENU_SAVE))
        assertEquals(3, EasygramPreferences.getMenuIdForPhotoIndex(EasygramPreferences.INDEX_PHOTO_MENU_SHOWALL))
        assertEquals(5, EasygramPreferences.getMenuIdForPhotoIndex(EasygramPreferences.INDEX_PHOTO_MENU_SHOWINCHAT))
        assertEquals(25, EasygramPreferences.getMenuIdForPhotoIndex(EasygramPreferences.INDEX_PHOTO_MENU_CREATE_STICKER))
        assertEquals(21, EasygramPreferences.getMenuIdForPhotoIndex(EasygramPreferences.INDEX_PHOTO_MENU_REPLY))
        assertEquals(27, EasygramPreferences.getMenuIdForPhotoIndex(EasygramPreferences.INDEX_PHOTO_MENU_COPY))
        assertEquals(9, EasygramPreferences.getMenuIdForPhotoIndex(EasygramPreferences.INDEX_PHOTO_MENU_SHARE))
        assertEquals(7, EasygramPreferences.getMenuIdForPhotoIndex(EasygramPreferences.INDEX_PHOTO_MENU_DELETE))

        assertEquals(-1, EasygramPreferences.getMenuIdForPhotoIndex(-1))
        assertEquals(-1, EasygramPreferences.getMenuIdForPhotoIndex(8))
        assertEquals(-1, EasygramPreferences.getMenuIdForPhotoIndex(999))

        val ids = (0..EasygramPreferences.INDEX_PHOTO_MENU_DELETE).map { EasygramPreferences.getMenuIdForPhotoIndex(it) }
        assertTrue(ids.all { it > 0 })
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun resolveV2Defaults_newInstall() {
        val decision = EasygramPreferences.resolveV2Defaults(
            isExistingInstall = false,
            hasGalleryCamera = false,
            hasHideNavLabels = false
        )
        assertEquals(false, decision.galleryCameraValue)
        assertEquals(true, decision.hideNavLabelsValue)
    }

    @Test
    fun resolveV2Defaults_existingInstall() {
        val decision = EasygramPreferences.resolveV2Defaults(
            isExistingInstall = true,
            hasGalleryCamera = false,
            hasHideNavLabels = false
        )
        assertEquals(true, decision.galleryCameraValue)
        assertEquals(false, decision.hideNavLabelsValue)
    }

    @Test
    fun resolveV2Defaults_preservesExplicitUserChoices() {
        val partialExisting = EasygramPreferences.resolveV2Defaults(
            isExistingInstall = true,
            hasGalleryCamera = true,
            hasHideNavLabels = false
        )
        assertNull(partialExisting.galleryCameraValue)
        assertEquals(false, partialExisting.hideNavLabelsValue)

        val partialNew = EasygramPreferences.resolveV2Defaults(
            isExistingInstall = false,
            hasGalleryCamera = false,
            hasHideNavLabels = true
        )
        assertEquals(false, partialNew.galleryCameraValue)
        assertNull(partialNew.hideNavLabelsValue)

        val bothExplicit = EasygramPreferences.resolveV2Defaults(
            isExistingInstall = false,
            hasGalleryCamera = true,
            hasHideNavLabels = true
        )
        assertNull(bothExplicit.galleryCameraValue)
        assertNull(bothExplicit.hideNavLabelsValue)
    }

    @Test
    fun evaluateTabToggle_enforcesSettingsLockAndMinOneTab() {
        assertEquals(
            EasygramPreferences.TabToggleResult.LOCKED_SETTINGS,
            EasygramPreferences.evaluateTabToggle(EasygramPreferences.INDEX_SETTINGS, currentlyEnabled = true, enabledTabsCount = 5)
        )
        assertEquals(
            EasygramPreferences.TabToggleResult.MIN_ONE_REQUIRED,
            EasygramPreferences.evaluateTabToggle(EasygramPreferences.INDEX_CHATS, currentlyEnabled = true, enabledTabsCount = 1)
        )
        assertEquals(
            EasygramPreferences.TabToggleResult.ALLOWED,
            EasygramPreferences.evaluateTabToggle(EasygramPreferences.INDEX_CHATS, currentlyEnabled = true, enabledTabsCount = 2)
        )
        assertEquals(
            EasygramPreferences.TabToggleResult.ALLOWED,
            EasygramPreferences.evaluateTabToggle(EasygramPreferences.INDEX_CALLS, currentlyEnabled = false, enabledTabsCount = 1)
        )
    }
}
