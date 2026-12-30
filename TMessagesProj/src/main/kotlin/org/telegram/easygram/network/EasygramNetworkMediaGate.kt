/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network

import org.telegram.messenger.ImageLocation
import org.telegram.messenger.MessageObject
import org.telegram.messenger.SecureDocument
import org.telegram.messenger.WebFile
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*

/**
 * Classifies Telegram file loads so Free-tier EasyGram Network users still see chat/user avatars,
 * stickers, and custom emoji cleanly while heavy media (photos, videos, round videos, GIFs,
 * voice notes, audio, stories, and documents) is gated until Plus subscription or user's own VPN.
 */
object EasygramNetworkMediaGate {

    /** Small non-message UI assets (e.g. reaction icons / bot menu icons) allowed in Free mode. */
    private const val MAX_FREE_UI_ASSET_BYTES = 32L * 1024L

    @JvmStatic
    fun shouldBlockLoad(
        document: TLRPC.Document?,
        secureDocument: SecureDocument?,
        webDocument: WebFile?,
        imageLocation: ImageLocation?,
        parentObject: Any?,
        locationSize: Long,
    ): Boolean {
        if (!EasygramNetworkController.shouldRestrictHeavyMedia()) {
            return false
        }
        return isHeavyMediaLoad(
            document = document,
            secureDocument = secureDocument,
            webDocument = webDocument,
            imageLocation = imageLocation,
            parentObject = parentObject,
            locationSize = locationSize,
        )
    }

    internal fun isHeavyMediaLoad(
        document: TLRPC.Document?,
        secureDocument: SecureDocument?,
        webDocument: WebFile?,
        imageLocation: ImageLocation?,
        parentObject: Any?,
        locationSize: Long,
    ): Boolean {
        if (secureDocument != null) {
            return true
        }
        if (webDocument != null) {
            return true
        }

        // 1. Avatars & peer profile photos (users, chats, channels) are always allowed.
        if (isAvatarOrPeerIcon(imageLocation, parentObject)) {
            return false
        }

        // 2. Stickers, animated/video stickers, masks, and custom emoji are always allowed.
        if (isStickerOrCustomEmoji(document, parentObject)) {
            return false
        }

        // 3. Any remaining Document (videos, round videos, GIFs, voice notes, music, files) is heavy media.
        if (document != null) {
            return true
        }

        // 4. Message photos / stories / media viewer loads are heavy media.
        if (parentObject is MessageObject || parentObject is TLRPC.Message) {
            return true
        }
        val parentClassName = parentObject?.javaClass?.name.orEmpty()
        if (parentClassName.contains("StoryItem")) {
            return true
        }

        // 5. Allow tiny non-message UI icons/assets; block large standalone image downloads.
        if (locationSize in 1..MAX_FREE_UI_ASSET_BYTES) {
            return false
        }
        return imageLocation != null
    }

    internal fun isAvatarOrPeerIcon(imageLocation: ImageLocation?, parentObject: Any?): Boolean {
        if (parentObject is TLGen_User ||
            parentObject is TLGen_Chat ||
            parentObject is TLRPC.UserProfilePhoto ||
            parentObject is TLRPC.ChatPhoto
        ) {
            return true
        }
        if (imageLocation != null && imageLocation.photoPeer != null) {
            return true
        }
        return false
    }

    internal fun isStickerOrCustomEmoji(document: TLRPC.Document?, parentObject: Any?): Boolean {
        if (parentObject is TLRPC.StickerSet ||
            parentObject is TLRPC.TL_messages_stickerSet ||
            parentObject is TLGen_InputStickerSet
        ) {
            return true
        }
        val doc = document ?: return false
        val attrs = doc.attributes
        if (!attrs.isNullOrEmpty()) {
            for (attr in attrs) {
                if (attr is TLRPC.TL_documentAttributeSticker ||
                    attr is TLRPC.TL_documentAttributeCustomEmoji
                ) {
                    return true
                }
            }
        }
        val mime = doc.mime_type.orEmpty()
        if (mime == "application/x-tgsticker") {
            return true
        }
        return false
    }
}
