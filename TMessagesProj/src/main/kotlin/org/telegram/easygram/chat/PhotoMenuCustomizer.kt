/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import android.app.Activity
import android.view.View
import org.telegram.easygram.settings.EasygramPreferences
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.ui.ActionBar.ActionBarMenuItem

/**
 * Applies Easygram's custom photo viewer overflow menu item visibility and order,
 * extracted from [org.telegram.ui.PhotoViewer].
 */
object PhotoMenuCustomizer {

    const val MENU_ITEM_COUNT = 8

    @JvmStatic
    fun apply(
        menuItem: ActionBarMenuItem?,
        galleryButton: View?,
        galleryGap: View?,
        galleryMenuSaveId: Int,
    ) {
        if (menuItem == null) return
        val popupLayout = menuItem.popupLayout ?: return

        val prefs = ApplicationLoader.applicationContext.getSharedPreferences("mainconfig", Activity.MODE_PRIVATE)
        val order = EasygramPreferences.getPhotoMenuOrder(prefs)

        for (i in 0 until MENU_ITEM_COUNT) {
            val enabled = EasygramPreferences.isPhotoMenuItemEnabled(i, prefs)
            val menuId = EasygramPreferences.getMenuIdForPhotoIndex(i)
            if (!enabled) {
                if (menuId == galleryMenuSaveId) {
                    if (galleryButton != null) galleryButton.visibility = View.GONE
                    if (galleryGap != null) galleryGap.visibility = View.GONE
                } else {
                    menuItem.hideSubItem(menuId)
                }
            }
        }

        try {
            val linearLayout = popupLayout.linearLayout
            if (linearLayout != null) {
                val viewMap = HashMap<Int, View>(MENU_ITEM_COUNT)
                for (i in 0 until MENU_ITEM_COUNT) {
                    val menuId = EasygramPreferences.getMenuIdForPhotoIndex(i)
                    val v: View? = if (menuId == galleryMenuSaveId) {
                        galleryButton
                    } else {
                        popupLayout.findViewWithTag(menuId)
                    }
                    if (v != null) {
                        viewMap[menuId] = v
                    }
                }

                val children = ArrayList<View>(linearLayout.childCount)
                for (i in 0 until linearLayout.childCount) {
                    children.add(linearLayout.getChildAt(i))
                }
                val firstIndex = findFirstCustomChildIndex(children, viewMap.values)

                if (firstIndex != -1) {
                    for (customView in viewMap.values) {
                        linearLayout.removeView(customView)
                    }
                    if (galleryGap != null) {
                        linearLayout.removeView(galleryGap)
                    }

                    val orderedIds = resolveOrderedMenuIds(order, viewMap.keys) { idx ->
                        EasygramPreferences.getMenuIdForPhotoIndex(idx)
                    }
                    var insertPos = firstIndex
                    for (menuId in orderedIds) {
                        val v = viewMap[menuId]
                        if (v != null) {
                            linearLayout.addView(v, insertPos++)
                            if (menuId == galleryMenuSaveId && galleryGap != null) {
                                linearLayout.addView(galleryGap, insertPos++)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }

        menuItem.checkHideMenuItem()
    }

    @JvmStatic
    fun <T> findFirstCustomChildIndex(children: List<T>, customViews: Collection<T>): Int {
        for (i in children.indices) {
            val child = children[i]
            for (customView in customViews) {
                if (child === customView) {
                    return i
                }
            }
        }
        return -1
    }

    @JvmStatic
    fun resolveOrderedMenuIds(
        order: List<Int>,
        availableMenuIds: Set<Int>,
        menuIdResolver: (Int) -> Int,
    ): List<Int> {
        val result = ArrayList<Int>(order.size)
        for (idx in order) {
            val menuId = menuIdResolver(idx)
            if (menuId in availableMenuIds) {
                result.add(menuId)
            }
        }
        return result
    }
}
