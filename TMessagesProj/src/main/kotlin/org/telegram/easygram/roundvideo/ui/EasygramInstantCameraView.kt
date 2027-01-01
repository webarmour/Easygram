/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.media3.exoplayer.ExoPlayer
import org.telegram.easygram.roundvideo.RoundVideoPreferences
import org.telegram.easygram.roundvideo.RoundVideoSessionController
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.messenger.VideoEditedInfo
import org.telegram.messenger.utils.Choreographer60FpsContent
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimationProperties
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.ChatActivityEnterView
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.InstantCameraViewBase
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RoundVideoProgressView
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Components.VideoMessageDust
import org.telegram.ui.Components.VideoMessageGenieView
import org.telegram.ui.Components.VideoMessageGlyph
import org.telegram.ui.Components.VideoMessageZoomDial
import org.telegram.ui.Components.VideoPlayer
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider
import org.telegram.ui.Components.voip.CellFlickerDrawable
import org.telegram.ui.Stories.recorder.FlashViews
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Clean, lightweight [InstantCameraViewBase] implementation dedicated to Easygram's custom
 * Camera2 round-video recorder (`video-message-recorder.aar`).
 *
 * Adopts the best architectural improvements from upstream `InstantCameraView2`:
 * - Compact [RoundVideoProgressView] so recording progress never invalidates the fullscreen view.
 * - Global [NotificationCenter.stopAllHeavyOperations] / `startAllHeavyOperations` during recording.
 * - Preview-frame-synchronized UI clock with a 30 Hz [Choreographer60FpsContent] fallback.
 * - Detached send completion (`sendDetached`) so closing the chat mid-finalize still delivers.
 * - Window-brightness-managed front screen flash with guaranteed restore.
 * - Auto-pause of paused-video preview playback when the window becomes hidden.
 * - Optional right-side vertical camera/flash pill for one-handed thumb reach.
 */
