/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.easygram.asr.ui.EasygramTranscriptionReveal
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MessageObject
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.Components.TranscribeButton
import java.util.WeakHashMap
import kotlin.math.ceil

/**
 * Coordinates live voice/round-video transcription updates on attached [ChatMessageCell] instances
 * so streaming chunks do not cause full-list blinking, scroll hijacking, upward drift, or scroll FPS drops:
 *
 * - Tracks attached [ChatMessageCell]s weakly (zero leaks).
 * - Defers RecyclerView notifications while the parent [RecyclerView] is scrolling/flinging and
 *   flushes them once scrolling settles to [RecyclerView.SCROLL_STATE_IDLE].
 * - Updates already-open visible [ChatMessageCell]s in place first; when bubble dimensions are
 *   unchanged, skips `NotificationCenter.voiceTranscriptionUpdate` / `notifyItemChanged` and
 *   `ChatListItemAnimator` entirely.
 * - When bubble dimensions change, anchors the cell's top in `reverseLayout` chat lists so the
 *   start of the voice message stays fixed and new text expands downward instead of pushing the
 *   beginning of the message off the top of the screen.
 * - Defers off-screen streaming partial chunks so background transcription does not force layout
 *   passes on the visible chat viewport.
 */
object EasygramChatTranscriptionUpdater {

    private val attachedCells = WeakHashMap<ChatMessageCell, Boolean>()
    private val scrollListeners = WeakHashMap<RecyclerView, ScrollFlushListener>()

    @Volatile
    private var suppressScrollMeasure = false

