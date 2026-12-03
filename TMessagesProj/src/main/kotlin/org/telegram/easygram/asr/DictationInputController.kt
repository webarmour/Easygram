/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.text.InputFilter
import android.text.TextUtils
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ChatActivityEnterView
import org.telegram.ui.Components.ChatActivityEnterViewAnimatedIconView
import org.telegram.ui.Components.EditTextCaption
import org.telegram.easygram.m3e.M3ExpressiveLoader
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Coordinates local ASR speech-to-text dictation inside [ChatActivityEnterView], keeping gesture
 * handling, live preview/filter locking, processing ring rendering, and mode persistence outside
 * the upstream composer monolith.
 */
class DictationInputController(private val host: Host) {

    interface Host {
        fun canUseDictation(): Boolean
        fun isDestroyed(): Boolean
        fun isPaused(): Boolean
        fun getParentActivity(): Activity?
        fun getParentFragment(): BaseFragment?
        fun getMessageEditText(): EditTextCaption?
        fun isMessageEditTextEnabled(): Boolean
        fun isAudioVideoForbidden(): Boolean
        fun isRecordLocked(): Boolean
        fun getSlideToCancelProgress(): Float
        fun getContainerWidth(): Int
        fun disallowParentInterceptTouchEvent()
        fun setStartedDraggingX(x: Float)
        fun getStartedDraggingX(): Float
        fun onDictationMove(x: Float, y: Float, rawY: Float, slide: Float): Boolean
        fun onDictationLock()
        fun onDictationEnter(touchStartY: Float)
        fun performTapHaptic()
        fun onDictationProcessing()
        fun onDictationAmplitude(amplitude: Double)
        fun onDictationPreviewOpened()
        fun onDictationPanelClosing()
        fun onDictationPanelClosed()
        fun onExitDictationModeToMedia()
    }

    enum class TapModeOutcome {
        SWITCH_TO_VIDEO,
        SWITCH_TO_DICTATION,
        SWITCH_TO_VOICE,
        SHOW_BAN_HINT,
    }

    data class RestrictionModeOutcome(
        @JvmField val dictationMode: Boolean,
        @JvmField val videoMode: Boolean,
        @JvmField val forcedByRestrictions: Boolean,
    )

    private var dictationMode: Boolean = false
    private var dictationForcedByRestrictions: Boolean = false
    private var dictationReleased: Boolean = false
    private var dictationLive: Boolean = false
    private var insertingDictationText: Boolean = false
    private var dictationPreviousFilters: Array<InputFilter>? = null
    private var dictationPreviewBottomMargin: Int = -1
    private var dictationTouchStartY: Float = 0f
    private var dictation: EasygramDictation? = null
    private val startDictationRunnable = Runnable { startDictation() }
    private var dictationHoldPending: Boolean = false
    private var dictationGestureActive: Boolean = false

    // RecordCircle UI helpers (zero-allocation hot path when not processing)
    private var dictationLoader: M3ExpressiveLoader.Morph? = null
    private var dictationProgressPaint: Paint? = null
    private var dictationSendPressed: Boolean = false

    fun isDictating(): Boolean = dictation != null

    fun isDictationMode(): Boolean = dictationMode

    fun setDictationMode(enabled: Boolean) {
        dictationMode = enabled
    }

    fun isDictationProcessing(): Boolean = dictation != null && dictationReleased

    fun shouldKeepEditTextVisible(): Boolean = dictation != null && dictationLive

    fun sanitizeMode() {
        dictationMode = dictationMode && host.canUseDictation()
    }

    fun getRecordButtonState(isInVideoMode: Boolean): ChatActivityEnterViewAnimatedIconView.State {
        if (dictationMode) {
            return ChatActivityEnterViewAnimatedIconView.State.DICTATION
        }
        return if (isInVideoMode) {
            ChatActivityEnterViewAnimatedIconView.State.VIDEO
        } else {
            ChatActivityEnterViewAnimatedIconView.State.VOICE
        }
    }

