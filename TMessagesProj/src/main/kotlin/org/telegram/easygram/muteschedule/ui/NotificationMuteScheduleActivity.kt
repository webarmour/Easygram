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
import org.telegram.easygram.muteschedule.MuteInterval
import org.telegram.easygram.muteschedule.MuteScheduleModels
import org.telegram.easygram.muteschedule.NotificationMuteScheduleController
import org.telegram.messenger.ContactsController
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.SimpleActionBarDoneButton
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ActionBar.ThemeBind
import org.telegram.ui.Cells.TextCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalRecyclerView

class NotificationMuteScheduleActivity : BaseFragment {

    private val dialogId: Long
    private val topicId: Long
    private val batchDialogIds: ArrayList<Long>?
    private val themeResourcesProvider: Theme.ResourcesProvider?

    private var initialSchedule: DialogSchedule? = null
    private lateinit var workingSchedule: DialogSchedule

    private var listView: UniversalRecyclerView? = null
    private var doneButton: SimpleActionBarDoneButton? = null

    constructor(dialogId: Long, topicId: Long, resourcesProvider: Theme.ResourcesProvider?) : super() {
        this.dialogId = dialogId
        this.topicId = topicId
        this.batchDialogIds = null
        this.themeResourcesProvider = resourcesProvider
    }

    constructor(dialogIds: ArrayList<Long>?, resourcesProvider: Theme.ResourcesProvider?) : super() {
        this.dialogId = 0L
        this.topicId = 0L
        this.batchDialogIds = if (dialogIds != null) ArrayList(dialogIds) else ArrayList()
        this.themeResourcesProvider = resourcesProvider
    }

    override fun getResourceProvider(): Theme.ResourcesProvider? = themeResourcesProvider

    override fun useSimpleActionBar(): Boolean = true

    override fun isSupportEdgeToEdge(): Boolean = true

    override fun getListViewForSimpleGlass(): RecyclerListView? = listView

    override fun onFragmentCreate(): Boolean {
        if (batchDialogIds == null) {
            initialSchedule = NotificationMuteScheduleController.getInstance(currentAccount)
                .getSchedule(dialogId, topicId)
            val existing = initialSchedule
            if (existing != null) {
                workingSchedule = existing.copy()
                if (workingSchedule.intervals.isEmpty()) {
                    workingSchedule.intervals.add(MuteInterval())
                }
            } else {
                workingSchedule = DialogSchedule(dialogId, topicId).apply {
                    enabled = true
                    intervals.add(MuteInterval())
                }
            }
        } else {
            initialSchedule = null
            workingSchedule = DialogSchedule(0L, 0L).apply {
                enabled = true
                intervals.add(MuteInterval())
            }
        }
        return super.onFragmentCreate()
    }

