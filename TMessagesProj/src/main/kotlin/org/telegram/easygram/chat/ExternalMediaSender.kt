/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.SharedConfig
import org.telegram.tgnet.TLRPC
import java.io.File

/**
 * Helpers extracted from [org.telegram.ui.ChatActivity] for external/embedded media picker URI
 * handling and copying chat photos to the system clipboard.
 */
object ExternalMediaSender {

    @JvmStatic
    fun extractSelectedUris(data: Intent): ArrayList<Uri> {
        val selectedUris = ArrayList<Uri>()
        val clipData = data.clipData
        if (clipData != null) {
            for (i in 0 until clipData.itemCount) {
                val selectedUri = clipData.getItemAt(i).uri
                if (selectedUri != null && !selectedUris.contains(selectedUri)) {
                    selectedUris.add(selectedUri)
                }
            }
        } else {
            val singleUri = data.data
            if (singleUri != null) {
                selectedUris.add(singleUri)
            }
        }
        return selectedUris
    }

    @JvmStatic
    fun buildSendingMediaList(
        context: Context,
        uris: List<Uri>,
        applyHighQualityDefault: Boolean,
    ): ArrayList<SendMessagesHelper.SendingMediaInfo> {
        val media = ArrayList<SendMessagesHelper.SendingMediaInfo>(uris.size)
        for (uri in uris) {
            val info = SendMessagesHelper.SendingMediaInfo()
            info.uri = uri
            var mimeType: String? = null
            try {
                mimeType = context.contentResolver.getType(uri)
            } catch (e: Exception) {
                FileLog.e(e)
            }
            info.isVideo = isVideoMimeType(mimeType)
            if (applyHighQualityDefault) {
                info.highQuality = SharedConfig.photoHighQualityDefault
            }
            media.add(info)
        }
        return media
    }

    @JvmStatic
    fun isPhotoMessage(message: MessageObject?): Boolean {
        return message != null && (
            message.isPhoto ||
                (message.messageOwner != null && message.messageOwner.media is TLRPC.TL_messageMediaPhoto)
            )
    }

    @JvmStatic
    fun addCopyPhotoMenuOption(
        selectedObject: MessageObject?,
        noforwardsOrPaidMedia: Boolean,
        isEphemeral: Boolean,
        items: ArrayList<CharSequence>,
        options: ArrayList<Int>,
        icons: ArrayList<Int>,
        copyOptionId: Int,
    ) {
        if (!isPhotoMessage(selectedObject)) {
            return
        }
        val copyIdx = options.indexOf(copyOptionId)
        if (copyIdx >= 0) {
            items.removeAt(copyIdx)
            options.removeAt(copyIdx)
            icons.removeAt(copyIdx)
        }
        if ((!noforwardsOrPaidMedia || isEphemeral) && selectedObject != null && !selectedObject.sponsoredCanReport) {
            items.add(LocaleController.getString(R.string.Copy))
            options.add(copyOptionId)
            icons.add(R.drawable.msg_copy)
        }
    }

    @JvmStatic
    fun copyPhotoToClipboard(
        parentContext: Context?,
        selectedObject: MessageObject?,
        fileLoader: FileLoader,
    ): Boolean {
        if (!isPhotoMessage(selectedObject) || selectedObject == null) {
            return false
        }
        var path = selectedObject.messageOwner?.attachPath
        if (!path.isNullOrEmpty()) {
            val temp = File(path)
            if (!temp.exists()) {
                path = null
            }
        }
        if (path.isNullOrEmpty()) {
            val owner = selectedObject.messageOwner
            if (owner != null) {
                path = fileLoader.getPathToMessage(owner).toString()
            }
        }
        val file = if (path != null) File(path) else null
        if (file == null || !file.exists()) {
            return false
        }
        val uri: Uri = if (Build.VERSION.SDK_INT >= 24) {
            try {
                FileProvider.getUriForFile(
                    parentContext ?: ApplicationLoader.applicationContext,
                    ApplicationLoader.getApplicationId() + ".provider",
                    file,
                )
            } catch (_: Exception) {
                Uri.fromFile(file)
            }
        } else {
            Uri.fromFile(file)
        }
        val mimeType = resolvePhotoMimeType(selectedObject.mimeType)
        val clipboard = ApplicationLoader.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData(
            ClipDescription("photo", arrayOf(mimeType, "image/*")),
            ClipData.Item(uri),
        )
        clipboard.setPrimaryClip(clip)
        return true
    }

    @JvmStatic
    fun isVideoMimeType(mimeType: String?): Boolean {
        return mimeType != null && mimeType.startsWith("video/")
    }

    @JvmStatic
    fun resolvePhotoMimeType(mimeType: String?): String {
        return mimeType ?: "image/jpeg"
    }
}
