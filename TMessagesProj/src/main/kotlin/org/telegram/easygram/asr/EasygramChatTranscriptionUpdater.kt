/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import androidx.recyclerview.widget.RecyclerView
import org.telegram.easygram.asr.ui.EasygramTranscriptionReveal
import org.telegram.messenger.MessageObject
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.Components.TranscribeButton
import java.util.WeakHashMap

/**
 * Coordinates live voice/round-video transcription updates on attached [ChatMessageCell] instances
 * so streaming chunks do not cause full-list blinking, scroll hijacking, or scroll FPS drops:
 *
 * - Tracks attached [ChatMessageCell]s weakly (zero leaks).
 * - Defers RecyclerView notifications while the parent [RecyclerView] is scrolling/flinging and
 *   flushes them once scrolling settles to [RecyclerView.SCROLL_STATE_IDLE].
 * - Updates already-open visible [ChatMessageCell]s in place first; when bubble dimensions are
 *   unchanged, skips `NotificationCenter.voiceTranscriptionUpdate` / `notifyItemChanged` and
 *   `ChatListItemAnimator` entirely.
 * - When bubble dimensions change on a streaming chunk, suppresses `MessageObject.measureVoiceTranscriptionHeight()`
 *   so `ChatActivity` does not call `scrollToPositionWithOffset` (which cancels predictive animations
 *   and jumps/blinks the whole list).
 * - Defers off-screen streaming partial chunks so background transcription does not force layout
 *   passes on the visible chat viewport.
 */
object EasygramChatTranscriptionUpdater {

    private val attachedCells = WeakHashMap<ChatMessageCell, Boolean>()
    private val scrollListeners = WeakHashMap<RecyclerView, ScrollFlushListener>()

    @Volatile
    private var suppressScrollMeasure = false

    private class ScrollFlushListener : RecyclerView.OnScrollListener() {
        val pending = LinkedHashMap<String, Runnable>()

        override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
            if (newState != RecyclerView.SCROLL_STATE_IDLE) {
                return
            }
            detachAndFlush(rv)
        }