    @Volatile
    private var allowInternalMeasure = false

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
                    toRun[i].run()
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
        if (allowInternalMeasure) {
            return false
        }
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
     * Pure layout policy computing the target top coordinate (in RecyclerView coordinates) when a
     * voice/round-video cell grows during transcription so the start of the message stays fixed
     * and text expands downward:
     *
     * - Normally returns [currentCellTop] unchanged so the beginning never shifts upward.
     * - If the cell was previously sitting near the bottom edge of the viewport
     *   (`oldCellBottom <= viewportBottom + bottomEdgeTolerancePx`) and is growing, lets the top
     *   rise only enough to reveal up to [readingBandPx] above [viewportBottom] (and never above
     *   [viewportTop]), then freezes the top so all subsequent text expands downward.
     * - Once the cell's bottom already extends past [viewportBottom] (either from previous growth
     *   or because the user scrolled up to read earlier messages), never shifts [currentCellTop].
     */
    internal fun computeAnchorTop(
        currentCellTop: Int,
        oldCellBottom: Int,
        oldCellHeight: Int,
        newCellHeight: Int,
        viewportTop: Int,
        viewportBottom: Int,
        readingBandPx: Int,
        bottomEdgeTolerancePx: Int,
    ): Int {
        if (viewportBottom <= viewportTop || newCellHeight <= oldCellHeight) {
            return currentCellTop
        }
        if (oldCellBottom > viewportBottom + bottomEdgeTolerancePx) {
            return currentCellTop
        }
        val effectiveBand = readingBandPx.coerceIn(0, viewportBottom - viewportTop)
        val visibleNeeded = minOf(newCellHeight, effectiveBand)
        val maxAnchorTop = maxOf(viewportTop, viewportBottom - visibleNeeded)
        return minOf(currentCellTop, maxAnchorTop)
    }

    /**
     * Dispatches a local transcription chunk, cached re-open, or final update cleanly without
     * blinking the chat list, pushing the message top off-screen, or dropping scroll FPS.
     * Must be called on the UI thread.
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
            deferUntilScrollIdle(parentRv, k) {
                dispatchLocalUpdate(messageObject, isFinal, postNotification)
            }
            return
        }
        removePendingKey(k)

        if (visibleCell != null) {
            val targetMsg = visibleCell.messageObject ?: messageObject
            val oldCellTop = visibleCell.top
            val oldCellBottom = visibleCell.bottom
            val oldCellHeight = visibleCell.height
            val oldTotalHeight = visibleCell.totalHeight
            val isOpen = targetMsg.messageOwner?.voiceTranscriptionOpen == true

            if (visibleCell.isLastVoiceTranscriptionOpen && visibleCell.canUpdateVoiceTranscriptionInPlace(targetMsg)) {
                if (visibleCell.tryUpdateVoiceTranscriptionInPlace(targetMsg)) {
                    // Bubble dimensions did not change: updated in place with zero RecyclerView layout or animator churn.
                    return
                }
                // Dimensions changed: cell is already updated and skipNextTranscriptionRebind is armed;
                // notify ChatActivity and anchor the cell top so growth expands downward.
                val newCellHeight = oldCellHeight + (visibleCell.totalHeight - oldTotalHeight)
                runWithSuppressedScrollMeasure(postNotification)
                if (isOpen && parentRv != null) {
                    anchorCellTop(parentRv, visibleCell, oldCellTop, oldCellBottom, oldCellHeight, newCellHeight)
                }
                return
            }
            // Initial closed -> open transition (or cell not eligible for in-place update).
            val newCellHeight = if (isOpen && !visibleCell.isLastVoiceTranscriptionOpen) {
                estimateExpandedCellHeight(oldCellHeight, targetMsg)
            } else {
                oldCellHeight
            }
            runWithSuppressedScrollMeasure(postNotification)
            if (isOpen && parentRv != null) {
                anchorCellTop(parentRv, visibleCell, oldCellTop, oldCellBottom, oldCellHeight, newCellHeight)
            }
            return
        }

        // Message is currently off-screen and list is idle: only finalization needs a RecyclerView notification;
        // partial text is already stored on MessageObject and will bind when scrolled into view.
        if (isFinal) {
            runWithSuppressedScrollMeasure(postNotification)
        }
    }

    /**
     * Dispatches a server/cloud transcription update while anchoring the visible cell's top edge
     * so cloud transcriptions expand downward consistently with local ones.
     */
    @JvmStatic
    fun dispatchCloudUpdate(
        account: Int,
        dialogId: Long,
        messageId: Int,
        transcriptionId: Long,
        postNotification: Runnable,
    ) {
        val visibleCell = findAttachedCellByKey(account, dialogId, messageId, transcriptionId)
        val parentRv = visibleCell?.parent as? RecyclerView
        if (visibleCell == null || parentRv == null) {
            postNotification.run()
            return
        }
        if (parentRv.isComputingLayout) {
            parentRv.post {
                dispatchCloudUpdate(account, dialogId, messageId, transcriptionId, postNotification)
            }
            return
        }
        val oldCellTop = visibleCell.top
        val oldCellBottom = visibleCell.bottom
        val oldCellHeight = visibleCell.height
        val wasOpen = visibleCell.isLastVoiceTranscriptionOpen
        val cellMsg = visibleCell.messageObject
        val oldTextHeight = if (wasOpen && cellMsg != null) measureTranscriptionTextHeight(cellMsg) else 0f

        runWithSuppressedScrollMeasure(postNotification)

        val updatedMsg = visibleCell.messageObject ?: return
        if (updatedMsg.messageOwner?.voiceTranscriptionOpen != true) {
            return
        }
        val newTextHeight = measureTranscriptionTextHeight(updatedMsg)
        val newCellHeight = if (!wasOpen) {
            oldCellHeight + ceil(newTextHeight).toInt() + AndroidUtilities.dp(12f)
        } else {
            oldCellHeight + ceil(newTextHeight - oldTextHeight).toInt()
        }
        anchorCellTop(parentRv, visibleCell, oldCellTop, oldCellBottom, oldCellHeight, newCellHeight)
    }

    /** Cancels any scroll-deferred notification for [messageObject]. */
    @JvmStatic
    fun cancelPending(messageObject: MessageObject?) {
        if (messageObject == null) {
            return
        }
        removePendingKey(key(messageObject))
    }

    private fun anchorCellTop(
        parentRv: RecyclerView,
        cell: ChatMessageCell,
        oldCellTop: Int,
        oldCellBottom: Int,
        oldCellHeight: Int,
        newCellHeight: Int,
    ) {
        if (!cell.isAttachedToWindow || cell.currentMessagesGroup != null) {
            return
        }
        val lm = parentRv.layoutManager as? LinearLayoutManager ?: return
        if (lm.orientation != LinearLayoutManager.VERTICAL || !lm.reverseLayout) {
            return
        }
        val position = parentRv.getChildAdapterPosition(cell)
        if (position == RecyclerView.NO_POSITION) {
            return
        }
        val viewportTop = lm.startForFixGap
        val viewportBottom = parentRv.measuredHeight - parentRv.paddingBottom
        val viewportHeight = viewportBottom - viewportTop
        if (viewportHeight <= 0) {
            return
        }
        val readingBandPx = minOf(AndroidUtilities.dp(180f), (viewportHeight * 0.30f).toInt()).coerceAtLeast(0)
        val targetTop = computeAnchorTop(
            currentCellTop = oldCellTop,
            oldCellBottom = oldCellBottom,
            oldCellHeight = oldCellHeight,
            newCellHeight = newCellHeight,
            viewportTop = viewportTop,
            viewportBottom = viewportBottom,
            readingBandPx = readingBandPx,
            bottomEdgeTolerancePx = AndroidUtilities.dp(8f),
        )
        val offset = targetTop - viewportTop
        if (offset == LinearLayoutManager.INVALID_OFFSET) {
            return
        }
        lm.scrollToPositionWithOffset(position, offset, false)
    }

    private fun estimateExpandedCellHeight(oldCellHeight: Int, messageObject: MessageObject): Int {
        val textHeight = measureTranscriptionTextHeight(messageObject)
        return if (textHeight > 0f) {
            oldCellHeight + ceil(textHeight).toInt() + AndroidUtilities.dp(12f)
        } else {
            oldCellHeight
        }
    }

    private fun measureTranscriptionTextHeight(messageObject: MessageObject): Float {
        val prev = allowInternalMeasure
        allowInternalMeasure = true
        return try {
            messageObject.measureVoiceTranscriptionHeight()
        } finally {
            allowInternalMeasure = prev
        }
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

    private fun findAttachedCellByKey(
        account: Int,
        dialogId: Long,
        messageId: Int,
        transcriptionId: Long,
    ): ChatMessageCell? {
        val it = attachedCells.keys.iterator()
        while (it.hasNext()) {
            val cell = it.next()
            if (!cell.isAttachedToWindow) {
                it.remove()
                continue
            }
            val cm = cell.messageObject ?: continue
            if (cm.currentAccount != account) {
                continue
            }
            val owner = cm.messageOwner
            if ((transcriptionId != 0L && owner != null && owner.voiceTranscriptionId == transcriptionId)
                || (messageId != 0 && cm.id == messageId && cm.dialogId == dialogId)
            ) {
                if (cell.parent is RecyclerView) {
                    return cell
                }
            }
        }
        return null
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