    fun persistModePreference(isChannel: Boolean, isVideoVisible: Boolean) {
        val editor = MessagesController.getGlobalMainSettings().edit()
        editor.putBoolean(dictationPrefKey(isChannel), dictationMode)
        if (!dictationMode) {
            editor.putBoolean(videoPrefKey(isChannel), isVideoVisible)
        }
        editor.apply()
    }

    fun applyRestrictions(
        isChannel: Boolean,
        forbidden: Boolean,
        hasRecordVideo: Boolean,
        currentVideoMode: Boolean,
    ): Boolean {
        val preferences = MessagesController.getGlobalMainSettings()
        val outcome = computeRestrictionMode(
            forbidden = forbidden,
            canUseDictation = host.canUseDictation(),
            previouslyForced = dictationForcedByRestrictions,
            hasRecordVideo = hasRecordVideo,
            savedDictationMode = { preferences.getBoolean(dictationPrefKey(isChannel), false) },
            savedVideoMode = { preferences.getBoolean(videoPrefKey(isChannel), isChannel) },
            currentDictationMode = dictationMode,
            currentVideoMode = currentVideoMode,
        )
        dictationMode = outcome.dictationMode
        dictationForcedByRestrictions = outcome.forcedByRestrictions
        return outcome.videoMode
    }

    fun restoreModeForDialog(isChannel: Boolean, forbidden: Boolean) {
        val savedDictation = MessagesController.getGlobalMainSettings()
            .getBoolean(dictationPrefKey(isChannel), false)
        dictationMode = (forbidden || savedDictation) && host.canUseDictation()
    }