@SuppressLint("ViewConstructor")
class EasygramInstantCameraView(
    context: Context,
    private val delegate: Delegate,
    private val themeResourcesProvider: Theme.ResourcesProvider?,
    isNewDesign: Boolean,
) : InstantCameraViewBase(context) {

    private val currentAccount: Int = UserConfig.selectedAccount
    private val recordingGuid: Int = delegate.getClassGuid()
    private val buttonIconSize: Int = dp(if (isNewDesign) 24f else 28f)
    private val screenPosition = IntArray(2)
    private val anchorLoc = IntArray(2)
    private val pourLoc = IntArray(2)
    private val genieCircle = RectF()
    private val genieMouth = RectF()

    private val flashViews: FlashViews
    private val cameraContainer: CameraContainer
    private val progressView: RoundVideoProgressView
    private val previewContainer: FrameLayout
    private val textureOverlayView: BackupImageView
    private val focusRingView: RoundVideoFocusRingView
    private val zoomDial: VideoMessageZoomDial
    private val genieView: VideoMessageGenieView
    private val buttonsLayout: LinearLayout
    private val switchCameraButton: FlashViews.ImageViewInvertable
    private val flashButton: FlashViews.ImageViewInvertable
    private val muteImageView: ImageView

    private var textureView: TextureView? = null
    private var previewPlayerTextureView: TextureView? = null
    private var videoPlayer: VideoPlayer? = null
    private var trimWatchActive: Boolean = false
    private val trimLoopCheckRunnable = object : Runnable {
        override fun run() {
            if (!trimWatchActive) return
            val player = videoPlayer
            val info = videoEditedInfo
            if (player == null || info == null || info.endTime <= 0L || !player.isPlaying) {
                trimWatchActive = false
                return
            }
            if (player.currentPosition >= info.endTime) {
                player.seekTo(if (info.startTime > 0L) info.startTime else 0L)
            }
            AndroidUtilities.runOnUIThread(this, TRIM_LOOP_CHECK_INTERVAL_MS)
        }
    }
    private var visibilityAnimator: AnimatorSet? = null
    private var previewTransitionAnimator: AnimatorSet? = null
    private var arcRevealAnimator: ValueAnimator? = null
    private var arcFadeAnimator: ValueAnimator? = null
    private var finishZoomTransition: ValueAnimator? = null
    private val flipGlyph = VideoMessageGlyph(VideoMessageGlyph.FLIP)
    private val flashGlyph = VideoMessageGlyph(VideoMessageGlyph.FLASH)
    private var lastBitmap: Bitmap? = null
    private var lastBitmapLoadRequested: Boolean = false
    private var pendingCancelBitmap: Bitmap? = null
    private var dust: VideoMessageDust? = null

    private var cameraFile: File? = null
    private var videoEditedInfo: VideoEditedInfo? = null
    private var fileSize: Long = 0L
    private var isCancelled: Boolean = false
    private var isRecording: Boolean = false
    private var recordStartTime: Long = 0L
    private var recordedTime: Long = 0L
    private var recordPlusTime: Long = 0L

    private var textureViewSize: Int = 0
    private var circleTop: Int = 0
    private var decidedSize: Int = 0
    private var decidedTop: Int = 0
    private var panTranslationY: Float = 0f
    private var animationTranslationY: Float = 0f
    private var arcFadeK: Float = 1f
    private var closeGen: Int = 0
    private var closeMouthShift: Float = Float.NaN
    private var cancelledBySlide: Boolean = false
    private var cancelledFromPreview: Boolean = false
    private var setVisibilityFromPause: Boolean = false
    private var needDrawFlickerStub: Boolean = false
    private var opened: Boolean = false

    private var isFrontface: Boolean = true
    private var flashing: Boolean = false
    private var frontFlashing: Boolean = false
    private var wasFlashing: Boolean? = null
    private var customFlashUserToggled: Boolean = false
    private var previousWindowBrightness: Float = Float.NaN

    private var heavyOperationsStopped: Boolean = false
    private var recordingClockRegistered: Boolean = false
    private var lastPreviewUiFrameRealtimeNs: Long = 0L
    private var lastUiDispatchRealtimeNs: Long = 0L

    private var pointerId1: Int = -1
    private var pointerId2: Int = -1
    private var pinchStartDistance: Float = 0f
    private var maybePinchToZoom: Boolean = false
    private var inPinchToZoom: Boolean = false
    private var anywhereZoom: Boolean = false

    private val recordingUiFallback = Runnable {
        if (!isRecording || !roundVideoSession.isRecorderActive) return@Runnable
        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (lastPreviewUiFrameRealtimeNs == 0L ||
            nowNs - lastPreviewUiFrameRealtimeNs >= UI_FRAME_FALLBACK_DELAY_NS
        ) {
            updateRecordingUiFrame()
        }
    }

    private val roundVideoSession: RoundVideoSessionController = RoundVideoSessionController(
        object : RoundVideoSessionController.Host {
            override val context: Context get() = getContext()
            override val currentAccount: Int get() = this@EasygramInstantCameraView.currentAccount
            override val recordingGuid: Int get() = this@EasygramInstantCameraView.recordingGuid
            override val parentActivity: Activity? get() = delegate.getParentActivity()
            override val hasTextureView: Boolean get() = textureView != null

            override var cameraFile: File?
                get() = this@EasygramInstantCameraView.cameraFile
                set(value) { this@EasygramInstantCameraView.cameraFile = value }

            override var videoEditedInfo: VideoEditedInfo?
                get() = this@EasygramInstantCameraView.videoEditedInfo
                set(value) { this@EasygramInstantCameraView.videoEditedInfo = value }

            override var fileSize: Long
                get() = this@EasygramInstantCameraView.fileSize
                set(value) { this@EasygramInstantCameraView.fileSize = value }

            override var isCancelled: Boolean
                get() = this@EasygramInstantCameraView.isCancelled
                set(value) { this@EasygramInstantCameraView.isCancelled = value }

            override var isRecording: Boolean
                get() = this@EasygramInstantCameraView.isRecording
                set(value) { this@EasygramInstantCameraView.isRecording = value }

            override var recordStartTime: Long
                get() = this@EasygramInstantCameraView.recordStartTime
                set(value) { this@EasygramInstantCameraView.recordStartTime = value }

            override var recordedTime: Long
                get() = this@EasygramInstantCameraView.recordedTime
                set(value) { this@EasygramInstantCameraView.recordedTime = value }

            override var recordPlusTime: Long
                get() = this@EasygramInstantCameraView.recordPlusTime
                set(value) { this@EasygramInstantCameraView.recordPlusTime = value }

            override fun prepareUiForCustomCamera(fromPaused: Boolean, cameraFile: File): TextureView {
                releasePreviewPlayerInternal()
                closeGen++
                genieView.stop()
                dust = null
                pendingCancelBitmap = null
                cancelledBySlide = false
                cancelledFromPreview = false
                closeMouthShift = Float.NaN
                isCancelled = false
                isRecording = false
                if (!fromPaused) {
                    decidedSize = 0
                    decidedTop = 0
                    recordedTime = 0L
                    recordPlusTime = 0L
                    progressView.setProgress(0f)
                }
                resetArcFade()
                progressView.paint.alpha = 255
                zoomDial.setShown(false)
                zoomDial.setRatio(1f)
                muteImageView.animate().cancel()
                muteImageView.alpha = 0f
                videoEditedInfo = null
                this@EasygramInstantCameraView.cameraFile = cameraFile

                showInitialPlaceholder()
                switchCameraButton.setImageDrawable(flipGlyph)
                flashing = false
                customFlashUserToggled = false
                flashButton.visibility = VISIBLE
                updateFlash()

                removeTextureView()
                val tv = TextureView(getContext()).apply {
                    isOpaque = true
                }
                textureView = tv
                previewContainer.addView(
                    tv,
                    0,
                    LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()),
                )
                focusRingView.clear()

                setVisibilityFromPause = fromPaused
                visibility = VISIBLE
                startAnimation(open = true, fromPaused = fromPaused)
                return tv
            }

            override fun onCustomCameraReady() {
                hideInitialPlaceholder()
                zoomDial.setMaxRatio(roundVideoSession.maxZoomRatio)
                zoomDial.setRatio(roundVideoSession.currentZoomRatio)
            }

            override fun onCustomPreviewFrame() {
                lastPreviewUiFrameRealtimeNs = SystemClock.elapsedRealtimeNanos()
                updateRecordingUiFrame()
            }

            override fun onCustomRecordingClockChanged(active: Boolean) {
                setRecordingUiClockActive(active)
            }

            override fun onCustomHeavyOperationsChanged(stopped: Boolean) {
                setHeavyOperationsStopped(stopped)
            }

            override fun onCustomCameraFlashState(
                isFront: Boolean,
                flashAvailable: Boolean,
                torchActive: Boolean,
            ) {
                isFrontface = isFront
                if (!customFlashUserToggled) {
                    flashing = torchActive
                }
                zoomDial.setMaxRatio(roundVideoSession.maxZoomRatio)
                zoomDial.setRatio(roundVideoSession.currentZoomRatio)
                updateFlash()
            }

            override fun onTapToFocusVisual(normalizedX: Float, normalizedY: Float) {
                focusRingView.showAt(normalizedX, normalizedY)
            }

            override fun onClearTapToFocusVisual() {
                focusRingView.clear()
            }

            override fun onCustomPreviewReady(file: File) {
                setupPreviewPlayer(file)
            }

            override fun releasePreviewPlayer() {
                this@EasygramInstantCameraView.releasePreviewPlayerInternal()
                if (opened && !isCancelled) {
                    restoreUiForResumedRecording()
                }
            }

            override fun cancelZoomTransition() {
                finishZoomTransition?.cancel()
                finishZoomTransition = null
            }

            override fun cancelZoomAndResetPinchState() {
                cancelZoomTransition()
                inPinchToZoom = false
                maybePinchToZoom = false
                pointerId1 = -1
                pointerId2 = -1
            }

            override fun setFinishZoomTransition(animator: ValueAnimator) {
                finishZoomTransition = animator
            }

            override fun clearFinishZoomTransitionIfMatches(animator: Animator) {
                if (finishZoomTransition === animator) {
                    finishZoomTransition = null
                }
            }

            override fun invalidateView() {
                progressView.invalidate()
            }

            override fun startCameraAnimation(open: Boolean, fromPaused: Boolean) {
                startAnimation(open, fromPaused)
            }

            override fun sendMedia(
                entry: MediaController.PhotoEntry,
                info: VideoEditedInfo,
                notify: Boolean,
                scheduleDate: Int,
                scheduleRepeatPeriod: Int,
                stars: Long,
            ) {
                delegate.sendMedia(entry, info, notify, scheduleDate, scheduleRepeatPeriod, false, stars)
            }
        },
    )

    init {
        setWillNotDraw(true)
        clipChildren = false

        flashViews = FlashViews(context, null, this, null).apply {
            setWarmth(0.5f)
        }
        addView(
            flashViews.backgroundView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL),
        )

        textureViewSize = AndroidUtilities.roundPlayingMessageSize

        cameraContainer = CameraContainer(context)
        progressView = RoundVideoProgressView(context)
        cameraContainer.addView(
            progressView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER),
        )

        previewContainer = FrameLayout(context).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }
        progressView.addView(
            previewContainer,
            LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.MATCH_PARENT.toFloat(),
                Gravity.FILL,
                CONTAINER_INSET.toFloat(),
                CONTAINER_INSET.toFloat(),
                CONTAINER_INSET.toFloat(),
                CONTAINER_INSET.toFloat(),
            ),
        )
        progressView.setArcInset(dp(CONTAINER_INSET.toFloat()).toFloat())
        progressView.setDayTheme(themeResourcesProvider == null || !themeResourcesProvider.isDark)

        val blackoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(Color.BLACK, 40)
        }
        textureOverlayView = object : BackupImageView(context) {
            private val flickerDrawable = CellFlickerDrawable()

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                if (needDrawFlickerStub) {
                    flickerDrawable.setParentWidth(width)
                    AndroidUtilities.rectTmp.set(0f, 0f, width.toFloat(), height.toFloat())
                    val rad = AndroidUtilities.rectTmp.width() / 2f
                    canvas.drawRoundRect(AndroidUtilities.rectTmp, rad, rad, blackoutPaint)
                    AndroidUtilities.rectTmp.inset(dp(1f).toFloat(), dp(1f).toFloat())
                    flickerDrawable.draw(canvas, AndroidUtilities.rectTmp, rad, null)
                    invalidate()
                }
            }
        }
        previewContainer.addView(
            textureOverlayView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()),
        )

        focusRingView = RoundVideoFocusRingView(context)
        previewContainer.addView(
            focusRingView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()),
        )

        zoomDial = VideoMessageZoomDial(context).apply {
            setListener { ratio ->
                roundVideoSession.setZoomRatio(ratio)
            }
        }
        previewContainer.addView(
            zoomDial,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL),
        )

        addView(
            cameraContainer,
            LayoutParams(
                textureViewSize + dp((CONTAINER_INSET * 2).toFloat()),
                textureViewSize + dp((CONTAINER_INSET * 2).toFloat()),
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ),
        )

        genieView = VideoMessageGenieView(context).apply {
            mouthShift = VideoMessageGenieView.MouthShift {
                if (!closeMouthShift.isNaN()) closeMouthShift else delegate.getRecordButtonSlide()
            }
        }
        addView(
            genieView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL),
        )

        addView(
            flashViews.foregroundView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL),
        )

        buttonsLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        addView(
            buttonsLayout,
            LayoutHelper.createFrame(
                LayoutHelper.WRAP_CONTENT,
                ISLAND + 6,
                Gravity.LEFT or Gravity.TOP,
            ),
        )

        val islandSize = ISLAND + 6
        flashButton = FlashViews.ImageViewInvertable(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(flashGlyph)
            setOnClickListener {
                flashing = !flashing
                customFlashUserToggled = true
                updateFlash()
            }
        }
        buttonsLayout.addView(flashButton, LayoutHelper.createLinear(islandSize, islandSize))
        ScaleStateListAnimator.apply(flashButton, 0.08f, 1.4f)

        switchCameraButton = FlashViews.ImageViewInvertable(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = LocaleController.getString(R.string.AccDescrSwitchCamera)
            setImageDrawable(flipGlyph)
            setOnClickListener { onSwitchCameraTapped() }
        }
        buttonsLayout.addView(
            switchCameraButton,
            LayoutHelper.createLinear(islandSize, islandSize, (ROW_GAP - 6).toFloat(), 0f, 0f, 0f),
        )
        ScaleStateListAnimator.apply(switchCameraButton, 0.08f, 1.4f)

        applyButtonsLayoutPosition()
        updateFlash()

        if (!isNewDesign) {
            flashViews.add(switchCameraButton)
            flashViews.add(flashButton)
        } else if (themeResourcesProvider != null && !themeResourcesProvider.isDark) {
            switchCameraButton.setInvert(0.6f)
            flashButton.setInvert(0.6f)
        }

        muteImageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.video_mute)
            alpha = 0f
        }
        addView(muteImageView, LayoutHelper.createFrame(48, 48, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        previewContainer.setOnClickListener {
            val player = videoPlayer ?: return@setOnClickListener
            val muted = !player.isMuted
            player.setMute(muted)
            muteImageView.animate()
                .alpha(if (muted) 1f else 0f)
                .setDuration(150L)
                .start()
        }

        super.setVisibility(INVISIBLE)
    }

    private fun applyButtonsLayoutPosition() {
        val rightVertical = RoundVideoPreferences.isRightVerticalControlsEnabled(context)
        val targetOrientation = if (rightVertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        if (buttonsLayout.orientation != targetOrientation) {
            buttonsLayout.orientation = targetOrientation
        }
        val islandSizePx = dp((ISLAND + 6).toFloat())
        val lp = buttonsLayout.layoutParams as? LayoutParams ?: return
        val targetWidth = if (rightVertical) islandSizePx else LayoutParams.WRAP_CONTENT
        val targetHeight = if (rightVertical) LayoutParams.WRAP_CONTENT else islandSizePx
        val targetGravity = Gravity.LEFT or Gravity.TOP
        if (lp.width != targetWidth || lp.height != targetHeight || lp.gravity != targetGravity ||
            lp.leftMargin != 0 || lp.rightMargin != 0 || lp.bottomMargin != 0
        ) {
            lp.width = targetWidth
            lp.height = targetHeight
            lp.gravity = targetGravity
            lp.leftMargin = 0
            lp.rightMargin = 0
            lp.bottomMargin = 0
            buttonsLayout.layoutParams = lp
        }
        val switchLp = switchCameraButton.layoutParams as? LinearLayout.LayoutParams
        if (switchLp != null) {
            val targetLeft = if (rightVertical) 0 else dp((ROW_GAP - 6).toFloat())
            val targetTop = if (rightVertical) dp((VERTICAL_BUTTON_GAP - 6).toFloat()) else 0
            if (switchLp.leftMargin != targetLeft || switchLp.topMargin != targetTop) {
                switchLp.leftMargin = targetLeft
                switchLp.topMargin = targetTop
                switchCameraButton.layoutParams = switchLp
            }
        }
        placeButtonsOnControlsAnchor()
    }

    private fun placeButtonsOnControlsAnchor() {
        val rightVertical = RoundVideoPreferences.isRightVerticalControlsEnabled(context)
        if (rightVertical) {
            val islandSizePx = dp((ISLAND + 6).toFloat())
            val verticalMarginPx = dp((VERTICAL_BUTTON_GAP - 6).toFloat())
            val buttonsHeight = buttonsLayout.measuredHeight.takeIf { it > 0 } ?: run {
                val visibleCount = (if (flashButton.visibility != GONE) 1 else 0) +
                    (if (switchCameraButton.visibility != GONE) 1 else 0)
                if (visibleCount <= 0) 0
                else visibleCount * islandSizePx + (visibleCount - 1) * verticalMarginPx
            }
            val minY = AndroidUtilities.statusBarHeight + dp(12f)
            if (delegate.getRecordControlsAnchor(anchorLoc)) {
                val lockCx = anchorLoc[0]
                val lockCy = anchorLoc[1]
                getLocationInWindow(anchorLoc)
                val localLockCx = lockCx - anchorLoc[0]
                val localLockCy = lockCy - anchorLoc[1]
                val (tx, ty) = computeRightVerticalButtonsTranslation(
                    localLockCx = localLockCx,
                    localLockCy = localLockCy,
                    buttonsHeightPx = buttonsHeight,
                    islandPx = dp(ISLAND.toFloat()),
                    islandPadPx = dp(3f),
                    vmRowGapPx = dp(VM_ROW_GAP.toFloat()),
                    viewOnceClearancePx = dp(VIEW_ONCE_CLEARANCE.toFloat()),
                    minY = minY,
                )
                buttonsLayout.translationX = tx
                buttonsLayout.translationY = ty
            } else if (measuredWidth > 0 && measuredHeight > 0) {
                buttonsLayout.translationX = (measuredWidth - dp((ISLAND + 3 + 16).toFloat())).toFloat()
                val fallbackBottom = measuredHeight - paddingBottom - dp(220f)
                buttonsLayout.translationY = max(minY, fallbackBottom - buttonsHeight).toFloat()
            }
            return
        }
        if (delegate.getRecordControlsAnchor(anchorLoc)) {
            val lockCy = anchorLoc[1]
            getLocationInWindow(anchorLoc)
            buttonsLayout.translationX = (dp(16f) - dp(3f)).toFloat()
            buttonsLayout.translationY = (lockCy - anchorLoc[1] - dp(ISLAND / 2f + 3f)).toFloat()
        } else if (measuredHeight > 0) {
            buttonsLayout.translationX = (dp(16f) - dp(3f)).toFloat()
            buttonsLayout.translationY = (measuredHeight - paddingBottom - dp((ISLAND + 3 + 40).toFloat())).toFloat()
        }
    }

    private fun onSwitchCameraTapped() {
        if (!roundVideoSession.onSwitchCameraClicked()) return
        flipGlyph.spin()
    }

    private fun updateFlash() {
        val shouldFrontFlash = flashing && isRecording && isFrontface &&
            !(roundVideoSession.isRecorderActive && roundVideoSession.isActiveFlashAvailable)
        if (frontFlashing != shouldFrontFlash) {
            frontFlashing = shouldFrontFlash
            setScreenFlashEnabled(shouldFrontFlash)
        }
        if (roundVideoSession.isRecorderActive) {
            roundVideoSession.setTorchEnabled(flashing && roundVideoSession.isActiveFlashAvailable)
        }
        if (wasFlashing == null || wasFlashing != flashing) {
            flashButton.contentDescription = LocaleController.getString(
                if (flashing) R.string.AccDescrCameraFlashOff else R.string.AccDescrCameraFlashOn,
            )
            flashGlyph.setOff(!flashing, wasFlashing != null)
            wasFlashing = flashing
        }
    }

    private fun setScreenFlashEnabled(enabled: Boolean) {
        val activity = delegate.getParentActivity() ?: AndroidUtilities.findActivity(context)
        if (activity != null) {
            val attrs = activity.window.attributes
            if (enabled) {
                if (previousWindowBrightness.isNaN()) {
                    previousWindowBrightness = attrs.screenBrightness
                }
                attrs.screenBrightness = 1f
                activity.window.attributes = attrs
            } else if (!previousWindowBrightness.isNaN()) {
                attrs.screenBrightness = previousWindowBrightness
                previousWindowBrightness = Float.NaN
                activity.window.attributes = attrs
            }
        }
        progressView.setFlashK(if (enabled) 1f else 0f)
        if (enabled) {
            flashViews.flashIn(null)
        } else {
            flashViews.flashOut()
        }
    }

    private fun setHeavyOperationsStopped(stopped: Boolean) {
        if (heavyOperationsStopped == stopped) return
        heavyOperationsStopped = stopped
        NotificationCenter.getGlobalInstance().postNotificationName(
            if (stopped) NotificationCenter.stopAllHeavyOperations else NotificationCenter.startAllHeavyOperations,
            512,
        )
    }

    private fun setRecordingUiClockActive(active: Boolean) {
        if (recordingClockRegistered == active) return
        recordingClockRegistered = active
        lastPreviewUiFrameRealtimeNs = 0L
        lastUiDispatchRealtimeNs = 0L
        if (active) {
            Choreographer60FpsContent.getInstance().addFrameCallback(recordingUiFallback, 30)
        } else {
            Choreographer60FpsContent.getInstance().removeFrameCallback(recordingUiFallback)
        }
        dispatchRecordingUiFrameClockActive(active)
    }

    private fun updateRecordingUiFrame() {
        if (!isRecording || !roundVideoSession.isRecorderActive) return
        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (lastUiDispatchRealtimeNs != 0L && nowNs - lastUiDispatchRealtimeNs < UI_FRAME_MIN_INTERVAL_NS) {
            return
        }
        lastUiDispatchRealtimeNs = nowNs
        recordedTime = max(0L, System.currentTimeMillis() - recordStartTime + recordPlusTime)
        val denom = roundVideoSession.progressDenominatorMs()
        progressView.setProgress(if (denom > 0f) min(1f, recordedTime / denom) else 0f)
        dispatchRecordingUiFrame(recordedTime)
    }

    private fun showInitialPlaceholder() {
        val cached = lastBitmap
        if (cached != null) {
            textureOverlayView.setImageBitmap(cached)
        } else {
            textureOverlayView.setImageResource(R.drawable.icplaceholder)
            if (!lastBitmapLoadRequested) {
                lastBitmapLoadRequested = true
                Utilities.globalQueue.postRunnable {
                    val decoded = try {
                        val file = File(ApplicationLoader.getFilesDirFixed(), "icthumb.jpg")
                        if (file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
                    } catch (_: Throwable) {
                        null
                    }
                    if (decoded != null) {
                        AndroidUtilities.runOnUIThread {
                            lastBitmap = decoded
                            if (needDrawFlickerStub && textureOverlayView.visibility == VISIBLE) {
                                textureOverlayView.setImageBitmap(decoded)
                            }
                        }
                    }
                }
            }
        }
        needDrawFlickerStub = true
        textureOverlayView.animate().cancel()
        textureOverlayView.alpha = 1f
        textureOverlayView.visibility = VISIBLE
        textureOverlayView.invalidate()
    }

    private fun hideInitialPlaceholder() {
        needDrawFlickerStub = false
        if (textureOverlayView.visibility != VISIBLE) return
        textureOverlayView.animate().cancel()
        textureOverlayView.animate()
            .alpha(0f)
            .setDuration(120L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { textureOverlayView.visibility = INVISIBLE }
            .start()
    }

    private fun setupPreviewPlayer(file: File) {
        releasePreviewPlayerInternal()
        val cameraTv = textureView ?: return
        val playerTv = TextureView(context).apply {
            isOpaque = true
            alpha = 0f
        }
        previewPlayerTextureView = playerTv
        val cameraIndex = previewContainer.indexOfChild(cameraTv)
        val insertIndex = if (cameraIndex >= 0) cameraIndex + 1 else 0
        previewContainer.addView(
            playerTv,
            insertIndex,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()),
        )

        val player = VideoPlayer()
        player.setDelegate(object : VideoPlayer.VideoPlayerDelegate {
            override fun onStateChanged(playWhenReady: Boolean, playbackState: Int) {
                val active = videoPlayer ?: return
                if (active.isPlaying && playbackState == ExoPlayer.STATE_ENDED) {
                    val startMs = videoEditedInfo?.startTime?.takeIf { it > 0L } ?: 0L
                    active.seekTo(startMs)
                }
            }

            override fun onError(player: VideoPlayer, e: Exception) {
                FileLog.e(e)
            }

            override fun onVideoSizeChanged(
                width: Int,
                height: Int,
                unappliedRotationDegrees: Int,
                pixelWidthHeightRatio: Float,
            ) = Unit

            override fun onRenderedFirstFrame() {
                if (previewPlayerTextureView === playerTv) {
                    playerTv.alpha = 1f
                }
            }
        })
        player.setTextureView(playerTv)
        player.preparePlayer(Uri.fromFile(file), "other")
        player.setMute(true)
        player.play()
        videoPlayer = player
        startProgressTimer()

        zoomDial.setShown(false)
        animateArcFade(false)
        captureFrameBitmap(dp(64f))?.let { thumb ->
            delegate.setRecordPlaceholderFrame(thumb)
        }
        previewTransitionAnimator?.cancel()
        previewTransitionAnimator = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(buttonsLayout, ALPHA, 0f),
                ObjectAnimator.ofFloat(muteImageView, ALPHA, 1f),
            )
            duration = 180L
            interpolator = DecelerateInterpolator()
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (previewTransitionAnimator === animation) {
                        previewTransitionAnimator = null
                    }
                }
            })
            start()
        }
    }

    private fun restoreUiForResumedRecording() {
        animateArcFade(true)
        previewTransitionAnimator?.cancel()
        muteImageView.animate().cancel()
        previewTransitionAnimator = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(buttonsLayout, ALPHA, 1f),
                ObjectAnimator.ofFloat(muteImageView, ALPHA, 0f),
            )
            duration = 180L
            interpolator = DecelerateInterpolator()
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (previewTransitionAnimator === animation) {
                        previewTransitionAnimator = null
                    }
                }
            })
            start()
        }
    }

    private fun animateArcReveal() {
        arcRevealAnimator?.cancel()
        resetArcFade()
        progressView.setArcReveal(0f)
        arcRevealAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            addUpdateListener { a ->
                progressView.setArcReveal(a.animatedValue as Float)
            }
            startDelay = 260L
            duration = 380L
            interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
            start()
        }
    }

    private fun animateArcFade(show: Boolean) {
        arcFadeAnimator?.cancel()
        arcRevealAnimator?.cancel()
        arcFadeAnimator = ValueAnimator.ofFloat(arcFadeK, if (show) 1f else 0f).apply {
            addUpdateListener { a ->
                arcFadeK = a.animatedValue as Float
                progressView.setArcFade(arcFadeK)
                progressView.setArcReveal(0.7f + 0.3f * arcFadeK)
            }
            duration = if (show) 320L else 240L
            interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
            start()
        }
    }

    private fun resetArcFade() {
        arcFadeAnimator?.cancel()
        arcFadeK = 1f
        progressView.setArcFade(1f)
    }

    private fun captureFrameBitmap(maxSizePx: Int): Bitmap? {
        val activeTv = previewPlayerTextureView ?: textureView ?: return null
        val size = min(maxSizePx, max(1, min(activeTv.width, activeTv.height)))
        if (size <= 1) return null
        return try {
            activeTv.getBitmap(size, size)
        } catch (_: Throwable) {
            null
        }
    }

    private fun startProgressTimer() {
        stopProgressTimer()
        val info = videoEditedInfo ?: return
        // Untrimmed paused round videos always have endTime == -1 and loop natively via
        // ExoPlayer.STATE_ENDED in onStateChanged; only schedule periodic trim checks when
        // the user actually dragged the right trim handle (endTime > 0).
        if (info.endTime <= 0L || videoPlayer == null) return
        trimWatchActive = true
        AndroidUtilities.runOnUIThread(trimLoopCheckRunnable, TRIM_LOOP_CHECK_INTERVAL_MS)
    }

    private fun stopProgressTimer() {
        if (!trimWatchActive) return
        trimWatchActive = false
        AndroidUtilities.cancelRunOnUIThread(trimLoopCheckRunnable)
    }

    private fun releasePreviewPlayerInternal() {
        previewTransitionAnimator?.cancel()
        previewTransitionAnimator = null
        stopProgressTimer()
        videoPlayer?.releasePlayer(true)
        videoPlayer = null
        previewPlayerTextureView?.let { playerTv ->
            (playerTv.parent as? ViewGroup)?.removeView(playerTv)
        }
        previewPlayerTextureView = null
    }

    private fun removeTextureView() {
        textureView?.let { tv ->
            (tv.parent as? ViewGroup)?.removeView(tv)
        }
        textureView = null
    }

    private fun updateTranslationY() {
        cameraContainer.translationY = animationTranslationY + panTranslationY
    }

    override fun setButtonsBackground(
        factory: BlurredBackgroundDrawableViewFactory,
        colorProvider: BlurredBackgroundColorProvider,
    ) {
        val dark = themeResourcesProvider != null && themeResourcesProvider.isDark
        val base = colorProvider
        val islandColorProvider = object : BlurredBackgroundColorProvider {
            override fun getShadowColor(): Int = base.shadowColor
            override fun getBackgroundColor(): Int = base.backgroundColor
            override fun getStrokeColorTop(): Int {
                val c = base.strokeColorTop
                return if (Color.alpha(c) != 0) c else if (dark) 0x1FFFFFFF else 0x4DFFFFFF
            }
            override fun getStrokeColorBottom(): Int {
                val c = base.strokeColorBottom
                return if (Color.alpha(c) != 0) c else if (dark) 0x12FFFFFF else 0x2EFFFFFF
            }
            override fun getOutlineColor(): Int = if (dark) 0x24FFFFFF else 0x17000000
            override fun getOutlineWidth(): Float = max(1f, AndroidUtilities.dpf2(0.5f))
        }
        for (button in arrayOf(flashButton, switchCameraButton)) {
            val island = factory.create(button, islandColorProvider)
            island.setPadding(dp(3f))
            island.setRadius(dp(ISLAND / 2f).toFloat())
            button.background = island
        }
    }

    override fun setInternalPadding(padding: Int) {
        setPadding(0, 0, 0, padding)
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        buttonsLayout.alpha = 0f
        cameraContainer.alpha = 0f
        cameraContainer.scaleX = if (setVisibilityFromPause) 1f else 0.1f
        cameraContainer.scaleY = if (setVisibilityFromPause) 1f else 0.1f
        cameraContainer.translationX = 0f
        muteImageView.alpha = 0f
        muteImageView.scaleX = 1f
        muteImageView.scaleY = 1f
        if (cameraContainer.measuredWidth != 0) {
            cameraContainer.pivotX = cameraContainer.measuredWidth / 2f
            cameraContainer.pivotY = cameraContainer.measuredHeight / 2f
        }
    }

    private fun measureCircle(width: Int, height: Int): Int {
        val roomTop = AndroidUtilities.statusBarHeight + dp(24f)
        var controlsTop = height - dp(CONTROLS_ROOM.toFloat())
        var rowTop = 0
        var columnLeft = 0
        val anchored = delegate.getRecordControlsAnchor(anchorLoc)
        if (anchored) {
            val lockCx = anchorLoc[0]
            val lockCy = anchorLoc[1]
            getLocationInWindow(anchorLoc)
            controlsTop = lockCy - anchorLoc[1] - (dp(ISLAND.toFloat()) * 1.5f).toInt() - dp(ROW_GAP.toFloat())
            rowTop = lockCy - anchorLoc[1] - dp(ISLAND.toFloat()) / 2
            columnLeft = lockCx - anchorLoc[0] - dp(ISLAND.toFloat()) / 2
        }
        val roomBottom = controlsTop - dp(16f)
        var newSize = max(dp(160f), min(dp(370f), min(width - dp(32f), roomBottom - roomTop)))
        var top = min(max(roomTop, (height * 0.4f).toInt() - newSize / 2), max(roomTop, roomBottom - newSize))
        if (anchored) {
            val rowRoomBottom = rowTop - dp(16f)
            val narrowSize = min(
                min(dp(370f), width - dp(32f)),
                min(2 * (columnLeft - dp(16f)) - width, rowRoomBottom - roomTop),
            )
            if (narrowSize > newSize) {
                newSize = narrowSize
                top = roomTop + (rowRoomBottom - roomTop - newSize) / 2
            }
        }
        circleTop = top
        return newSize
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val anchored = delegate.getRecordControlsAnchor(anchorLoc)
        var newSize = measureCircle(width, height)
        var top = circleTop
        if (!roundVideoSession.hasActiveSession) {
            decidedSize = 0
            decidedTop = 0
        } else if (decidedSize > 0) {
            newSize = decidedSize
            top = decidedTop
        } else if (anchored) {
            decidedSize = newSize
            decidedTop = top
        }
        val inset = dp(CONTAINER_INSET.toFloat())
        (cameraContainer.layoutParams as LayoutParams).topMargin = top - inset
        (muteImageView.layoutParams as LayoutParams).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = top + newSize / 2 - dp(24f)
        }
        if (textureViewSize != newSize) {
            textureViewSize = newSize
            val lp = cameraContainer.layoutParams
            lp.width = newSize + inset * 2
            lp.height = newSize + inset * 2
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val wSpec = MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY)
        val hSpec = MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY)
        flashViews.backgroundView.measure(wSpec, hSpec)
        flashViews.foregroundView.measure(wSpec, hSpec)
        placeButtonsOnControlsAnchor()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        placeButtonsOnControlsAnchor()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (visibility != VISIBLE) {
            animationTranslationY = measuredHeight / 2f
            updateTranslationY()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            stopProgressTimer()
            videoPlayer?.takeIf { it.isPlaying }?.pause()
            if (frontFlashing) {
                frontFlashing = false
                setScreenFlashEnabled(false)
            }
        }
    }

    override fun onDetachedFromWindow() {
        setRecordingUiClockActive(false)
        setHeavyOperationsStopped(false)
        if (frontFlashing || !previousWindowBrightness.isNaN()) {
            frontFlashing = false
            setScreenFlashEnabled(false)
        }
        releasePreviewPlayerInternal()
        if (!roundVideoSession.isFinishingSend) {
            roundVideoSession.onDetachedFromWindow()
        }
        super.onDetachedFromWindow()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!hitsButtonsLayout(ev.x, ev.y) &&
            roundVideoSession.shouldInterceptTouch(ev, isRecording, cameraContainer)
        ) {
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }
        return super.onInterceptTouchEvent(ev)
    }

    private fun hitsButtonsLayout(x: Float, y: Float): Boolean {
        if (buttonsLayout.visibility != VISIBLE || buttonsLayout.alpha <= 0.01f) return false
        val left = buttonsLayout.x
        val top = buttonsLayout.y
        return x >= left && x <= left + buttonsLayout.width &&
            y >= top && y <= top + buttonsLayout.height
    }

    private fun isInRightControlsColumn(x: Float, y: Float): Boolean {
        if (!delegate.getRecordControlsAnchor(anchorLoc)) return false
        val lockCx = anchorLoc[0]
        val lockCy = anchorLoc[1]
        getLocationInWindow(anchorLoc)
        val localLockCx = (lockCx - anchorLoc[0]).toFloat()
        val localLockCy = (lockCy - anchorLoc[1]).toFloat()
        return x >= localLockCx - dp(36f) && y >= localLockCy - dp(130f)
    }

    private fun handleAnywhereZoom(event: MotionEvent) {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            anywhereZoom = isRecording && roundVideoSession.isRecorderActive && event.pointerCount == 1
        }
        if (!anywhereZoom) return
        if (event.pointerCount > 1) {
            cancelZoomDialTouch(event)
            anywhereZoom = false
            return
        }
        if (action == MotionEvent.ACTION_UP && !zoomDial.isDragging) {
            // Plain tap in empty space does nothing (matches Telegram 13.5.0 vmAnywhereZoom).
            cancelZoomDialTouch(event)
        } else {
            zoomDial.handleTouch(event)
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            anywhereZoom = false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!roundVideoSession.isRecorderActive) {
            return false
        }
        if (anywhereZoom && event.actionMasked != MotionEvent.ACTION_DOWN) {
            handleAnywhereZoom(event)
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.y > measuredHeight - paddingBottom || isInRightControlsColumn(event.x, event.y)) {
                    return false
                }
                if (!roundVideoSession.shouldInterceptTouch(event, isRecording, cameraContainer)) {
                    if (isRecording && event.pointerCount == 1) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        handleAnywhereZoom(event)
                        return true
                    }
                    return false
                }
                anywhereZoom = false
                parent?.requestDisallowInterceptTouchEvent(true)
                roundVideoSession.onTouchDown(event, cameraContainer)
                routeToZoomDial(event)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!isRecording) return false
                cancelZoomDialTouch(event)
                roundVideoSession.onTouchDown(event, cameraContainer)
                if (event.pointerCount == 2) {
                    pointerId1 = event.getPointerId(0)
                    pointerId2 = event.getPointerId(1)
                    pinchStartDistance = pointerDistance(event)
                    val tooClose = roundVideoSession.onPinchStart(pinchStartDistance, dp(24f).toFloat())
                    maybePinchToZoom = !tooClose
                    inPinchToZoom = false
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isRecording) return false
                roundVideoSession.onTouchMove(event)
                if ((maybePinchToZoom || inPinchToZoom) && checkPointerIds(event) && pinchStartDistance > 0f) {
                    val dist = pointerDistance(event)
                    if (!inPinchToZoom && kotlin.math.abs(dist - pinchStartDistance) >= dp(8f)) {
                        inPinchToZoom = true
                        maybePinchToZoom = false
                    }
                    if (inPinchToZoom) {
                        roundVideoSession.applyPinchZoom(dist / pinchStartDistance)
                        zoomDial.setRatio(roundVideoSession.currentZoomRatio)
                    }
                } else if (event.pointerCount == 1) {
                    routeToZoomDial(event)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            -> {
                val dialDragging = zoomDial.isDragging
                if (event.actionMasked == MotionEvent.ACTION_UP && !dialDragging) {
                    roundVideoSession.onTouchUp(event, cameraContainer)
                }
                if (event.pointerCount <= 1 || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    routeToZoomDial(event)
                }
                if (inPinchToZoom) {
                    inPinchToZoom = false
                    maybePinchToZoom = false
                    roundVideoSession.startZoomReleaseAnimation()
                } else {
                    maybePinchToZoom = false
                }
                if (event.pointerCount <= 2) {
                    pointerId1 = -1
                    pointerId2 = -1
                }
                return true
            }
        }
        return false
    }

    private fun routeToZoomDial(event: MotionEvent) {
        val local = MotionEvent.obtain(event)
        try {
            local.offsetLocation(
                -(cameraContainer.x + progressView.x + previewContainer.x),
                -(cameraContainer.y + progressView.y + previewContainer.y),
            )
            zoomDial.handleTouch(local)
        } finally {
            local.recycle()
        }
    }

    private fun cancelZoomDialTouch(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        try {
            cancel.action = MotionEvent.ACTION_CANCEL
            routeToZoomDial(cancel)
        } finally {
            cancel.recycle()
        }
    }

    private fun checkPointerIds(ev: MotionEvent): Boolean {
        if (ev.pointerCount < 2) return false
        val id0 = ev.getPointerId(0)
        val id1 = ev.getPointerId(1)
        return (pointerId1 == id0 && pointerId2 == id1) || (pointerId1 == id1 && pointerId2 == id0)
    }

    private fun pointerDistance(ev: MotionEvent): Float {
        if (ev.pointerCount < 2) return 0f
        return hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
    }

    override fun showCamera(fromPaused: Boolean) {
        if (!fromPaused && !opened && (textureView != null || roundVideoSession.isRecorderActive)) {
            visibilityAnimator?.cancel()
            visibilityAnimator = null
            hideCamera(false)
        }
        applyButtonsLayoutPosition()
        roundVideoSession.showCamera(fromPaused)
    }

    override fun startAnimation(open: Boolean, fromPaused: Boolean) {
        val delayBackdropFade = !open && !fromPaused && cancelledFromPreview
        if (delayBackdropFade) {
            val gen = closeGen
            postDelayed({
                if (gen == closeGen) {
                    dispatchAnimationState(false, false)
                }
            }, 260L)
        } else {
            dispatchAnimationState(open, fromPaused)
        }
        visibilityAnimator?.cancel()
        visibilityAnimator = null
        arcRevealAnimator?.cancel()
        arcFadeAnimator?.cancel()
        if (!open) {
            zoomDial.setShown(false)
        }
        if (tryStartGenieOrDustAnimation(open, fromPaused)) {
            return
        }
        opened = open
        val anim = AnimatorSet()
        visibilityAnimator = anim

        val animators = ArrayList<Animator>(8)
        animators.add(ObjectAnimator.ofFloat(buttonsLayout, ALPHA, if (open) 1f else 0f))
        animators.add(ObjectAnimator.ofFloat(muteImageView, ALPHA, 0f))
        animators.add(ObjectAnimator.ofInt(progressView.paint, AnimationProperties.PAINT_ALPHA, if (open) 255 else 0))
        animators.add(ObjectAnimator.ofFloat(cameraContainer, ALPHA, if (open) 1f else 0f))
        if (!fromPaused) {
            animators.add(ObjectAnimator.ofFloat(cameraContainer, SCALE_X, if (open) 1f else 0.1f))
            animators.add(ObjectAnimator.ofFloat(cameraContainer, SCALE_Y, if (open) 1f else 0.1f))
        }
        val translationTarget = if (open) 0f else measuredHeight / 2f
        val translationAnim = ValueAnimator.ofFloat(animationTranslationY, translationTarget).apply {
            addUpdateListener { a ->
                animationTranslationY = a.animatedValue as Float
                updateTranslationY()
            }
        }
        animators.add(translationAnim)

        anim.playTogether(animators)
        anim.duration = 180L
        anim.interpolator = DecelerateInterpolator()
        val gen = closeGen
        if (!open) {
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (gen != closeGen) return
                    if (visibilityAnimator === animation) {
                        visibilityAnimator = null
                        hideCamera(true)
                        setVisibilityFromPause = false
                        setVisibility(INVISIBLE)
                    }
                }
            })
        } else {
            translationX = 0f
            animateArcReveal()
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (visibilityAnimator === animation) {
                        visibilityAnimator = null
                    }
                }
            })
        }
        anim.start()
    }

    private fun tryStartGenieOrDustAnimation(open: Boolean, fromPaused: Boolean): Boolean {
        if (fromPaused || measuredWidth <= 0 || measuredHeight <= 0) return false
        val inset = dp(CONTAINER_INSET.toFloat()).toFloat()
        val size = if (textureViewSize > 0) textureViewSize else measureCircle(measuredWidth, measuredHeight)
        val left = (measuredWidth - size) / 2f
        val top = if (cameraContainer.height > 0) {
            cameraContainer.y + inset
        } else {
            ((cameraContainer.layoutParams as? LayoutParams)?.topMargin ?: (circleTop - inset.toInt())) + inset
        }
        genieCircle.set(left, top, left + size, top + size)

        var picture: Bitmap? = null
        if (!open) {
            picture = pendingCancelBitmap ?: captureFrameBitmap(min(size, dp(240f)))
            pendingCancelBitmap = null
            val bySlide = cancelledBySlide
            val fromPreview = cancelledFromPreview
            cancelledBySlide = false
            cancelledFromPreview = false
            if ((fromPreview || bySlide) && picture != null && delegate.getRecordTrashAnchor(pourLoc)) {
                val trashX = pourLoc[0]
                val trashY = pourLoc[1]
                getLocationInWindow(anchorLoc)
                val windowCircle = RectF(genieCircle).apply {
                    offset(anchorLoc[0].toFloat(), anchorLoc[1].toFloat())
                }
                if (delegate.dustRecordCircle(picture, windowCircle, null)) {
                    val newDust = VideoMessageDust(
                        picture,
                        RectF(genieCircle),
                        (trashX - anchorLoc[0]).toFloat(),
                        (trashY - anchorLoc[1]).toFloat(),
                        null,
                        if (bySlide) 1.6f else 1f,
                    )
                    dust = newDust
                    val gen = closeGen
                    genieView.startDust(newDust) {
                        if (gen != closeGen) return@startDust
                        dust = null
                        hideCamera(true)
                        setVisibilityFromPause = false
                        setVisibility(INVISIBLE)
                    }
                    opened = false
                    (parent as? View)?.invalidate()
                    cameraContainer.animate().cancel()
                    cameraContainer.alpha = 0f
                    buttonsLayout.animate().alpha(0f).setDuration(160L).start()
                    muteImageView.alpha = 0f
                    return true
                }
            }
        }
        if (!delegate.getRecordControlsAnchor(anchorLoc)) return false
        val lockCx = anchorLoc[0]
        val lockCy = anchorLoc[1]
        getLocationInWindow(anchorLoc)
        val buttonCx = lockCx - anchorLoc[0] + dp(VM_COLUMN_SHIFT.toFloat()).toFloat()
        val buttonCy = lockCy - anchorLoc[1] + dp(97f).toFloat()
        val mouthR = dp(20f).toFloat()
        genieMouth.set(buttonCx - mouthR, buttonCy - mouthR, buttonCx + mouthR, buttonCy + mouthR)
        opened = open
        cameraContainer.animate().cancel()
        cameraContainer.scaleX = 1f
        cameraContainer.scaleY = 1f
        cameraContainer.translationX = 0f
        animationTranslationY = 0f
        updateTranslationY()
        cameraContainer.alpha = 0f
        val gen = closeGen
        genieView.start(
            open,
            picture ?: lastBitmap,
            genieCircle,
            genieMouth,
            if (open && needDrawFlickerStub) 40f / 255f else 0f,
        ) { wasOpen ->
            if (gen != closeGen) return@start
            if (wasOpen) {
                cameraContainer.alpha = 1f
            } else {
                hideCamera(true)
                setVisibilityFromPause = false
                setVisibility(INVISIBLE)
            }
        }

        visibilityAnimator = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(buttonsLayout, ALPHA, if (open) 1f else 0f),
                ObjectAnimator.ofFloat(muteImageView, ALPHA, 0f),
            )
            startDelay = if (open) 120L else 0L
            duration = if (open) 260L else 180L
            interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
            start()
        }
        if (open) {
            translationX = 0f
            animateArcReveal()
        }
        return true
    }

    override fun getCameraRect(): RectF {
        previewContainer.getLocationOnScreen(screenPosition)
        return RectF(
            screenPosition[0].toFloat(),
            screenPosition[1].toFloat(),
            (screenPosition[0] + previewContainer.width).toFloat(),
            (screenPosition[1] + previewContainer.height).toFloat(),
        )
    }

    override fun changeVideoPreviewState(state: Int, progress: Float) {
        val player = videoPlayer ?: return
        when (state) {
            0 -> {
                player.play()
                startProgressTimer()
            }
            1 -> {
                stopProgressTimer()
                player.pause()
            }
            2 -> player.seekTo((progress * player.duration).toLong())
        }
    }

    override fun togglePause() {
        roundVideoSession.onTogglePause()
    }

    override fun isPaused(): Boolean = !isRecording

    override fun send(
        state: Int,
        notify: Boolean,
        scheduleDate: Int,
        scheduleRepeatPeriod: Int,
        ttl: Int,
        effectId: Long,
        stars: Long,
    ) {
        roundVideoSession.send(state, notify, scheduleDate, scheduleRepeatPeriod, ttl, effectId, stars)
    }

    override fun cancel(byGesture: Boolean) {
        cancelledBySlide = byGesture
        cancelledFromPreview = !byGesture && videoPlayer != null
        closeMouthShift = if (byGesture) min(0f, delegate.getRecordButtonSlide()) else Float.NaN
        videoPlayer?.pause()
        val snapSize = min(if (textureViewSize > 0) textureViewSize else dp(240f), dp(240f))
        pendingCancelBitmap = captureFrameBitmap(snapSize)
        releasePreviewPlayerInternal()
        if (frontFlashing || !previousWindowBrightness.isNaN()) {
            frontFlashing = false
            setScreenFlashEnabled(false)
        }
        roundVideoSession.cancel(byGesture)
    }

    override fun destroy(async: Boolean) {
        releasePreviewPlayerInternal()
        setRecordingUiClockActive(false)
        setHeavyOperationsStopped(false)
        if (frontFlashing || !previousWindowBrightness.isNaN()) {
            frontFlashing = false
            setScreenFlashEnabled(false)
        }
        // Detached send: if the host destroys the view while finalizing a Send, allow the
        // background merge/probe/sendMedia to finish instead of cancelling the user's message.
        if (!roundVideoSession.isFinishingSend) {
            roundVideoSession.onDestroy()
        }
    }

    override fun hideCamera(async: Boolean) {
        genieView.stop()
        dust = null
        pendingCancelBitmap = null
        decidedSize = 0
        decidedTop = 0
        roundVideoSession.onHideCamera()
        destroy(async)
        cameraContainer.translationX = 0f
        animationTranslationY = 0f
        updateTranslationY()
        MediaController.getInstance().resumeByRewind()
        removeTextureView()
        focusRingView.clear()
        cameraContainer.setImageReceiver(null)
    }

    override fun getButtonsLayout(): View = buttonsLayout

    override fun getMuteImageView(): View = muteImageView

    override fun getPaint(): Paint = progressView.paint

    override fun getTextureView(): TextureView? = textureView

    override fun getCameraContainer(): InstantViewCameraContainer = cameraContainer

    override fun setIsMessageTransition(messageTransition: Boolean) {
        cameraContainer.messageTransition = messageTransition
    }

    override fun resetCameraFile() {
        cameraFile = null
    }

    override fun onPanTranslationUpdate(translationY: Float) {
        panTranslationY = translationY
        updateTranslationY()
    }

    private inner class CameraContainer(context: Context) : InstantViewCameraContainer(context) {
        private var imageReceiver: ImageReceiver? = null
        private var imageProgress: Float = 0f
        var messageTransition: Boolean = false

        init {
            setWillNotDraw(false)
        }

        override fun setImageReceiver(imageReceiver: ImageReceiver?) {
            if (this.imageReceiver == null) imageProgress = 0f
            this.imageReceiver = imageReceiver
            invalidate()
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            val receiver = imageReceiver ?: return
            val tv = textureView ?: return
            if (imageProgress < 1f) {
                imageProgress = min(1f, imageProgress + 16f / 250f)
                invalidate()
            }
            canvas.save()
            canvas.translate(
                (progressView.left + previewContainer.left + tv.left).toFloat(),
                (progressView.top + previewContainer.top + tv.top).toFloat(),
            )
            if (tv.width > 0 && receiver.imageWidth != tv.width.toFloat() && receiver.imageWidth > 0f) {
                val scale = tv.width / receiver.imageWidth
                canvas.scale(scale, scale)
            }
            canvas.translate(-receiver.imageX, -receiver.imageY)
            val oldAlpha = receiver.alpha
            receiver.alpha = imageProgress
            receiver.draw(canvas)
            receiver.alpha = oldAlpha
            canvas.restore()
        }
    }

    companion object {
        private const val UI_FRAME_FALLBACK_DELAY_NS = 70_000_000L
        private const val UI_FRAME_MIN_INTERVAL_NS = 32_000_000L
        private const val TRIM_LOOP_CHECK_INTERVAL_MS = 33L
        private const val ISLAND = 44
        private const val ROW_GAP = 20
        private const val VM_ROW_GAP = 16
        private const val VERTICAL_BUTTON_GAP = 16
        private const val VIEW_ONCE_CLEARANCE = 20
        private const val CONTAINER_INSET = 32
        private const val CONTROLS_ROOM = 250

        /**
         * Computes `(translationX, translationY)` for the vertical camera-controls column
         * aligned horizontally with Telegram's right-side lock/view-once column ([localLockCx])
         * and stacked above the view-once button with [viewOnceClearancePx] visual clearance.
         */
        internal fun computeRightVerticalButtonsTranslation(
            localLockCx: Int,
            localLockCy: Int,
            buttonsHeightPx: Int,
            islandPx: Int,
            islandPadPx: Int,
            vmRowGapPx: Int,
            viewOnceClearancePx: Int,
            minY: Int,
        ): Pair<Float, Float> {
            val tx = (localLockCx - islandPx / 2f - islandPadPx).toFloat()
            val viewOnceTop = localLockCy - islandPx / 2f - vmRowGapPx - islandPx
            val rawY = viewOnceTop - viewOnceClearancePx + islandPadPx - buttonsHeightPx
            val ty = max(minY.toFloat(), rawY)
            return tx to ty
        }
        private const val VM_COLUMN_SHIFT = 12
    }
}
