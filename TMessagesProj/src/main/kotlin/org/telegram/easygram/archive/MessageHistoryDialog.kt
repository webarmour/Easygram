/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.archive

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.Emoji
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import kotlin.math.max

/**
 * Builds and presents the local on-device message archive version history dialog extracted from
 * [org.telegram.ui.ChatActivity].
 */
object MessageHistoryDialog {

    @JvmStatic
    fun hasMessageHistory(
        chatMode: Int,
        defaultChatMode: Int,
        message: MessageObject,
        isEphemeral: Boolean,
    ): Boolean {
        val owner = message.messageOwner ?: return false
        val hasHistory = (MessageArchiveStorage.SHOW_DELETED_MESSAGES_ENABLED && owner.localArchiveDeleted) ||
            (owner.flags and TLRPC.MESSAGE_FLAG_EDITED) != 0 ||
            owner.edit_date != 0
        return chatMode == defaultChatMode && message.id > 0 && !isEphemeral && hasHistory
    }

    @JvmStatic
    fun showEmpty(context: Context, resourcesProvider: Theme.ResourcesProvider?) {
        AlertDialog.Builder(context, resourcesProvider)
            .setTitle(LocaleController.getString(R.string.MessageArchiveHistory))
            .setMessage(LocaleController.getString(R.string.MessageArchiveEmpty))
            .setPositiveButton(LocaleController.getString(R.string.OK), null)
            .show()
    }

