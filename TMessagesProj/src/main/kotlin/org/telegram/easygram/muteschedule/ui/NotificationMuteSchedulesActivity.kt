/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.muteschedule.ui

import android.content.Context
import android.content.DialogInterface
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.telegram.easygram.muteschedule.DialogSchedule
import org.telegram.easygram.muteschedule.NotificationMuteScheduleController
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ActionBar.ThemeBind
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalRecyclerView
import org.telegram.ui.UsersSelectActivity

class NotificationMuteSchedulesActivity : BaseFragment(), NotificationCenter.NotificationCenterDelegate {

    private var listView: UniversalRecyclerView? = null
    private var schedules: ArrayList<DialogSchedule> = ArrayList()
    private var peerLoadGeneration: Int = 0

    override fun useSimpleActionBar(): Boolean = true

    override fun isSupportEdgeToEdge(): Boolean = true

    override fun getListViewForSimpleGlass(): RecyclerListView? = listView

    override fun onFragmentCreate(): Boolean {
        notificationCenter.addWeakObserver(this, NotificationCenter.notificationsSettingsUpdated)
        reloadSchedules()
        loadMissingPeers()
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        notificationCenter.removeObserver(this, NotificationCenter.notificationsSettingsUpdated)
        super.onFragmentDestroy()
    }

