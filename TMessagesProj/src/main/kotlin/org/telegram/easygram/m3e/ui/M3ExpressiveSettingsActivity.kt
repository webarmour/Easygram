/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e.ui

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.easygram.settings.EasygramPreferences
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.HeaderCell
import org.telegram.ui.Cells.ShadowSectionCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView

/**
 * Settings → Material 3 Expressive: the on/off switch, a live preview of everything it turns on, then the parts
 * that can be tuned separately (voice messages, mini player wave, download haptic).
 */
class M3ExpressiveSettingsActivity : BaseFragment() {

    private lateinit var listView: RecyclerListView
    private lateinit var adapter: ListAdapter
    private var rows: RowLayout = RowLayout.build(false)

    private fun updateRows() {
        rows = RowLayout.build(EasygramPreferences.isMaterialExpressiveEnabled())
    }

    override fun onFragmentCreate(): Boolean {
        updateRows()
        return super.onFragmentCreate()
    }

    override fun createView(context: Context): View {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(LocaleController.getString(R.string.EasygramM3eTitle))
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) finishFragment()
            }
        })

        val root = FrameLayout(context)
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray))
        listView = RecyclerListView(context)
        listView.layoutManager = LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)
        adapter = ListAdapter(context)
        listView.adapter = adapter
        listView.isVerticalScrollBarEnabled = false
        root.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))

        listView.setOnItemClickListener { view, position ->
            when (position) {
                rows.enableRow -> {
                    val next = !EasygramPreferences.isMaterialExpressiveEnabled()
                    EasygramPreferences.setMaterialExpressiveEnabled(next)
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                    val oldCount = rows.rowCount
                    updateRows()
                    if (next) {
                        adapter.notifyItemRangeInserted(rows.enableInfoRow + 1, rows.rowCount - oldCount)
                    } else {
                        adapter.notifyItemRangeRemoved(rows.enableInfoRow + 1, oldCount - rows.rowCount)
                    }
                    notifyChats()
                }
                rows.voiceRow -> {
                    val next = !EasygramPreferences.isM3eVoiceEnabled()
                    EasygramPreferences.setM3eVoiceEnabled(next)
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                    adapter.notifyItemChanged(rows.voicePreviewRow) // dims / restores the voice preview
                    notifyChats()
                }
                rows.miniDetailedRow -> {
                    setMiniDetailed(false, !EasygramPreferences.isMiniPlayerDetailedWaveEnabled(false))
                }
                rows.miniVoiceDetailedRow -> {
                    setMiniDetailed(true, !EasygramPreferences.isMiniPlayerDetailedWaveEnabled(true))
                }
                rows.hapticRow -> {
                    val next = !EasygramPreferences.isDownloadHapticEnabled()
                    EasygramPreferences.setDownloadHapticEnabled(next)
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                    if (next) {
                        view.performHapticFeedback(
                            HapticFeedbackConstants.KEYBOARD_TAP,
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                        )
                    }
                }
            }
        }

        fragmentView = root
        return root
    }

    private fun setMiniDetailed(voice: Boolean, detailed: Boolean) {
        EasygramPreferences.setMiniPlayerDetailedWaveEnabled(voice, detailed)
        adapter.notifyItemChanged(if (voice) rows.miniVoiceDetailedRow else rows.miniDetailedRow)
        adapter.notifyItemChanged(if (voice) rows.miniVoicePreviewRow else rows.miniPreviewRow)
    }

    private fun notifyChats() {
        NotificationCenter.getInstance(currentAccount)
            .postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL)
    }

    private inner class ListAdapter(
        private val context: Context
    ) : RecyclerListView.SelectionAdapter() {

        override fun isEnabled(holder: RecyclerView.ViewHolder): Boolean =
            holder.itemViewType == TYPE_CHECK

        override fun getItemCount(): Int = rows.rowCount

        override fun getItemViewType(position: Int): Int = rows.viewTypeFor(position)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view: View = when (viewType) {
                TYPE_HEADER -> HeaderCell(context)
                TYPE_CHECK -> TextCheckCell(context)
                TYPE_INFO -> TextInfoPrivacyCell(context)
                TYPE_OVERVIEW -> EasygramM3eOverviewCell(context)
                TYPE_VOICE -> EasygramWavePreviewCell(context)
                TYPE_MINI_WAVES, TYPE_MINI_VOICE_WAVES -> {
                    val voice = viewType == TYPE_MINI_VOICE_WAVES
                    EasygramMiniWavePreviewCell(context, voice).apply {
                        setListener { detailed -> setMiniDetailed(voice, detailed) }
                    }
                }
                TYPE_LOADERS -> EasygramLoaderPreviewCell(context)
                else -> ShadowSectionCell(context)
            }
            if (viewType != TYPE_INFO && viewType != TYPE_SHADOW) {
                view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
            }
            view.layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            )
            return RecyclerListView.Holder(view)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder.itemViewType) {
                TYPE_HEADER -> {
                    val cell = holder.itemView as HeaderCell
                    when (position) {
                        rows.overviewHeaderRow -> cell.setText(LocaleController.getString(R.string.EasygramM3eOverviewHeader))
                        rows.voiceHeaderRow -> cell.setText(LocaleController.getString(R.string.EasygramM3eVoiceHeader))
                        rows.miniHeaderRow -> cell.setText(LocaleController.getString(R.string.EasygramM3eMiniPlayerHeader))
                        rows.downloadHeaderRow -> cell.setText(LocaleController.getString(R.string.EasygramM3eDownloadHeader))
                    }
                }
                TYPE_CHECK -> {
                    val cell = holder.itemView as TextCheckCell
                    when (position) {
                        rows.enableRow -> cell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramMaterialExpressive),
                            EasygramPreferences.isMaterialExpressiveEnabled(),
                            false
                        )
                        rows.voiceRow -> cell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramM3eVoice),
                            EasygramPreferences.isM3eVoiceEnabled(),
                            false
                        )
                        rows.miniDetailedRow -> cell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramM3eMiniMusicDetailed),
                            EasygramPreferences.isMiniPlayerDetailedWaveEnabled(false),
                            false
                        )
                        rows.miniVoiceDetailedRow -> cell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramM3eMiniVoiceDetailed),
                            EasygramPreferences.isMiniPlayerDetailedWaveEnabled(true),
                            false
                        )
                        rows.hapticRow -> cell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramDownloadHaptic),
                            EasygramPreferences.isDownloadHapticEnabled(),
                            false
                        )
                    }
                }
                TYPE_INFO -> {
                    val cell = holder.itemView as TextInfoPrivacyCell
                    cell.setText(
                        LocaleController.getString(
                            if (position == rows.hapticInfoRow) R.string.EasygramDownloadHapticInfo
                            else R.string.EasygramM3eOverviewInfo
                        )
                    )
                }
                TYPE_VOICE, TYPE_MINI_WAVES, TYPE_MINI_VOICE_WAVES -> {
                    holder.itemView.invalidate()
                }
            }
        }
    }

    internal data class RowLayout(
        val rowCount: Int,
        val enableRow: Int,
        val overviewHeaderRow: Int,
        val overviewRow: Int,
        val loadersPreviewRow: Int,
        val enableInfoRow: Int,
        val voiceHeaderRow: Int,
        val voicePreviewRow: Int,
        val voiceRow: Int,
        val voiceShadowRow: Int,
        val miniHeaderRow: Int,
        val miniDetailedRow: Int,
        val miniPreviewRow: Int,
        val miniVoiceDetailedRow: Int,
        val miniVoicePreviewRow: Int,
        val miniShadowRow: Int,
        val downloadHeaderRow: Int,
        val hapticRow: Int,
        val hapticInfoRow: Int
    ) {
        fun viewTypeFor(position: Int): Int = when (position) {
            overviewHeaderRow, voiceHeaderRow, miniHeaderRow, downloadHeaderRow -> TYPE_HEADER
            enableRow, voiceRow, miniDetailedRow, miniVoiceDetailedRow, hapticRow -> TYPE_CHECK
            enableInfoRow, hapticInfoRow -> TYPE_INFO
            overviewRow -> TYPE_OVERVIEW
            voicePreviewRow -> TYPE_VOICE
            miniPreviewRow -> TYPE_MINI_WAVES
            miniVoicePreviewRow -> TYPE_MINI_VOICE_WAVES
            loadersPreviewRow -> TYPE_LOADERS
            else -> TYPE_SHADOW
        }

        companion object {
            fun build(m3eEnabled: Boolean): RowLayout {
                var n = 0
                val enableRow = n++
                // always shown: what the main switch turns on
                val overviewHeaderRow = n++
                val overviewRow = n++
                val loadersPreviewRow = n++
                val enableInfoRow = n++
                // separately tunable parts, only while M3E is on
                val voiceHeaderRow = if (m3eEnabled) n++ else -1
                val voicePreviewRow = if (m3eEnabled) n++ else -1
                val voiceRow = if (m3eEnabled) n++ else -1
                val voiceShadowRow = if (m3eEnabled) n++ else -1
                val miniHeaderRow = if (m3eEnabled) n++ else -1
                val miniDetailedRow = if (m3eEnabled) n++ else -1
                val miniPreviewRow = if (m3eEnabled) n++ else -1
                val miniVoiceDetailedRow = if (m3eEnabled) n++ else -1
                val miniVoicePreviewRow = if (m3eEnabled) n++ else -1
                val miniShadowRow = if (m3eEnabled) n++ else -1
                val downloadHeaderRow = if (m3eEnabled) n++ else -1
                val hapticRow = if (m3eEnabled) n++ else -1
                val hapticInfoRow = if (m3eEnabled) n++ else -1
                return RowLayout(
                    rowCount = n,
                    enableRow = enableRow,
                    overviewHeaderRow = overviewHeaderRow,
                    overviewRow = overviewRow,
                    loadersPreviewRow = loadersPreviewRow,
                    enableInfoRow = enableInfoRow,
                    voiceHeaderRow = voiceHeaderRow,
                    voicePreviewRow = voicePreviewRow,
                    voiceRow = voiceRow,
                    voiceShadowRow = voiceShadowRow,
                    miniHeaderRow = miniHeaderRow,
                    miniDetailedRow = miniDetailedRow,
                    miniPreviewRow = miniPreviewRow,
                    miniVoiceDetailedRow = miniVoiceDetailedRow,
                    miniVoicePreviewRow = miniVoicePreviewRow,
                    miniShadowRow = miniShadowRow,
                    downloadHeaderRow = downloadHeaderRow,
                    hapticRow = hapticRow,
                    hapticInfoRow = hapticInfoRow
                )
            }
        }
    }

    companion object {
        internal const val TYPE_HEADER = 0
        internal const val TYPE_CHECK = 1
        internal const val TYPE_INFO = 2
        internal const val TYPE_SHADOW = 3
        internal const val TYPE_VOICE = 4
        internal const val TYPE_MINI_WAVES = 5
        internal const val TYPE_LOADERS = 6
        internal const val TYPE_OVERVIEW = 7
        internal const val TYPE_MINI_VOICE_WAVES = 8
    }
}
