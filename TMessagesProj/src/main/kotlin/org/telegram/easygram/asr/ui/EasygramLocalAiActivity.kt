/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.easygram.asr.EasygramAsrModelManager
import org.telegram.easygram.asr.EasygramAsrModels
import org.telegram.easygram.asr.EasygramAsrSettings
import org.telegram.easygram.asr.EasygramDictation
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.HeaderCell
import org.telegram.ui.Cells.ShadowSectionCell
import org.telegram.ui.Cells.TextCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.VideoPlayerCaptions
import org.telegram.ui.Dictation.DictationAsr

/**
 * Settings → Local AI: on-device speech recognition features and model storage.
 */
class EasygramLocalAiActivity : BaseFragment(), EasygramAsrModelManager.Listener {

    private var listView: RecyclerListView? = null
    private var adapter: ListAdapter? = null
    private var lastShownDownloadPercent = -1

    private val telegramListener = Runnable {
        val listAdapter = adapter ?: return@Runnable
        listAdapter.notifyItemChanged(voiceRow)
        listAdapter.notifyItemChanged(dictationRow)
        listAdapter.notifyItemChanged(storageRow)
    }

    private var rowCount = 0
    private var voiceHeaderRow = 0
    private var voiceRow = 0
    private var dictationRow = 0
    private var voiceInfoRow = 0
    private var paragraphsRow = 0
    private var paragraphsInfoRow = 0
    private var captionsHeaderRow = 0
    private var videoCaptionsRow = 0
    private var chatAutoplayCaptionsRow = 0
    private var captionsInfoRow = 0
    private var storageHeaderRow = 0
    private var storageRow = 0
    private var deleteAllRow = 0
    private var storageInfoRow = 0

    private fun updateRows() {
        rowCount = 0
        voiceHeaderRow = rowCount++
        voiceRow = rowCount++
        dictationRow = rowCount++
        voiceInfoRow = rowCount++
        paragraphsRow = rowCount++
        paragraphsInfoRow = rowCount++
        captionsHeaderRow = rowCount++
        videoCaptionsRow = rowCount++
        chatAutoplayCaptionsRow = rowCount++
        captionsInfoRow = rowCount++
        storageHeaderRow = rowCount++
        storageRow = rowCount++
        deleteAllRow = rowCount++
        storageInfoRow = rowCount++
    }

    override fun onFragmentCreate(): Boolean {
        updateRows()
        EasygramAsrModelManager.addListener(this)
        DictationAsr.addListener(telegramListener)
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        EasygramAsrModelManager.removeListener(this)
        DictationAsr.removeListener(telegramListener)
        super.onFragmentDestroy()
    }

    override fun onResume() {
        super.onResume()
        adapter?.notifyDataSetChanged()
    }

    override fun onAsrModelChanged(modelId: String) {
        val model = EasygramAsrModels.byId(modelId)
        val state = if (model == null) -1 else EasygramAsrModelManager.getState(model)
        val listAdapter = adapter ?: return
        when (state) {
            EasygramAsrModelManager.STATE_READY,
            EasygramAsrModelManager.STATE_NONE,
            EasygramAsrModelManager.STATE_UPDATE -> {
                lastShownDownloadPercent = -1
                listAdapter.notifyItemChanged(voiceRow)
                listAdapter.notifyItemChanged(dictationRow)
                listAdapter.notifyItemChanged(storageRow)
            }
            EasygramAsrModelManager.STATE_QUEUED,
            EasygramAsrModelManager.STATE_DOWNLOADING -> {
                val snapshot = EasygramAsrModelManager.getDownloadSnapshot()
                val percent = if (snapshot == null) -1 else (snapshot.progress * 100f).toInt()
                if (percent != lastShownDownloadPercent) {
                    lastShownDownloadPercent = percent
                    listAdapter.notifyItemChanged(voiceRow)
                    listAdapter.notifyItemChanged(dictationRow)
                }
            }
        }
    }