        fun detachAndFlush(rv: RecyclerView) {
            rv.removeOnScrollListener(this)
            scrollListeners.remove(rv)
            if (pending.isEmpty()) {
                return
            }
            val toRun = ArrayList(pending.values)
            pending.clear()
            val flush = Runnable {
                for (i in 0 until toRun.size) {
                    runWithSuppressedScrollMeasure(toRun[i])
                }
            }
            if (rv.isComputingLayout) {
                rv.post(flush)
            } else {
                flush.run()
            }
        }
    }

    private fun key(m: MessageObject): String = "${m.currentAccount}_${m.dialogId}_${m.id}"

    @JvmStatic
    fun onCellAttached(cell: ChatMessageCell) {
        attachedCells[cell] = java.lang.Boolean.TRUE
    }

    @JvmStatic
    fun onCellDetached(cell: ChatMessageCell) {
        attachedCells.remove(cell)
    }

    /**
     * Returns true when `ChatActivity` should skip `scrollToPositionWithOffset` during a
     * `voiceTranscriptionUpdate` (i.e. streaming chunks or already-open transcription updates).
     */
    @JvmStatic
    fun shouldSuppressScrollMeasure(messageObject: MessageObject?): Boolean {
        if (suppressScrollMeasure) {
            return true
        }
        if (messageObject == null) {
            return false
        }
        val owner = messageObject.messageOwner ?: return false
        if (!owner.voiceTranscriptionFinal && TranscribeButton.isTranscribing(messageObject)) {
            return true
        }
        return EasygramTranscriptionReveal.isActive(messageObject)
    }

    /**
     * Pure policy helper deciding whether a local transcription UI notification should be deferred
     * until the parent RecyclerView reaches [RecyclerView.SCROLL_STATE_IDLE]:
     * - Initial opening (`hasVisibleCell && !isAlreadyOpen`) is NEVER deferred so scrolling never
     *   prevents starting/revealing a transcription.
     * - Finalization (`isFinal`) is NEVER deferred so completed transcripts always commit immediately.
     * - Only mid-stream updates while actively scrolling are deferred to keep scroll smooth.
     */
    internal fun shouldDeferUpdate(
        isScrolling: Boolean,
        isFinal: Boolean,
        hasVisibleCell: Boolean,
        isAlreadyOpen: Boolean,
    ): Boolean {
        if (!isScrolling || isFinal) {
            return false
        }
        if (hasVisibleCell && !isAlreadyOpen) {
            return false
        }
        return true
    }

    /**
     * Dispatches a local transcription chunk or final update cleanly without blinking the chat list
     * or dropping scroll FPS. Must be called on the UI thread.
     */
    @JvmStatic
    fun dispatchLocalUpdate(
        messageObject: MessageObject?,
        isFinal: Boolean,
        postNotification: Runnable,
    ) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return
        }
        val k = key(messageObject)
        val visibleCell = findAttachedCell(messageObject)
        val parentRv = (visibleCell?.parent as? RecyclerView) ?: findDialogRecyclerView(messageObject)

        if (visibleCell != null) {
            val cellMsg = visibleCell.messageObject
            if (cellMsg != null && cellMsg !== messageObject) {
                syncTranscriptionFields(from = messageObject, to = cellMsg)
            }
        }

        if (parentRv != null && parentRv.isComputingLayout) {
            parentRv.post {
                dispatchLocalUpdate(messageObject, isFinal, postNotification)
            }
            return
        }

        val isScrolling = parentRv != null && parentRv.scrollState != RecyclerView.SCROLL_STATE_IDLE
        val isAlreadyOpen = visibleCell != null && visibleCell.isLastVoiceTranscriptionOpen
        if (parentRv != null && shouldDeferUpdate(isScrolling, isFinal, visibleCell != null, isAlreadyOpen)) {
            deferUntilScrollIdle(parentRv, k, postNotification)
            return
        }
        removePendingKey(k)

        if (visibleCell != null) {
            val targetMsg = visibleCell.messageObject ?: messageObject
            if (visibleCell.isLastVoiceTranscriptionOpen && visibleCell.canUpdateVoiceTranscriptionInPlace(targetMsg)) {
                if (visibleCell.tryUpdateVoiceTranscriptionInPlace(targetMsg)) {
                    // Bubble dimensions did not change: updated in place with zero RecyclerView layout or animator churn.
                    return
                }
                // Dimensions changed: cell is already updated and skipNextTranscriptionRebind is armed;
                // notify ChatActivity so ChatListItemAnimator animates the height/width delta smoothly.
                runWithSuppressedScrollMeasure(postNotification)
                return
            }
            // Initial closed -> open transition (or cell not eligible for in-place update).
            runWithSuppressedScrollMeasure(postNotification)
            return
        }

        // Message is currently off-screen and list is idle: only finalization needs a RecyclerView notification;
        // partial text is already stored on MessageObject and will bind when scrolled into view.
        if (isFinal) {
            runWithSuppressedScrollMeasure(postNotification)
        }
    }

    /** Cancels any scroll-deferred notification for [messageObject]. */
    @JvmStatic
    fun cancelPending(messageObject: MessageObject?) {
        if (messageObject == null) {
            return
        }
        removePendingKey(key(messageObject))
    }

    private fun runWithSuppressedScrollMeasure(action: Runnable) {
        val prev = suppressScrollMeasure
        suppressScrollMeasure = true
        try {
            action.run()
        } finally {
            suppressScrollMeasure = prev
        }
    }

    private fun deferUntilScrollIdle(rv: RecyclerView, messageKey: String, postNotification: Runnable) {
        var listener = scrollListeners[rv]
        if (listener == null) {
            listener = ScrollFlushListener()
            scrollListeners[rv] = listener
            rv.addOnScrollListener(listener)
        }
        listener.pending[messageKey] = postNotification
    }

    private fun removePendingKey(messageKey: String) {
        if (scrollListeners.isEmpty()) {
            return
        }
        val it = scrollListeners.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            val listener = entry.value
            listener.pending.remove(messageKey)
            if (listener.pending.isEmpty()) {
                entry.key.removeOnScrollListener(listener)
                it.remove()
            }
        }
    }

    private fun findAttachedCell(messageObject: MessageObject): ChatMessageCell? {
        var idMatch: ChatMessageCell? = null
        val it = attachedCells.keys.iterator()
        while (it.hasNext()) {
            val cell = it.next()
            if (!cell.isAttachedToWindow) {
                it.remove()
                continue
            }
            val cm = cell.messageObject ?: continue
            if (cm === messageObject) {
                if (cell.parent is RecyclerView) {
                    return cell
                }
                idMatch = cell
            } else if (idMatch == null && cm.currentAccount == messageObject.currentAccount && cm.dialogId == messageObject.dialogId && cm.id == messageObject.id) {
                idMatch = cell
            }
        }
        return idMatch
    }

    private fun findDialogRecyclerView(messageObject: MessageObject): RecyclerView? {
        val it = attachedCells.keys.iterator()
        while (it.hasNext()) {
            val cell = it.next()
            if (!cell.isAttachedToWindow) {
                it.remove()
                continue
            }
            val cm = cell.messageObject ?: continue
            if (cm.currentAccount == messageObject.currentAccount && cm.dialogId == messageObject.dialogId) {
                val parent = cell.parent
                if (parent is RecyclerView) {
                    return parent
                }
            }
        }
        return null
    }

    private fun syncTranscriptionFields(from: MessageObject, to: MessageObject) {
        val src = from.messageOwner ?: return
        val dst = to.messageOwner ?: return
        dst.voiceTranscription = src.voiceTranscription
        dst.voiceTranscriptionWords = src.voiceTranscriptionWords
        dst.voiceTranscriptionLocal = src.voiceTranscriptionLocal
        dst.voiceTranscriptionFinal = src.voiceTranscriptionFinal
        dst.voiceTranscriptionOpen = src.voiceTranscriptionOpen
        dst.voiceTranscriptionId = src.voiceTranscriptionId
    }
}