    override fun onResume() {
        super.onResume()
        reloadSchedules()
        loadMissingPeers()
        listView?.adapter?.update(true)
    }

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
        if (id == NotificationCenter.notificationsSettingsUpdated) {
            reloadSchedules()
            listView?.adapter?.update(true)
        }
    }

    private fun reloadSchedules() {
        schedules = NotificationMuteScheduleController.getInstance(currentAccount).getAllSchedules()
    }

    private fun loadMissingPeers() {
        val missingEncryptedChats = ArrayList<Int>()
        val missingChats = ArrayList<Long>()
        val missingUsers = ArrayList<Long>()
        for (schedule in schedules) {
            val did = schedule.dialogId
            when {
                DialogObject.isEncryptedDialog(did) -> {
                    val encId = DialogObject.getEncryptedChatId(did)
                    val encChat = messagesController.getEncryptedChat(encId)
                    if (encChat == null) {
                        missingEncryptedChats.add(encId)
                    } else if (messagesController.getUser(encChat.user_id) == null) {
                        missingUsers.add(encChat.user_id)
                    }
                }
                DialogObject.isChatDialog(did) -> {
                    if (messagesController.getChat(-did) == null) {
                        missingChats.add(-did)
                    }
                }
                DialogObject.isUserDialog(did) -> {
                    if (messagesController.getUser(did) == null) {
                        missingUsers.add(did)
                    }
                }
            }
        }
        if (missingEncryptedChats.isEmpty() && missingChats.isEmpty() && missingUsers.isEmpty()) return

        messagesStorage.storageQueue.postRunnable {
            var loaded = false
            for (encId in missingEncryptedChats) {
                val encChat = messagesStorage.getEncryptedChat(encId.toLong())
                if (encChat != null) {
                    messagesController.putEncryptedChat(encChat, true)
                    loaded = true
                    if (messagesController.getUser(encChat.user_id) == null) {
                        messagesStorage.getUser(encChat.user_id)?.let {
                            messagesController.putUser(it, true)
                        }
                    }
                }
            }
            for (chatId in missingChats) {
                val chat = messagesStorage.getChat(chatId)
                if (chat != null) {
                    messagesController.putChat(chat, true)
                    loaded = true
                }
            }
            for (userId in missingUsers) {
                val user = messagesStorage.getUser(userId)
                if (user != null) {
                    messagesController.putUser(user, true)
                    loaded = true
                }
            }
            if (loaded) {
                AndroidUtilities.runOnUIThread {
                    peerLoadGeneration++
                    listView?.adapter?.update(true)
                }
            }
        }
    }

    override fun createView(context: Context): View {
        setHasOwnBackground(true)
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back)
        simpleActionBar.setTitle(getString(R.string.NotificationMuteScheduleTitle))
        simpleActionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) {
                    finishFragment()
                }
            }
        })

        val contentView = FrameLayout(context)
        val recyclerView = UniversalRecyclerView(
            this,
            { items, adapter -> fillItems(items, adapter) },
            { item, view, _, x, _ -> onItemClick(item, view, x) },
            { item, _, _, _, _ -> onItemLongClick(item) }
        )
        recyclerView.setSections()
        recyclerView.adapter.setApplyBackground(false)
        recyclerView.setSectionsDrawBackground(true)
        listView = recyclerView
        contentView.addView(
            recyclerView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat())
        )

        fragmentView = contentView
        return contentView
    }

    private fun fillItems(items: ArrayList<UItem>, @Suppress("UNUSED_PARAMETER") adapter: UniversalAdapter) {
        items.add(
            UItem.asButton(ID_ADD_CHATS, R.drawable.menu_premium_clock_add, getString(R.string.NotificationMuteScheduleAddChats))
                .accent()
        )
        if (schedules.isNotEmpty()) {
            items.add(UItem.asShadow(-100, null))
            items.add(UItem.asHeader(getString(R.string.NotificationMuteScheduleTitle)))
            val now = System.currentTimeMillis()
            schedules.forEachIndexed { index, schedule ->
                items.add(DialogScheduleCell.Factory.of(index, schedule, peerLoadGeneration, now))
            }
        }
        items.add(UItem.asShadow(-101, getString(R.string.NotificationMuteScheduleListInfo)))
    }

    private fun onItemClick(item: UItem, view: View, x: Float) {
        if (item.id == ID_ADD_CHATS) {
            val selectActivity = UsersSelectActivity(true, ArrayList(), 0).apply {
                noChatTypes = true
                allowBots = true
                allowSelf = false
                customTitle = getString(R.string.NotificationMuteScheduleSelectChats)
                setDelegate { ids, _ ->
                    if (ids.isNullOrEmpty()) return@setDelegate
                    if (ids.size == 1) {
                        presentFragment(NotificationMuteScheduleActivity(ids[0], 0L, resourceProvider))
                    } else {
                        presentFragment(NotificationMuteScheduleActivity(ids, resourceProvider))
                    }
                }
            }
            presentFragment(selectActivity)
            return
        }

        val schedule = item.`object` as? DialogSchedule ?: return
        val switchClick = if (LocaleController.isRTL) x <= dp(76f) else x >= view.measuredWidth - dp(76f)
        if (switchClick) {
            val newEnabled = !schedule.enabled
            NotificationMuteScheduleController.getInstance(currentAccount)
                .setScheduleEnabled(schedule.dialogId, schedule.topicId, newEnabled)
            reloadSchedules()
            if (view is DialogScheduleCell) {
                view.setChecked(newEnabled, true)
            }
            listView?.adapter?.update(true)
        } else {
            presentFragment(NotificationMuteScheduleActivity(schedule.dialogId, schedule.topicId, resourceProvider))
        }
    }

    private fun onItemLongClick(item: UItem): Boolean {
        val schedule = item.`object` as? DialogSchedule ?: return false
        val activity = parentActivity ?: return false
        val dialog = AlertDialog.Builder(activity, resourceProvider)
            .setTitle(getString(R.string.NotificationMuteScheduleDeleteConfirmTitle))
            .setMessage(getString(R.string.NotificationMuteScheduleDeleteConfirm))
            .setPositiveButton(getString(R.string.Delete)) { _, _ ->
                NotificationMuteScheduleController.getInstance(currentAccount)
                    .removeSchedule(schedule.dialogId, schedule.topicId)
                reloadSchedules()
                listView?.adapter?.update(true)
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .create()
        showDialog(dialog)
        (dialog.getButton(DialogInterface.BUTTON_POSITIVE) as? TextView)?.let { button ->
            ThemeBind.textColor(button, Theme.key_text_RedBold, resourceProvider)
        }
        return true
    }

    companion object {
        private const val ID_ADD_CHATS = -1
    }
}
