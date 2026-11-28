/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.settings

import android.content.SharedPreferences
import android.view.View
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.MessagesController
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable
import org.telegram.ui.Components.glass.GlassTabView
import org.telegram.ui.DialogsActivity
import org.telegram.ui.MainTabsLayout
import kotlin.math.max

/**
 * Computes active tab ordering, index-to-position mapping, default start position, and applies
 * visibility / compact-label styling for [org.telegram.ui.MainTabsActivity].
 */
object MainTabsConfigHelper {

    @JvmStatic
    fun rebuildActiveTabs(
        target: MutableList<Int>,
        prefs: SharedPreferences,
        currentAccount: Int,
    ) {
        val computed = computeActiveTabs(EasygramPreferences.getTabOrder(prefs)) { index ->
            EasygramPreferences.isTabEnabled(index, prefs, currentAccount)
        }
        target.clear()
        target.addAll(computed)
    }

    @JvmStatic
    fun computeActiveTabs(
        tabOrder: List<Int>,
        isTabEnabled: (Int) -> Boolean,
    ): ArrayList<Int> {
        val result = ArrayList<Int>(tabOrder.size)
        for (index in tabOrder) {
            if (isTabEnabled(index)) {
                result.add(index)
            }
        }
        if (result.isEmpty()) {
            result.add(EasygramPreferences.INDEX_CHATS)
        }
        return result
    }

    @JvmStatic
    fun resolveStartPosition(activeTabs: List<Int>): Int {
        return max(0, activeTabs.indexOf(EasygramPreferences.INDEX_CHATS))
    }

    @JvmStatic
    fun resolveSelectedTabIndex(activeTabs: List<Int>, currentPosition: Int): Int {
        return if (currentPosition in activeTabs.indices) {
            activeTabs[currentPosition]
        } else {
            EasygramPreferences.INDEX_CHATS
        }
    }

    @JvmStatic
    fun resolvePositionAfterRebuild(activeTabs: List<Int>, previouslySelectedIndex: Int): Int {
        val position = activeTabs.indexOf(previouslySelectedIndex)
        return if (position >= 0) position else resolveStartPosition(activeTabs)
    }

    @JvmStatic
    fun applyTabsVisibility(
        tabsView: MainTabsLayout?,
        tabs: Array<GlassTabView>?,
        tabsViewBackground: BlurredBackgroundDrawable?,
        contentView: View?,
        activeTabs: List<Int>,
        animated: Boolean,
    ) {
        if (tabsView == null || tabs == null) return
        tabsView.removeAllViews()
        for (index in EasygramPreferences.getTabOrder(MessagesController.getGlobalMainSettings())) {
            tabsView.addView(tabs[index])
            tabsView.setViewVisible(tabs[index], activeTabs.contains(index), animated)
        }
        val hideLabels = EasygramPreferences.isHideNavLabelsEnabled()
        tabsView.setCompactMode(hideLabels)
        for (tab in tabs) {
            tab.setLabelsVisible(!hideLabels)
        }
        if (tabsViewBackground != null) {
            tabsViewBackground.setRadius(dp(DialogsActivity.getMainTabsHeight() / 2f).toFloat())
        }
        val params = tabsView.layoutParams
        if (params != null) {
            params.height = dp((DialogsActivity.getMainTabsHeight() + DialogsActivity.MAIN_TABS_MARGIN * 2).toFloat())
            tabsView.layoutParams = params
        }
        contentView?.requestApplyInsets()
    }
}