    fun handleButtonTouch(event: MotionEvent): Boolean {
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                host.disallowParentInterceptTouchEvent()
                if (dictation == null) {
                    dictationGestureActive = true
                    dictationHoldPending = true
                    host.setStartedDraggingX(event.rawX)
                    dictationTouchStartY = event.rawY
                    AndroidUtilities.runOnUIThread(
                        startDictationRunnable,
                        ViewConfiguration.getLongPressTimeout().toLong(),
                    )
                } else if (host.isRecordLocked()) {
                    stopDictation()
                }
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dictationGestureActive && dictation != null && !dictationReleased && !host.isRecordLocked()) {
                    val slide = computeSlideToCancelProgress(
                        rawX = event.rawX,
                        startX = host.getStartedDraggingX(),
                        containerWidthPx = host.getContainerWidth(),
                        maxDistancePx = dp(140f).toFloat(),
                    )
                    if (host.onDictationMove(event.x, event.y, event.rawY, slide)) {
                        host.onDictationLock()
                    } else if (slide == 0f) {
                        cancelDictation()
                    }
                }
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                finishGesture(event.actionMasked == MotionEvent.ACTION_UP)
                true
            }
            else -> true
        }
    }

    fun onDispatchTouchEvent(actionMasked: Int): Boolean {
        if (dictationGestureActive && (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL)) {
            // The record panel changes the composer's layout while the finger is still down.
            finishGesture(actionMasked == MotionEvent.ACTION_UP)
            return true
        }
        return false
    }

    fun handleRecordCircleTouch(
        event: MotionEvent,
        sendCenterX: Float,
        sendCenterY: Float,
        radius: Float,
        sendButtonVisible: Boolean,
    ): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            dictationSendPressed = dictation != null && !dictationReleased && sendButtonVisible &&
                isWithinCircle(event.x, event.y, sendCenterX, sendCenterY, radius)
            return dictationSendPressed
        }
        if (!dictationSendPressed) {
            return false
        }
        if (action == MotionEvent.ACTION_UP) {
            dictationSendPressed = false
            if (isWithinCircle(event.x, event.y, sendCenterX, sendCenterY, radius)) {
                stopDictation()
            }
        } else if (action == MotionEvent.ACTION_CANCEL) {
            dictationSendPressed = false
        }
        return true
    }

    fun drawProcessingIndicator(canvas: Canvas, cx: Float, cy: Float, alpha: Int): Boolean {
        if (dictation == null || !dictationReleased) {
            dictationLoader = null
            return false
        }
        if (M3ExpressiveLoader.enabled()) {
            val loader = dictationLoader ?: M3ExpressiveLoader.Morph().also { dictationLoader = it }
            loader.draw(canvas, cx, cy, dpf2(12f), Theme.multAlpha(Color.WHITE, alpha / 255f))
        } else {
            val paint = dictationProgressPaint ?: Paint(Paint.ANTI_ALIAS_FLAG).also { dictationProgressPaint = it }
            val radius = dpf2(10f)
            paint.color = Color.WHITE
            paint.alpha = alpha
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dpf2(2f)
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawArc(
                cx - radius,
                cy - radius,
                cx + radius,
                cy + radius,
                (SystemClock.uptimeMillis() % 900L) * 0.4f,
                110f,
                false,
                paint,
            )
        }
        return true
    }

    fun getSendActionAccessibilityTextRes(): Int {
        return when {
            dictation == null -> R.string.Send
            dictationReleased -> R.string.EasygramDictationRecognizing
            else -> R.string.EasygramDictationProcess
        }
    }

    fun canClickSendAccessibility(): Boolean = dictation != null && !dictationReleased

    fun performAccessibilityClick(virtualViewId: Int): Boolean {
        if (dictation == null) {
            return false
        }
        if (virtualViewId == 1 && !dictationReleased) {
            stopDictation()
            return true
        }
        if (virtualViewId == 3) {
            cancelDictation()
            return true
        }
        return false
    }

    fun stopDictation() {
        val current = dictation
        if (current != null && !dictationReleased) {
            current.stop()
            showDictationProcessing()
        }
    }

    fun cancelDictation() {
        dictationGestureActive = false
        cancelDictationHold()
        val current = dictation
        if (current != null) {
            current.cancel()
            val editText = host.getMessageEditText()
            if (editText != null) {
                insertingDictationText = true
                try {
                    editText.text?.clear()
                } finally {
                    insertingDictationText = false
                }
            }
            closeDictationPanel()
        }
    }

    private fun finishGesture(released: Boolean) {
        if (!dictationGestureActive) {
            return
        }
        dictationGestureActive = false
        if (dictationHoldPending) {
            cancelDictationHold()
            if (released && !host.isAudioVideoForbidden()) {
                dictationMode = false
                host.onExitDictationModeToMedia()
            }
        } else if (dictation != null && !host.isRecordLocked()) {
            if (shouldCancelOnRelease(host.getSlideToCancelProgress())) {
                cancelDictation()
            } else {
                stopDictation()
            }
        }
    }

    private fun startDictation() {
        dictationHoldPending = false
        val parentActivity = host.getParentActivity()
        val parentFragment = host.getParentFragment()
        val editText = host.getMessageEditText()
        if (!host.canUseDictation() || host.isDestroyed() || host.isPaused() ||
            parentActivity == null || parentFragment == null || editText == null ||
            MediaController.getInstance().isRecordingAudio
        ) {
            return
        }
        val tgModel = EasygramDictation.getTelegramModel()
            ?.takeIf { org.telegram.ui.Dictation.DictationAsr.isDownloaded(it) }
        val model = if (tgModel == null) {
            EasygramDictation.getModel()?.takeIf { EasygramAsrModelManager.isReady(it) }
        } else {
            null
        }
        if (tgModel == null && model == null) {
            BulletinFactory.of(parentFragment)
                .createSimpleBulletin(R.raw.error, LocaleController.getString(R.string.EasygramDictationMissingModel))
                .show()
            return
        }
        if (parentActivity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            parentActivity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 3)
            return
        }
        dictationReleased = false
        dictationLive = EasygramDictation.isLive()
        val initialText = editText.text.toString()
        val selStart = editText.selectionStart
        val selEnd = editText.selectionEnd
        val initialStart = max(0, min(selStart, selEnd))
        val initialEnd = max(initialStart, max(selStart, selEnd))

        val session = EasygramDictation(
            model,
            dictationLive,
            object : EasygramDictation.Listener {
                private var expectedText: String = initialText
                private var start: Int = initialStart
                private var end: Int = initialEnd
                private var receivedText: Boolean = false

                override fun onText(text: String) {
                    if (host.isDestroyed() || !TextUtils.equals(editText.text, expectedText)) {
                        dictation?.cancel()
                        closeDictationPanel()
                        return
                    }
                    val formatted = formatInsertedText(expectedText, start, end, text)
                    val draft = editText.text
                    val beforeLength = draft.length
                    insertingDictationText = true
                    try {
                        draft.replace(start, end, formatted)
                    } finally {
                        insertingDictationText = false
                    }
                    val nextCursor = end + draft.length - beforeLength
                    start = nextCursor
                    end = nextCursor
                    editText.setSelection(start)
                    expectedText = editText.text.toString()
                    receivedText = true
                }

                override fun onAmplitude(amplitude: Double) {
                    if (!dictationReleased) {
                        host.onDictationAmplitude(amplitude)
                    }
                }

                override fun onCaptureStopped() {
                    showDictationProcessing()
                }

                override fun onFinished(failed: Boolean) {
                    closeDictationPanel()
                    if (failed || !receivedText) {
                        val fragment = host.getParentFragment()
                        if (fragment != null) {
                            BulletinFactory.of(fragment)
                                .createSimpleBulletin(R.raw.error, LocaleController.getString(R.string.EasygramDictationFailed))
                                .show()
                        }
                    }
                }
            },
            tgModel,
        )
        dictation = session

        val previousFilters = editText.filters ?: emptyArray()
        dictationPreviousFilters = previousFilters
        val lockedFilters = previousFilters.copyOf(previousFilters.size + 1)
        lockedFilters[lockedFilters.lastIndex] = InputFilter { _, _, _, dest, dstart, dend ->
            if (insertingDictationText) null else dest.subSequence(dstart, dend)
        }
        @Suppress("UNCHECKED_CAST")
        editText.filters = lockedFilters as Array<InputFilter>
        editText.isCursorVisible = false
        if (dictationLive) {
            setDictationPreviewVisible(true)
        }
        host.onDictationEnter(dictationTouchStartY)
        session.start()
        host.performTapHaptic()
    }

    private fun showDictationProcessing() {
        if (dictationReleased) {
            return
        }
        dictationReleased = true
        host.onDictationProcessing()
    }

    private fun setDictationPreviewVisible(visible: Boolean) {
        val editText = host.getMessageEditText() ?: return
        val params = editText.layoutParams as FrameLayout.LayoutParams
        if (visible) {
            dictationPreviewBottomMargin = params.bottomMargin
            params.bottomMargin += dp(ChatActivityEnterView.DEFAULT_HEIGHT.toFloat())
            host.onDictationPreviewOpened()
        } else if (dictationPreviewBottomMargin >= 0) {
            params.bottomMargin = dictationPreviewBottomMargin
            dictationPreviewBottomMargin = -1
        } else {
            return
        }
        editText.layoutParams = params
    }

    private fun closeDictationPanel() {
        setDictationPreviewVisible(false)
        // Must run while `dictation != null` so updateRecordInterface skips orientation unlock / typing stop.
        host.onDictationPanelClosing()
        dictation = null
        val editText = host.getMessageEditText()
        if (editText != null) {
            val previousFilters = dictationPreviousFilters
            if (previousFilters != null) {
                editText.filters = previousFilters
                dictationPreviousFilters = null
            }
            editText.isCursorVisible = true
            editText.isEnabled = host.isMessageEditTextEnabled()
        }
        host.onDictationPanelClosed()
    }

    private fun cancelDictationHold() {
        dictationHoldPending = false
        AndroidUtilities.cancelRunOnUIThread(startDictationRunnable)
    }

    companion object {
        const val SLIDE_CANCEL_THRESHOLD = 0.45f

        @JvmStatic
        fun dictationPrefKey(isChannel: Boolean): String {
            return if (isChannel) "currentModeDictationChannel" else "currentModeDictation"
        }

        @JvmStatic
        fun videoPrefKey(isChannel: Boolean): String {
            return if (isChannel) "currentModeVideoChannel" else "currentModeVideo"
        }

        @JvmStatic
        fun isMediaRecordingForbidden(
            voiceMessagesForbidden: Boolean,
            hasChat: Boolean,
            isInVideoMode: Boolean,
            hasRecordVideo: Boolean,
            canSendRoundVideo: Boolean,
            canSendVoice: Boolean,
        ): Boolean {
            if (voiceMessagesForbidden) {
                return true
            }
            if (!hasChat) {
                return false
            }
            return if (isInVideoMode) {
                !hasRecordVideo || !canSendRoundVideo
            } else {
                !canSendVoice
            }
        }

        @JvmStatic
        fun computeNextModeOnTap(
            isInVideoMode: Boolean,
            hasRecordVideo: Boolean,
            sendVoiceEnabled: Boolean,
            sendRoundEnabled: Boolean,
            forbidden: Boolean,
            canUseDictation: Boolean,
        ): TapModeOutcome {
            return when {
                !isInVideoMode && hasRecordVideo && sendVoiceEnabled && sendRoundEnabled && !forbidden ->
                    TapModeOutcome.SWITCH_TO_VIDEO
                canUseDictation ->
                    TapModeOutcome.SWITCH_TO_DICTATION
                sendVoiceEnabled && sendRoundEnabled && hasRecordVideo ->
                    TapModeOutcome.SWITCH_TO_VOICE
                else ->
                    TapModeOutcome.SHOW_BAN_HINT
            }
        }

        @JvmStatic
        fun computeRestrictionMode(
            forbidden: Boolean,
            canUseDictation: Boolean,
            previouslyForced: Boolean,
            hasRecordVideo: Boolean,
            savedDictationMode: () -> Boolean,
            savedVideoMode: () -> Boolean,
            currentDictationMode: Boolean,
            currentVideoMode: Boolean,
        ): RestrictionModeOutcome {
            val forceDictation = forbidden && canUseDictation
            return when {
                forceDictation -> RestrictionModeOutcome(
                    dictationMode = true,
                    videoMode = currentVideoMode,
                    forcedByRestrictions = true,
                )
                previouslyForced -> RestrictionModeOutcome(
                    dictationMode = savedDictationMode(),
                    videoMode = hasRecordVideo && savedVideoMode(),
                    forcedByRestrictions = false,
                )
                else -> RestrictionModeOutcome(
                    dictationMode = currentDictationMode,
                    videoMode = currentVideoMode,
                    forcedByRestrictions = false,
                )
            }
        }

        @JvmStatic
        fun formatInsertedText(expectedText: String, start: Int, end: Int, rawText: String): String {
            var result = rawText
            if (start > 0 && !Character.isWhitespace(expectedText[start - 1])) {
                result = " $result"
            }
            if (end < expectedText.length && !Character.isWhitespace(expectedText[end])) {
                result = "$result "
            }
            return result
        }

        @JvmStatic
        fun computeSlideToCancelProgress(
            rawX: Float,
            startX: Float,
            containerWidthPx: Int,
            maxDistancePx: Float,
        ): Float {
            val distance = max(1f, min(containerWidthPx * 0.35f, maxDistancePx))
            return max(0f, min(1f, 1f + (rawX - startX) / distance))
        }

        @JvmStatic
        fun shouldCancelOnRelease(slideToCancelProgress: Float): Boolean {
            return slideToCancelProgress < SLIDE_CANCEL_THRESHOLD
        }

        @JvmStatic
        fun isWithinCircle(x: Float, y: Float, cx: Float, cy: Float, radius: Float): Boolean {
            return hypot((x - cx).toDouble(), (y - cy).toDouble()) <= radius
        }
    }
}
