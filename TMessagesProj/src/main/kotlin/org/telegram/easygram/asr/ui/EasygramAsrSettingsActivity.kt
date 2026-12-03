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
import org.telegram.ui.Dictation.DictationAsr

/**
 * Local AI settings screens for message transcription and dictation, with shared model downloads
 * and official Telegram on-device speech recognition models.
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
    private var telegramModels: Array<DictationAsr.Model> = emptyArray()

    private val telegramListener = Runnable { onTelegramModelsChanged() }

    private var rowCount = 0
    private var enableRow = -1
    private var enableInfoRow = -1
    private var timingRow = -1
    private var ruHeaderRow = -1
    private var ruStartRow = -1
    private var ruShadowRow = -1
    private var enHeaderRow = -1
    private var enStartRow = -1
    private var enInfoRow = -1
    private var tgHeaderRow = -1
    private var tgStartRow = -1
    private var tgInfoRow = -1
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
        telegramModels = DictationAsr.models() ?: emptyArray()
        rowCount = 0
        enableRow = -1
        timingRow = -1
        tgHeaderRow = -1
        tgStartRow = -1
        tgInfoRow = -1
        lidHeaderRow = -1
        lidStartRow = -1
        lidInfoRow = -1
        settingsHeaderRow = -1
        langRow = -1
        perfRow = -1
        hapticRow = -1
        wifiRow = -1
        langInfoRow = -1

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
        if (telegramModels.isNotEmpty()) {
            tgHeaderRow = rowCount++
            tgStartRow = rowCount
            rowCount += telegramModels.size
            tgInfoRow = rowCount++
        }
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
        if (!dictation && lidStartRow >= 0 && position >= lidStartRow && position < lidStartRow + lidModels.size) {
            return lidModels[position - lidStartRow]
        }
        return null
    }

    private fun telegramModelAt(position: Int): DictationAsr.Model? {
        if (tgStartRow >= 0 && position >= tgStartRow && position < tgStartRow + telegramModels.size) {
            return telegramModels[position - tgStartRow]
        }
        return null
    }

    override fun onFragmentCreate(): Boolean {
        updateRows()
        EasygramAsrModelManager.addListener(this)
        EasygramAsrModelManager.checkUpdates()
        DictationAsr.addListener(telegramListener)
        DictationAsr.refreshModels()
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
        DictationAsr.removeListener(telegramListener)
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
            val tgModel = if (model == null) telegramModelAt(position) else null
            if (model != null) {
                if (EasygramAsrModels.LANG_ID != model.lang) {
                    selectModel(model)
                }
                if (EasygramAsrModelManager.getState(model) == EasygramAsrModelManager.STATE_NONE) {
                    startDownload(model)
                }
            } else if (tgModel != null) {
                selectTelegramModel(tgModel)
                if (!DictationAsr.isDownloaded(tgModel) && !DictationAsr.isDownloading(tgModel)) {
                    startTelegramDownload(tgModel, update = false)
                }
            } else if (position == timingRow) {
                val items = arrayOf<CharSequence>(
                    LocaleController.getString(R.string.EasygramDictationAfterRelease),
                    LocaleController.getString(R.string.EasygramDictationLiveTelegram),
                )
                showChooser(LocaleController.getString(R.string.EasygramDictationTiming), items) { which ->
                    val mode = if (which == 1) EasygramDictation.MODE_TELEGRAM_LIVE else EasygramDictation.MODE_AFTER_RELEASE
                    EasygramDictation.setMode(mode)
                    adapter?.notifyItemChanged(timingRow)
                    adapter?.notifyItemChanged(enableInfoRow)
                    notifyChats()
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
            EasygramDictation.setModel(model)
        } else {
            EasygramAsrSettings.setSelectedModelId(model.lang, model.id)
        }
        refreshVisibleModelCells(animated = true)
        notifyChats()
    }

    private fun selectTelegramModel(model: DictationAsr.Model) {
        if (dictation) {
            EasygramDictation.setTelegramModelName(model.name)
        } else {
            EasygramAsrSettings.setSelectedTelegramModelName(model.name)
        }
        refreshVisibleModelCells(animated = true)
        notifyChats()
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

    private fun onTelegramModelAction(model: DictationAsr.Model, state: Int) {
        when (state) {
            EasygramAsrModelManager.STATE_NONE -> {
                selectTelegramModel(model)
                startTelegramDownload(model, update = false)
            }
            EasygramAsrModelManager.STATE_UPDATE -> {
                startTelegramDownload(model, update = true)
            }
            EasygramAsrModelManager.STATE_READY -> {
                val activity = parentActivity ?: return
                val dialog = AlertDialog.Builder(activity)
                    .setTitle(LocaleController.getString(R.string.Delete))
                    .setMessage(LocaleController.formatString(R.string.EasygramAsrDeleteModel, TelegramAsrModelCell.formatTitle(model)))
                    .setPositiveButton(LocaleController.getString(R.string.Delete)) { _, _ ->
                        if (EasygramDictation.getTelegramModelName() == model.name) {
                            EasygramDictation.setTelegramModelName(null)
                        }
                        if (EasygramAsrSettings.getSelectedTelegramModelName() == model.name) {
                            EasygramAsrSettings.setSelectedTelegramModelName(null)
                        }
                        DictationAsr.deleteModel(model)
                        notifyChats()
                    }
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                    .create()
                showDialog(dialog)
                dialog.redPositive()
            }
            else -> {
                // Telegram DictationAsr downloads cannot be cancelled mid-flight.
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

    private fun startTelegramDownload(model: DictationAsr.Model, update: Boolean) {
        val runDownload = {
            if (update) {
                DictationAsr.update(model)
            } else {
                DictationAsr.download(model)
            }
        }
        if (EasygramAsrSettings.isWifiOnly() && !ApplicationLoader.isConnectedOrConnectingToWiFi()) {
            val activity = parentActivity ?: return
            val dialog = AlertDialog.Builder(activity)
                .setTitle(LocaleController.getString(R.string.EasygramAsrMeteredTitle))
                .setMessage(
                    LocaleController.formatString(
                        R.string.EasygramAsrMeteredText,
                        model.size(),
                    ),
                )
                .setPositiveButton(LocaleController.getString(R.string.EasygramAsrDownload)) { _, _ ->
                    runDownload()
                }
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .create()
            showDialog(dialog)
        } else {
            runDownload()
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

    private fun onTelegramModelsChanged() {
        val latest = DictationAsr.models() ?: emptyArray()
        val structureChanged = latest.size != telegramModels.size ||
            latest.indices.any { latest[it].name != telegramModels[it].name }
        if (structureChanged) {
            updateRows()
            adapter?.notifyDataSetChanged()
            return
        }
        refreshVisibleModelCells(animated = true)
    }

    private fun refreshVisibleModelCells(animated: Boolean = false) {
        val recycler = listView ?: return
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i)
            val position = recycler.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION) continue
            when (child) {
                is EasygramAsrModelCell -> {
                    val model = child.getModel() ?: continue
                    child.set(model, hasDivider(position), animated, isModelSelected(model))
                }
                is TelegramAsrModelCell -> {
                    val tgModel = telegramModelAt(position) ?: child.getModel() ?: continue
                    child.set(tgModel, hasDivider(position), animated, isTelegramModelSelected(tgModel))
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
            EasygramDictation.getTelegramModelName().isNullOrEmpty() && model === EasygramDictation.getModel()
        } else {
            !EasygramAsrSettings.isUsingTelegramModel() && model.id == EasygramAsrSettings.getSelectedModelId(model.lang)
        }

    private fun isTelegramModelSelected(model: DictationAsr.Model): Boolean =
        if (dictation) {
            model.name == EasygramDictation.getTelegramModelName()
        } else {
            model.name == EasygramAsrSettings.getSelectedTelegramModelName()
        }

    private fun hasDivider(position: Int): Boolean =
        position != ruStartRow + ruModels.size - 1 &&
            position != enStartRow + enModels.size - 1 &&
            (tgStartRow < 0 || position != tgStartRow + telegramModels.size - 1) &&
            (lidStartRow < 0 || position != lidStartRow + lidModels.size - 1)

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
            return type == TYPE_CHECK || type == TYPE_MODEL || type == TYPE_TELEGRAM_MODEL || type == TYPE_SETTING
        }

        override fun getItemCount(): Int = rowCount

        override fun getItemViewType(position: Int): Int {
            if (modelAt(position) != null) return TYPE_MODEL
            if (telegramModelAt(position) != null) return TYPE_TELEGRAM_MODEL
            if (position == ruHeaderRow || position == enHeaderRow || position == tgHeaderRow || position == lidHeaderRow || position == settingsHeaderRow) return TYPE_HEADER
            if (position == enableRow || position == hapticRow || position == wifiRow) return TYPE_CHECK
            if (position == langRow || position == perfRow || position == timingRow) return TYPE_SETTING
            if (position == enableInfoRow || position == enInfoRow || position == tgInfoRow || position == lidInfoRow || position == langInfoRow) return TYPE_INFO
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
                TYPE_TELEGRAM_MODEL -> TelegramAsrModelCell(context).apply {
                    setDelegate { model, state -> onTelegramModelAction(model, state) }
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
                        tgHeaderRow -> R.string.EasygramAsrTelegramModels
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
                TYPE_TELEGRAM_MODEL -> {
                    val model = telegramModelAt(position) ?: return
                    (holder.itemView as TelegramAsrModelCell).set(model, hasDivider(position), false, isTelegramModelSelected(model))
                }
                TYPE_SETTING -> {
                    val cell = holder.itemView as TextSettingsCell
                    cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
                    when (position) {
                        timingRow -> cell.setTextAndValue(
                            LocaleController.getString(R.string.EasygramDictationTiming),
                            LocaleController.getString(
                                if (EasygramDictation.isTelegramLiveMode()) {
                                    R.string.EasygramDictationLiveTelegram
                                } else {
                                    R.string.EasygramDictationAfterRelease
                                },
                            ),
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
                        enableInfoRow -> LocaleController.getString(
                            if (dictation) {
                                if (EasygramDictation.isTelegramLiveMode()) {
                                    R.string.EasygramDictationTimingTelegramInfo
                                } else {
                                    R.string.EasygramDictationTimingInfo
                                }
                            } else {
                                R.string.EasygramAsrEnableInfo
                            },
                        )
                        enInfoRow -> LocaleController.getString(if (dictation) R.string.EasygramDictationModelsInfo else R.string.EasygramAsrModelsInfo)
                        tgInfoRow -> LocaleController.getString(if (dictation) R.string.EasygramDictationTelegramModelsInfo else R.string.EasygramAsrTelegramModelsInfo)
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
        private const val TYPE_TELEGRAM_MODEL = 6
    }
}
