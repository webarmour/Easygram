/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import android.content.Context
import android.os.Bundle
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.NotificationCenter
import org.telegram.ui.ChatActivity

/**
 * Works around an upstream type mismatch where callers store `args.putLong("migrated_to", dialogId)`
 * while [ChatActivity.onFragmentCreate] reads `arguments.getInt("migrated_to", 0)` into an `int`
 * field (causing `Bundle.getInt` to catch `ClassCastException` and return `0`, which jumps to the
 * wrong supergroup message instead of the pre-migration basic-group message):
 *
 * - When `migrated_to` fits in signed 32-bit `Int` (all pre-2021 basic groups), rewrites the extra
 *   as `Int` so [ChatActivity]'s native `firstLoadMessages()` path loads `mergeDialogId` directly.
 * - When `migrated_to` is a 64-bit basic group ID (`< Int.MIN_VALUE`), strips `migrated_to` and
 *   `message_id` from the initial bundle and performs a single deferred `scrollToMessageId` on
 *   `loadIndex = 1` once `ChatActivity`'s 64-bit `mergeDialogId` is populated from `chatInfo`.
 */
object EasygramMigratedChatLauncher {

    private const val KEY_MIGRATED_TO = "migrated_to"
    private const val KEY_MESSAGE_ID = "message_id"

    internal fun fitsInSignedInt(dialogId: Long): Boolean =
        dialogId >= Int.MIN_VALUE.toLong() && dialogId <= Int.MAX_VALUE.toLong()

    @JvmStatic
    fun createChatActivity(args: Bundle): ChatActivity {
        val raw = args.get(KEY_MIGRATED_TO)
        val migratedDialogId = (raw as? Number)?.toLong() ?: 0L
        if (migratedDialogId == 0L) {
            return ChatActivity(args)
        }
        if (fitsInSignedInt(migratedDialogId)) {
            args.remove(KEY_MIGRATED_TO)
            args.putInt(KEY_MIGRATED_TO, migratedDialogId.toInt())
            return ChatActivity(args)
        }
        val targetMessageId = args.getInt(KEY_MESSAGE_ID, 0)
        args.remove(KEY_MIGRATED_TO)
        if (targetMessageId == 0) {
            return ChatActivity(args)
        }
        args.remove(KEY_MESSAGE_ID)
        return Migrated64ChatActivity(args, targetMessageId)
    }

    /**
     * Returns true when [chatActivity] handles highlighting/jumping to its migrated target message
     * itself (so callers must not overwrite `highlightMessageId`, which would cause `ChatActivity`
     * to load around that ID in the supergroup before `mergeDialogId` is ready).
     */
    @JvmStatic
    fun isDeferredMigratedJump(chatActivity: ChatActivity?): Boolean =
        chatActivity is Migrated64ChatActivity

    private class Migrated64ChatActivity(
        args: Bundle,
        private val targetMessageId: Int,
    ) : ChatActivity(args) {

        private var jumped = false
        private var viewCreated = false

        override fun createView(context: Context): View {
            val view = super.createView(context)
            viewCreated = true
            if (!jumped && getMergeDialogId() != 0L) {
                AndroidUtilities.runOnUIThread { tryJumpToMigratedMessage() }
            }
            return view
        }

        override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
            super.didReceivedNotification(id, account, *args)
            if (id == NotificationCenter.chatInfoDidLoad && !jumped && viewCreated && getMergeDialogId() != 0L) {
                tryJumpToMigratedMessage()
            }
        }

        override fun onFragmentDestroy() {
            viewCreated = false
            super.onFragmentDestroy()
        }

        private fun tryJumpToMigratedMessage() {
            if (jumped || !viewCreated || targetMessageId == 0 || getMergeDialogId() == 0L || parentActivity == null) {
                return
            }
            jumped = true
            scrollToMessageId(targetMessageId, 0, true, 1, false, 0)
        }
    }
}
