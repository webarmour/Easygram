/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.easygram.asr.EasygramAsrDownloadService
import org.telegram.easygram.asr.EasygramAsrModelManager
import org.telegram.easygram.asr.EasygramAsrModels
import org.telegram.easygram.asr.EasygramAsrSettings
import org.telegram.easygram.asr.EasygramDictation
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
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
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.PermissionRequest
import org.telegram.ui.Components.RecyclerListView

/**
 * Local AI settings screens for message transcription and dictation, with shared model downloads.
 */
class EasygramAsrSettingsActivity @JvmOverloads constructor(
    private val dictation: Boolean = false,
) : BaseFragment(), EasygramAsrModelManager.Listener {

    private var listView: RecyclerListView? = null
    private var adapter: ListAdapter? = null
    private var screenVisible = false
    private var notificationPermissionAsked = false

    private val ruModels = EasygramAsrModels.forLang(EasygramAsrModels.LANG_RU)
    private val enModels = EasygramAsrModels.forLang(EasygramAsrModels.LANG_EN)
    private val lidModels = EasygramAsrModels.forLang(EasygramAsrModels.LANG_ID)

    private var rowCount = 0
    private var enableRow = -1
    private var enableInfoRow = 0
    private var timingRow = -1
    private var ruHeaderRow = 0
    private var ruStartRow = 0
    private var ruShadowRow = 0
    private var enHeaderRow = 0
    private var enStartRow = 0
    private var enInfoRow = 0
    private var lidHeaderRow = -1
    private var lidStartRow = -1
    private var lidInfoRow = -1
    private var settingsHeaderRow = -1
    private var langRow = -1
    private var perfRow = -1
    private var hapticRow = -1
    private var wifiRow = -1
    private var langInfoRow = -1

    private fun updateRows() {
        rowCount = 0
        if (dictation) {
            timingRow = rowCount++
        } else {
            enableRow = rowCount++
        }
        enableInfoRow = rowCount++
        ruHeaderRow = rowCount++
        ruStartRow = rowCount
        rowCount += ruModels.size
        ruShadowRow = rowCount++
        enHeaderRow = rowCount++
        enStartRow = rowCount
        rowCount += enModels.size
        enInfoRow = rowCount++
        if (dictation) {
            return
        }
        lidHeaderRow = rowCount++
        lidStartRow = rowCount
        rowCount += lidModels.size
        lidInfoRow = rowCount++
        settingsHeaderRow = rowCount++
        langRow = rowCount++
        perfRow = rowCount++
        hapticRow = rowCount++
        wifiRow = rowCount++
        langInfoRow = rowCount++
    }

    private fun modelAt(position: Int): EasygramAsrModels.Model? {
        if (position >= ruStartRow && position < ruStartRow + ruModels.size) {
            return ruModels[position - ruStartRow]
        }
        if (position >= enStartRow && position < enStartRow + enModels.size) {
            return enModels[position - enStartRow]
        }
        if (!dictation && position >= lidStartRow && position < lidStartRow + lidModels.size) {
            return lidModels[position - lidStartRow]
        }
        return null
    }

    override fun onFragmentCreate(): Boolean {
        updateRows()
        EasygramAsrModelManager.addListener(this)
        EasygramAsrModelManager.checkUpdates()
        return super.onFragmentCreate()
    }

    override fun onResume() {
        super.onResume()
        if (!screenVisible) {
            screenVisible = true
            EasygramAsrModelManager.onSettingsScreenVisibilityChanged(true)
        }
        EasygramAsrDownloadService.clearResultNotification(ApplicationLoader.applicationContext)
        refreshVisibleModelCells()
    }

    override fun onPause() {
        if (screenVisible) {
            screenVisible = false
            EasygramAsrModelManager.onSettingsScreenVisibilityChanged(false)
        }
        super.onPause()
    }

    override fun onFragmentDestroy() {
        if (screenVisible) {
            screenVisible = false
            EasygramAsrModelManager.onSettingsScreenVisibilityChanged(false)
        }
        EasygramAsrModelManager.removeListener(this)
        super.onFragmentDestroy()
    }

    override fun createView(context: Context): View {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(LocaleController.getString(if (dictation) R.string.EasygramDictationTitle else R.string.EasygramAsrTitle))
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
            itemAnimator = DefaultItemAnimator().apply {
                supportsChangeAnimations = false
            }
        }
        listView = recycler
        root.addView(recycler, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))

        recycler.setOnItemClickListener { view, position ->
            val model = modelAt(position)
            if (model != null) {
                if (EasygramAsrModels.LANG_ID != model.lang) {
                    selectModel(model)
                }
                if (EasygramAsrModelManager.getState(model) == EasygramAsrModelManager.STATE_NONE) {
                    startDownload(model)
                }
            } else if (position == enableRow) {
                val next = !EasygramAsrSettings.isEnabled()
                EasygramAsrSettings.setEnabled(next)
                (view as TextCheckCell).isChecked = next
                notifyChats()
            } else if (position == hapticRow) {
                val next = !EasygramAsrSettings.isRevealHaptic()
                EasygramAsrSettings.setRevealHaptic(next)
                (view as TextCheckCell).isChecked = next
                if (next) {
                    view.performHapticFeedback(
                        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP,
                        HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
                    )
                }
            } else if (position == wifiRow) {
                val next = !EasygramAsrSettings.isWifiOnly()
                EasygramAsrSettings.setWifiOnly(next)
                (view as TextCheckCell).isChecked = next
            } else if (position == langRow) {
                val items = arrayOf<CharSequence>(
                    LocaleController.getString(R.string.EasygramAsrLangAuto),
                    LocaleController.getString(R.string.EasygramAsrRussian),
                    LocaleController.getString(R.string.EasygramAsrEnglish),
                )
                showChooser(LocaleController.getString(R.string.EasygramAsrLanguage), items) { which ->
                    EasygramAsrSettings.setLangMode(which)
                    adapter?.notifyItemChanged(langRow)
                }
            } else if (position == perfRow) {
                val items = arrayOf<CharSequence>(
                    LocaleController.getString(R.string.EasygramAsrPerfGentle),
                    LocaleController.getString(R.string.EasygramAsrPerfEconomy),
                    LocaleController.getString(R.string.EasygramAsrPerfFast),
                )
                val values = intArrayOf(
                    EasygramAsrSettings.PERF_GENTLE,
                    EasygramAsrSettings.PERF_BALANCED,
                    EasygramAsrSettings.PERF_FAST,
                )
                showChooser(LocaleController.getString(R.string.EasygramAsrPerformance), items) { which ->
                    EasygramAsrSettings.setPerformance(values[which])
                    adapter?.notifyItemChanged(perfRow)
                }
            }
        }

        fragmentView = root
        return root
    }

    private fun showChooser(title: CharSequence, items: Array<CharSequence>, onSelect: (Int) -> Unit) {
        val activity = parentActivity ?: return
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(title)
        builder.setItems(items) { _, which -> onSelect(which) }
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null)
        showDialog(builder.create())
    }

    private fun selectModel(model: EasygramAsrModels.Model) {
        if (dictation) {
            val previous = EasygramDictation.getModel()
            EasygramDictation.setModel(model)
            if (previous != null && previous !== model) {
                updateModelCell(previous)
            }
            updateModelCell(model)
            return
        }
        EasygramAsrSettings.setSelectedModelId(model.lang, model.id)
        val list = if (model.lang == EasygramAsrModels.LANG_RU) ruModels else enModels
        for (m in list) {
            updateModelCell(m)
        }
    }

    private fun onModelAction(model: EasygramAsrModels.Model, state: Int) {
        when (state) {
            EasygramAsrModelManager.STATE_NONE -> {
                if (EasygramAsrModels.LANG_ID != model.lang) {
                    selectModel(model)
                }
                startDownload(model)
            }
            EasygramAsrModelManager.STATE_UPDATE -> {
                startDownload(model)
            }
            EasygramAsrModelManager.STATE_READY -> {
                val activity = parentActivity ?: return
                val dialog = AlertDialog.Builder(activity)
                    .setTitle(LocaleController.getString(R.string.Delete))
                    .setMessage(LocaleController.formatString(R.string.EasygramAsrDeleteModel, model.title))
                    .setPositiveButton(LocaleController.getString(R.string.Delete)) { _, _ ->
                        EasygramAsrModelManager.delete(model)
                        notifyChats()
                    }
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                    .create()
                showDialog(dialog)
                dialog.redPositive()
            }
            else -> {
                EasygramAsrModelManager.cancel(model)
            }
        }
    }

    private fun startDownload(model: EasygramAsrModels.Model) {
        if (EasygramAsrModelManager.download(model, false) == EasygramAsrModelManager.ERROR_WIFI_REQUIRED) {
            val activity = parentActivity ?: return
            val dialog = AlertDialog.Builder(activity)
                .setTitle(LocaleController.getString(R.string.EasygramAsrMeteredTitle))
                .setMessage(
                    LocaleController.formatString(
                        R.string.EasygramAsrMeteredText,
                        AndroidUtilities.formatFileSize(EasygramAsrModelManager.downloadSize(model)),
                    ),
                )
                .setPositiveButton(LocaleController.getString(R.string.EasygramAsrDownload)) { _, _ ->
                    EasygramAsrModelManager.download(model, true)
                    ensureNotificationPermission()
                }
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .create()
            showDialog(dialog)
        } else {
            ensureNotificationPermission()
        }
    }

    /**
     * Android 13+ hides the foreground-service progress notification (it only shows up in the
     * "Active apps" list) until POST_NOTIFICATIONS is granted, so ask for it once per screen when a
     * background download actually starts.
     */
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || notificationPermissionAsked) {
            return
        }
        val activity = parentActivity ?: return
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return
        }
        if (!EasygramAsrModelManager.hasActiveDownloads()) {
            return
        }
        notificationPermissionAsked = true
        PermissionRequest.requestPermission(Manifest.permission.POST_NOTIFICATIONS) { granted ->
            if (granted == true) {
                EasygramAsrDownloadService.refreshNotification()
            } else if (parentActivity != null && fragmentView != null) {
                BulletinFactory.of(this).createSimpleBulletin(
                    R.raw.info,
                    LocaleController.getString(R.string.EasygramAsrNotifPermission),
                    LocaleController.getString(R.string.Settings),
                ) { PermissionRequest.showPermissionSettings(Manifest.permission.POST_NOTIFICATIONS) }.show()
            }
        }
    }

    override fun onAsrModelChanged(modelId: String) {
        val model = EasygramAsrModels.byId(modelId)
        if (model == null || listView == null) {
            return
        }
        updateModelCell(model)
    }

    private fun refreshVisibleModelCells() {
        val recycler = listView ?: return
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i)
            if (child is EasygramAsrModelCell) {
                val model = child.getModel() ?: continue
                val position = recycler.getChildAdapterPosition(child)
                if (position != RecyclerView.NO_POSITION) {
                    child.set(model, hasDivider(position), false, isModelSelected(model))
                }
            }
        }
    }

    private fun updateModelCell(model: EasygramAsrModels.Model) {
        val recycler = listView ?: return
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i)
            if (child is EasygramAsrModelCell && child.getModel() === model) {
                val position = recycler.getChildAdapterPosition(child)
                if (position != RecyclerView.NO_POSITION) {
                    child.set(model, hasDivider(position), true, isModelSelected(model))
                }
            }
        }
    }

    private fun isModelSelected(model: EasygramAsrModels.Model): Boolean =
        if (dictation) {
            model === EasygramDictation.getModel()
        } else {
            model.id == EasygramAsrSettings.getSelectedModelId(model.lang)
        }

    private fun hasDivider(position: Int): Boolean =
        position != ruStartRow + ruModels.size - 1 &&
            position != enStartRow + enModels.size - 1 &&
            position != lidStartRow + lidModels.size - 1

    private fun notifyChats() {
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            if (UserConfig.getInstance(a).isClientActivated) {
                NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL)
            }
        }
    }

    private inner class ListAdapter(private val context: Context) : RecyclerListView.SelectionAdapter() {

        override fun isEnabled(holder: RecyclerView.ViewHolder): Boolean {
            val type = holder.itemViewType
            return holder.adapterPosition != timingRow &&
                (type == TYPE_CHECK || type == TYPE_MODEL || type == TYPE_SETTING)
        }

        override fun getItemCount(): Int = rowCount

        override fun getItemViewType(position: Int): Int {
            if (modelAt(position) != null) return TYPE_MODEL
            if (position == ruHeaderRow || position == enHeaderRow || position == lidHeaderRow || position == settingsHeaderRow) return TYPE_HEADER
            if (position == enableRow || position == hapticRow || position == wifiRow) return TYPE_CHECK
            if (position == langRow || position == perfRow || position == timingRow) return TYPE_SETTING
            if (position == enableInfoRow || position == enInfoRow || position == lidInfoRow || position == langInfoRow) return TYPE_INFO
            return TYPE_SHADOW
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view: View = when (viewType) {
                TYPE_HEADER -> HeaderCell(context)
                TYPE_CHECK -> TextCheckCell(context)
                TYPE_INFO -> TextInfoPrivacyCell(context)
                TYPE_MODEL -> EasygramAsrModelCell(context).apply {
                    setDelegate { model, state -> onModelAction(model, state) }
                }
                TYPE_SETTING -> TextSettingsCell(context)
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
                    val cell = holder.itemView as HeaderCell
                    val res = when (position) {
                        ruHeaderRow -> R.string.EasygramAsrRussian
                        enHeaderRow -> R.string.EasygramAsrEnglish
                        lidHeaderRow -> R.string.EasygramAsrLidHeader
                        else -> R.string.EasygramAsrSettingsHeader
                    }
                    cell.setText(LocaleController.getString(res))
                }
                TYPE_CHECK -> {
                    val cell = holder.itemView as TextCheckCell
                    when (position) {
                        enableRow -> cell.setTextAndCheck(LocaleController.getString(R.string.EasygramAsrEnable), EasygramAsrSettings.isEnabled(), false)
                        hapticRow -> cell.setTextAndValueAndCheck(
                            LocaleController.getString(R.string.EasygramAsrHaptic),
                            LocaleController.getString(R.string.EasygramAsrHapticInfo),
                            EasygramAsrSettings.isRevealHaptic(),
                            true,
                            true,
                        )
                        wifiRow -> cell.setTextAndCheck(LocaleController.getString(R.string.EasygramAsrWifiOnly), EasygramAsrSettings.isWifiOnly(), false)
                    }
                }
                TYPE_MODEL -> {
                    val model = modelAt(position) ?: return
                    (holder.itemView as EasygramAsrModelCell).set(model, hasDivider(position), false, isModelSelected(model))
                }
                TYPE_SETTING -> {
                    val cell = holder.itemView as TextSettingsCell
                    cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
                    when (position) {
                        timingRow -> cell.setTextAndValue(
                            LocaleController.getString(R.string.EasygramDictationTiming),
                            LocaleController.getString(if (EasygramDictation.isLive()) R.string.EasygramDictationLive else R.string.EasygramDictationAfterRelease),
                            false,
                        )
                        langRow -> {
                            val mode = EasygramAsrSettings.getLangMode()
                            val langRes = when (mode) {
                                EasygramAsrSettings.LANG_RU -> R.string.EasygramAsrRussian
                                EasygramAsrSettings.LANG_EN -> R.string.EasygramAsrEnglish
                                else -> R.string.EasygramAsrLangAuto
                            }
                            cell.setTextAndValue(LocaleController.getString(R.string.EasygramAsrLanguage), LocaleController.getString(langRes), true)
                        }
                        perfRow -> {
                            val perfRes = when {
                                EasygramAsrSettings.getPerformance() == EasygramAsrSettings.PERF_FAST -> R.string.EasygramAsrPerfFast
                                EasygramAsrSettings.isGentle() -> R.string.EasygramAsrPerfGentle
                                else -> R.string.EasygramAsrPerfEconomy
                            }
                            cell.setTextAndValue(LocaleController.getString(R.string.EasygramAsrPerformance), LocaleController.getString(perfRes), true)
                        }
                    }
                }
                TYPE_INFO -> {
                    val cell = holder.itemView as TextInfoPrivacyCell
                    val text = when (position) {
                        enableInfoRow -> LocaleController.getString(if (dictation) R.string.EasygramDictationTimingInfo else R.string.EasygramAsrEnableInfo)
                        enInfoRow -> LocaleController.getString(if (dictation) R.string.EasygramDictationModelsInfo else R.string.EasygramAsrModelsInfo)
                        lidInfoRow -> LocaleController.getString(R.string.EasygramAsrLidInfo)
                        else -> "${LocaleController.getString(R.string.EasygramAsrLanguageInfo)}\n\n${LocaleController.getString(R.string.EasygramAsrPerfInfo)}"
                    }
                    cell.setText(text)
                }
            }
        }
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_CHECK = 1
        private const val TYPE_INFO = 2
        private const val TYPE_SHADOW = 3
        private const val TYPE_MODEL = 4
        private const val TYPE_SETTING = 5
    }
}