    @JvmStatic
    fun show(
        fragment: BaseFragment,
        rawVersions: ArrayList<TLRPC.Message>,
        inputView: View?,
        resourcesProvider: Theme.ResourcesProvider?,
        onOpenMedia: Utilities.Callback2<TLRPC.Message, AlertDialog?>,
    ) {
        val context = fragment.parentActivity ?: return
        val versions = deduplicateVersions(rawVersions)

        val dialogRef = arrayOfNulls<AlertDialog>(1)
        val addedColor = Theme.getColor(Theme.key_color_green, resourcesProvider)
        val removedColor = Theme.getColor(Theme.key_text_RedRegular, resourcesProvider)
        val grayColor = Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider)
        val textColor = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider)
        val linkColor = Theme.getColor(Theme.key_dialogTextBlue, resourcesProvider)

        val list = LinearLayout(context)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(24f), dp(4f), dp(24f), dp(8f))

        for (i in versions.indices) {
            val version = versions[i]
            if (i > 0) {
                val divider = View(context)
                divider.setBackgroundColor(Theme.multAlpha(grayColor, 0.25f))
                list.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 0f, 10f, 0f, 10f))
            }

            val header = StringBuilder()
            header.append(
                if (i == 0) {
                    LocaleController.getString(R.string.MessageArchiveOriginal)
                } else {
                    LocaleController.formatString(R.string.MessageArchiveVersion, i + 1)
                },
            )
            val timestamp = if (version.edit_date != 0) version.edit_date else version.date
            header.append(" · ").append(LocaleController.formatDateTime(timestamp.toLong(), false))
            if (MessageArchiveStorage.SHOW_DELETED_MESSAGES_ENABLED && version.localArchiveDeleted && i == versions.size - 1) {
                header.append(" · ").append(LocaleController.getString(R.string.MessageArchiveDeleted))
            }
            val headerView = TextView(context)
            headerView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            headerView.typeface = AndroidUtilities.bold()
            headerView.setTextColor(grayColor)
            headerView.text = header
            list.addView(headerView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 4f))

            val bodyView = TextView(context)
            bodyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            bodyView.setTextColor(textColor)
            bodyView.setLineSpacing(dp(2f).toFloat(), 1f)
            bodyView.setTextIsSelectable(true)
            val text = version.message ?: ""
            var body: CharSequence = if (i == 0) {
                if (TextUtils.isEmpty(text)) "—" else text
            } else {
                val prevText = versions[i - 1].message
                if (TextUtils.equals(prevText ?: "", text)) {
                    if (TextUtils.isEmpty(text)) "—" else text
                } else {
                    MessageHistoryDiff.build(prevText, text, addedColor, removedColor)
                }
            }
            body = Emoji.replaceEmoji(body, bodyView.paint.fontMetricsInt, false)
            bodyView.text = body
            list.addView(bodyView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

            if (version.media is TLRPC.TL_messageMediaPhoto || version.media is TLRPC.TL_messageMediaDocument) {
                val mediaView = TextView(context)
                mediaView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                mediaView.typeface = AndroidUtilities.bold()
                mediaView.setTextColor(linkColor)
                mediaView.text = LocaleController.getString(R.string.MessageArchiveOpenMedia)
                mediaView.setPadding(0, dp(6f), 0, dp(2f))
                mediaView.setOnClickListener {
                    onOpenMedia.run(version, dialogRef[0])
                }
                list.addView(mediaView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
            }
        }

        // The dialog is vertically centered, so to keep its bottom (OK button) above the chat input
        // field the whole dialog must leave room for the input field (plus a gap) at both edges.
        val inputHeight = if (inputView != null && inputView.visibility == View.VISIBLE) {
            inputView.measuredHeight
        } else {
            0
        }
        val bottomReserve = max(inputHeight, dp(56f)) + AndroidUtilities.navigationBarHeight + dp(16f)
        val dialogChrome = dp(140f) // title + buttons + paddings
        val scrollView = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxHeight = max(dp(160f), AndroidUtilities.displaySize.y - 2 * bottomReserve - dialogChrome)
                val specSize = MeasureSpec.getSize(heightMeasureSpec)
                val constrainedHeightSpec = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED || specSize > maxHeight) {
                    MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
                } else {
                    heightMeasureSpec
                }
                super.onMeasure(widthMeasureSpec, constrainedHeightSpec)
            }
        }
        scrollView.addView(list, FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        dialogRef[0] = AlertDialog.Builder(context, resourcesProvider)
            .setTitle(LocaleController.getString(R.string.MessageArchiveHistory))
            .setView(scrollView)
            .setPositiveButton(LocaleController.getString(R.string.OK), null)
            .create()
        fragment.showDialog(dialogRef[0])
    }

    /**
     * Reverses newest-first archive rows and keeps the newest snapshot of each consecutive revision.
     * Text and caption snapshots can have different edit timestamps for the same content.
     */
    @JvmStatic
    fun deduplicateVersions(rawVersions: List<TLRPC.Message>): ArrayList<TLRPC.Message> {
        val versions = ArrayList<TLRPC.Message>(rawVersions.size)
        for (i in rawVersions.indices.reversed()) {
            val version = rawVersions[i]
            val previous = versions.lastOrNull()
            if (previous != null && sameVersionContent(previous, version)) {
                versions[versions.lastIndex] = version
            } else {
                versions.add(version)
            }
        }
        return versions
    }

    private fun sameVersionContent(previous: TLRPC.Message, current: TLRPC.Message): Boolean {
        if (previous.message.orEmpty() != current.message.orEmpty() ||
            previous.invert_media != current.invert_media ||
            !sameSerializedContent(previous.rich_message, current.rich_message)
        ) {
            return false
        }

        val previousEntities = previous.entities.orEmpty()
        val currentEntities = current.entities.orEmpty()
        if (previousEntities.size != currentEntities.size ||
            previousEntities.indices.any { !sameSerializedContent(previousEntities[it], currentEntities[it]) }
        ) {
            return false
        }

        val previousMedia = previous.media?.takeUnless { it is TLRPC.TL_messageMediaEmpty }
        val currentMedia = current.media?.takeUnless { it is TLRPC.TL_messageMediaEmpty }
        if (previousMedia?.javaClass != currentMedia?.javaClass) return false
        return when {
            previousMedia == null && currentMedia == null -> true
            previousMedia is TLRPC.TL_messageMediaPhoto && currentMedia is TLRPC.TL_messageMediaPhoto ->
                previousMedia.photo?.id == currentMedia.photo?.id &&
                    previousMedia.document?.id == currentMedia.document?.id &&
                    previousMedia.spoiler == currentMedia.spoiler &&
                    previousMedia.live_photo == currentMedia.live_photo &&
                    previousMedia.ttl_seconds == currentMedia.ttl_seconds
            previousMedia is TLRPC.TL_messageMediaDocument && currentMedia is TLRPC.TL_messageMediaDocument ->
                previousMedia.document?.id == currentMedia.document?.id &&
                    previousMedia.video_cover?.id == currentMedia.video_cover?.id &&
                    previousMedia.video_timestamp == currentMedia.video_timestamp &&
                    previousMedia.spoiler == currentMedia.spoiler &&
                    previousMedia.live_photo == currentMedia.live_photo &&
                    previousMedia.ttl_seconds == currentMedia.ttl_seconds
            else -> previous.edit_date == current.edit_date
        }
    }

    private fun sameSerializedContent(previous: TLObject?, current: TLObject?): Boolean {
        if (previous === current) return true
        if (previous == null || current == null || previous.javaClass != current.javaClass) return false

        val previousData = SerializedData()
        val currentData = SerializedData()
        try {
            previous.serializeToStream(previousData)
            current.serializeToStream(currentData)
            return previousData.toByteArray().contentEquals(currentData.toByteArray())
        } finally {
            previousData.cleanup()
            currentData.cleanup()
        }
    }
}
