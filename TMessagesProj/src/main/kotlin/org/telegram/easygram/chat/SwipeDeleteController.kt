/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
import androidx.core.graphics.ColorUtils
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import org.telegram.tlgen.*
import kotlin.math.max
import kotlin.math.min

/**
 * Coordinates Easygram's deep-swipe delete-for-all gesture inside [org.telegram.ui.ChatActivity]:
 * message eligibility, album grouping, spring ring & bounce animations, progressive haptics,
 * return animation, and deferred deletion notification replay.
 */
class SwipeDeleteController {

    private var pendingSwipeDeleteIds: ArrayList<Int>? = null
    private var pendingSwipeDeleteNotification: Array<Any?>? = null

    private var springMultiplier: Float = 2000f
    private var swipeDeleteRingPaint: Paint? = null
    private var swipeDeleteArmed: Boolean = false
    private var swipeDeleteReady: Boolean = false
    private var lastDeleteHapticDistance: Float = 0f
    private var lastDeleteHapticTime: Long = 0L
    private var swipeDeleteDrawable: Drawable? = null
    private var lastDeleteIconColor: Int = 0
    private var hasDeleteIconColor: Boolean = false
    private var swipeDeleteReturnAnimator: ValueAnimator? = null

    private var swipeDeleteRingProgress: FloatValueHolder? = null
    private var swipeDeleteRingSpring: SpringAnimation? = null
    private var swipeDeleteIconBounce: FloatValueHolder? = null
    private var swipeDeleteIconBounceSpring: SpringAnimation? = null

    fun attachView(view: View, springMultiplier: Float) {
        this.springMultiplier = springMultiplier
        swipeDeleteReturnAnimator?.cancel()
        swipeDeleteReturnAnimator = null
        swipeDeleteArmed = false
        swipeDeleteReady = false
        lastDeleteHapticDistance = 0f
        lastDeleteHapticTime = 0L
        swipeDeleteDrawable = null
        hasDeleteIconColor = false
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = AndroidUtilities.dpf2(1f)
        swipeDeleteRingPaint = paint

        val ringProgress = FloatValueHolder(0f)
        swipeDeleteRingProgress = ringProgress
        swipeDeleteRingSpring = SpringAnimation(ringProgress)
            .setMinValue(0f)
            .setMaxValue(springMultiplier)
            .setSpring(
                SpringForce(0f)
                    .setStiffness(200f)
                    .setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY),
            )
            .addUpdateListener { _, _, _ -> view.invalidate() }