    override fun createView(context: Context): View {
        setHasOwnBackground(true)
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back)
        simpleActionBar.setTitle(getString(R.string.NotificationMuteScheduleTitle))
        simpleActionBar.setSubtitle(resolveSubtitle())
        simpleActionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) {
                    finishFragment()
                } else if (id == DONE_BUTTON) {
                    saveAndFinish()
                }
            }
        })

        doneButton = simpleActionBar.createDoneButton(DONE_BUTTON, getString(R.string.Save))
        checkDone(false)

        val contentView = FrameLayout(context)
        val recyclerView = UniversalRecyclerView(
            this,
            { items, adapter -> fillItems(items, adapter) },
            { item, view, _, _, _ -> onItemClick(item, view) },
            null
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

    private fun resolveSubtitle(): String {
        batchDialogIds?.let {
            return LocaleController.formatString(R.string.NotificationMuteScheduleSelectedChatsCount, it.size)
        }
        if (DialogObject.isEncryptedDialog(dialogId)) {
            val encChat = messagesController.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId))
            val user = encChat?.let { messagesController.getUser(it.user_id) }
            if (user != null) {
                return ContactsController.formatName(user.first_name, user.last_name) ?: ""
            }
            return ""
        }
        if (DialogObject.isChatDialog(dialogId)) {
            if (topicId != 0L) {
                val topic = messagesController.topicsController.findTopic(-dialogId, topicId)
                if (topic != null && !topic.title.isNullOrEmpty()) {
                    return topic.title
                }
            }
            val chat = messagesController.getChat(-dialogId)
            if (chat != null && !chat.title.isNullOrEmpty()) {
                return chat.title
            }
        } else if (DialogObject.isUserDialog(dialogId)) {
            val user = messagesController.getUser(dialogId)
            if (user != null) {
                return ContactsController.formatName(user.first_name, user.last_name) ?: ""
            }
        }
        return ""
    }

    private fun hasChanges(): Boolean = MuteScheduleModels.hasScheduleChanges(initialSchedule, workingSchedule)

    private fun checkDone(animated: Boolean) {
        doneButton?.setActive(hasChanges(), animated)
    }

    private fun saveAndFinish() {
        if (workingSchedule.enabled && !workingSchedule.hasValidIntervals()) {
            if (BulletinFactory.canShowBulletin(this)) {
                BulletinFactory.of(this)
                    .createErrorBulletin(getString(R.string.NotificationMuteScheduleSelectDaysError))
                    .show()
            }
            return
        }

        // Drop completely empty intervals if there is at least one valid interval
        val cleaned = MuteScheduleModels.cleanIntervalsForSave(workingSchedule.intervals)
        if (cleaned.isNotEmpty()) {
            workingSchedule.intervals.clear()
            workingSchedule.intervals.addAll(cleaned)
        }

        val controller = NotificationMuteScheduleController.getInstance(currentAccount)
        val batch = batchDialogIds
        if (batch != null) {
            val toSave = batch.map { did ->
                workingSchedule.copy().apply {
                    dialogId = did
                    topicId = 0L
                }
            }
            controller.saveSchedules(toSave)
        } else {
            controller.saveSchedule(workingSchedule)
        }

        finishFragment()
    }

    private fun fillItems(items: ArrayList<UItem>, @Suppress("UNUSED_PARAMETER") adapter: UniversalAdapter) {
        items.add(UItem.asCheck(ID_ENABLE, getString(R.string.NotificationMuteScheduleEnable)).setChecked(workingSchedule.enabled))
        val statusText = workingSchedule.formatStatusText(System.currentTimeMillis())
        items.add(UItem.asShadow(-100, statusText))

        if (workingSchedule.enabled) {
            items.add(UItem.asHeader(getString(R.string.NotificationMuteScheduleIntervals)))
            for (i in workingSchedule.intervals.indices) {
                if (i > 0) {
                    items.add(UItem.asShadow(-200 - i, null))
                }
                val interval = workingSchedule.intervals[i]
                val baseId = i * INTERVAL_STRIDE

                items.add(
                    WeekDaysSelectorCell.Factory.of(baseId + OFFSET_DAYS, interval, interval.daysMask) { newMask ->
                        interval.daysMask = newMask
                        checkDone(true)
                        listView?.adapter?.update(true)
                    }
                )

                items.add(
                    UItem.asCheck(baseId + OFFSET_ALL_DAY, getString(R.string.NotificationMuteScheduleAllDay))
                        .setChecked(interval.allDay)
                )

                if (!interval.allDay) {
                    val startStr = MuteScheduleModels.formatMinute(interval.startMinute)
                    var endStr = MuteScheduleModels.formatMinute(interval.endMinute)
                    if (interval.isOvernight()) {
                        endStr = LocaleController.formatString(R.string.NotificationMuteScheduleNextDay, endStr)
                    }
                    items.add(UItem.asButton(baseId + OFFSET_START, getString(R.string.NotificationMuteScheduleStart), startStr))
                    items.add(UItem.asButton(baseId + OFFSET_END, getString(R.string.NotificationMuteScheduleEnd), endStr))
                }

                if (workingSchedule.intervals.size > 1) {
                    items.add(UItem.asButton(baseId + OFFSET_REMOVE, getString(R.string.NotificationMuteScheduleRemoveInterval)).red())
                }
            }

            if (workingSchedule.intervals.size < MuteScheduleModels.MAX_INTERVALS) {
                items.add(UItem.asShadow(-101, null))
                items.add(
                    UItem.asButton(ID_ADD_INTERVAL, R.drawable.menu_premium_clock_add, getString(R.string.NotificationMuteScheduleAddInterval))
                        .accent()
                )
            }
            items.add(UItem.asShadow(-102, getString(R.string.NotificationMuteScheduleInfo)))
        }

        if (initialSchedule != null && batchDialogIds == null) {
            items.add(UItem.asButton(ID_DELETE_SCHEDULE, getString(R.string.NotificationMuteScheduleDelete)).red())
            items.add(UItem.asShadow(-103, null))
        }
    }

    private fun onItemClick(item: UItem, view: View) {
        when (item.id) {
            ID_ENABLE -> {
                workingSchedule.enabled = !workingSchedule.enabled
                if (workingSchedule.enabled && workingSchedule.intervals.isEmpty()) {
                    workingSchedule.intervals.add(MuteInterval())
                }
                if (view is TextCheckCell) {
                    view.isChecked = workingSchedule.enabled
                }
                listView?.adapter?.update(true)
                checkDone(true)
                return
            }
            ID_ADD_INTERVAL -> {
                if (workingSchedule.intervals.size < MuteScheduleModels.MAX_INTERVALS) {
                    workingSchedule.intervals.add(MuteScheduleModels.createNextInterval(workingSchedule.intervals))
                    listView?.adapter?.update(true)
                    checkDone(true)
                }
                return
            }
            ID_DELETE_SCHEDULE -> {
                val activity = parentActivity ?: return
                val dialog = AlertDialog.Builder(activity, themeResourcesProvider)
                    .setTitle(getString(R.string.NotificationMuteScheduleDeleteConfirmTitle))
                    .setMessage(getString(R.string.NotificationMuteScheduleDeleteConfirm))
                    .setPositiveButton(getString(R.string.Delete)) { _, _ ->
                        NotificationMuteScheduleController.getInstance(currentAccount)
                            .removeSchedule(dialogId, topicId)
                        finishFragment()
                    }
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .create()
                showDialog(dialog)
                (dialog.getButton(DialogInterface.BUTTON_POSITIVE) as? TextView)?.let { button ->
                    ThemeBind.textColor(button, Theme.key_text_RedBold, themeResourcesProvider)
                }
                return
            }
        }

        if (item.id >= 0) {
            val intervalIndex = item.id / INTERVAL_STRIDE
            val offset = item.id % INTERVAL_STRIDE
            val interval = workingSchedule.intervals.getOrNull(intervalIndex) ?: return
            when (offset) {
                OFFSET_ALL_DAY -> {
                    interval.allDay = !interval.allDay
                    if (view is TextCheckCell) {
                        view.isChecked = interval.allDay
                    }
                    listView?.adapter?.update(true)
                    checkDone(true)
                }
                OFFSET_START -> {
                    MuteScheduleTimePickerDialog.show(
                        context,
                        getString(R.string.NotificationMuteScheduleStartPicker),
                        interval.startMinute,
                        themeResourcesProvider
                    ) { picked ->
                        interval.startMinute = picked
                        if (view is TextCell) {
                            view.setValue(MuteScheduleModels.formatMinute(picked), true)
                        }
                        listView?.adapter?.update(true)
                        checkDone(true)
                    }
                }
                OFFSET_END -> {
                    MuteScheduleTimePickerDialog.show(
                        context,
                        getString(R.string.NotificationMuteScheduleEndPicker),
                        interval.endMinute,
                        themeResourcesProvider
                    ) { picked ->
                        interval.endMinute = picked
                        listView?.adapter?.update(true)
                        checkDone(true)
                    }
                }
                OFFSET_REMOVE -> {
                    if (workingSchedule.intervals.size > 1) {
                        workingSchedule.intervals.removeAt(intervalIndex)
                        listView?.adapter?.update(true)
                        checkDone(true)
                    }
                }
            }
        }
    }

    companion object {
        private const val DONE_BUTTON = 1
        private const val ID_ENABLE = -1
        private const val ID_ADD_INTERVAL = -2
        private const val ID_DELETE_SCHEDULE = -3
        private const val INTERVAL_STRIDE = 10
        private const val OFFSET_DAYS = 0
        private const val OFFSET_ALL_DAY = 1
        private const val OFFSET_START = 2
        private const val OFFSET_END = 3
        private const val OFFSET_REMOVE = 4
    }
}
