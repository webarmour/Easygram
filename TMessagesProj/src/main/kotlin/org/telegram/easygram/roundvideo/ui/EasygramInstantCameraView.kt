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
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.InstantCameraViewBase
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RLottieDrawable
import org.telegram.ui.Components.RoundVideoProgressView
import org.telegram.ui.Components.VideoPlayer
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider
import org.telegram.ui.Components.voip.CellFlickerDrawable
import org.telegram.ui.Stories.recorder.FlashViews
import java.io.File
import java.util.Timer
import java.util.TimerTask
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

    private val flashViews: FlashViews
    private val cameraContainer: CameraContainer
    private val progressView: RoundVideoProgressView
    private val previewContainer: FrameLayout
    private val textureOverlayView: BackupImageView
    private val focusRingView: RoundVideoFocusRingView
    private val buttonsLayout: LinearLayout
    private val switchCameraButton: FlashViews.ImageViewInvertable
    private val flashButton: FlashViews.ImageViewInvertable
    private val muteImageView: ImageView

    private var textureView: TextureView? = null
    private var previewPlayerTextureView: TextureView? = null
    private var videoPlayer: VideoPlayer? = null
    private var progressTimer: Timer? = null
    private var visibilityAnimator: AnimatorSet? = null
    private var previewTransitionAnimator: AnimatorSet? = null
    private var finishZoomTransition: ValueAnimator? = null
    private var switchCameraDrawable: RLottieDrawable? = null
    private var flashOnDrawable: RLottieDrawable? = null
    private var flashOffDrawable: RLottieDrawable? = null
    private var lastBitmap: Bitmap? = null
    private var lastBitmapLoadRequested: Boolean = false

    private var cameraFile: File? = null
    private var videoEditedInfo: VideoEditedInfo? = null
    private var fileSize: Long = 0L
    private var isCancelled: Boolean = false
    private var isRecording: Boolean = false
    private var recordStartTime: Long = 0L
    private var recordedTime: Long = 0L
    private var recordPlusTime: Long = 0L

    private var textureViewSize: Int = 0
    private var panTranslationY: Float = 0f
    private var animationTranslationY: Float = 0f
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

    private val recordingUiFallback = Runnable {
        if (!isRecording || !roundVideoSession.isRecorderActive) return@Runnable
        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (lastPreviewUiFrameRealtimeNs == 0L ||
            nowNs - lastPreviewUiFrameRealtimeNs >= UI_FRAME_FALLBACK_DELAY_NS
        ) {
            updateRecordingUiFrame()
        }
    }

    private val roundVideoSession = RoundVideoSessionController(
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
                isCancelled = false
                isRecording = false
                if (!fromPaused) {
                    recordedTime = 0L
                    recordPlusTime = 0L
                    progressView.setProgress(0f)
                }
                progressView.paint.alpha = 255
                muteImageView.animate().cancel()
                muteImageView.alpha = 0f
                videoEditedInfo = null
                this@EasygramInstantCameraView.cameraFile = cameraFile

                showInitialPlaceholder()
                ensureSwitchDrawable()
                switchCameraButton.setImageDrawable(switchCameraDrawable)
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
                Gravity.CENTER,
                14f,
                14f,
                14f,
                14f,
            ),
        )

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

        addView(
            cameraContainer,
            LayoutParams(textureViewSize + dp(28f), textureViewSize + dp(28f), Gravity.CENTER),
        )

        addView(
            flashViews.foregroundView,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL),
        )

        buttonsLayout = LinearLayout(context).apply {
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            orientation = LinearLayout.HORIZONTAL
        }
        addView(
            buttonsLayout,
            LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 56f, Gravity.LEFT or Gravity.BOTTOM, 1f, 0f, 0f, 0f),
        )
        applyButtonsLayoutPosition()

        switchCameraButton = FlashViews.ImageViewInvertable(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = LocaleController.getString(R.string.AccDescrSwitchCamera)
            setOnClickListener { onSwitchCameraTapped() }
        }
        buttonsLayout.addView(switchCameraButton, LayoutHelper.createLinear(44, 44))

        flashButton = FlashViews.ImageViewInvertable(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setOnClickListener {
                flashing = !flashing
                customFlashUserToggled = true
                updateFlash()
            }
        }
        buttonsLayout.addView(flashButton, LayoutHelper.createLinear(44, 44))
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
        addView(muteImageView, LayoutHelper.createFrame(48, 48, Gravity.CENTER))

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
        val lp = buttonsLayout.layoutParams as? LayoutParams ?: return
        val targetWidth = if (rightVertical) dp(56f) else LayoutParams.WRAP_CONTENT
        val targetHeight = if (rightVertical) LayoutParams.WRAP_CONTENT else dp(56f)
        val targetGravity = (if (rightVertical) Gravity.RIGHT else Gravity.LEFT) or Gravity.BOTTOM
        val targetLeftMargin = if (rightVertical) 0 else dp(1f)
        val targetRightMargin = if (rightVertical) dp(1f) else 0
        val targetBottomMargin = if (rightVertical) dp(124f) else 0
        if (lp.width != targetWidth || lp.height != targetHeight || lp.gravity != targetGravity ||
            lp.leftMargin != targetLeftMargin || lp.rightMargin != targetRightMargin ||
            lp.bottomMargin != targetBottomMargin
        ) {
            lp.width = targetWidth
            lp.height = targetHeight
            lp.gravity = targetGravity
            lp.leftMargin = targetLeftMargin
            lp.rightMargin = targetRightMargin
            lp.bottomMargin = targetBottomMargin
            buttonsLayout.layoutParams = lp
        }
    }

    private fun onSwitchCameraTapped() {
        if (!roundVideoSession.onSwitchCameraClicked()) return
        ensureSwitchDrawable()
        switchCameraDrawable?.let {
            it.setCurrentFrame(0)
            it.start()
        }
    }

    private fun ensureSwitchDrawable() {
        if (switchCameraDrawable == null) {
            switchCameraDrawable = RLottieDrawable(
                R.raw.roundcamera_flip,
                buttonIconSize,
                buttonIconSize,
            ).apply {
                setCurrentFrame(0)
                setCallback(switchCameraButton)
            }
        }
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
            if (flashing) {
                if (flashOnDrawable == null) {
                    flashOnDrawable = RLottieDrawable(
                        R.raw.roundcamera_flash_on,
                        buttonIconSize,
                        buttonIconSize,
                    ).apply { setCallback(flashButton) }
                }
                flashButton.setImageDrawable(flashOnDrawable)
                flashOnDrawable?.let {
                    if (wasFlashing == null) {
                        it.setCurrentFrame(it.framesCount - 1)
                    } else {
                        it.setCurrentFrame(0)
                        it.start()
                    }
                }
            } else {
                if (flashOffDrawable == null) {
                    flashOffDrawable = RLottieDrawable(
                        R.raw.roundcamera_flash_off,
                        buttonIconSize,
                        buttonIconSize,
                    ).apply { setCallback(flashButton) }
                }
                flashButton.setImageDrawable(flashOffDrawable)
                flashOffDrawable?.let {
                    if (wasFlashing == null) {
                        it.setCurrentFrame(it.framesCount - 1)
                    } else {
                        it.setCurrentFrame(0)
                        it.start()
                    }
                }
            }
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

        previewTransitionAnimator?.cancel()
        previewTransitionAnimator = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(buttonsLayout, ALPHA, 0f),
                ObjectAnimator.ofInt(progressView.paint, AnimationProperties.PAINT_ALPHA, 0),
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
        previewTransitionAnimator?.cancel()
        muteImageView.animate().cancel()
        previewTransitionAnimator = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(buttonsLayout, ALPHA, 1f),
                ObjectAnimator.ofInt(progressView.paint, AnimationProperties.PAINT_ALPHA, 255),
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

    private fun startProgressTimer() {
        stopProgressTimer()
        val timer = Timer()
        progressTimer = timer
        timer.schedule(object : TimerTask() {
            override fun run() {
                AndroidUtilities.runOnUIThread {
                    val player = videoPlayer ?: return@runOnUIThread
                    val info = videoEditedInfo ?: return@runOnUIThread
                    if (info.endTime > 0 && player.currentPosition >= info.endTime) {
                        player.seekTo(if (info.startTime > 0) info.startTime else 0L)
                    }
                }
            }
        }, 0L, 17L)
    }

    private fun stopProgressTimer() {
        progressTimer?.cancel()
        progressTimer = null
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
        val drawable = factory.create(buttonsLayout, colorProvider)
        drawable.setPadding(dp(6f))
        drawable.setRadius(dp(21f).toFloat())
        buttonsLayout.background = drawable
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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val newSize = if (MeasureSpec.getSize(heightMeasureSpec) - paddingBottom >
            MeasureSpec.getSize(widthMeasureSpec) * 1.3f
        ) {
            AndroidUtilities.roundPlayingMessageSize
        } else {
            AndroidUtilities.roundMessageSize
        }
        if (textureViewSize != newSize) {
            textureViewSize = newSize
            val lp = cameraContainer.layoutParams
            lp.width = newSize + dp(28f)
            lp.height = newSize + dp(28f)
            (muteImageView.layoutParams as LayoutParams).topMargin = newSize / 2 - dp(24f)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val wSpec = MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY)
        val hSpec = MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY)
        flashViews.backgroundView.measure(wSpec, hSpec)
        flashViews.foregroundView.measure(wSpec, hSpec)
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
        if (roundVideoSession.shouldInterceptTouch(ev, isRecording, cameraContainer)) {
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }
        return super.onInterceptTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!roundVideoSession.isRecorderActive) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!roundVideoSession.shouldInterceptTouch(event, isRecording, cameraContainer)) {
                    return false
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                roundVideoSession.onTouchDown(event, cameraContainer)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!isRecording) return false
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
                    }
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    roundVideoSession.onTouchUp(event, cameraContainer)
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
        visibilityAnimator?.cancel()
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
        if (!open) {
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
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
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (visibilityAnimator === animation) {
                        visibilityAnimator = null
                    }
                }
            })
        }
        anim.start()
        dispatchAnimationState(open, fromPaused)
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
                startProgressTimer()
                player.play()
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
    }
}
