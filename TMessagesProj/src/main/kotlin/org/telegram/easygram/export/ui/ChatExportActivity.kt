/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.FileProvider
import org.telegram.easygram.export.ChatExportCallback
import org.telegram.easygram.export.ChatExportConfig
import org.telegram.easygram.export.ChatExportController
import org.telegram.easygram.export.ChatExportResult
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.ContactsController
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Components.UniversalRecyclerView
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import org.telegram.utils.glass.BaseFragmentSimpleGlass
import java.util.Calendar

class ChatExportActivity(
    private val dialogId: Long,
    private val mergeDialogId: Long,
    private val topicId: Long,
    private val isTopic: Boolean,
    private val isSavedMode: Boolean,
    chatTitle: String?,
    chatSubtitle: String?,
    private val themeResourcesProvider: Theme.ResourcesProvider?
) : BaseFragment() {

    private val chatTitle: String = chatTitle ?: ""
    private val chatSubtitle: String = chatSubtitle ?: ""

    private var listView: UniversalRecyclerView? = null
    private var bottomContainer: FrameLayout? = null
    private var exportButton: ButtonWithCounterView? = null

    // Calendar & range state (YYYYMMDD integer keys, or 0 for "all time")
    private var displayedYear: Int = 0
    private var displayedMonth: Int = 0 // 0..11
    private var todayKey: Int = 0
    private var todayYear: Int = 0
    private var todayMonth: Int = 0
    private var selectedStartKey: Int = 0
    private var selectedEndKey: Int = 0
    private var activePreset: Int = ChatExportDateUtils.PRESET_ALL_TIME
    private var includeMedia: Boolean = false

    private var activeExporter: ChatExportController? = null
    private var progressDialog: AlertDialog? = null

    override fun getResourceProvider(): Theme.ResourcesProvider? = themeResourcesProvider

    override fun useSimpleActionBar(): Boolean = true

    override fun isSupportEdgeToEdge(): Boolean = true

    override fun getListViewForSimpleGlass(): RecyclerListView? = listView

    override fun onFragmentCreate(): Boolean {
        refreshToday()
        displayedYear = todayYear
        displayedMonth = todayMonth
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        activeExporter?.cancel()
        activeExporter = null
        dismissProgressDialog()
        super.onFragmentDestroy()
    }

    override fun createView(context: Context): View {
        setHasOwnBackground(true)
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back)
        simpleActionBar.setTitle(getString(R.string.ExportChatTitle))
        simpleActionBar.setSubtitle(resolveChatTitle())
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

        val bottom = FrameLayout(context).apply {
            setPadding(dp(16f), dp(10f), dp(16f), dp(12f))
        }
        bottomContainer = bottom

        val btn = ButtonWithCounterView(context, themeResourcesProvider).setRound().apply {
            setText(getString(R.string.ExportChatStartButton), false)
            setOnClickListener { startExport() }
        }
        exportButton = btn
        bottom.addView(btn, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, Gravity.CENTER))

        contentView.addView(
            bottom,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM)
        )

        fragmentView = contentView
        return contentView
    }

    override fun onViewCreated(view: View) {
        super.onViewCreated(view)
        applyInsets(mSystemInsets.top, mSystemInsets.bottom)
    }

    override fun onInsets(left: Int, top: Int, right: Int, bottom: Int) {
        super.onInsets(left, top, right, bottom)
        applyInsets(top, bottom)
    }

    private fun applyInsets(top: Int, bottom: Int) {
        bottomContainer?.setPadding(dp(16f), dp(10f), dp(16f), dp(12f) + bottom)
        listView?.let {
            BaseFragmentSimpleGlass.setListViewParams(it, top, bottom, ActionBar.getCurrentActionBarHeight(), dp(72f))
        }
    }

    private fun refreshToday() {
        val today = Calendar.getInstance()
        todayYear = today.get(Calendar.YEAR)
        todayMonth = today.get(Calendar.MONTH)
        todayKey = ChatExportDateUtils.toDayKey(todayYear, todayMonth, today.get(Calendar.DAY_OF_MONTH))
    }

    private fun resolveChatTitle(): String {
        if (chatTitle.isNotEmpty()) return chatTitle
        if (DialogObject.isEncryptedDialog(dialogId)) {
            val encChat = messagesController.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId))
            val user = encChat?.let { messagesController.getUser(it.user_id) }
            if (user != null) {
                return ContactsController.formatName(user.first_name, user.last_name) ?: ""
            }
        } else if (dialogId < 0) {
            if (isTopic && topicId != 0L) {
                val topic = messagesController.topicsController.findTopic(-dialogId, topicId)
                if (topic != null && !topic.title.isNullOrEmpty()) {
                    return topic.title
                }
            }
            val chat = messagesController.getChat(-dialogId)
            if (chat != null && !chat.title.isNullOrEmpty()) {
                return chat.title
            }
        } else if (dialogId > 0) {
            val user = messagesController.getUser(dialogId)
            if (user != null) {
                return ContactsController.formatName(user.first_name, user.last_name) ?: ""
            }
        }
        return ""
    }

    private fun fillItems(items: ArrayList<UItem>, @Suppress("UNUSED_PARAMETER") adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.ExportChatPeriod)))
        items.add(ExportPresetChipsCell.Factory.of(ID_PRESETS, activePreset) { preset -> applyPreset(preset) })
        items.add(
            ExportCalendarRangeCell.Factory.of(
                ID_CALENDAR,
                ExportCalendarState(
                    year = displayedYear,
                    month = displayedMonth,
                    todayKey = todayKey,
                    todayYear = todayYear,
                    todayMonth = todayMonth,
                    startKey = selectedStartKey,
                    endKey = selectedEndKey,
                    summaryLabel = ChatExportDateUtils.formatSelectedPeriodLabel(selectedStartKey, selectedEndKey)
                ),
                object : ExportCalendarListener {
                    override fun onPrevMonth() {
                        displayedMonth--
                        if (displayedMonth < 0) {
                            displayedMonth = 11
                            displayedYear--
                        }
                        if (displayedYear < ChatExportDateUtils.MIN_CALENDAR_YEAR) {
                            displayedYear = ChatExportDateUtils.MIN_CALENDAR_YEAR
                            displayedMonth = 0
                        }
                        updateList()
                    }

                    override fun onNextMonth() {
                        refreshToday()
                        if (displayedYear < todayYear || (displayedYear == todayYear && displayedMonth < todayMonth)) {
                            displayedMonth++
                            if (displayedMonth > 11) {
                                displayedMonth = 0
                                displayedYear++
                            }
                            updateList()
                        }
                    }

                    override fun onMonthTitleClick() = showMonthYearPicker()

                    override fun onDayClick(dayKey: Int) = handleDaySelected(dayKey)

                    override fun onResetClick() = applyPreset(ChatExportDateUtils.PRESET_ALL_TIME)
                }
            )
        )
        items.add(UItem.asShadow(-100, getString(R.string.ExportChatCalendarHint)))

        items.add(UItem.asHeader(getString(R.string.ExportChatOptions)))
        items.add(UItem.asCheck(ID_INCLUDE_MEDIA, getString(R.string.ExportChatIncludeMedia)).setChecked(includeMedia))
        items.add(
            UItem.asShadow(
                -101,
                getString(if (includeMedia) R.string.ExportChatIncludeMediaInfoOn else R.string.ExportChatIncludeMediaInfoOff)
            )
        )
    }

    private fun onItemClick(item: UItem, view: View) {
        if (item.id == ID_INCLUDE_MEDIA) {
            includeMedia = !includeMedia
            if (view is TextCheckCell) {
                view.isChecked = includeMedia
            }
            updateList()
        }
    }

    private fun updateList() {
        listView?.adapter?.update(true)
    }

    private fun applyPreset(preset: Int) {
        refreshToday()
        activePreset = preset
        val cal = Calendar.getInstance()
        val endKey = todayKey

        when (preset) {
            ChatExportDateUtils.PRESET_ALL_TIME -> {
                selectedStartKey = 0
                selectedEndKey = 0
            }
            ChatExportDateUtils.PRESET_7_DAYS -> {
                cal.add(Calendar.DAY_OF_MONTH, -6)
                selectedStartKey = ChatExportDateUtils.toDayKey(
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH),
                    cal.get(Calendar.DAY_OF_MONTH)
                )
                selectedEndKey = endKey
                displayedYear = todayYear
                displayedMonth = todayMonth
            }
            ChatExportDateUtils.PRESET_30_DAYS -> {
                cal.add(Calendar.DAY_OF_MONTH, -29)
                selectedStartKey = ChatExportDateUtils.toDayKey(
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH),
                    cal.get(Calendar.DAY_OF_MONTH)
                )
                selectedEndKey = endKey
                displayedYear = todayYear
                displayedMonth = todayMonth
            }
            ChatExportDateUtils.PRESET_THIS_MONTH -> {
                selectedStartKey = ChatExportDateUtils.toDayKey(todayYear, todayMonth, 1)
                selectedEndKey = endKey
                displayedYear = todayYear
                displayedMonth = todayMonth
            }
        }
        updateList()
    }

    private fun handleDaySelected(dayKey: Int) {
        refreshToday()
        if (dayKey > todayKey) return

        when {
            selectedStartKey == 0 && selectedEndKey == 0 -> {
                selectedStartKey = dayKey
                selectedEndKey = dayKey
            }
            selectedStartKey == selectedEndKey -> {
                when {
                    dayKey == selectedStartKey -> {
                        selectedStartKey = 0
                        selectedEndKey = 0
                    }
                    dayKey < selectedStartKey -> selectedStartKey = dayKey
                    else -> selectedEndKey = dayKey
                }
            }
            else -> {
                selectedStartKey = dayKey
                selectedEndKey = dayKey
            }
        }
        activePreset = if (selectedStartKey == 0 && selectedEndKey == 0) {
            ChatExportDateUtils.PRESET_ALL_TIME
        } else {
            ChatExportDateUtils.PRESET_NONE
        }
        updateList()
    }

    private fun showMonthYearPicker() {
        val context = parentActivity ?: return
        refreshToday()
        ExportMonthYearPickerDialog.show(
            context = context,
            resourcesProvider = themeResourcesProvider,
            displayedYear = displayedYear,
            displayedMonth = displayedMonth,
            todayYear = todayYear,
            todayMonth = todayMonth
        ) { pickedYear, pickedMonth ->
            displayedYear = pickedYear
            displayedMonth = pickedMonth
            updateList()
        }
    }

    private fun startExport() {
        val activity = parentActivity ?: return
        if (activeExporter != null) return

        var startSec = 0
        var endSec = 0
        if (selectedStartKey != 0 && selectedEndKey != 0) {
            startSec = (ChatExportDateUtils.dayKeyToCalendar(selectedStartKey, endOfDay = false).timeInMillis / 1000L).toInt()
            endSec = (ChatExportDateUtils.dayKeyToCalendar(selectedEndKey, endOfDay = true).timeInMillis / 1000L).toInt()
        }

        val exportWithMedia = includeMedia
        val config = ChatExportConfig(
            currentAccount = currentAccount,
            dialogId = dialogId,
            mergeDialogId = mergeDialogId,
            topicId = topicId,
            isTopic = isTopic,
            isSavedMode = isSavedMode,
            chatTitle = resolveChatTitle(),
            chatSubtitle = chatSubtitle,
            startDateSec = startSec,
            endDateSec = endSec,
            periodDescription = ChatExportDateUtils.formatSelectedPeriodLabel(selectedStartKey, selectedEndKey),
            includeMedia = exportWithMedia
        )

        val dialog = AlertDialog(activity, AlertDialog.ALERT_TYPE_LOADING, themeResourcesProvider).apply {
            setTitle(getString(R.string.ExportChatProgressTitle))
            setMessage(LocaleController.formatString(R.string.ExportChatLoadingMessages, 0))
            setProgress(5)
            setCanceledOnTouchOutside(false)
            setCancelable(true)
            setNegativeButton(getString(R.string.Cancel)) { _, _ ->
                activeExporter?.cancel()
            }
            setOnCancelListener {
                activeExporter?.cancel()
            }
        }
        progressDialog = dialog
        showDialog(dialog)

        val exporter = ChatExportController(config, object : ChatExportCallback {
            override fun onProgress(stage: Int, current: Int, total: Int) {
                val dlg = progressDialog ?: return
                if (!dlg.isShowing) return
                when (stage) {
                    ChatExportController.STAGE_MESSAGES -> {
                        dlg.setMessage(LocaleController.formatString(R.string.ExportChatLoadingMessages, current))
                        val maxPct = if (exportWithMedia) 25 else 70
                        val ramped = 5 + ((maxPct - 5) * (1.0 - 1.0 / (1.0 + current / 400.0))).toInt()
                        dlg.setProgress(ramped.coerceIn(5, maxPct))
                    }
                    ChatExportController.STAGE_MEDIA -> {
                        dlg.setMessage(LocaleController.formatString(R.string.ExportChatDownloadingMedia, current, total))
                        if (total > 0) {
                            val pct = 25 + (current * 60f / total).toInt()
                            dlg.setProgress(pct.coerceIn(25, 85))
                        }
                    }
                    ChatExportController.STAGE_BUILDING -> {
                        dlg.setMessage(getString(R.string.ExportChatBuildingFile))
                        val pct = if (total > 0) {
                            85 + (current * 10f / total).toInt()
                        } else {
                            if (exportWithMedia) 90 else 85
                        }
                        dlg.setProgress(pct.coerceIn(85, 95))
                    }
                    ChatExportController.STAGE_SAVING -> {
                        dlg.setMessage(getString(R.string.ExportChatSavingFile))
                        dlg.setProgress(97)
                    }
                }
            }

            override fun onComplete(result: ChatExportResult) {
                activeExporter = null
                dismissProgressDialog()
                showCompletionDialog(result)
            }

            override fun onEmpty() {
                activeExporter = null
                dismissProgressDialog()
                if (BulletinFactory.canShowBulletin(this@ChatExportActivity)) {
                    BulletinFactory.of(this@ChatExportActivity)
                        .createErrorBulletin(getString(R.string.ExportChatEmptyRange))
                        .show()
                }
            }

            override fun onError(message: String) {
                activeExporter = null
                dismissProgressDialog()
                if (BulletinFactory.canShowBulletin(this@ChatExportActivity)) {
                    BulletinFactory.of(this@ChatExportActivity)
                        .createErrorBulletin(LocaleController.formatString(R.string.ExportChatFailed, message))
                        .show()
                }
            }

            override fun onCancelled() {
                activeExporter = null
                dismissProgressDialog()
                if (BulletinFactory.canShowBulletin(this@ChatExportActivity)) {
                    BulletinFactory.of(this@ChatExportActivity)
                        .createSimpleBulletin(R.raw.info, getString(R.string.ExportChatCancelled))
                        .show()
                }
            }
        })
        activeExporter = exporter
        exporter.start()
    }

    private fun dismissProgressDialog() {
        progressDialog?.let {
            try {
                it.dismiss()
            } catch (_: Exception) {
            }
        }
        progressDialog = null
    }

    private fun showCompletionDialog(result: ChatExportResult) {
        val activity = parentActivity ?: return

        val sizeStr = AndroidUtilities.formatFileSize(result.fileSizeBytes)
        val savedToDownloads = result.downloadsUri != null
        val summary = when {
            result.mediaCount > 0 && savedToDownloads -> LocaleController.formatString(
                R.string.ExportChatDoneSummaryMedia,
                result.messageCount, result.mediaCount, result.fileName, sizeStr
            )
            result.mediaCount > 0 -> LocaleController.formatString(
                R.string.ExportChatDoneSummaryMediaLocal,
                result.messageCount, result.mediaCount, result.fileName, sizeStr
            )
            savedToDownloads -> LocaleController.formatString(
                R.string.ExportChatDoneSummary,
                result.messageCount, result.fileName, sizeStr
            )
            else -> LocaleController.formatString(
                R.string.ExportChatDoneSummaryLocal,
                result.messageCount, result.fileName, sizeStr
            )
        }

        val builder = AlertDialog.Builder(activity, themeResourcesProvider).apply {
            setTitle(getString(R.string.ExportChatDoneTitle))
            setMessage(summary)
            setPositiveButton(getString(R.string.ExportChatShare)) { _, _ -> shareExportResult(result) }
            setNeutralButton(getString(R.string.ExportChatOpen)) { _, _ -> openExportResult(result) }
            setNegativeButton(getString(R.string.Done), null)
        }
        showDialog(builder.create())
    }

    private fun resolveShareUri(activity: Activity, result: ChatExportResult): Uri? {
        return try {
            if (Build.VERSION.SDK_INT >= 24) {
                FileProvider.getUriForFile(activity, "${ApplicationLoader.getApplicationId()}.provider", result.shareFile)
            } else {
                Uri.fromFile(result.shareFile)
            }
        } catch (t: Throwable) {
            FileLog.e(t)
            result.downloadsUri
        }
    }

    private fun shareExportResult(result: ChatExportResult) {
        val activity = parentActivity ?: return
        val uri = resolveShareUri(activity, result) ?: return
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = result.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, result.fileName)
                clipData = ClipData.newRawUri(result.fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivityForResult(Intent.createChooser(intent, getString(R.string.ExportChatShare)), 500)
        } catch (t: Throwable) {
            FileLog.e(t)
        }
    }

    private fun openExportResult(result: ChatExportResult) {
        val activity = parentActivity ?: return
        val uri = resolveShareUri(activity, result) ?: return
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, result.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(intent, getString(R.string.ExportChatOpen)))
        } catch (t: Throwable) {
            FileLog.e(t)
            if (BulletinFactory.canShowBulletin(this)) {
                BulletinFactory.of(this).createErrorBulletin(getString(R.string.ExportChatOpenError)).show()
            }
        }
    }

    companion object {
        private const val ID_PRESETS = 1
        private const val ID_CALENDAR = 2
        private const val ID_INCLUDE_MEDIA = 3

        @JvmStatic
        fun openForChat(chatActivity: ChatActivity?) {
            if (chatActivity == null || chatActivity.parentActivity == null) return

            val dialogId = chatActivity.dialogId
            val mergeDialogId = chatActivity.mergeDialogId
            val topicId = chatActivity.topicId
            val isTopic = chatActivity.isTopic
            val isSavedMode = chatActivity.chatMode == ChatActivity.MODE_SAVED
            val currentChat = chatActivity.currentChat
            val currentUser = chatActivity.currentUser

            var title = ""
            var subtitle = ""
            if (isTopic && currentChat != null && topicId != 0L) {
                val topic = chatActivity.messagesController.topicsController.findTopic(currentChat.id, topicId)
                if (topic != null && !topic.title.isNullOrEmpty()) {
                    title = topic.title
                    subtitle = currentChat.title ?: ""
                }
            }
            if (title.isEmpty()) {
                when {
                    currentChat != null -> {
                        title = currentChat.title ?: ""
                        val username = ChatObject.getPublicUsername(currentChat)
                        if (!username.isNullOrEmpty()) {
                            subtitle = "@$username"
                        }
                    }
                    currentUser != null -> {
                        if (currentUser.self) {
                            title = getString(R.string.SavedMessages)
                        } else {
                            title = ContactsController.formatName(currentUser.first_name, currentUser.last_name) ?: ""
                            val username = UserObject.getPublicUsername(currentUser)
                            if (!username.isNullOrEmpty()) {
                                subtitle = "@$username"
                            }
                        }
                    }
                }
            }

            chatActivity.presentFragment(
                ChatExportActivity(
                    dialogId = dialogId,
                    mergeDialogId = mergeDialogId,
                    topicId = topicId,
                    isTopic = isTopic,
                    isSavedMode = isSavedMode,
                    chatTitle = title,
                    chatSubtitle = subtitle,
                    themeResourcesProvider = chatActivity.resourceProvider
                )
            )
        }
    }
}