    override fun createView(context: Context): View {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(LocaleController.getString(R.string.EasygramLocalAiTitle))
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) finishFragment()
            }
        })

        val root = FrameLayout(context)
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray))
        val listAdapter = ListAdapter(context)
        adapter = listAdapter
        val recycler = RecyclerListView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)
            adapter = listAdapter
            isVerticalScrollBarEnabled = false
        }
        listView = recycler
        root.addView(recycler, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))

        recycler.setOnItemClickListener { view, position ->
            when (position) {
                voiceRow -> presentFragment(EasygramAsrSettingsActivity())
                dictationRow -> presentFragment(EasygramAsrSettingsActivity(true))
                paragraphsRow -> {
                    val enabled = !DictationAsr.isParagraphs()
                    DictationAsr.setParagraphs(enabled)
                    (view as? TextCheckCell)?.setChecked(enabled)
                }
                videoCaptionsRow -> {
                    val enabled = !VideoPlayerCaptions.isWanted()
                    VideoPlayerCaptions.setFullscreenWanted(enabled)
                    (view as? TextCheckCell)?.setChecked(enabled)
                }
                chatAutoplayCaptionsRow -> {
                    val enabled = !VideoPlayerCaptions.isChatAutoplayWanted()
                    VideoPlayerCaptions.setChatAutoplayWanted(enabled)
                    (view as? TextCheckCell)?.setChecked(enabled)
                }
                deleteAllRow -> {
                    val totalUsed = EasygramAsrModelManager.getUsedSpace() + DictationAsr.getUsedSpace()
                    if (totalUsed == 0L) {
                        return@setOnItemClickListener
                    }
                    val dialog = AlertDialog.Builder(context)
                        .setTitle(LocaleController.getString(R.string.EasygramAsrDeleteAll))
                        .setMessage(LocaleController.getString(R.string.EasygramAsrDeleteAllConfirm))
                        .setPositiveButton(LocaleController.getString(R.string.Delete)) { _, _ ->
                            EasygramAsrModelManager.deleteAll()
                            EasygramAsrSettings.setSelectedTelegramModelName(null)
                            EasygramDictation.setTelegramModelName(null)
                            DictationAsr.deleteAll()
                            for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
                                if (UserConfig.getInstance(a).isClientActivated) {
                                    NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL)
                                }
                            }
                        }
                        .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                        .create()
                    showDialog(dialog)
                    dialog.redPositive()
                }
            }
        }

        fragmentView = root
        return root
    }

    private inner class ListAdapter(private val context: Context) : RecyclerListView.SelectionAdapter() {

        override fun isEnabled(holder: RecyclerView.ViewHolder): Boolean {
            val position = holder.adapterPosition
            return position == voiceRow ||
                position == dictationRow ||
                position == paragraphsRow ||
                position == videoCaptionsRow ||
                position == chatAutoplayCaptionsRow ||
                position == deleteAllRow
        }

        override fun getItemCount(): Int = rowCount

        override fun getItemViewType(position: Int): Int {
            if (position == voiceHeaderRow || position == captionsHeaderRow || position == storageHeaderRow) return TYPE_HEADER
            if (position == voiceRow || position == dictationRow) return TYPE_FEATURE
            if (position == paragraphsRow || position == videoCaptionsRow || position == chatAutoplayCaptionsRow) return TYPE_CHECK
            if (position == storageRow || position == deleteAllRow) return TYPE_SETTING
            if (position == voiceInfoRow || position == paragraphsInfoRow || position == captionsInfoRow || position == storageInfoRow) return TYPE_INFO
            return TYPE_SHADOW
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view: View = when (viewType) {
                TYPE_HEADER -> HeaderCell(context)
                TYPE_FEATURE -> TextCell(context)
                TYPE_CHECK -> TextCheckCell(context)
                TYPE_SETTING -> TextSettingsCell(context)
                TYPE_INFO -> TextInfoPrivacyCell(context)
                else -> ShadowSectionCell(context)
            }
            if (viewType != TYPE_INFO && viewType != TYPE_SHADOW) {
                view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
            }
            view.layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT,
            )
            return RecyclerListView.Holder(view)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder.itemViewType) {
                TYPE_HEADER -> {
                    val headerRes = when (position) {
                        voiceHeaderRow -> R.string.EasygramLocalAiVoiceHeader
                        captionsHeaderRow -> R.string.EasygramVideoCaptionsHeader
                        else -> R.string.EasygramLocalAiStorageHeader
                    }
                    (holder.itemView as HeaderCell).setText(LocaleController.getString(headerRes))
                }
                TYPE_FEATURE -> {
                    val cell = holder.itemView as TextCell
                    if (position == dictationRow) {
                        cell.setTextAndValueAndIcon(
                            LocaleController.getString(R.string.EasygramDictationTitle),
                            dictationStatus(),
                            R.drawable.easygram_settings_dictation,
                            false,
                        )
                    } else {
                        cell.setTextAndValueAndIcon(LocaleController.getString(R.string.EasygramAsrTitle), voiceStatus(), R.drawable.settings_asr, true)
                    }
                    cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText)
                }
                TYPE_CHECK -> {
                    val cell = holder.itemView as TextCheckCell
                    when (position) {
                        paragraphsRow -> cell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramAsrParagraphs),
                            DictationAsr.isParagraphs(),
                            false,
                        )
                        videoCaptionsRow -> cell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramVideoCaptionsFullscreen),
                            VideoPlayerCaptions.isWanted(),
                            true,
                        )
                        chatAutoplayCaptionsRow -> cell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramVideoCaptionsChatAutoplay),
                            VideoPlayerCaptions.isChatAutoplayWanted(),
                            false,
                        )
                    }
                }
                TYPE_SETTING -> {
                    val cell = holder.itemView as TextSettingsCell
                    if (position == storageRow) {
                        cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
                        cell.setTextAndValue(
                            LocaleController.getString(R.string.EasygramAsrStorage),
                            AndroidUtilities.formatFileSize(EasygramAsrModelManager.getUsedSpace() + DictationAsr.getUsedSpace()),
                            true,
                        )
                    } else {
                        cell.setText(LocaleController.getString(R.string.EasygramAsrDeleteAll), false)
                        cell.setTextColor(Theme.getColor(Theme.key_text_RedRegular))
                    }
                }
                TYPE_INFO -> {
                    val resId = when (position) {
                        voiceInfoRow -> R.string.EasygramLocalAiVoiceInfo
                        paragraphsInfoRow -> R.string.EasygramAsrParagraphsInfo
                        captionsInfoRow -> R.string.EasygramVideoCaptionsInfo
                        else -> R.string.EasygramLocalAiStorageInfo
                    }
                    (holder.itemView as TextInfoPrivacyCell).setText(LocaleController.getString(resId))
                }
            }
        }
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_FEATURE = 1
        private const val TYPE_INFO = 2
        private const val TYPE_SHADOW = 3
        private const val TYPE_SETTING = 4
        private const val TYPE_CHECK = 5

        private fun dictationStatus(): String {
            val tgModel = EasygramDictation.getTelegramModel()
            if (tgModel != null) {
                return when {
                    DictationAsr.isDownloading(tgModel) -> LocaleController.formatString(
                        R.string.EasygramLocalAiDownloading,
                        (DictationAsr.progress(tgModel) * 100f).toInt().coerceIn(0, 100),
                    )
                    DictationAsr.isDownloaded(tgModel) -> TelegramAsrModelCell.formatTitle(tgModel)
                    else -> LocaleController.formatString(
                        R.string.EasygramAsrNotDownloaded,
                        TelegramAsrModelCell.formatTitle(tgModel),
                    )
                }
            }
            if (EasygramDictation.isTelegramLiveMode()) {
                val all = DictationAsr.models() ?: emptyArray()
                for (m in all) {
                    if (DictationAsr.isDownloading(m)) {
                        return LocaleController.formatString(
                            R.string.EasygramLocalAiDownloading,
                            (DictationAsr.progress(m) * 100f).toInt().coerceIn(0, 100),
                        )
                    }
                }
                for (m in all) {
                    if (DictationAsr.isDownloaded(m)) {
                        return TelegramAsrModelCell.formatTitle(m)
                    }
                }
                return LocaleController.getString(R.string.EasygramDictationLiveTelegram)
            }
            val model = EasygramDictation.getModel()
            val modelState = model?.let { EasygramAsrModelManager.getState(it) } ?: EasygramAsrModelManager.STATE_NONE
            return when {
                model == null -> LocaleController.getString(R.string.EasygramDictationSelectModel)
                modelState == EasygramAsrModelManager.STATE_DOWNLOADING || modelState == EasygramAsrModelManager.STATE_QUEUED ->
                    LocaleController.formatString(
                        R.string.EasygramLocalAiDownloading,
                        (EasygramAsrModelManager.getProgress(model) * 100f).toInt().coerceIn(0, 100),
                    )
                EasygramAsrModelManager.isReady(model) -> model.title
                else -> LocaleController.formatString(R.string.EasygramAsrNotDownloaded, model.title)
            }
        }

        /** "Off", active download progress, "No model downloaded" or the downloaded models in use. */
        private fun voiceStatus(): String {
            val snapshot = EasygramAsrModelManager.getDownloadSnapshot()
            if (snapshot != null) {
                return LocaleController.formatString(
                    R.string.EasygramLocalAiDownloading,
                    (snapshot.progress * 100f).toInt().coerceIn(0, 100),
                )
            }
            val allTg = DictationAsr.models() ?: emptyArray()
            for (m in allTg) {
                if (DictationAsr.isDownloading(m)) {
                    return LocaleController.formatString(
                        R.string.EasygramLocalAiDownloading,
                        (DictationAsr.progress(m) * 100f).toInt().coerceIn(0, 100),
                    )
                }
            }
            if (!EasygramAsrSettings.isEnabled()) {
                return LocaleController.getString(R.string.EasygramLocalAiOff)
            }
            if (EasygramAsrSettings.isUsingTelegramModel()) {
                val tg = DictationAsr.findModelByName(EasygramAsrSettings.getSelectedTelegramModelName())
                if (tg != null && DictationAsr.isDownloaded(tg)) {
                    return TelegramAsrModelCell.formatTitle(tg)
                }
            }
            val sb = StringBuilder()
            for (lang in arrayOf(EasygramAsrModels.LANG_RU, EasygramAsrModels.LANG_EN)) {
                val m = EasygramAsrModelManager.readyModelFor(lang)
                if (m != null) {
                    if (sb.isNotEmpty()) {
                        sb.append(", ")
                    }
                    sb.append(m.title)
                }
            }
            return if (sb.isNotEmpty()) sb.toString() else LocaleController.getString(R.string.EasygramLocalAiNoModels)
        }
    }
}
