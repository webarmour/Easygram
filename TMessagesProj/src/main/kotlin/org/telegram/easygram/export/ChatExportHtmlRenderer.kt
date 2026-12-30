/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export

import androidx.collection.LongSparseArray
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ContactsController
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*
import java.io.BufferedWriter
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

internal class ChatExportHtmlRenderer(
    private val config: ChatExportConfig,
    private val cancellation: ExportCancellationSignal
) {

    @Throws(IOException::class)
    fun writeHtmlContent(
        out: BufferedWriter,
        messages: ArrayList<TLRPC.Message>,
        messagesByKey: Map<String, TLRPC.Message>,
        mediaByMessageKey: Map<String, ExportMediaDescriptor>,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>,
        exportedMediaCount: Int
    ) {
        val locale = LocaleController.getInstance().currentLocale ?: Locale.getDefault()

        val dayKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayHeaderFmt = SimpleDateFormat("d MMMM yyyy", locale)
        val timeFmt = SimpleDateFormat("HH:mm", locale)
        val fullDateTimeFmt = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", locale)

        val titleEsc = escapeHtml(config.chatTitle.ifEmpty { "Chat" })
        val exportedAtText = LocaleController.formatString(R.string.ExportHtmlExportedAt, fullDateTimeFmt.format(Date()))
        val periodText = LocaleController.formatString(
            R.string.ExportHtmlPeriodLabel,
            config.periodDescription.ifEmpty { LocaleController.getString(R.string.ExportChatSelectedAllTime) }
        )
        val msgCountText = LocaleController.formatString(R.string.ExportHtmlMessagesCount, messages.size)
        val mediaCountText = if (exportedMediaCount > 0) {
            LocaleController.formatString(R.string.ExportHtmlMediaCount, exportedMediaCount)
        } else {
            null
        }

        out.write("<!DOCTYPE html>\n<html lang=\"")
        out.write(escapeHtml(locale.language))
        out.write("\">\n<head>\n<meta charset=\"UTF-8\">\n")
        out.write("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n")
        out.write("<title>")
        out.write(titleEsc)
        out.write("</title>\n<style>\n")
        out.write(ChatExportTemplates.CSS_STYLES)
        out.write("</style>\n</head>\n<body>\n")

        // Header
        out.write("<header class=\"chat-header\">\n<div class=\"chat-header-inner\">\n<div class=\"chat-header-info\">\n")
        out.write("<h1 class=\"chat-title\">")
        out.write(titleEsc)
        out.write("</h1>\n")
        if (config.chatSubtitle.isNotEmpty()) {
            out.write("<div class=\"chat-subtitle\">")
            out.write(escapeHtml(config.chatSubtitle))
            out.write("</div>\n")
        }
        out.write("<div class=\"chat-meta\">")
        out.write("<span>${escapeHtml(periodText)}</span>")
        out.write("<span>•</span>")
        out.write("<span>${escapeHtml(msgCountText)}</span>")
        if (mediaCountText != null) {
            out.write("<span>•</span><span>${escapeHtml(mediaCountText)}</span>")
        }
        out.write("<span>•</span><span>${escapeHtml(exportedAtText)}</span>")
        out.write("</div>\n</div>\n")
        out.write("<button class=\"theme-toggle\" type=\"button\" onclick=\"toggleTheme()\" title=\"Theme\">☀ / ☾</button>\n")
        out.write("</div>\n</header>\n")

        out.write("<main class=\"chat-container\">\n")

        var lastDayKey: String? = null
        val selfUserId = UserConfig.getInstance(config.currentAccount).clientUserId

        for (msg in messages) {
            if (cancellation.isCancelled) return
            val msgDate = Date(msg.date * 1000L)
            val dayKey = dayKeyFmt.format(msgDate)

            if (dayKey != lastDayKey) {
                lastDayKey = dayKey
                out.write("<div class=\"date-divider\"><span>")
                out.write(escapeHtml(dayHeaderFmt.format(msgDate)))
                out.write("</span></div>\n")
            }

            val shortTime = timeFmt.format(msgDate)
            val fullTime = fullDateTimeFmt.format(msgDate)
            val anchorId = messageAnchorId(msg)

            if (msg is TLRPC.TL_messageService) {
                val serviceText = formatServiceMessage(msg, usersMap, chatsMap)
                out.write("<div class=\"service-msg\" id=\"$anchorId\" title=\"${escapeHtml(fullTime)}\">")
                out.write(escapeHtml(serviceText))
                out.write(" <span class=\"service-time\">${escapeHtml(shortTime)}</span></div>\n")
                continue
            }

            val sender = resolveSender(msg, usersMap, chatsMap, selfUserId)
            val isOutgoing = msg.out && !msg.post

            out.write("<div class=\"msg-row ${if (isOutgoing) "out" else "in"}\" id=\"$anchorId\">\n")

            if (!isOutgoing) {
                out.write("<div class=\"avatar\" style=\"background:${sender.color}\">${escapeHtml(sender.initials)}</div>\n")
            }

            out.write("<div class=\"bubble\">\n")

            // Sender header
            out.write("<div class=\"msg-header\">\n")
            out.write("<span class=\"sender-name\" style=\"color:${sender.color}\">${escapeHtml(sender.name)}</span>\n")
            if (!msg.post_author.isNullOrEmpty() && msg.post_author != sender.name) {
                out.write("<span class=\"post-author\">${escapeHtml(msg.post_author)}</span>\n")
            }
            out.write("</div>\n")

            // Forwarded header
            msg.fwd_from?.let { fwd ->
                val fwdName = resolveForwardSender(fwd, usersMap, chatsMap)
                if (fwdName.isNotEmpty()) {
                    out.write("<div class=\"fwd-header\">")
                    out.write(escapeHtml(LocaleController.formatString(R.string.ExportHtmlForwardedFrom, fwdName)))
                    if (fwd.date > 0) {
                        out.write(" · ")
                        out.write(escapeHtml(fullDateTimeFmt.format(Date(fwd.date * 1000L))))
                    }
                    out.write("</div>\n")
                }
            }

            // Reply preview (lookup in same dialog_id first to avoid collisions on migrated groups)
            val replyHeader = msg.reply_to
            if (replyHeader != null && replyHeader.reply_to_msg_id != 0) {
                val replyKey = "${msg.dialog_id}_${replyHeader.reply_to_msg_id}"
                val targetInExport = messagesByKey[replyKey]
                val repliedMsg = targetInExport ?: msg.replyMessage

                var replyAuthor = repliedMsg?.let { resolveSender(it, usersMap, chatsMap, selfUserId).name }
                var replySnippet = repliedMsg?.let { buildPlainPreview(it) }
                if (!replyHeader.quote_text.isNullOrEmpty()) {
                    replySnippet = replyHeader.quote_text
                }
                if (replyAuthor.isNullOrEmpty()) {
                    replyAuthor = "#${replyHeader.reply_to_msg_id}"
                }

                if (targetInExport != null) {
                    out.write("<a class=\"reply-box\" href=\"#${messageAnchorId(targetInExport)}\">")
                } else {
                    out.write("<div class=\"reply-box\">")
                }
                out.write("<div class=\"reply-author\">")
                out.write(escapeHtml(LocaleController.formatString(R.string.ExportHtmlReplyTo, replyAuthor)))
                out.write("</div>")
                if (!replySnippet.isNullOrEmpty()) {
                    out.write("<div class=\"reply-text\">${escapeHtml(truncate(replySnippet, 140))}</div>")
                }
                out.write(if (targetInExport != null) "</a>\n" else "</div>\n")
            }

            // Media / special attachments
            val mediaDesc = mediaByMessageKey[exportMessageKey(msg)]
            if (mediaDesc != null) {
                writeMediaHtml(out, mediaDesc)
            } else if (msg.media != null) {
                writeSpecialMediaHtml(out, msg.media)
            }

            // Message text / caption
            if (!msg.message.isNullOrEmpty()) {
                out.write("<div class=\"msg-text\">")
                out.write(formatEntitiesToHtml(msg.message, msg.entities))
                out.write("</div>\n")
            }

            // Reactions
            val reactions = msg.reactions?.results
            if (!reactions.isNullOrEmpty()) {
                writeReactionsHtml(out, reactions)
            }

            // Timestamp & edited badge
            out.write("<div class=\"msg-footer\" title=\"${escapeHtml(fullTime)}\">")
            if (msg.edit_date > 0) {
                out.write("<span class=\"edited\">${escapeHtml(LocaleController.getString(R.string.ExportHtmlEdited))}</span> ")
            }
            out.write("<time datetime=\"${escapeHtml(fullTime)}\">${escapeHtml(shortTime)}</time>")
            out.write("</div>\n")

            out.write("</div>\n") // .bubble
            out.write("</div>\n") // .msg-row
        }

        out.write("</main>\n")
        out.write(ChatExportTemplates.THEME_TOGGLE_SCRIPT)
        out.write("</body>\n</html>\n")
    }

    @Throws(IOException::class)
    private fun writeMediaHtml(out: BufferedWriter, media: ExportMediaDescriptor) {
        val relPath = media.archiveRelPath
        val hasExportedFile = config.includeMedia && !relPath.isNullOrEmpty()

        if (hasExportedFile && relPath != null) {
            val relUrl = escapeHtml(encodeRelativePathForHref(relPath))
            when (media.kind) {
                ExportMediaKind.PHOTO -> {
                    out.write("<div class=\"media-wrap\"><a href=\"$relUrl\" target=\"_blank\"><img class=\"media-img\" src=\"$relUrl\" loading=\"lazy\" alt=\"Photo\"></a></div>\n")
                    return
                }
                ExportMediaKind.STICKER -> {
                    val extLower = media.extension.lowercase(Locale.US)
                    if (extLower == "webp" || extLower == "png" || extLower == "jpg" || extLower == "jpeg") {
                        out.write("<div class=\"media-wrap\"><img class=\"media-sticker\" src=\"$relUrl\" loading=\"lazy\" alt=\"${escapeHtml(media.stickerEmoji)}\"></div>\n")
                        return
                    } else if (extLower == "webm" || extLower == "mp4") {
                        out.write("<div class=\"media-wrap\"><video class=\"media-sticker\" src=\"$relUrl\" autoplay loop muted playsinline></video></div>\n")
                        return
                    }
                }
                ExportMediaKind.VIDEO, ExportMediaKind.ROUND_VIDEO, ExportMediaKind.GIF -> {
                    val cssClass = if (media.kind == ExportMediaKind.ROUND_VIDEO) "media-round" else "media-video"
                    val gifAttrs = if (media.kind == ExportMediaKind.GIF) " loop muted" else ""
                    out.write("<div class=\"media-wrap\"><video class=\"$cssClass\" src=\"$relUrl\" controls playsinline preload=\"metadata\"$gifAttrs></video></div>\n")
                    return
                }
                ExportMediaKind.VOICE, ExportMediaKind.AUDIO -> {
                    out.write("<div class=\"media-audio-card\">")
                    out.write("<div class=\"media-audio-label\">")
                    out.write(if (media.kind == ExportMediaKind.VOICE) "🎤 " else "🎵 ")
                    val audioLabel = if (media.kind == ExportMediaKind.VOICE) {
                        LocaleController.getString(R.string.ExportHtmlMediaVoice)
                    } else {
                        media.displayName
                    }
                    out.write(escapeHtml(audioLabel))
                    if (media.durationSec > 0) {
                        out.write(" · ${formatDuration(media.durationSec)}")
                    }
                    out.write("</div>")
                    out.write("<audio class=\"media-audio\" src=\"$relUrl\" controls preload=\"none\"></audio>")
                    out.write("</div>\n")
                    return
                }
                ExportMediaKind.DOCUMENT -> Unit
            }

            out.write("<a class=\"media-doc\" href=\"$relUrl\" download>")
            out.write("<span class=\"media-icon\">📎</span>")
            out.write("<span class=\"media-doc-info\"><span class=\"media-doc-name\">${escapeHtml(media.displayName)}</span>")
            if (media.sizeBytes > 0) {
                out.write("<span class=\"media-doc-meta\">${escapeHtml(AndroidUtilities.formatFileSize(media.sizeBytes))}</span>")
            }
            out.write("</span></a>\n")
            return
        }

        // Placeholder badge (without media or unavailable)
        val (icon, label) = when (media.kind) {
            ExportMediaKind.PHOTO -> "📷" to LocaleController.getString(R.string.ExportHtmlMediaPhoto)
            ExportMediaKind.VIDEO -> "🎥" to LocaleController.getString(R.string.ExportHtmlMediaVideo)
            ExportMediaKind.ROUND_VIDEO -> "⭕" to LocaleController.getString(R.string.ExportHtmlMediaRoundVideo)
            ExportMediaKind.VOICE -> "🎤" to LocaleController.getString(R.string.ExportHtmlMediaVoice)
            ExportMediaKind.AUDIO -> "🎵" to "${LocaleController.getString(R.string.ExportHtmlMediaAudio)}: ${media.displayName}"
            ExportMediaKind.GIF -> "🎞️" to LocaleController.getString(R.string.ExportHtmlMediaGif)
            ExportMediaKind.STICKER -> (media.stickerEmoji.ifEmpty { "🙂" }) to LocaleController.getString(R.string.ExportHtmlMediaSticker)
            ExportMediaKind.DOCUMENT -> "📎" to "${LocaleController.getString(R.string.ExportHtmlMediaDocument)}: ${media.displayName}"
        }

        val metaParts = ArrayList<String>(3)
        if (media.durationSec > 0) {
            metaParts.add(formatDuration(media.durationSec))
        }
        if (media.sizeBytes > 0) {
            metaParts.add(AndroidUtilities.formatFileSize(media.sizeBytes))
        }
        metaParts.add(
            if (media.unavailable) {
                LocaleController.getString(R.string.ExportHtmlMediaUnavailable)
            } else {
                LocaleController.getString(R.string.ExportHtmlMediaNotIncluded)
            }
        )

        out.write("<div class=\"media-placeholder\">")
        out.write("<span class=\"media-icon\">${escapeHtml(icon)}</span>")
        out.write("<span class=\"media-doc-info\">")
        out.write("<span class=\"media-doc-name\">${escapeHtml(label)}</span>")
        out.write("<span class=\"media-doc-meta\">${escapeHtml(metaParts.joinToString(" · "))}</span>")
        out.write("</span></div>\n")
    }

    @Throws(IOException::class)
    private fun writeSpecialMediaHtml(out: BufferedWriter, media: TLRPC.MessageMedia) {
        when {
            media is TLRPC.TL_messageMediaWebPage && media.webpage is TLGen_WebPage_webPage -> {
                val wp = media.webpage as TLGen_WebPage_webPage
                out.write("<div class=\"webpage-card\">")
                if (!wp.site_name.isNullOrEmpty()) {
                    out.write("<div class=\"webpage-site\">${escapeHtml(wp.site_name)}</div>")
                }
                if (!wp.title.isNullOrEmpty()) {
                    val url = wp.url
                    if (!url.isNullOrEmpty() && isSafeHref(url)) {
                        out.write("<a class=\"webpage-title\" href=\"${escapeHtml(url)}\" target=\"_blank\" rel=\"noopener\">${escapeHtml(wp.title)}</a>")
                    } else {
                        out.write("<div class=\"webpage-title\">${escapeHtml(wp.title)}</div>")
                    }
                }
                if (!wp.description.isNullOrEmpty()) {
                    out.write("<div class=\"webpage-desc\">${escapeHtml(truncate(wp.description, 260))}</div>")
                }
                out.write("</div>\n")
            }
            media is TLRPC.TL_messageMediaPoll -> {
                val poll = media.poll ?: return
                out.write("<div class=\"special-card\">")
                out.write("<div class=\"special-title\">📊 ${escapeHtml(LocaleController.getString(R.string.ExportHtmlMediaPoll))}: ")
                out.write(escapeHtml(poll.question?.text ?: ""))
                out.write("</div><ul class=\"poll-options\">")
                val voters = media.results?.results
                poll.answers?.forEach { ans ->
                    val ansText = ans.text?.text ?: ""
                    val votes = voters?.firstOrNull {
                        it.option != null && ans.option != null && it.option.contentEquals(ans.option)
                    }?.voters ?: -1
                    out.write("<li>${escapeHtml(ansText)}")
                    if (votes >= 0) {
                        out.write(" <span class=\"poll-votes\">($votes)</span>")
                    }
                    out.write("</li>")
                }
                out.write("</ul></div>\n")
            }
            media is TLRPC.TL_messageMediaContact -> {
                val name = ContactsController.formatName(media.first_name, media.last_name)
                out.write("<div class=\"special-card\">")
                out.write("<div class=\"special-title\">👤 ${escapeHtml(LocaleController.getString(R.string.ExportHtmlMediaContact))}</div>")
                if (!name.isNullOrEmpty()) {
                    out.write("<div>${escapeHtml(name)}</div>")
                }
                if (!media.phone_number.isNullOrEmpty()) {
                    out.write("<div class=\"media-doc-meta\">${escapeHtml(media.phone_number)}</div>")
                }
                out.write("</div>\n")
            }
            media is TLRPC.TL_messageMediaVenue || media is TLRPC.TL_messageMediaGeo || media is TLRPC.TL_messageMediaGeoLive -> {
                out.write("<div class=\"special-card\">")
                out.write("<div class=\"special-title\">📍 ${escapeHtml(LocaleController.getString(R.string.ExportHtmlMediaLocation))}</div>")
                if (!media.title.isNullOrEmpty()) {
                    out.write("<div>${escapeHtml(media.title)}</div>")
                }
                if (!media.address.isNullOrEmpty()) {
                    out.write("<div class=\"media-doc-meta\">${escapeHtml(media.address)}</div>")
                }
                val geo = media.geo
                if (geo is TLGen_GeoPoint_geoPoint) {
                    val coords = String.format(Locale.US, "%.6f, %.6f", geo.lat, geo._long)
                    val mapUrl = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", geo.lat, geo._long)
                    out.write("<a class=\"webpage-title\" href=\"$mapUrl\" target=\"_blank\" rel=\"noopener\">$coords</a>")
                }
                out.write("</div>\n")
            }
            media is TLRPC.TL_messageMediaDice -> {
                out.write("<div class=\"dice-box\">${escapeHtml(media.emoticon ?: "🎲")} (${media.value})</div>\n")
            }
        }
    }

    @Throws(IOException::class)
    private fun writeReactionsHtml(out: BufferedWriter, results: ArrayList<TLRPC.ReactionCount>) {
        val sb = StringBuilder()
        var any = false
        for (rc in results) {
            val reaction = rc?.reaction ?: continue
            val label = when (reaction) {
                is TLRPC.TL_reactionEmoji -> reaction.emoticon
                is TLRPC.TL_reactionPaid -> "⭐"
                else -> null
            }
            if (label.isNullOrEmpty()) continue
            any = true
            sb.append("<span class=\"reaction\">").append(escapeHtml(label))
            if (rc.count > 1) {
                sb.append(' ').append(rc.count)
            }
            sb.append("</span>")
        }
        if (any) {
            out.write("<div class=\"reactions\">$sb</div>\n")
        }
    }

    private fun resolveSender(
        msg: TLRPC.Message,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>,
        selfUserId: Long
    ): ExportSenderInfo {
        val mc = MessagesController.getInstance(config.currentAccount)
        var senderId = 0L
        var name: String? = null

        val from = msg.from_id
        if (from != null) {
            when {
                from.user_id != 0L -> {
                    senderId = from.user_id
                    val u = usersMap.get(senderId) ?: mc.getUser(senderId)
                    if (u != null) {
                        name = ContactsController.formatName(u.first_name, u.last_name)
                        if (name.isNullOrEmpty() && !u.username.isNullOrEmpty()) {
                            name = "@${u.username}"
                        }
                    }
                }
                from.channel_id != 0L -> {
                    senderId = -from.channel_id
                    val c = chatsMap.get(from.channel_id) ?: mc.getChat(from.channel_id)
                    if (c != null) name = c.title
                }
                from.chat_id != 0L -> {
                    senderId = -from.chat_id
                    val c = chatsMap.get(from.chat_id) ?: mc.getChat(from.chat_id)
                    if (c != null) name = c.title
                }
            }
        }

        if (name.isNullOrEmpty()) {
            when {
                msg.post -> {
                    name = config.chatTitle
                    senderId = config.dialogId
                }
                msg.out -> {
                    senderId = selfUserId
                    val self = usersMap.get(selfUserId) ?: UserConfig.getInstance(config.currentAccount).currentUser
                    if (self != null) {
                        name = ContactsController.formatName(self.first_name, self.last_name)
                    }
                    if (name.isNullOrEmpty()) {
                        name = LocaleController.getString(R.string.ExportHtmlYou)
                    }
                }
                config.dialogId > 0 -> {
                    senderId = config.dialogId
                    val u = usersMap.get(config.dialogId) ?: mc.getUser(config.dialogId)
                    if (u != null) {
                        name = ContactsController.formatName(u.first_name, u.last_name)
                    }
                    if (name.isNullOrEmpty()) name = config.chatTitle
                }
                else -> {
                    name = msg.post_author?.takeIf { it.isNotEmpty() }
                        ?: LocaleController.getString(R.string.ExportHtmlUnknownSender)
                }
            }
        }

        val resolvedName = name?.takeIf { it.isNotEmpty() }
            ?: LocaleController.getString(R.string.ExportHtmlUnknownSender)

        val hashSeed = if (senderId != 0L) senderId else resolvedName.hashCode().toLong()
        val colorIdx = (abs(hashSeed % ChatExportTemplates.SENDER_COLORS.size)).toInt()
        return ExportSenderInfo(resolvedName, extractInitials(resolvedName), ChatExportTemplates.SENDER_COLORS[colorIdx])
    }

    private fun resolveForwardSender(
        fwd: TLGen_MessageFwdHeader,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>
    ): String {
        if (!fwd.from_name.isNullOrEmpty()) {
            return fwd.from_name
        }
        val mc = MessagesController.getInstance(config.currentAccount)
        val peer = fwd.from_id ?: fwd.saved_from_peer ?: return ""
        return when {
            peer.user_id != 0L -> {
                val u = usersMap.get(peer.user_id) ?: mc.getUser(peer.user_id)
                if (u != null) ContactsController.formatName(u.first_name, u.last_name) ?: "" else ""
            }
            peer.channel_id != 0L -> {
                val c = chatsMap.get(peer.channel_id) ?: mc.getChat(peer.channel_id)
                c?.title ?: ""
            }
            peer.chat_id != 0L -> {
                val c = chatsMap.get(peer.chat_id) ?: mc.getChat(peer.chat_id)
                c?.title ?: ""
            }
            else -> ""
        }
    }

    private fun formatServiceMessage(
        msg: TLRPC.TL_messageService,
        usersMap: LongSparseArray<TLGen_User>,
        chatsMap: LongSparseArray<TLGen_Chat>
    ): String {
        val selfUserId = UserConfig.getInstance(config.currentAccount).clientUserId
        val actor = resolveSender(msg, usersMap, chatsMap, selfUserId).name
        val action = msg.action ?: return LocaleController.getString(R.string.ExportHtmlServiceMessage)
        return when {
            action is TLGen_MessageAction_messageActionPinMessage ->
                "$actor: ${LocaleController.getString(R.string.ExportHtmlPinnedMessage)}"
            action is TLGen_MessageAction_messageActionPhoneCall -> {
                val label = LocaleController.getString(R.string.ExportHtmlCall)
                if (action.duration > 0) "$actor · $label (${formatDuration(action.duration)})" else "$actor · $label"
            }
            action is TLGen_MessageAction_messageActionChatEditTitle && !action.title.isNullOrEmpty() ->
                "$actor → «${action.title}»"
            action is TLGen_MessageAction_messageActionChatCreate && !action.title.isNullOrEmpty() ->
                "$actor · «${action.title}»"
            action is TLGen_MessageAction_messageActionChannelCreate && !action.title.isNullOrEmpty() ->
                action.title
            action is TLGen_MessageAction_messageActionChatAddUser ->
                "$actor +${action.users?.size ?: 1}"
            action is TLGen_MessageAction_messageActionChatDeleteUser ->
                "$actor —"
            else ->
                "$actor · ${LocaleController.getString(R.string.ExportHtmlServiceMessage)}"
        }
    }

    private fun buildPlainPreview(msg: TLRPC.Message): String {
        if (!msg.message.isNullOrEmpty()) {
            return msg.message.replace('\n', ' ')
        }
        val desc = ChatExportMediaLoader.inspectMedia(msg, exportMessageKey(msg)) ?: return ""
        return when (desc.kind) {
            ExportMediaKind.PHOTO -> "[${LocaleController.getString(R.string.ExportHtmlMediaPhoto)}]"
            ExportMediaKind.VIDEO -> "[${LocaleController.getString(R.string.ExportHtmlMediaVideo)}]"
            ExportMediaKind.ROUND_VIDEO -> "[${LocaleController.getString(R.string.ExportHtmlMediaRoundVideo)}]"
            ExportMediaKind.VOICE -> "[${LocaleController.getString(R.string.ExportHtmlMediaVoice)}]"
            ExportMediaKind.AUDIO -> "[${LocaleController.getString(R.string.ExportHtmlMediaAudio)}]"
            ExportMediaKind.GIF -> "[GIF]"
            ExportMediaKind.STICKER -> "[${LocaleController.getString(R.string.ExportHtmlMediaSticker)}]"
            ExportMediaKind.DOCUMENT -> "[${desc.displayName}]"
        }
    }

    private fun messageAnchorId(msg: TLRPC.Message): String {
        return if (config.mergeDialogId != 0L) {
            "msg-${abs(msg.dialog_id)}-${msg.id}"
        } else {
            "msg-${msg.id}"
        }
    }

    companion object {
        /**
         * Converts Telegram message text and MessageEntities into clean, XSS-safe HTML.
         * Keeps continuous block-level runs (<blockquote>, <pre>) unbroken even when inline
         * entities (bold, links, etc.) occur inside them.
         */
        internal fun formatEntitiesToHtml(text: String?, entities: ArrayList<TLRPC.MessageEntity>?): String {
            if (text.isNullOrEmpty()) return ""
            val len = text.length
            if (entities.isNullOrEmpty()) return escapeHtmlWithBreaks(text)

            val boundarySet = HashSet<Int>()
            boundarySet.add(0)
            boundarySet.add(len)
            val validEntities = ArrayList<TLRPC.MessageEntity>(entities.size)
            for (e in entities) {
                if (e == null || e.length <= 0) continue
                val start = e.offset.coerceIn(0, len)
                val end = (e.offset + e.length).coerceIn(start, len)
                if (start < end) {
                    validEntities.add(e)
                    boundarySet.add(start)
                    boundarySet.add(end)
                }
            }
            if (validEntities.isEmpty()) return escapeHtmlWithBreaks(text)

            val boundaries = boundarySet.sorted()
            val sb = StringBuilder(len + 64)
            var inBlockquote = false
            var inPre = false

            for (i in 0 until boundaries.size - 1) {
                val segStart = boundaries[i]
                val segEnd = boundaries[i + 1]
                if (segStart >= segEnd) continue

                val segment = text.substring(segStart, segEnd)
                var bold = false
                var italic = false
                var underline = false
                var strike = false
                var code = false
                var pre = false
                var spoiler = false
                var blockquote = false
                var mentionOrTag = false
                var linkHref: String? = null

                for (e in validEntities) {
                    val es = e.offset.coerceIn(0, len)
                    val ee = (e.offset + e.length).coerceIn(es, len)
                    if (es <= segStart && ee >= segEnd) {
                        when (e) {
                            is TLRPC.TL_messageEntityBold -> bold = true
                            is TLRPC.TL_messageEntityItalic -> italic = true
                            is TLRPC.TL_messageEntityUnderline -> underline = true
                            is TLRPC.TL_messageEntityStrike -> strike = true
                            is TLRPC.TL_messageEntityCode -> code = true
                            is TLRPC.TL_messageEntityPre -> pre = true
                            is TLRPC.TL_messageEntitySpoiler -> spoiler = true
                            is TLRPC.TL_messageEntityBlockquote -> blockquote = true
                            is TLRPC.TL_messageEntityTextUrl -> {
                                if (!e.url.isNullOrEmpty()) linkHref = e.url
                            }
                            is TLRPC.TL_messageEntityUrl -> {
                                var fullUrl = text.substring(es, ee)
                                if (!fullUrl.startsWith("http://", ignoreCase = true) &&
                                    !fullUrl.startsWith("https://", ignoreCase = true)
                                ) {
                                    fullUrl = "https://$fullUrl"
                                }
                                linkHref = fullUrl
                            }
                            is TLRPC.TL_messageEntityEmail -> {
                                linkHref = "mailto:${text.substring(es, ee)}"
                            }
                            is TLRPC.TL_messageEntityPhone -> {
                                linkHref = "tel:${text.substring(es, ee).replace("\\s+".toRegex(), "")}"
                            }
                            is TLRPC.TL_messageEntityMention,
                            is TLRPC.TL_messageEntityMentionName,
                            is TLRPC.TL_messageEntityHashtag,
                            is TLRPC.TL_messageEntityCashtag,
                            is TLRPC.TL_messageEntityBotCommand -> {
                                mentionOrTag = true
                            }
                        }
                    }
                }

                // Transition block wrappers cleanly across segment boundaries without misnesting
                if (inPre && (!pre || (inBlockquote && !blockquote))) {
                    sb.append("</code></pre>")
                    inPre = false
                }
                if (inBlockquote && !blockquote) {
                    sb.append("</blockquote>")
                    inBlockquote = false
                }
                if (blockquote && !inBlockquote) {
                    if (inPre) {
                        sb.append("</code></pre>")
                        inPre = false
                    }
                    sb.append("<blockquote>")
                    inBlockquote = true
                }
                if (pre && !inPre) {
                    sb.append("<pre><code>")
                    inPre = true
                }

                var content = if (inPre) escapeHtml(segment) else escapeHtmlWithBreaks(segment)
                if (!inPre) {
                    if (code) content = "<code>$content</code>"
                    if (bold) content = "<strong>$content</strong>"
                    if (italic) content = "<em>$content</em>"
                    if (underline) content = "<u>$content</u>"
                    if (strike) content = "<s>$content</s>"
                    if (spoiler) content = "<span class=\"spoiler\" onclick=\"this.classList.toggle('revealed')\">$content</span>"
                    if (linkHref != null && isSafeHref(linkHref)) {
                        content = "<a href=\"${escapeHtml(linkHref)}\" target=\"_blank\" rel=\"noopener\">$content</a>"
                    } else if (mentionOrTag) {
                        content = "<span class=\"entity-tag\">$content</span>"
                    }
                }
                sb.append(content)
            }

            if (inPre) sb.append("</code></pre>")
            if (inBlockquote) sb.append("</blockquote>")
            return sb.toString()
        }

        internal fun isSafeHref(url: String): Boolean {
            val lower = url.trim().lowercase(Locale.US)
            return lower.startsWith("http://") ||
                lower.startsWith("https://") ||
                lower.startsWith("mailto:") ||
                lower.startsWith("tel:") ||
                lower.startsWith("tg://")
        }

        internal fun encodeRelativePathForHref(relPath: String): String {
            return relPath.split('/').joinToString("/") { segment ->
                try {
                    URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
                } catch (_: Throwable) {
                    segment
                }
            }
        }

        internal fun escapeHtml(s: String?): String {
            if (s.isNullOrEmpty()) return ""
            val sb = StringBuilder(s.length + 16)
            for (c in s) {
                when (c) {
                    '&' -> sb.append("&amp;")
                    '<' -> sb.append("&lt;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    '\'' -> sb.append("&#39;")
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        internal fun escapeHtmlWithBreaks(s: String?): String {
            if (s.isNullOrEmpty()) return ""
            val sb = StringBuilder(s.length + 16)
            for (c in s) {
                when (c) {
                    '&' -> sb.append("&amp;")
                    '<' -> sb.append("&lt;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    '\'' -> sb.append("&#39;")
                    '\n' -> sb.append("<br>")
                    '\r' -> Unit
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        internal fun extractInitials(name: String?): String {
            if (name.isNullOrBlank()) return "?"
            val parts = name.trim().split("\\s+".toRegex())
            val sb = StringBuilder()
            for (part in parts) {
                if (part.isNotEmpty()) {
                    val cp = part.codePointAt(0)
                    sb.appendCodePoint(Character.toUpperCase(cp))
                    if (sb.codePointCount(0, sb.length) >= 2) break
                }
            }
            return if (sb.isNotEmpty()) sb.toString() else "?"
        }

        internal fun truncate(text: String?, maxLen: Int): String {
            if (text == null) return ""
            return if (text.length <= maxLen) text else text.substring(0, maxLen - 1) + "…"
        }

        internal fun formatDuration(seconds: Int): String {
            val safe = seconds.coerceAtLeast(0)
            val h = safe / 3600
            val m = (safe % 3600) / 60
            val s = safe % 60
            return if (h > 0) {
                String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            } else {
                String.format(Locale.US, "%d:%02d", m, s)
            }
        }
    }
}