        val iconBounce = FloatValueHolder(0f)
        swipeDeleteIconBounce = iconBounce
        swipeDeleteIconBounceSpring = SpringAnimation(iconBounce)
            .setSpring(
                SpringForce(0f)
                    .setStiffness(400f)
                    .setDampingRatio(SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY),
            )
            .addUpdateListener { _, _, _ -> view.invalidate() }
    }

    fun isArmed(): Boolean = swipeDeleteArmed

    fun isReady(): Boolean = swipeDeleteReady

    fun isReturnAnimating(): Boolean = swipeDeleteReturnAnimator != null

    fun clearArmed() {
        swipeDeleteArmed = false
    }

    fun canSwipeDeleteForAll(
        chatMode: Int,
        message: MessageObject?,
        currentChat: TLGen_Chat?,
        currentUser: TLGen_User?,
        currentEncryptedChat: TLRPC.EncryptedChat?,
        clientUserId: Long,
        revokeTimePmLimit: Int,
        revokeTimeLimit: Int,
        currentTimeSeconds: Int,
    ): Boolean {
        if (chatMode != 0 || message == null || message.messageOwner == null ||
            !message.isOut || message.id <= 0 || message.isSendError ||
            message.isEphemeral || message.isDice || message.isGiveaway ||
            message.isPaidSuggestedPostProtected ||
            !(message.messageOwner.action == null || message.messageOwner.action is TLGen_MessageAction_messageActionEmpty) ||
            !message.canDeleteMessage(false, currentChat) ||
            (currentUser != null && currentUser.id == clientUserId) ||
            (currentUser != null && currentUser.bot && !currentUser.support) ||
            (currentUser != null && UserObject.isDeleted(currentUser))
        ) {
            return false
        }
        if (currentEncryptedChat != null || (currentChat != null && ChatObject.isChannel(currentChat) && !currentChat.megagroup)) {
            return true
        }
        val limit = if (currentUser != null) revokeTimePmLimit else revokeTimeLimit
        return isWithinRevokeWindow(currentTimeSeconds, message.messageOwner.date, limit)
    }

    fun interface GroupLookup {
        fun getGroup(groupId: Long): MessageObject.GroupedMessages?
    }

    fun interface MessagePredicate {
        fun test(message: MessageObject): Boolean
    }

    interface ReturnListener {
        fun onUpdate(offset: Float, animator: ValueAnimator)
        fun onFinish()
    }

    fun getSwipeDeleteMessages(
        message: MessageObject?,
        groupLookup: GroupLookup,
        canDeletePredicate: MessagePredicate,
    ): ArrayList<MessageObject>? {
        if (message == null || !canDeletePredicate.test(message)) {
            return null
        }
        val result = ArrayList<MessageObject>()
        if (message.groupId != 0L) {
            val group = groupLookup.getGroup(message.groupId)
            if (group != null) {
                for (item in group.messages) {
                    if (!canDeletePredicate.test(item)) {
                        return null
                    }
                    result.add(item)
                }
            }
        }
        if (result.isEmpty()) {
            result.add(message)
        }
        return result
    }

    fun deleteMessagesForAll(
        messages: ArrayList<MessageObject>?,
        currentEncryptedChat: TLRPC.EncryptedChat?,
        messagesController: MessagesController,
        dialogId: Long,
        topicId: Int,
        chatMode: Int,
        canDeletePredicate: MessagePredicate,
    ) {
        if (messages == null || messages.isEmpty()) {
            return
        }
        val ids = ArrayList<Int>(messages.size)
        val randomIds = if (currentEncryptedChat == null) null else ArrayList<Long>()
        for (message in messages) {
            if (!canDeletePredicate.test(message)) {
                return
            }
            ids.add(message.id)
            if (randomIds != null && message.messageOwner.random_id != 0L && message.type != 10) {
                randomIds.add(message.messageOwner.random_id)
            }
        }
        pendingSwipeDeleteIds = ArrayList(ids)
        pendingSwipeDeleteNotification = null
        messagesController.deleteMessages(ids, randomIds, currentEncryptedChat, dialogId, topicId, true, chatMode)
    }

    fun interceptDeletedNotification(
        markAsDeletedMessages: List<Int>,
        locallyDeleted: Boolean,
        args: Array<Any?>,
    ): Boolean {
        val pendingIds = pendingSwipeDeleteIds ?: return false
        if (markAsDeletedMessages.isNotEmpty() && pendingIds.containsAll(markAsDeletedMessages)) {
            if (locallyDeleted && pendingSwipeDeleteNotification == null) {
                pendingSwipeDeleteNotification = args.clone()
            }
            return true
        }
        return false
    }

    fun consumePendingNotification(): Array<Any?>? {
        val notification = pendingSwipeDeleteNotification
        pendingSwipeDeleteIds = null
        pendingSwipeDeleteNotification = null
        return notification
    }

    fun drawOverlayAndResolveIcon(
        canvas: Canvas,
        x: Float,
        y: Float,
        scale: Float,
        alpha: Int,
        translationX: Float,
        context: Context,
        redColor: Int,
        fallbackReplyDrawable: Drawable,
    ): Drawable {
        val ringPaint = swipeDeleteRingPaint
        val ringProgressHolder = swipeDeleteRingProgress
        if (swipeDeleteReady && ringPaint != null && ringProgressHolder != null) {
            val radius = AndroidUtilities.dp(16f) * scale
            AndroidUtilities.rectTmp.set(x - radius, y - radius, x + radius, y + radius)
            ringPaint.color = Color.GRAY
            ringPaint.alpha = alpha
            canvas.drawRoundRect(AndroidUtilities.rectTmp, radius, radius, ringPaint)
            val ringProgress = ringProgressHolder.value / springMultiplier
            if (ringProgress > 0f && ringProgress < 1f) {
                val outerRadius = radius * (1f + ringProgress)
                AndroidUtilities.rectTmp.set(x - outerRadius, y - outerRadius, x + outerRadius, y + outerRadius)
                ringPaint.strokeWidth = AndroidUtilities.dpf2(1f) * (1f - ringProgress)
                ringPaint.alpha = (alpha * (1f - ringProgress)).toInt()
                canvas.drawRoundRect(AndroidUtilities.rectTmp, outerRadius, outerRadius, ringPaint)
                ringPaint.strokeWidth = AndroidUtilities.dpf2(1f)
            }
        }
        if (!swipeDeleteArmed) {
            return fallbackReplyDrawable
        }
        val drawable = swipeDeleteDrawable
            ?: context.getDrawable(R.drawable.msg_delete)!!.mutate().also { swipeDeleteDrawable = it }
        val deleteProgress = computeDeleteProgress(
            translationX = translationX,
            armThresholdPx = AndroidUtilities.dp(ARM_THRESHOLD_DP.toFloat()).toFloat(),
            rangePx = AndroidUtilities.dp(DELETE_RANGE_DP.toFloat()).toFloat(),
        )
        val deleteColor = ColorUtils.blendARGB(Color.GRAY, redColor, deleteProgress)
        if (!hasDeleteIconColor || lastDeleteIconColor != deleteColor) {
            lastDeleteIconColor = deleteColor
            hasDeleteIconColor = true
            drawable.colorFilter = PorterDuffColorFilter(deleteColor, PorterDuff.Mode.SRC_IN)
        }
        return drawable
    }

    fun adjustIconScale(scale: Float): Float {
        if (!swipeDeleteArmed) {
            return scale
        }
        val bounce = swipeDeleteIconBounce?.value ?: 0f
        return scale * (1f + bounce)
    }

    fun updateSwipeProgress(dx: Int, canDeleteForAll: Boolean, view: View) {
        val armThreshold = AndroidUtilities.dp(ARM_THRESHOLD_DP.toFloat())
        val readyThreshold = AndroidUtilities.dp(READY_THRESHOLD_DP.toFloat())
        val deleteArmed = canDeleteForAll && dx <= -armThreshold
        if (deleteArmed != swipeDeleteArmed) {
            swipeDeleteArmed = deleteArmed
            lastDeleteHapticDistance = armThreshold.toFloat()
            lastDeleteHapticTime = 0L
            if (deleteArmed) {
                view.performHapticFeedback(
                    HapticFeedbackConstants.KEYBOARD_TAP,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
                )
            }
        }
        val deleteReady = deleteArmed && dx <= -readyThreshold
        if (deleteReady && !swipeDeleteReady) {
            swipeDeleteRingSpring?.let { spring ->
                spring.cancel()
                swipeDeleteRingProgress?.value = 0f
                spring.spring.finalPosition = springMultiplier
                spring.start()
            }
            swipeDeleteIconBounceSpring?.let { spring ->
                spring.cancel()
                swipeDeleteIconBounce?.value = 0f
                spring.setStartVelocity(3.5f)
                spring.start()
            }
            try {
                @Suppress("DEPRECATION")
                val vibrator = view.context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (vibrator != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(25, 255))
                } else {
                    view.performHapticFeedback(
                        HapticFeedbackConstants.LONG_PRESS,
                        HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
                    )
                }
            } catch (_: Exception) {
            }
        } else if (!deleteReady && swipeDeleteReady) {
            swipeDeleteRingSpring?.cancel()
            swipeDeleteRingProgress?.value = 0f
            swipeDeleteIconBounceSpring?.cancel()
            swipeDeleteIconBounce?.value = 0f
        }
        swipeDeleteReady = deleteReady
        if (swipeDeleteArmed && !swipeDeleteReady) {
            val distance = -dx.toFloat()
            val now = SystemClock.uptimeMillis()
            if (distance - lastDeleteHapticDistance >= AndroidUtilities.dp(8f) && now - lastDeleteHapticTime >= 55L) {
                val progress = computeDeleteProgress(
                    translationX = dx.toFloat(),
                    armThresholdPx = armThreshold.toFloat(),
                    rangePx = AndroidUtilities.dp(DELETE_RANGE_DP.toFloat()).toFloat(),
                )
                try {
                    @Suppress("DEPRECATION")
                    val vibrator = view.context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    if (vibrator != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && vibrator.hasAmplitudeControl()) {
                        vibrator.vibrate(VibrationEffect.createOneShot(14, computeHapticAmplitude(progress)))
                    } else {
                        view.performHapticFeedback(
                            HapticFeedbackConstants.KEYBOARD_TAP,
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
                        )
                    }
                } catch (_: Exception) {
                }
                lastDeleteHapticDistance = distance
                lastDeleteHapticTime = now
            }
        }
    }

    fun shouldTriggerDelete(nonAnimationTranslationX: Float): Boolean {
        return shouldTriggerSwipeDelete(
            ready = swipeDeleteReady,
            translationX = nonAnimationTranslationX,
            readyThresholdPx = AndroidUtilities.dp(READY_THRESHOLD_DP.toFloat()).toFloat(),
        )
    }

    fun resetSpringsOnRelease() {
        swipeDeleteReady = false
        swipeDeleteRingSpring?.cancel()
        swipeDeleteRingProgress?.value = 0f
        swipeDeleteIconBounceSpring?.cancel()
        swipeDeleteIconBounce?.value = 0f
    }

    fun animateReturn(
        startOffset: Float,
        listener: ReturnListener,
    ) {
        val animator = ValueAnimator.ofFloat(startOffset, 0f)
        swipeDeleteReturnAnimator = animator
        animator.duration = 320L
        animator.interpolator = OvershootInterpolator(1.1f)
        animator.addUpdateListener { animation ->
            listener.onUpdate(animation.animatedValue as Float, animator)
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (swipeDeleteReturnAnimator != animator) {
                    return
                }
                swipeDeleteReturnAnimator = null
                swipeDeleteArmed = false
                listener.onFinish()
            }
        })
        animator.start()
    }

    companion object {
        const val ARM_THRESHOLD_DP = 115
        const val DELETE_RANGE_DP = 60
        const val READY_THRESHOLD_DP = 175
        const val MAX_SWIPE_DP = 180

        @JvmStatic
        fun computeDeleteProgress(translationX: Float, armThresholdPx: Float, rangePx: Float): Float {
            if (rangePx <= 0f) return 0f
            return max(0f, min(1f, (-translationX - armThresholdPx) / rangePx))
        }

        @JvmStatic
        fun computeHapticAmplitude(progress: Float): Int {
            val clamped = max(0f, min(1f, progress))
            return (60 + 180 * clamped).toInt()
        }

        @JvmStatic
        fun isWithinRevokeWindow(currentTimeSeconds: Int, messageDateSeconds: Int, revokeTimeLimit: Int): Boolean {
            return currentTimeSeconds - messageDateSeconds <= revokeTimeLimit
        }

        @JvmStatic
        fun shouldTriggerSwipeDelete(ready: Boolean, translationX: Float, readyThresholdPx: Float): Boolean {
            return ready && translationX <= -readyThresholdPx
        }
    }
}
