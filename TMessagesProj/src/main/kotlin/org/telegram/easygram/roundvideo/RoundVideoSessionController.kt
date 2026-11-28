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
import android.media.MediaMetadataRetriever
import android.util.Log
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.widget.Toast
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AutoDeleteMediaTask
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MediaController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.VideoEditedInfo
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.VideoMessageRecorderAdapter
import org.telegram.ui.Components.VideoMessageSegmentMerger
import java.io.File
import java.io.IOException
import kotlin.math.abs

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
    private var pinchStartZoomRatio: Float = 1f
    private var recordedFile: File? = null
    private var finishing: Boolean = false
    private var resuming: Boolean = false
    private var stopState: Int = 0
    private var notify: Boolean = false
    private var scheduleDate: Int = 0
    private var scheduleRepeatPeriod: Int = 0
    private var ttl: Int = 0
    private var effectId: Long = 0L
    private var stars: Long = 0L
    private var maxDurationMs: Long = DEFAULT_MAX_DURATION_MS

    private val maxDurationStop = Runnable {
        if (recorder != null && host.isRecording && !finishing) {
            send(2, true, 0, 0, 0, 0L, 0L)
        }
    }

    val isRecorderActive: Boolean
        get() = recorder != null

    val hasActiveSession: Boolean
        get() = recorder != null || recordedFile != null || finishing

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
        activeRecorder.switchCamera()
        return true
    }

    fun switchCameraIfActive(): Boolean {
        val activeRecorder = recorder ?: return false
        activeRecorder.switchCamera()
        return true
    }

    fun onTogglePause(): Boolean {
        val activeRecorder = recorder ?: return false
        if (finishing) return true
        if (host.isRecording) {
            send(3, true, 0, 0, 0, 0L, 0L)
        } else if (recordedFile != null) {
            resuming = true
            host.releasePreviewPlayer()
            MediaController.getInstance().requestRecordAudioFocus(true)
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
        val activeRecorder = recorder
        if (activeRecorder != null && !finishing) {
            activeRecorder.cancel()
            activeRecorder.close()
            recorder = null
        }
    }

    fun onDestroy() {
        AndroidUtilities.cancelRunOnUIThread(maxDurationStop)
        val activeRecorder = recorder
        if (activeRecorder != null && !finishing) {
            activeRecorder.close()
            recorder = null
        }
    }

    fun onHideCamera() {
        host.cancelZoomAndResetPinchState()
        val activeRecorder = recorder
        if (activeRecorder != null && !finishing) {
            activeRecorder.close()
            recorder = null
        }
    }

    fun showCamera(fromPaused: Boolean) {
        Log.i(
            DIAG_TAG,
            "InstantCameraView.showAarCamera(fromPaused=$fromPaused)" +
                " aarRecorder=${recorder != null} aarFinishing=$finishing textureView=${host.hasTextureView}",
        )
        if (recorder != null || finishing || host.hasTextureView) return
        host.cancelZoomAndResetPinchState()
        pinchStartZoomRatio = 1f
        recordedFile = null
        resuming = false
        stopState = 0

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
                    Log.i(DIAG_TAG, "InstantCameraView.onCameraReady() textureView=${host.hasTextureView}")
                    if (host.hasTextureView) {
                        host.onCustomCameraReady()
                    }
                }

                override fun onRecordingStarted() {
                    Log.i(
                        DIAG_TAG,
                        "InstantCameraView.onRecordingStarted() aarFinishing=$finishing cancelled=${host.isCancelled}",
                    )
                    if (finishing || host.isCancelled) return
                    host.recordStartTime = System.currentTimeMillis()
                    host.isRecording = true
                    maxDurationMs = 1_000L * RoundVideoPreferences.maxRecordingDurationSeconds(host.context)
                    // Finalization takes time; leave a 500ms safety margin, as before.
                    AndroidUtilities.runOnUIThread(
                        maxDurationStop,
                        computeMaxDurationDelayMs(maxDurationMs, host.recordPlusTime),
                    )
                    host.invalidateView()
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

                override fun onRecordingPaused(recordedFile: File?, durationMs: Long) {
                    Log.i(DIAG_TAG, "InstantCameraView.onRecordingPaused() durationMs=$durationMs")
                    finishRecording(recordedFile, host.recordPlusTime)
                }

                override fun onVideoNoteReady(recordedFile: File?, durationMs: Long) {
                    Log.i(DIAG_TAG, "InstantCameraView.onVideoNoteReady() durationMs=$durationMs")
                    recorder = null // Underlying library has already been closed by adapter.
                    finishRecording(recordedFile, host.recordPlusTime + durationMs)
                }

                override fun onCancelled() {
                    Log.i(DIAG_TAG, "InstantCameraView.onCancelled()")
                    recorder = null
                    finishing = false
                }

                override fun onError(exception: Exception) {
                    Log.e(DIAG_TAG, "InstantCameraView.onError()", exception)
                    FileLog.e(exception)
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
        )
        recorder = adapter
        // First segment only: write straight to the final destination and skip the host-side
        // copy in finishRecording(). A later resume after a pause leaves this unset, so that
        // segment still lands in a plain temp file for VideoMessageSegmentMerger to merge against.
        adapter.setNextOutputFile(outputFile)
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
        val totalRecordedTime = System.currentTimeMillis() - host.recordStartTime + host.recordPlusTime
        host.recordedTime = totalRecordedTime
        finishing = true
        if (state == 3) {
            host.recordPlusTime = totalRecordedTime
        }
        NotificationCenter.getInstance(host.currentAccount).postNotificationName(
            NotificationCenter.recordStopped,
            host.recordingGuid,
            computeRecordStoppedReason(totalRecordedTime, state),
        )
        if (totalRecordedTime < MIN_RECORDING_DURATION_MS) {
            activeRecorder.cancel()
            finishing = false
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
        resuming = false
        stopState = 0
        recorder?.cancel()
        recordedFile?.let {
            it.delete()
            recordedFile = null
        }
        host.cameraFile?.let {
            it.delete()
            AutoDeleteMediaTask.unlockFile(it)
        }
        NotificationCenter.getInstance(host.currentAccount).postNotificationName(
            NotificationCenter.recordStopped,
            host.recordingGuid,
            if (byGesture) 0 else 6,
        )
        MediaController.getInstance().requestRecordAudioFocus(false)
        host.startCameraAnimation(false, false)
    }

    private fun finishRecording(original: File?, durationMs: Long) {
        if (host.isCancelled || stopState == 0 || original == null || !original.isFile || original.length() == 0L) {
            original?.delete()
            finishing = false
            cancel(false)
            return
        }
        val output = host.cameraFile
        val append = recordedFile != null && recordedFile!!.isFile
        // Join recorded segments and probe video metadata off the UI thread, then update Telegram's preview.
        Thread({
            var failure: Exception? = null
            var merged: File? = null
            var probedInfo: VideoEditedInfo? = null
            try {
                if (output == null) {
                    throw IOException("Missing output camera file")
                }
                if (append) {
                    merged = File.createTempFile("round_video_merge_", ".mp4", output.parentFile)
                    VideoMessageSegmentMerger.merge(output, original, merged)
                    if (!AndroidUtilities.copyFile(merged, output)) {
                        throw IOException("Could not save merged video message")
                    }
                    original.delete()
                } else if (original != output) {
                    if (!AndroidUtilities.copyFile(original, output)) {
                        throw IOException("Could not save video message")
                    }
                    original.delete()
                }
                if (output.isFile && output.length() > 0L) {
                    probedInfo = createVideoInfo(output, durationMs)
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
                    original.delete()
                    output?.delete()
                    return@runOnUIThread
                }
                if (copyFailure != null || output == null || !output.isFile || output.length() == 0L || builtInfo == null) {
                    if (copyFailure != null) FileLog.e(copyFailure)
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
        var width = DEFAULT_VIDEO_SIZE_PX
        var height = DEFAULT_VIDEO_SIZE_PX
        var actualDuration = durationMs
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
        val ready = recordedFile
        val info = host.videoEditedInfo
        if (ready == null || !ready.exists() || info == null) return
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

    companion object {
        private const val DIAG_TAG = "RoundVideoDiag"
        private const val AAR_TAG = "RoundVideoAAR"
        private const val DEFAULT_MAX_DURATION_MS = 60_000L
        private const val FINALIZATION_SAFETY_MARGIN_MS = 500L
        private const val MIN_RECORDING_DURATION_MS = 800L
        private const val MAX_TELEGRAM_ROUND_VIDEO_PX = 1280
        private const val DEFAULT_VIDEO_SIZE_PX = 360
        private const val DEFAULT_FRAME_RATE = 30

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
