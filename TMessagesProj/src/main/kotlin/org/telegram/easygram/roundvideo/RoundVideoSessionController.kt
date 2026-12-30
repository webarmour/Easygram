/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Log
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.widget.Toast
import org.telegram.easygram.telemetry.RoundVideoSessionMetrics
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AutoDeleteMediaTask
import org.telegram.messenger.BuildVars
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.VideoEditedInfo
import org.telegram.ui.Components.CubicBezierInterpolator
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Coordinates Easygram's custom round-video recording session (`video-message-recorder.aar`)
 * for [org.telegram.ui.Components.InstantCameraView], keeping upstream `InstantCameraView.java`
 * reduced to thin delegation hooks while preserving hot-path performance 1-to-1.
 */
class RoundVideoSessionController(
    private val host: Host,
) {
    interface Host {
        val context: Context
        val currentAccount: Int
        val recordingGuid: Int
        val parentActivity: Activity?
        val hasTextureView: Boolean
        var cameraFile: File?
        var videoEditedInfo: VideoEditedInfo?
        var fileSize: Long
        var isCancelled: Boolean
        var isRecording: Boolean
        var recordStartTime: Long
        var recordedTime: Long
        var recordPlusTime: Long

        fun prepareUiForCustomCamera(fromPaused: Boolean, cameraFile: File): TextureView
        fun onCustomCameraReady()
        fun onCustomPreviewFrame() {}
        fun onCustomRecordingClockChanged(active: Boolean) {}
        fun onCustomHeavyOperationsChanged(stopped: Boolean) {}
        fun onCustomCameraFlashState(isFront: Boolean, flashAvailable: Boolean, torchActive: Boolean) {}
        fun onTapToFocusVisual(normalizedX: Float, normalizedY: Float) {}
        fun onClearTapToFocusVisual() {}
        fun onCustomPreviewReady(file: File) {}
        fun releasePreviewPlayer()
        fun cancelZoomTransition()
        fun cancelZoomAndResetPinchState()
        fun setFinishZoomTransition(animator: ValueAnimator)
        fun clearFinishZoomTransitionIfMatches(animator: Animator)
        fun invalidateView()
        fun startCameraAnimation(open: Boolean, fromPaused: Boolean)
        fun sendMedia(
            entry: MediaController.PhotoEntry,
            info: VideoEditedInfo,
            notify: Boolean,
            scheduleDate: Int,
            scheduleRepeatPeriod: Int,
            stars: Long,
        )
    }

    private var recorder: VideoMessageRecorderAdapter? = null
    private var sessionMetrics: RoundVideoSessionMetrics? = null
    private var sessionEverRecorded: Boolean = false
    private var sessionHadPause: Boolean = false
    private var pinchStartZoomRatio: Float = 1f
    private var recordedFile: File? = null
    private var finishing: Boolean = false
    private var resuming: Boolean = false
    private var stopNotificationSent: Boolean = false
    private var stopState: Int = 0
    private var notify: Boolean = false
    private var scheduleDate: Int = 0
    private var scheduleRepeatPeriod: Int = 0
    private var ttl: Int = 0
    private var effectId: Long = 0L
    private var stars: Long = 0L
    private var maxDurationMs: Long = DEFAULT_MAX_DURATION_MS
    private var activeFlashAvailable: Boolean = false
    private var activeTapToFocusAvailable: Boolean = false
    private var tapCandidate: Boolean = false
    private var tapDownX: Float = 0f
    private var tapDownY: Float = 0f
    private val touchSlopPx: Int = ViewConfiguration.get(host.context).scaledTouchSlop

    private val maxDurationStop = Runnable {
        if (recorder != null && host.isRecording && !finishing) {
            send(2, true, 0, 0, 0, 0L, 0L)
        }
    }

    val isRecorderActive: Boolean
        get() = recorder != null

    val hasActiveSession: Boolean
        get() = recorder != null || recordedFile != null || finishing

    val isFinishingSend: Boolean
        get() = finishing && stopState != 0 && stopState != 3

    val isActiveFlashAvailable: Boolean
        get() = recorder != null && activeFlashAvailable

    fun setTorchEnabled(enabled: Boolean): Boolean {
        val activeRecorder = recorder ?: return false
        if (!activeFlashAvailable) return false
        activeRecorder.setTorchEnabled(enabled)
        return true
    }

    /** Hot-path helper for `InstantCameraView.onDraw` — zero allocations. */
    fun progressDenominatorMs(): Float {
        return if (recorder != null) maxDurationMs.toFloat() else DEFAULT_MAX_DURATION_MS.toFloat()
    }

    /**
     * TextureView can become the touch target and prevent the parent from receiving
     * `POINTER_DOWN`/`MOVE`. Own the full gesture from `ACTION_DOWN` when recording with the
     * custom camera, but only inside the circular preview.
     */
    fun shouldInterceptTouch(ev: MotionEvent, recording: Boolean, cameraContainer: View): Boolean {
        if (recorder == null || !recording || ev.actionMasked != MotionEvent.ACTION_DOWN) {
            return false
        }
        return shouldInterceptTouchCoords(
            x = ev.x,
            y = ev.y,
            containerX = cameraContainer.x,
            containerY = cameraContainer.y,
            containerWidth = cameraContainer.width,
            containerHeight = cameraContainer.height,
        )
    }

    fun onSwitchCameraClicked(): Boolean {
        val activeRecorder = recorder ?: return false
        host.cancelZoomAndResetPinchState()
        host.onClearTapToFocusVisual()
        activeRecorder.switchCamera()
        return true
    }

    fun switchCameraIfActive(): Boolean {
        val activeRecorder = recorder ?: return false
        host.onClearTapToFocusVisual()
        activeRecorder.switchCamera()
        return true
    }

    fun onTogglePause(): Boolean {
        val activeRecorder = recorder ?: return false
        if (finishing) return true
        if (host.isRecording) {
            send(3, true, 0, 0, 0, 0L, 0L)
        } else if (recordedFile != null) {
            val remainingBudget = computeRemainingFileSizeBudget(recordedFile?.length() ?: 0L)
            if (remainingBudget < MIN_RESUME_BUDGET_BYTES) {
                Toast.makeText(
                    host.context,
                    LocaleController.getString(R.string.RVFileSizeLimitReached),
                    Toast.LENGTH_SHORT,
                ).show()
                return true
            }
            resuming = true
            stopNotificationSent = false
            host.releasePreviewPlayer()
            host.onCustomHeavyOperationsChanged(true)
            MediaController.getInstance().requestRecordAudioFocus(true)
            activeRecorder.setNextMaxFileSizeBytes(remainingBudget)
            activeRecorder.resumeRecording()
        }
        return true
    }

    fun onTouchDown() {
        if (recorder != null) {
            // Any touch down interrupts an in-progress release animation.
            host.cancelZoomTransition()
        }
    }

    fun onTouchDown(ev: MotionEvent, cameraContainer: View) {
        onTouchDown()
        if (recorder == null) {
            tapCandidate = false
            return
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            tapCandidate = shouldInterceptTouchCoords(
                x = ev.x,
                y = ev.y,
                containerX = cameraContainer.x,
                containerY = cameraContainer.y,
                containerWidth = cameraContainer.width,
                containerHeight = cameraContainer.height,
            )
            tapDownX = ev.x
            tapDownY = ev.y
        } else {
            // Multi-touch (e.g. pinch-to-zoom) cancels single-tap focus.
            tapCandidate = false
        }
    }

    fun onTouchMove(ev: MotionEvent) {
        if (!tapCandidate) return
        if (ev.pointerCount > 1 ||
            hypot((ev.x - tapDownX).toDouble(), (ev.y - tapDownY).toDouble()) > touchSlopPx
        ) {
            tapCandidate = false
        }
    }

    fun onTouchUp(ev: MotionEvent, cameraContainer: View): Boolean {
        val wasTap = tapCandidate
        tapCandidate = false
        if (!wasTap || ev.actionMasked != MotionEvent.ACTION_UP) return false
        val activeRecorder = recorder ?: return false
        if (!host.isRecording || !activeTapToFocusAvailable ||
            !RoundVideoPreferences.isTapToFocusEnabled(host.context)
        ) {
            return false
        }
        val width = cameraContainer.width.toFloat()
        val height = cameraContainer.height.toFloat()
        if (width <= 0f || height <= 0f) return false
        val nx = ((ev.x - cameraContainer.x) / width).coerceIn(0f, 1f)
        val ny = ((ev.y - cameraContainer.y) / height).coerceIn(0f, 1f)
        val distSq = (nx - 0.5f) * (nx - 0.5f) + (ny - 0.5f) * (ny - 0.5f)
        if (distSq > 0.25f) return false
        activeRecorder.focusAt(nx, ny)
        host.onTapToFocusVisual(nx, ny)
        return true
    }

    /**
     * Captures the starting zoom ratio on 2-finger pinch start.
     * @return `true` if the pinch should be ignored because fingers are closer than [minPinchDistancePx].
     */
    fun onPinchStart(pinchStartDistance: Float, minPinchDistancePx: Float): Boolean {
        val activeRecorder = recorder ?: return false
        if (pinchStartDistance < minPinchDistancePx) {
            return true
        }
        pinchStartZoomRatio = activeRecorder.zoomRatio
        return false
    }

    val currentZoomRatio: Float
        get() = recorder?.zoomRatio ?: 1f

    val maxZoomRatio: Float
        get() = recorder?.maxZoom ?: 1f

    fun setZoomRatio(ratio: Float) {
        val activeRecorder = recorder ?: return
        host.cancelZoomTransition()
        activeRecorder.zoom(ratio)
    }

    /** Hot-path pinch-to-zoom handler — zero allocations. */
    fun applyPinchZoom(pinchScale: Float): Boolean {
        val activeRecorder = recorder ?: return false
        activeRecorder.zoom(pinchStartZoomRatio * pinchScale)
        return true
    }

    fun startZoomReleaseAnimation(): Boolean {
        val activeRecorder = recorder ?: return false
        val currentZoom = activeRecorder.zoomRatio
        val targetZoom = pinchStartZoomRatio
        val duration = computeZoomReleaseDurationMs(currentZoom, targetZoom) ?: return true

        val transition = ValueAnimator.ofFloat(currentZoom, targetZoom)
        host.setFinishZoomTransition(transition)
        transition.addUpdateListener { animation ->
            if (recorder === activeRecorder) {
                activeRecorder.zoom(animation.animatedValue as Float)
            }
        }
        transition.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                host.clearFinishZoomTransitionIfMatches(animation)
            }
        })
        transition.duration = duration
        transition.interpolator = CubicBezierInterpolator.EASE_OUT
        transition.start()
        return true
    }

    fun onDetachedFromWindow() {
        AndroidUtilities.cancelRunOnUIThread(maxDurationStop)
        host.onCustomRecordingClockChanged(false)
        host.onCustomHeavyOperationsChanged(false)
        val activeRecorder = recorder
        if (activeRecorder != null && !finishing) {
            activeRecorder.cancel()
            activeRecorder.close()
            recorder = null
        }
        if (!finishing) {
            finishSessionCancelled()
        }
    }

    fun onDestroy() {
        AndroidUtilities.cancelRunOnUIThread(maxDurationStop)
        host.onCustomRecordingClockChanged(false)
        host.onCustomHeavyOperationsChanged(false)
        val activeRecorder = recorder
        if (activeRecorder != null && !finishing) {
            activeRecorder.close()
            recorder = null
        }
        if (!finishing) {
            finishSessionCancelled()
        }
    }

    fun onHideCamera() {
        host.cancelZoomAndResetPinchState()
        host.onCustomRecordingClockChanged(false)
        host.onCustomHeavyOperationsChanged(false)
        val activeRecorder = recorder
        if (activeRecorder != null && !finishing) {
            activeRecorder.close()
            recorder = null
        }
        if (!finishing) {
            finishSessionCancelled()
        }
    }

    fun showCamera(fromPaused: Boolean) {
        if (BuildVars.LOGS_ENABLED) {
            Log.i(
                DIAG_TAG,
                "InstantCameraView.showAarCamera(fromPaused=$fromPaused)" +
                    " aarRecorder=${recorder != null} aarFinishing=$finishing textureView=${host.hasTextureView}",
            )
        }
        if (recorder != null || finishing || host.hasTextureView) return
        host.cancelZoomAndResetPinchState()
        host.onCustomHeavyOperationsChanged(true)
        pinchStartZoomRatio = 1f
        recordedFile = null
        resuming = false
        stopNotificationSent = false
        stopState = 0
        sessionEverRecorded = false
        sessionHadPause = false
        activeFlashAvailable = false
        activeTapToFocusAvailable = false
        tapCandidate = false
        val metrics = RoundVideoSessionMetrics()
        sessionMetrics = metrics

        val outputFile = File(
            FileLoader.getDirectory(FileLoader.MEDIA_DIR_DOCUMENT),
            "${System.currentTimeMillis()}_${SharedConfig.getLastLocalId()}.mp4",
        )
        SharedConfig.saveConfig()
        AutoDeleteMediaTask.lockFile(outputFile)

        val textureView = host.prepareUiForCustomCamera(fromPaused, outputFile)
        MediaController.getInstance().requestRecordAudioFocus(true)

        val adapter = VideoMessageRecorderAdapter(
            host.context,
            textureView,
            object : VideoMessageRecorderAdapter.Listener {
                override fun onCameraReady() {
                    if (BuildVars.LOGS_ENABLED) {
                        Log.i(DIAG_TAG, "InstantCameraView.onCameraReady() textureView=${host.hasTextureView}")
                    }
                    if (host.hasTextureView) {
                        host.onCustomCameraReady()
                    }
                }

                override fun onPreviewFrameRendered() {
                    if (host.isRecording && !finishing && !host.isCancelled) {
                        host.onCustomPreviewFrame()
                    }
                }

                override fun onRecordingStarted() {
                    if (BuildVars.LOGS_ENABLED) {
                        Log.i(
                            DIAG_TAG,
                            "InstantCameraView.onRecordingStarted() aarFinishing=$finishing cancelled=${host.isCancelled}",
                        )
                    }
                    if (finishing || host.isCancelled) return
                    sessionEverRecorded = true
                    host.onCustomHeavyOperationsChanged(true)
                    host.recordStartTime = System.currentTimeMillis()
                    host.isRecording = true
                    maxDurationMs = 1_000L * RoundVideoPreferences.maxRecordingDurationSeconds(host.context)
                    // Finalization takes time; leave a 500ms safety margin, as before.
                    AndroidUtilities.runOnUIThread(
                        maxDurationStop,
                        computeMaxDurationDelayMs(maxDurationMs, host.recordPlusTime),
                    )
                    host.onCustomRecordingClockChanged(true)
                    host.onCustomPreviewFrame()
                    AndroidUtilities.lockOrientation(host.parentActivity)
                    if (resuming) {
                        resuming = false
                        NotificationCenter.getInstance(host.currentAccount).postNotificationName(
                            NotificationCenter.recordResumed,
                        )
                    } else {
                        NotificationCenter.getInstance(host.currentAccount).postNotificationName(
                            NotificationCenter.recordStarted,
                            host.recordingGuid,
                            false,
                        )
                    }
                }

                override fun onRecordingPaused(videoFile: File, durationMs: Long) {
                    Log.i(DIAG_TAG, "InstantCameraView.onRecordingPaused() durationMs=$durationMs")
                    sessionHadPause = true
                    finishRecording(videoFile, host.recordPlusTime)
                }

                override fun onVideoNoteReady(videoFile: File, durationMs: Long) {
                    Log.i(DIAG_TAG, "InstantCameraView.onVideoNoteReady() durationMs=$durationMs")
                    recorder = null // Underlying library has already been closed by adapter.
                    finishRecording(videoFile, host.recordPlusTime + durationMs)
                }

                override fun onMaxFileSizeReached() {
                    Log.w(AAR_TAG, "Reached Telegram round-video file size budget; auto-stopping")
                    if (recorder != null && host.isRecording && !finishing) {
                        send(2, true, 0, 0, 0, 0L, 0L)
                    }
                }

                override fun onCameraStateChanged(
                    isFront: Boolean,
                    flashAvailable: Boolean,
                    torchActive: Boolean,
                    tapToFocusAvailable: Boolean,
                ) {
                    activeFlashAvailable = flashAvailable
                    activeTapToFocusAvailable = tapToFocusAvailable
                    host.onCustomCameraFlashState(isFront, flashAvailable, torchActive)
                }

                override fun onCancelled() {
                    if (BuildVars.LOGS_ENABLED) {
                        Log.i(DIAG_TAG, "InstantCameraView.onCancelled()")
                    }
                    host.onCustomRecordingClockChanged(false)
                    host.onCustomHeavyOperationsChanged(false)
                    recorder = null
                    finishing = false
                    finishSessionCancelled()
                }

                override fun onError(exception: Exception) {
                    Log.e(DIAG_TAG, "InstantCameraView.onError()", exception)
                    FileLog.e(exception)
                    host.onCustomRecordingClockChanged(false)
                    host.onCustomHeavyOperationsChanged(false)
                    sessionMetrics?.onFailure(
                        RoundVideoSessionMetrics.Outcome.ERROR_RUNTIME,
                        exception.javaClass.simpleName,
                        exception,
                    )
                    sessionMetrics = null
                    AndroidUtilities.cancelRunOnUIThread(maxDurationStop)
                    finishing = false
                    recorder?.let {
                        it.close()
                        recorder = null
                    }
                    NotificationCenter.getInstance(host.currentAccount).postNotificationName(
                        NotificationCenter.recordStopped,
                        host.recordingGuid,
                        6,
                    )
                    MediaController.getInstance().requestRecordAudioFocus(false)
                    host.startCameraAnimation(false, false)
                }
            },
            metrics,
            host.parentActivity,
        )
        recorder = adapter
        // Record live 60 fps MediaMuxer packets into internal non-FUSE cacheDir (adapter default)
        // so background MediaProvider scans (e.g. right after closing the OEM stock camera) never
        // stall writeSampleData() and backpressure GL swapBuffers. Final move/copy to MEDIA_DIR_DOCUMENT
        // runs off the UI thread in finishRecording().
        adapter.setNextMaxFileSizeBytes(SAFE_ROUND_VIDEO_MAX_BYTES)
        adapter.startSession()
    }

    fun send(
        state: Int,
        notify: Boolean,
        scheduleDate: Int,
        scheduleRepeatPeriod: Int,
        ttl: Int,
        effectId: Long,
        stars: Long,
    ) {
        if (finishing) return
        AndroidUtilities.cancelRunOnUIThread(maxDurationStop)
        this.stopState = state
        this.notify = notify
        this.scheduleDate = scheduleDate
        this.scheduleRepeatPeriod = scheduleRepeatPeriod
        this.ttl = ttl
        this.effectId = effectId
        this.stars = stars

        // A paused clip is already finalized and can be sent directly.
        if (recordedFile != null && !host.isRecording && (state == 1 || state == 4)) {
            sendCompletedVideo()
            return
        }
        val activeRecorder = recorder ?: return
        if (!host.isRecording || host.recordStartTime == 0L) {
            cancel(false)
            return
        }
        host.isRecording = false
        host.onCustomRecordingClockChanged(false)
        val totalRecordedTime = System.currentTimeMillis() - host.recordStartTime + host.recordPlusTime
        host.recordedTime = totalRecordedTime
        finishing = true
        if (state == 3) {
            host.recordPlusTime = totalRecordedTime
        }
        if (!stopNotificationSent) {
            stopNotificationSent = true
            NotificationCenter.getInstance(host.currentAccount).postNotificationName(
                NotificationCenter.recordStopped,
                host.recordingGuid,
                computeRecordStoppedReason(totalRecordedTime, state),
            )
        }
        if (totalRecordedTime < MIN_RECORDING_DURATION_MS) {
            sessionMetrics?.onSessionFinished(
                outcome = RoundVideoSessionMetrics.Outcome.TOO_SHORT,
                finalDurationMs = totalRecordedTime,
            )
            sessionMetrics = null
            activeRecorder.cancel()
            finishing = false
            host.onCustomHeavyOperationsChanged(false)
            NotificationCenter.getInstance(host.currentAccount).postNotificationName(
                NotificationCenter.audioRecordTooShort,
                host.recordingGuid,
                true,
                totalRecordedTime.toInt(),
            )
            host.startCameraAnimation(false, false)
            MediaController.getInstance().requestRecordAudioFocus(false)
        } else if (state == 3) {
            activeRecorder.pauseRecording()
        } else {
            activeRecorder.finishAndSend() // Finished file arrives asynchronously.
        }
    }

    fun cancel(byGesture: Boolean) {
        AndroidUtilities.cancelRunOnUIThread(maxDurationStop)
        host.isCancelled = true
        host.isRecording = false
        host.onCustomRecordingClockChanged(false)
        host.onCustomHeavyOperationsChanged(false)
        resuming = false
        stopState = 0
        finishSessionCancelled()
        recorder?.cancel()
        recordedFile?.let {
            it.delete()
            recordedFile = null
        }
        host.cameraFile?.let {
            it.delete()
            AutoDeleteMediaTask.unlockFile(it)
        }
        if (!stopNotificationSent) {
            stopNotificationSent = true
            NotificationCenter.getInstance(host.currentAccount).postNotificationName(
                NotificationCenter.recordStopped,
                host.recordingGuid,
                if (byGesture) 0 else 6,
            )
        }
        MediaController.getInstance().requestRecordAudioFocus(false)
        host.startCameraAnimation(false, false)
    }

    private fun finishRecording(original: File?, durationMs: Long) {
        val metrics = sessionMetrics
        if (host.isCancelled || stopState == 0) {
            original?.delete()
            finishing = false
            cancel(false)
            return
        }
        if (original == null || !original.isFile || original.length() == 0L) {
            original?.delete()
            finishing = false
            metrics?.onFailure(
                RoundVideoSessionMetrics.Outcome.ERROR_EMPTY_FILE,
                "recorder_returned_empty_or_missing_mp4",
            )
            sessionMetrics = null
            cancel(false)
            return
        }
        val output = host.cameraFile
        val cacheDir = host.context.cacheDir
        val append = recordedFile != null && recordedFile!!.isFile
        // Join recorded segments and probe video metadata off the UI thread, then update Telegram's preview.
        Thread({
            var failure: Exception? = null
            var mergeFailed = false
            var merged: File? = null
            var probedInfo: VideoEditedInfo? = null
            try {
                if (output == null) {
                    throw IOException("Missing output camera file")
                }
                output.parentFile?.let { parent ->
                    if (!parent.exists()) parent.mkdirs()
                }
                var mergeResult: VideoMessageSegmentMerger.MergeResult? = null
                if (append) {
                    metrics?.onMergeStarted()
                    try {
                        // Write merged output in the same directory as `output` so renameTo() is
                        // an atomic zero-copy move instead of copying 9-11 MB a second time.
                        val mergeDir = output.parentFile?.takeIf { it.isDirectory } ?: cacheDir
                        merged = File.createTempFile("round_video_merge_", ".mp4", mergeDir)
                        mergeResult = VideoMessageSegmentMerger.merge(output, original, merged)
                        val moved = runCatching {
                            if (output.exists()) output.delete()
                            merged.renameTo(output)
                        }.getOrDefault(false)
                        if (!moved && !AndroidUtilities.copyFile(merged, output)) {
                            throw IOException("Could not save merged video message")
                        }
                        original.delete()
                        metrics?.onMergeFinished(success = true)
                    } catch (e: Exception) {
                        mergeFailed = true
                        metrics?.onMergeFinished(success = false, error = e)
                        throw e
                    }
                } else if (original != output) {
                    val moved = runCatching {
                        if (output.exists()) output.delete()
                        original.renameTo(output)
                    }.getOrDefault(false)
                    if (!moved) {
                        if (!AndroidUtilities.copyFile(original, output)) {
                            throw IOException("Could not save video message")
                        }
                        original.delete()
                    }
                }
                if (output.isFile && output.length() > 0L) {
                    probedInfo = if (mergeResult != null && mergeResult.width > 0 && mergeResult.height > 0) {
                        buildVideoEditedInfo(
                            path = output.absolutePath,
                            fileLength = output.length(),
                            width = mergeResult.width,
                            height = mergeResult.height,
                            durationMs = mergeResult.durationMs,
                            frameRate = DEFAULT_FRAME_RATE,
                        )
                    } else {
                        createVideoInfo(output, durationMs)
                    }
                }
            } catch (e: Exception) {
                failure = e
            } finally {
                merged?.delete()
            }
            val copyFailure = failure
            val builtInfo = probedInfo
            AndroidUtilities.runOnUIThread {
                finishing = false
                if (host.isCancelled || stopState == 0) {
                    host.onCustomHeavyOperationsChanged(false)
                    original.delete()
                    output?.delete()
                    finishSessionCancelled()
                    return@runOnUIThread
                }
                if (copyFailure != null || output == null || !output.isFile || output.length() == 0L || builtInfo == null) {
                    if (copyFailure != null) FileLog.e(copyFailure)
                    if (!mergeFailed) {
                        metrics?.onFailure(
                            if (copyFailure != null) {
                                RoundVideoSessionMetrics.Outcome.ERROR_RUNTIME
                            } else {
                                RoundVideoSessionMetrics.Outcome.ERROR_EMPTY_FILE
                            },
                            copyFailure?.javaClass?.simpleName ?: "finalized_output_empty",
                            copyFailure,
                        )
                    }
                    sessionMetrics = null
                    original.delete()
                    cancel(false)
                    return@runOnUIThread
                }
                recordedFile = output
                host.recordedTime = durationMs
                host.fileSize = output.length()
                host.videoEditedInfo = builtInfo
                Log.i(
                    AAR_TAG,
                    "finalized mp4=${output.name} bytes=${output.length()}" +
                        " size=${builtInfo.resultWidth}x${builtInfo.resultHeight} round=${builtInfo.roundVideo}",
                )
                if (exceedsTelegramRoundVideoLimit(builtInfo.resultWidth, builtInfo.resultHeight)) {
                    Log.e(AAR_TAG, "Video note exceeds Telegram's 1280px round-video limit")
                    host.onCustomHeavyOperationsChanged(false)
                    metrics?.onFailure(
                        RoundVideoSessionMetrics.Outcome.ERROR_LIMIT_1280,
                        "${builtInfo.resultWidth}x${builtInfo.resultHeight}",
                    )
                    sessionMetrics = null
                    recordedFile = null
                    host.videoEditedInfo = null
                    output.delete()
                    AutoDeleteMediaTask.unlockFile(output)
                    Toast.makeText(
                        host.context,
                        "Кружок больше 1280 пикселей. Уменьшите разрешение в настройках CustomRecorder.",
                        Toast.LENGTH_LONG,
                    ).show()
                    MediaController.getInstance().requestRecordAudioFocus(false)
                    host.startCameraAnimation(false, false)
                    return@runOnUIThread
                }
                if (stopState == 3) {
                    host.onCustomHeavyOperationsChanged(false)
                    host.onCustomPreviewReady(output)
                    // Telegram UI switches from recording to the ready-to-send preview state.
                    NotificationCenter.getInstance(host.currentAccount).postNotificationName(
                        NotificationCenter.audioDidSent,
                        host.recordingGuid,
                        builtInfo,
                        output.absolutePath,
                        ArrayList<Any>(),
                    )
                } else {
                    sendCompletedVideo()
                }
                MediaController.getInstance().requestRecordAudioFocus(false)
            }
        }, "TelegramAarVideoCopy").start()
    }

    private fun createVideoInfo(mp4: File, durationMs: Long): VideoEditedInfo {
        var width = 0
        var height = 0
        var actualDuration = durationMs

        // Fast in-process probe via MediaExtractor avoids mediaserver IPC (30-80 ms).
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(mp4.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("video/")) {
                    val rawW = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else 0
                    val rawH = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else 0
                    val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
                    val swap = rotation % 180 != 0
                    width = if (swap) rawH else rawW
                    height = if (swap) rawW else rawH
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        val extractedMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                        if (extractedMs > 0L) actualDuration = extractedMs
                    }
                    break
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }

        if (width <= 0 || height <= 0) {
            width = DEFAULT_VIDEO_SIZE_PX
            height = DEFAULT_VIDEO_SIZE_PX
            val metadata = MediaMetadataRetriever()
            try {
                metadata.setDataSource(mp4.absolutePath)
                val w = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val h = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val d = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                if (w != null) width = w.toInt()
                if (h != null) height = h.toInt()
                if (d != null) actualDuration = d.toLong()
            } catch (e: Exception) {
                FileLog.e(e)
            } finally {
                try {
                    metadata.release()
                } catch (e: IOException) {
                    FileLog.e(e)
                }
            }
        }
        return buildVideoEditedInfo(
            path = mp4.absolutePath,
            fileLength = mp4.length(),
            width = width,
            height = height,
            durationMs = actualDuration,
            frameRate = DEFAULT_FRAME_RATE,
        )
    }

    private fun sendCompletedVideo() {
        host.onCustomRecordingClockChanged(false)
        host.onCustomHeavyOperationsChanged(false)
        val ready = recordedFile
        val info = host.videoEditedInfo
        if (ready == null || !ready.exists() || info == null) return
        val outcome = if (sessionHadPause) {
            RoundVideoSessionMetrics.Outcome.PAUSED_SENT
        } else {
            RoundVideoSessionMetrics.Outcome.SENT
        }
        sessionMetrics?.onSessionFinished(
            outcome = outcome,
            finalFileBytes = ready.length(),
            finalDurationMs = info.estimatedDuration,
            outputWidth = info.resultWidth,
            outputHeight = info.resultHeight,
        )
        sessionMetrics = null
        recorder?.let {
            it.close()
            recorder = null
        }
        recordedFile = null
        val entry = MediaController.PhotoEntry(
            0, 0, 0L, ready.absolutePath, 0, true, 0, 0, 0L,
        )
        entry.ttl = ttl
        entry.effectId = effectId
        // Telegram's send pipeline uses VideoEditedInfo.roundVideo to set
        // TL_documentAttributeVideo.round_message. A square MP4 alone isn't enough.
        info.roundVideo = true
        Log.i(
            AAR_TAG,
            "delegate.sendMedia: round=${info.roundVideo} w=${info.resultWidth}" +
                " h=${info.resultHeight} file=${ready.name}",
        )
        host.sendMedia(entry, info, notify, scheduleDate, scheduleRepeatPeriod, stars)
        host.videoEditedInfo = null
        if (scheduleDate != 0) {
            host.startCameraAnimation(false, false)
        }
    }

    private fun finishSessionCancelled() {
        val metrics = sessionMetrics ?: return
        sessionMetrics = null
        metrics.onSessionFinished(
            outcome = if (sessionEverRecorded) {
                RoundVideoSessionMetrics.Outcome.CANCELLED_RECORDING
            } else {
                RoundVideoSessionMetrics.Outcome.CANCELLED_EARLY
            },
        )
    }

    companion object {
        private const val DIAG_TAG = "RoundVideoDiag"
        private const val AAR_TAG = "RoundVideoAAR"
        private const val DEFAULT_MAX_DURATION_MS = 60_000L
        private const val FINALIZATION_SAFETY_MARGIN_MS = 500L
        private const val MIN_RECORDING_DURATION_MS = 800L
        private const val MAX_TELEGRAM_ROUND_VIDEO_PX = 1280
        private const val DEFAULT_VIDEO_SIZE_PX = 360
        private const val DEFAULT_FRAME_RATE = 30
        // Telegram's server round_video_encoding.max_size is 12 MiB (12,582,912 bytes); files
        // above that are stripped of round_message and returned as regular square videos.
        // Cap recording safely below both 12 MiB and 12 MB decimal.
        internal const val TELEGRAM_ROUND_VIDEO_MAX_BYTES = 12L * 1024L * 1024L
        internal const val SAFE_ROUND_VIDEO_MAX_BYTES = 11_600_000L
        internal const val MERGE_OVERHEAD_RESERVE_BYTES = 256L * 1024L
        internal const val MIN_RESUME_BUDGET_BYTES = 512L * 1024L

        internal fun computeRemainingFileSizeBudget(existingFileBytes: Long): Long {
            if (existingFileBytes <= 0L) return SAFE_ROUND_VIDEO_MAX_BYTES
            return maxOf(0L, SAFE_ROUND_VIDEO_MAX_BYTES - existingFileBytes - MERGE_OVERHEAD_RESERVE_BYTES)
        }

        internal fun computeMaxDurationDelayMs(maxDurationMs: Long, recordPlusTimeMs: Long): Long {
            return maxOf(0L, maxDurationMs - recordPlusTimeMs - FINALIZATION_SAFETY_MARGIN_MS)
        }

        internal fun computeRecordStoppedReason(recordedTimeMs: Long, stopState: Int): Int {
            return when {
                recordedTimeMs < MIN_RECORDING_DURATION_MS -> 4
                stopState == 3 -> 2
                else -> 5
            }
        }

        internal fun computeZoomReleaseDurationMs(currentZoom: Float, targetZoom: Float): Long? {
            val zoomDelta = abs(currentZoom - targetZoom)
            if (zoomDelta < 0.001f) return null
            return minOf(800L, maxOf(500L, (zoomDelta * 280L).toLong()))
        }

        internal fun exceedsTelegramRoundVideoLimit(width: Int, height: Int): Boolean {
            return width > MAX_TELEGRAM_ROUND_VIDEO_PX || height > MAX_TELEGRAM_ROUND_VIDEO_PX
        }

        internal fun shouldInterceptTouchCoords(
            x: Float,
            y: Float,
            containerX: Float,
            containerY: Float,
            containerWidth: Int,
            containerHeight: Int,
        ): Boolean {
            val localX = x - containerX
            val localY = y - containerY
            return localX >= 0f && localY >= 0f && localX < containerWidth && localY < containerHeight
        }

        internal fun buildVideoEditedInfo(
            path: String,
            fileLength: Long,
            width: Int,
            height: Int,
            durationMs: Long,
            frameRate: Int,
        ): VideoEditedInfo {
            val info = VideoEditedInfo()
            info.roundVideo = true
            info.startTime = -1
            info.endTime = -1
            info.originalPath = path
            info.estimatedDuration = maxOf(1L, durationMs)
            info.estimatedSize = maxOf(1L, fileLength)
            info.framerate = frameRate
            info.resultWidth = width
            info.originalWidth = width
            info.resultHeight = height
            info.originalHeight = height
            return info
        }
    }
}
