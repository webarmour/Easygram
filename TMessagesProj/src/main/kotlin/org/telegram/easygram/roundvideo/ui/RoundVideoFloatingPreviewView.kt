/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RadialProgressView
import kotlin.math.hypot
import kotlin.math.min

/**
 * Draggable, resizable floating circular live preview for [EasygramRoundVideoSettingsActivity].
 *
 * Uses a large default diameter so image details (CAS sharpening, supersampling, noise reduction,
 * color/tonemap) are easy to inspect, and lets the user drag it anywhere on screen or toggle
 * between large and compact PIP sizes.
 */
internal class RoundVideoFloatingPreviewView(
    context: Context,
    resourcesProvider: Theme.ResourcesProvider?,
    private val onSwitchCamera: () -> Unit,
    private val onClose: () -> Unit,
) : FrameLayout(context) {

    val textureView: TextureView = TextureView(context)

    private val circleStage: FrameLayout
    private val circleFrame: FrameLayout
    private val progressView: RadialProgressView
    private val statusView: TextView
    private val switchCameraButton: ImageView
    private val resizeButton: ImageView

    private val largeSizePx: Int
    private val compactSizePx: Int
    private val edgeMarginPx: Int = AndroidUtilities.dp(8f)
    private val buttonWingPx: Int = AndroidUtilities.dp(12f)
    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop

    private var expanded: Boolean = true
    private var positioned: Boolean = false
    private var dragging: Boolean = false
    private var downRawX: Float = 0f
    private var downRawY: Float = 0f
    private var startTranslationX: Float = 0f
    private var startTranslationY: Float = 0f

    val initialReservedTopPx: Int
        get() = largeSizePx + AndroidUtilities.dp(48f)

    init {
        clipChildren = false
        clipToPadding = false
        elevation = AndroidUtilities.dp(8f).toFloat()

        val dm = context.resources.displayMetrics
        largeSizePx = min(
            AndroidUtilities.dp(268f),
            min((dm.widthPixels * 0.72f).toInt(), (dm.heightPixels * 0.40f).toInt()),
        ).coerceAtLeast(AndroidUtilities.dp(184f))
        compactSizePx = min(
            AndroidUtilities.dp(168f),
            (dm.widthPixels * 0.46f).toInt(),
        ).coerceAtLeast(AndroidUtilities.dp(136f))

        val contentColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        circleStage = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }

        circleFrame = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            elevation = AndroidUtilities.dp(6f).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }
        circleFrame.addView(
            textureView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()),
        )

        progressView = RadialProgressView(context, resourcesProvider).apply {
            setSize(AndroidUtilities.dp(30f))
            setProgressColor(Color.WHITE)
        }
        circleFrame.addView(
            progressView,
            LayoutHelper.createFrame(40, 40f, Gravity.CENTER, 0f, 0f, 0f, 0f),
        )

        circleStage.addView(
            circleFrame,
            FrameLayout.LayoutParams(largeSizePx, largeSizePx, Gravity.CENTER_HORIZONTAL or Gravity.TOP),
        )

        val closeButton = createFloatingIconButton(
            iconRes = R.drawable.msg_close,
            description = LocaleController.getString(R.string.RVPreviewClose),
        ) {
            onClose()
        }
        circleStage.addView(
            closeButton,
            LayoutHelper.createFrame(34, 34f, Gravity.TOP or Gravity.END, 0f, 4f, 0f, 0f),
        )

        resizeButton = createFloatingIconButton(
            iconRes = R.drawable.msg_zoomout,
            description = LocaleController.getString(R.string.RVPreviewResize),
        ) {
            toggleSize()
        }
        circleStage.addView(
            resizeButton,
            LayoutHelper.createFrame(34, 34f, Gravity.BOTTOM or Gravity.START, 0f, 0f, 0f, 4f),
        )

        switchCameraButton = createFloatingIconButton(
            iconRes = R.drawable.camera_revert1,
            description = LocaleController.getString(R.string.AccDescrSwitchCamera),
        ) {
            onSwitchCamera()
        }
        circleStage.addView(
            switchCameraButton,
            LayoutHelper.createFrame(34, 34f, Gravity.BOTTOM or Gravity.END, 0f, 0f, 0f, 4f),
        )

        contentColumn.addView(
            circleStage,
            LinearLayout.LayoutParams(largeSizePx + buttonWingPx * 2, largeSizePx),
        )

        statusView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            background = Theme.createRoundRectDrawable(AndroidUtilities.dp(12f), 0xB8000000.toInt())
            setPadding(
                AndroidUtilities.dp(10f),
                AndroidUtilities.dp(3f),
                AndroidUtilities.dp(10f),
                AndroidUtilities.dp(3f),
            )
            maxWidth = largeSizePx + buttonWingPx * 2
            text = LocaleController.getString(R.string.RVPreviewStarting)
        }
        val statusParams = LinearLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = AndroidUtilities.dp(6f)
        }
        contentColumn.addView(statusView, statusParams)

        addView(
            contentColumn,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )
    }

    private fun createFloatingIconButton(
        iconRes: Int,
        description: String,
        onClick: () -> Unit,
    ): ImageView = ImageView(context).apply {
        setImageResource(iconRes)
        scaleType = ImageView.ScaleType.CENTER
        colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.MULTIPLY)
        background = Theme.createSimpleSelectorCircleDrawable(
            AndroidUtilities.dp(34f),
            0xA6000000.toInt(),
            0xCC222222.toInt(),
        )
        elevation = AndroidUtilities.dp(7f).toFloat()
        contentDescription = description
        setOnClickListener { onClick() }
    }

    fun setLoading(loading: Boolean) {
        progressView.visibility = if (loading) View.VISIBLE else View.GONE
    }

    fun setStatusText(text: String) {
        statusView.text = text
        statusView.visibility = if (text.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    fun setSwitchCameraState(visible: Boolean, enabled: Boolean) {
        switchCameraButton.visibility = if (visible) View.VISIBLE else View.GONE
        switchCameraButton.isEnabled = enabled
        switchCameraButton.alpha = if (enabled) 1f else 0.45f
    }

    fun resetPositionToTopCenter() {
        positioned = false
        post { positionAtTopCenter() }
    }

    fun toggleSize() {
        val oldCenterX = translationX + width / 2f
        val oldCenterY = translationY + height / 2f
        expanded = !expanded
        val newSize = if (expanded) largeSizePx else compactSizePx
        resizeButton.setImageResource(if (expanded) R.drawable.msg_zoomout else R.drawable.msg_zoomin)

        circleFrame.layoutParams = (circleFrame.layoutParams as LayoutParams).apply {
            width = newSize
            height = newSize
        }
        circleStage.layoutParams = (circleStage.layoutParams as LinearLayout.LayoutParams).apply {
            width = newSize + buttonWingPx * 2
            height = newSize
        }
        statusView.maxWidth = newSize + buttonWingPx * 2
        requestLayout()

        post {
            if (positioned) {
                translationX = clampX(oldCenterX - width / 2f)
                translationY = clampY(oldCenterY - height / 2f)
            } else {
                positionAtTopCenter()
            }
        }
    }

    /**
     * Smoothly glides the floating preview above a bottom picker if the user previously dragged
     * it down into the bottom region of the screen.
     */
    fun ensureAboveBottomRegion(bottomReservedPx: Int) {
        val parentView = parent as? View ?: return
        val parentHeight = parentView.height
        if (parentHeight <= 0 || height <= 0) return
        val maxAllowedY = (parentHeight - bottomReservedPx - height - edgeMarginPx)
            .coerceAtLeast(edgeMarginPx)
            .toFloat()
        if (translationY > maxAllowedY) {
            animate()
                .translationY(maxAllowedY)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (visibility == View.VISIBLE) {
            if (!positioned && width > 0) {
                positionAtTopCenter()
            } else if (positioned && changed) {
                translationX = clampX(translationX)
                translationY = clampY(translationY)
            }
        }
    }

    private fun positionAtTopCenter() {
        val parentView = parent as? View ?: return
        if (parentView.width <= 0 || width <= 0) return
        positioned = true
        translationX = clampX((parentView.width - width) / 2f)
        translationY = clampY(AndroidUtilities.dp(10f).toFloat())
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animate().cancel()
                dragging = false
                downRawX = ev.rawX
                downRawY = ev.rawY
                startTranslationX = translationX
                startTranslationY = translationY
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animate().cancel()
                dragging = false
                downRawX = event.rawX
                downRawY = event.rawY
                startTranslationX = translationX
                startTranslationY = translationY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    positioned = true
                    translationX = clampX(startTranslationX + dx)
                    translationY = clampY(startTranslationY + dy)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    translationX = clampX(translationX)
                    translationY = clampY(translationY)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun clampX(targetX: Float): Float {
        val parentWidth = (parent as? View)?.width ?: return targetX
        val maxX = (parentWidth - width - edgeMarginPx).coerceAtLeast(edgeMarginPx).toFloat()
        return targetX.coerceIn(edgeMarginPx.toFloat(), maxX)
    }

    private fun clampY(targetY: Float): Float {
        val parentHeight = (parent as? View)?.height ?: return targetY
        val maxY = (parentHeight - height - edgeMarginPx).coerceAtLeast(edgeMarginPx).toFloat()
        return targetY.coerceIn(edgeMarginPx.toFloat(), maxY)
    }
}
