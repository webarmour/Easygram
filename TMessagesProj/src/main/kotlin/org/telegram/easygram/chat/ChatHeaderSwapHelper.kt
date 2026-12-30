/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import android.view.View
import android.view.ViewGroup
import org.telegram.messenger.AndroidUtilities
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.ActionBarMenu
import org.telegram.ui.ActionBar.ActionBarMenuItem

/**
 * Places the search icon in the chat header slot normally occupied by the call icon in private
 * chats (keeping the call action inside the overflow menu).
 */
object ChatHeaderSwapHelper {

    data class SwapResult(
        @JvmField val searchIconInsteadOfCall: Boolean,
        @JvmField val showAudioCallAsIcon: Boolean,
        @JvmField val showSearchAsIcon: Boolean,
    )

    @JvmStatic
    fun shouldSwapCallForSearch(
        showAudioCallAsIcon: Boolean,
        hasSearchIconItem: Boolean,
        isOtherPrivateUser: Boolean,
    ): Boolean {
        return showAudioCallAsIcon && hasSearchIconItem && isOtherPrivateUser
    }

    @JvmStatic
    fun computeAvatarRightMarginDp(swapped: Boolean): Int {
        return if (swapped) 92 else 52
    }

    @JvmStatic
    fun updateCallSearchSwap(
        applyViews: Boolean,
        wasSwapped: Boolean,
        currentShowAudioCallAsIcon: Boolean,
        currentShowSearchAsIcon: Boolean,
        inPreviewMode: Boolean,
        currentUser: TLGen_User?,
        userInfo: TLGen_UserFull?,
        actionBar: ActionBar?,
        audioCallIconItem: ActionBarMenu.LazyItem?,
        searchIconItem: View?,
        headerItem: ActionBarMenuItem?,
        avatarContainer: View?,
        searchMenuId: Int,
        callMenuId: Int,
    ): SwapResult {
        val searchIconInsteadOfCall = shouldSwapCallForSearch(
            showAudioCallAsIcon = currentShowAudioCallAsIcon,
            hasSearchIconItem = searchIconItem != null,
            isOtherPrivateUser = currentUser != null && !currentUser.self,
        )
        val nextShowAudioCallAsIcon = if (searchIconInsteadOfCall) false else currentShowAudioCallAsIcon
        if (!applyViews || (wasSwapped == searchIconInsteadOfCall && !searchIconInsteadOfCall)) {
            if (audioCallIconItem != null && searchIconInsteadOfCall) {
                audioCallIconItem.visibility = View.GONE
            }
            return SwapResult(
                searchIconInsteadOfCall = searchIconInsteadOfCall,
                showAudioCallAsIcon = nextShowAudioCallAsIcon,
                showSearchAsIcon = currentShowSearchAsIcon,
            )
        }
        val nextShowSearchAsIcon = searchIconInsteadOfCall
        if (audioCallIconItem != null && searchIconInsteadOfCall) {
            audioCallIconItem.visibility = View.GONE
        }
        val searchOpened = actionBar != null && actionBar.isSearchFieldVisible
        if (searchIconItem != null) {
            searchIconItem.visibility = if (nextShowSearchAsIcon && !searchOpened && !inPreviewMode) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
        if (headerItem != null) {
            if (nextShowSearchAsIcon) {
                headerItem.hideSubItem(searchMenuId)
            } else {
                headerItem.showSubItem(searchMenuId)
            }
            if (searchIconInsteadOfCall && userInfo != null && userInfo.phone_calls_available) {
                headerItem.showSubItem(callMenuId, true)
            }
        }
        if (avatarContainer != null && avatarContainer.layoutParams != null && !inPreviewMode) {
            (avatarContainer.layoutParams as ViewGroup.MarginLayoutParams).rightMargin =
                AndroidUtilities.dp(computeAvatarRightMarginDp(searchIconInsteadOfCall).toFloat())
            avatarContainer.requestLayout()
        }
        return SwapResult(
            searchIconInsteadOfCall = searchIconInsteadOfCall,
            showAudioCallAsIcon = nextShowAudioCallAsIcon,
            showSearchAsIcon = nextShowSearchAsIcon,
        )
    }
}
