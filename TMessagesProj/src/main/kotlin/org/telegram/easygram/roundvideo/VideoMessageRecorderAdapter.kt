/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.TextureView
import io.github.webarmour.videomessagerecorder.DiagnosticsMode
import io.github.webarmour.videomessagerecorder.VideoMessageRecorder
import io.github.webarmour.videomessagerecorder.camera.CameraRole
import io.github.webarmour.videomessagerecorder.camera.CameraUiState
import org.telegram.easygram.telemetry.RoundVideoSessionMetrics
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildVars
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Adapter between Telegram's existing circular preview/record-button UI and
 * `video-message-recorder.aar`.
 *
 * Owns the [VideoMessageRecorder] and a [Surface] wrapper. The [TextureView] belongs
 * to Telegram. A separate Telegram integration must supply `onReady`, stop/send,
 * cancellation and the existing video-note sending pipeline.
 *
 * All public control methods must be called on the Android main thread.
 */
class VideoMessageRecorderAdapter @JvmOverloads constructor(
    context: Context,
    private val preview: TextureView,
    private val listener: Listener,
    private val sessionMetrics: RoundVideoSessionMetrics? = null,
    private val hostActivity: Activity? = null,
) : TextureView.SurfaceTextureListener {

    interface Listener {
        fun onCameraReady()
        fun onPreviewFrameRendered() {}
        fun onRecordingStarted()
        fun onRecordingPaused(videoFile: File, durationMs: Long)
        fun onVideoNoteReady(videoFile: File, durationMs: Long)
        fun onMaxFileSizeReached() {}
        fun onCameraStateChanged(
            isFront: Boolean,
            flashAvailable: Boolean,
            torchActive: Boolean,
            tapToFocusAvailable: Boolean,
        ) {}
        fun onCancelled()
        fun onError(exception: Exception)
    }

    // CUSTOM_RECORDER_START_DELAY_V1
    // Start encoder after the first rendered preview frame, not directly on cameraReady.
    // This only masks camera startup exposure settling; it does not trim frames
    // after recording has already begun or mask transitions during a camera switch.
    // CUSTOM_RECORDER_CONFIGURABLE_START_DELAY_V1

    private enum class Completion { NONE, PAUSE, SEND, DISCARD }

    private val applicationContext: Context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var recorder: VideoMessageRecorder? = null
    private var surface: Surface? = null

    // Consumed by the next startRecording() call only; a later resume segment after a pause
    // falls back to the library's own temp file so VideoMessageSegmentMerger still has a plain
    // file to merge against. Call setNextOutputFile() again before each first segment.
    private var pendingOutputFile: File? = null
    private var pendingMaxFileSizeBytes: Long = 0L
    private var pendingStart: Boolean = false
    private var startRequested: Boolean = false
    private var recordStarted: Boolean = false
    private var cameraReadyNotified: Boolean = false
    private var previewHasFrame: Boolean = false
    private var cameraReadyForStart: Boolean = false
    private var startDelayScheduled: Boolean = false
    private var completion: Completion = Completion.NONE
    private var startedAt: Long = 0L
    private var stoppedDurationMs: Long = 0L
    private var resumingSegment: Boolean = false
    private var sessionInitializing: Boolean = false

    // Coalesce touch events within one main-loop iteration. The recorder then
    // submits the latest zoom on its camera executor without a fixed delay.
    private var currentZoomRatio: Float = 1f
    private var minZoomRatio: Float = 1f
    private var maxZoomRatio: Float = 1f
    private var lastDispatchedZoomRatio: Float = Float.NaN
    private var zoomDispatchPending: Boolean = false
    private var zoomCameraRole: CameraRole? = null
    private var lastNotifiedIsFront: Boolean? = null
    private var lastNotifiedFlashAvailable: Boolean? = null
    private var lastNotifiedTorchActive: Boolean? = null
    private var lastNotifiedTapToFocusAvailable: Boolean? = null
    private var lastNotifiedMaxZoom: Float = Float.NaN

    private val dispatchZoom = Runnable {
        zoomDispatchPending = false
        val activeRecorder = recorder
        if (activeRecorder == null || completion != Completion.NONE ||
            currentZoomRatio == lastDispatchedZoomRatio
        ) {
            return@Runnable
        }
        lastDispatchedZoomRatio = currentZoomRatio
        activeRecorder.updateZoomRatio(currentZoomRatio)
    }

    // Always executes on Android main thread, as do camera-state and TextureView callbacks.
    private val startRecordingAfterPreview = Runnable { startRecordingDelayed() }

    private fun cancelPendingZoom() {
        main.removeCallbacks(dispatchZoom)
        zoomDispatchPending = false
    }

    private fun startRecordingDelayed() {
        startDelayScheduled = false
        val activeRecorder = recorder
        Log.i(
            TAG,
            "startRecordingDelayed: recorder=${activeRecorder != null}" +
                " completion=$completion" +
                " recordStarted=$recordStarted" +
                " startRequested=$startRequested" +
                " pendingStart=$pendingStart" +
                " cameraReadyForStart=$cameraReadyForStart" +
                " previewHasFrame=$previewHasFrame" +
                " pendingOutputFile=$pendingOutputFile"
        )
        if (activeRecorder == null || completion != Completion.NONE || recordStarted || startRequested ||
            !pendingStart || !cameraReadyForStart || !previewHasFrame
        ) {
            Log.w(TAG, "startRecordingDelayed ABORTED due to guard condition!")
            return
        }
        pendingStart = false
        startRequested = true
        val outputFile = pendingOutputFile
        pendingOutputFile = null
        val maxFileSizeBytes = pendingMaxFileSizeBytes
        pendingMaxFileSizeBytes = 0L
        Log.i(TAG, "Calling recorder.startRecording($outputFile, maxBytes=$maxFileSizeBytes)")
        sessionMetrics?.onRecordingStartRequested()
        activeRecorder.startRecording(
            outputFile = outputFile,
            maxFileSizeBytes = maxFileSizeBytes,
            onMaxFileSizeReached = if (maxFileSizeBytes > 0L) {
                { onRecorderMaxFileSizeReached(activeRecorder) }
            } else {
                null
            },
        )
    }

    private fun onRecorderMaxFileSizeReached(sourceRecorder: VideoMessageRecorder) {
        val deliver = Runnable {
            if (recorder !== sourceRecorder || !recordStarted || completion != Completion.NONE) return@Runnable
            Log.w(TAG, "Recorder reached maxFileSizeBytes -> notifying listener.onMaxFileSizeReached()")
            sessionMetrics?.onMaxFileSizeReached()
            listener.onMaxFileSizeReached()
        }
        if (!sessionInitializing && Looper.myLooper() == Looper.getMainLooper()) {
            deliver.run()
        } else {
            main.post(deliver)
        }
    }

    private fun scheduleRecordingStartIfReady() {
        if (recorder == null || completion != Completion.NONE || recordStarted || startRequested ||
            !pendingStart || !cameraReadyForStart || !previewHasFrame || startDelayScheduled
        ) {
            if (BuildVars.LOGS_ENABLED) {
                Log.d(
                    TAG,
                    "scheduleRecordingStartIfReady NOT ready yet:" +
                        " recorder=${recorder != null}" +
                        " completion=$completion" +
                        " recordStarted=$recordStarted" +
                        " startRequested=$startRequested" +
                        " pendingStart=$pendingStart" +
                        " cameraReadyForStart=$cameraReadyForStart" +
                        " previewHasFrame=$previewHasFrame" +
                        " startDelayScheduled=$startDelayScheduled"
                )
            }
            return
        }
        val delayMs = RoundVideoPreferences.recordingStartDelayMs(applicationContext)
        startDelayScheduled = true
        Log.i(TAG, "scheduleRecordingStartIfReady: scheduling start in $delayMs ms")
        main.postDelayed(startRecordingAfterPreview, delayMs)
    }

    /**
     * Writes the very next `startRecording()` directly to [file] instead of the library's
     * own cache temp file, avoiding a host-side copy. Must be called before [startSession]
     * for the first segment of a recording; do not call it again before a post-pause resume, so
     * that segment keeps using a plain temp file for [VideoMessageSegmentMerger].
     */
    fun setNextOutputFile(file: File?) {
        requireMainThread()
        pendingOutputFile = file
    }

    /**
     * Sets a hard MP4 file-size ceiling (bytes, 0 = unlimited) for the next `startRecording()`
     * call (both initial segment and post-pause resumed segments).
     */
    fun setNextMaxFileSizeBytes(maxBytes: Long) {
        requireMainThread()
        pendingMaxFileSizeBytes = max(0L, maxBytes)
    }

    /**
     * Call once for each video-note session, after Telegram has obtained permissions.
     */
    fun startSession() {
        requireMainThread()
        Log.i(TAG, "Adapter.startSession() begin, pendingOutputFile=$pendingOutputFile")
        disposeRecorder()
        if (Build.VERSION.SDK_INT < 28) {
            val ex = UnsupportedOperationException("Recorder requires Android 9 (API 28)+")
            RoundVideoSessionMetrics.recordPreStartFailure(
                RoundVideoSessionMetrics.Outcome.ERROR_UNSUPPORTED,
                "sdk_${Build.VERSION.SDK_INT}",
                ex,
            )
            listener.onError(ex)
            return
        }
        if (applicationContext.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ||
            applicationContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "Missing CAMERA or RECORD_AUDIO permission!")
            val ex = SecurityException("CAMERA and RECORD_AUDIO permissions are required")
            RoundVideoSessionMetrics.recordPreStartFailure(
                RoundVideoSessionMetrics.Outcome.ERROR_PERMISSION,
                "missing_camera_or_audio_permission",
                ex,
            )
            listener.onError(ex)
            return
        }
        completion = Completion.NONE
        pendingStart = true
        startRequested = false
        recordStarted = false
        cameraReadyNotified = false
        previewHasFrame = false
        cameraReadyForStart = false
        startDelayScheduled = false
        startedAt = 0L
        stoppedDurationMs = 0L
        resumingSegment = false
        cancelPendingZoom()
        currentZoomRatio = 1f
        minZoomRatio = 1f
        maxZoomRatio = 1f
        lastDispatchedZoomRatio = Float.NaN
        zoomCameraRole = null
        lastNotifiedIsFront = null
        lastNotifiedFlashAvailable = null
        lastNotifiedTorchActive = null
        lastNotifiedTapToFocusAvailable = null
        lastNotifiedMaxZoom = Float.NaN

        val recordingMode = RoundVideoPreferences.recordingMode(applicationContext)
        val startDelayMs = RoundVideoPreferences.recordingStartDelayMs(applicationContext)
        sessionMetrics?.onSessionStart(applicationContext, hostActivity, recordingMode, startDelayMs)

        // Per-frame capture telemetry is only collected when Telegram logging is enabled, so
        // release builds pay nothing for it (CaptureTelemetry.onCapture early-returns and no CSV
        // is written). Users can still flip "Enable logs" in the debug menu to diagnose a device.
        val diagnosticsMode = if (BuildVars.LOGS_ENABLED) {
            DiagnosticsMode.TelemetryCsv
        } else {
            DiagnosticsMode.Disabled
        }
        sessionInitializing = true
        try {
            lateinit var activeRecorder: VideoMessageRecorder
            activeRecorder = VideoMessageRecorder(
                applicationContext,
                recordingMode,
                diagnosticsMode,
                { state ->
                    // VideoMessageRecorder already delivers onState on the main Looper. Dispatch
                    // directly once startSession() setup finishes so cameraReady / isRecording do
                    // not pay an extra Looper queue turn; fall back to main.post if ever invoked
                    // off-main or re-entrantly during initialization.
                    if (!sessionInitializing && Looper.myLooper() == Looper.getMainLooper()) {
                        if (recorder === activeRecorder) {
                            onRecorderState(state)
                        }
                    } else {
                        main.post {
                            if (recorder === activeRecorder) {
                                onRecorderState(state)
                            }
                        }
                    }
                },
                { result ->
                    val file = result.file
                    val csv = result.telemetryCsv
                    if (csv != null) {
                        val diagnosticsDir = AndroidUtilities.getLogsDir()?.takeIf { it.isDirectory }
                            ?: applicationContext.cacheDir
                        RoundVideoTelemetryWriter.save(diagnosticsDir, csv)
                    }
                    // onRecordingFinished is delivered on the AAR's recordingExecutor worker thread.
                    main.post {
                        if (recorder === activeRecorder) {
                            onRecordingFinished(file)
                        } else {
                            file.delete()
                        }
                    }
                }
            )
            recorder = activeRecorder

            // The existing remember-camera setting is the only source of camera restoration.
            // With it disabled, the recorder starts with its default front camera.
            if (RoundVideoPreferences.rememberLastCamera(applicationContext)) {
                val rear = RoundVideoPreferences.lastCameraWasRear(applicationContext)
                Log.i(TAG, "Restoring last camera: rear=$rear")
                activeRecorder.restoreLastCamera(if (rear) CameraRole.REAR_WIDE else CameraRole.FRONT)
            }
            preview.surfaceTextureListener = this
            Log.i(TAG, "preview.isAvailable()=${preview.isAvailable} w=${preview.width} h=${preview.height}")
            if (preview.isAvailable) {
                attachPreview(preview.surfaceTexture, preview.width, preview.height)
            }
            activeRecorder.setPermissionGranted(true) // actual permissions verified above
            Log.i(TAG, "Calling recorder.onStart()")
            activeRecorder.onStart()
        } finally {
            sessionInitializing = false
        }
    }

    /**
     * Initiates finalization; file arrives asynchronously via [Listener].
     */
    fun finishAndSend() {
        requireMainThread()
        val activeRecorder = recorder
        Log.i(TAG, "finishAndSend: recorder=${activeRecorder != null} recordStarted=$recordStarted")
        if (activeRecorder == null) return
        if (!recordStarted) {
            cancel()
            return
        }
        completion = Completion.SEND
        pendingStart = false
        stoppedDurationMs = SystemClock.elapsedRealtime() - startedAt
        sessionMetrics?.onStopRequested(RoundVideoSessionMetrics.StopAction.SEND)
        activeRecorder.stopRecording()
    }

    fun pauseRecording() {
        requireMainThread()
        val activeRecorder = recorder
        Log.i(TAG, "pauseRecording: recorder=${activeRecorder != null} recordStarted=$recordStarted completion=$completion")
        if (activeRecorder == null || !recordStarted || completion != Completion.NONE) return
        completion = Completion.PAUSE
        pendingStart = false
        stoppedDurationMs = SystemClock.elapsedRealtime() - startedAt
        sessionMetrics?.onStopRequested(RoundVideoSessionMetrics.StopAction.PAUSE)
        activeRecorder.stopRecording()
    }

    fun resumeRecording() {
        requireMainThread()
        Log.i(
            TAG,
            "resumeRecording: recorder=${recorder != null} recordStarted=$recordStarted startRequested=$startRequested"
        )
        if (recorder == null || recordStarted || startRequested ||
            completion != Completion.NONE || pendingStart
        ) {
            return
        }
        pendingStart = true
        resumingSegment = true
        previewHasFrame = preview.isAvailable
        scheduleRecordingStartIfReady()
    }

    /**
     * Telegram's swipe-to-cancel: finalize and discard the resulting MP4.
     */
    fun cancel() {
        requireMainThread()
        val activeRecorder = recorder
        Log.i(
            TAG,
            "Adapter.cancel(): recorder=${activeRecorder != null}" +
                " recordStarted=$recordStarted startRequested=$startRequested pendingStart=$pendingStart"
        )
        if (activeRecorder == null) return
        completion = Completion.DISCARD
        pendingStart = false
        if (recordStarted) {
            sessionMetrics?.onStopRequested(RoundVideoSessionMetrics.StopAction.DISCARD)
            activeRecorder.stopRecording()
        } else {
            disposeRecorder()
            listener.onCancelled()
        }
    }

    fun switchCamera() {
        requireMainThread()
        val activeRecorder = recorder
        if (activeRecorder == null || completion != Completion.NONE) return
        cancelPendingZoom() // Do not send a zoom meant for the previous camera.
        sessionMetrics?.onCameraSwitchRequested()
        activeRecorder.switchCamera()
    }

    fun setTorchEnabled(enabled: Boolean) {
        requireMainThread()
        val activeRecorder = recorder
        if (activeRecorder == null || completion != Completion.NONE) return
        activeRecorder.setTorchEnabled(enabled)
    }

    fun focusAt(normalizedX: Float, normalizedY: Float) {
        requireMainThread()
        val activeRecorder = recorder
        if (activeRecorder == null || completion != Completion.NONE) return
        activeRecorder.focusAt(normalizedX, normalizedY)
    }

    /**
     * Absolute zoom ratio. Preserve the latest gesture target while commands are coalesced.
     */
    fun zoom(ratio: Float) {
        requireMainThread()
        if (recorder == null || completion != Completion.NONE || !ratio.isFinite()) return
        currentZoomRatio = clampZoom(ratio, minZoomRatio, maxZoomRatio)
        if (zoomDispatchPending) return
        zoomDispatchPending = true
        main.post(dispatchZoom)
    }

    /**
     * Last requested (or reported) zoom, used as a pinch gesture's starting point.
     */
    val zoomRatio: Float
        get() {
            requireMainThread()
            return currentZoomRatio
        }

    val maxZoom: Float
        get() {
            requireMainThread()
            return maxZoomRatio
        }

    /**
     * Call from Telegram's UI destruction path, not after `stopRecording()`.
     */
    fun close() {
        requireMainThread()
        Log.i(TAG, "Adapter.close()")
        cancelPendingZoom()
        disposeRecorder()
    }

    private fun onRecorderState(state: CameraUiState) {
        // The AAR callback may run on a camera or worker thread; this method runs on main.
        if (recorder == null || completion == Completion.SEND || completion == Completion.DISCARD) return
        sessionMetrics?.onRecorderState(state)
        if (BuildVars.LOGS_ENABLED) {
            Log.i(
                TAG,
                "onRecorderState:" +
                    " cameraReady=${state.cameraReady}" +
                    " isBusy=${state.isBusy}" +
                    " isRecording=${state.isRecording}" +
                    " isSwitching=${state.isSwitchingCamera}" +
                    " role=${state.activeCameraRole}" +
                    " status=\"${state.status}\"" +
                    " selectedFpsRange=${state.selectedFpsRange}" +
                    " supportedFpsRanges=${state.supportedFpsRanges}" +
                    " fpsHoldActive=${state.fpsHoldActive}" +
                    " cfgFps=${state.config.frameRate}" +
                    " cfgHoldFps=${state.config.holdFpsInLowLight}" +
                    " cfgQuality=${state.config.quality}" +
                    " supportedQualities=${state.capabilities.supportedQualities}" +
                    " startRequested=$startRequested" +
                    " pendingStart=$pendingStart" +
                    " recordStarted=$recordStarted"
            )
        }
        if (startRequested && state.isRecording) {
            startRequested = false
            recordStarted = true
            startedAt = SystemClock.elapsedRealtime()
            val role = zoomCameraRole
            if (role != null) {
                RoundVideoPreferences.setLastCameraWasRear(applicationContext, role == CameraRole.REAR_WIDE)
            }
            val wasResumed = resumingSegment
            resumingSegment = false
            sessionMetrics?.onRecordingStarted(wasResumed)
            Log.i(TAG, "Recording officially started! Notifying listener.onRecordingStarted()")
            listener.onRecordingStarted()
        }
        val zoomRange = state.capabilities.zoomRatioRange
        if (zoomRange != null) {
            minZoomRatio = zoomRange.lower
            maxZoomRatio = zoomRange.upper
        }
        // State callbacks are asynchronous and can carry an OLD zoom. Never
        // overwrite the gesture target unless the active camera actually changed.
        if (zoomCameraRole != state.activeCameraRole) {
            cancelPendingZoom()
            zoomCameraRole = state.activeCameraRole
            currentZoomRatio = state.config.zoomRatio
            lastDispatchedZoomRatio = Float.NaN
        }
        if (state.cameraReady && !state.isSwitchingCamera && recordStarted) {
            RoundVideoPreferences.setLastCameraWasRear(
                applicationContext,
                state.activeCameraRole == CameraRole.REAR_WIDE
            )
        }
        val isFront = state.activeCameraRole != CameraRole.REAR_WIDE
        val flashAvailable = state.capabilities.flashAvailable
        val torchActive = state.torchActive
        val tapToFocusAvailable = state.capabilities.tapToFocusAvailable
        if (isFront != lastNotifiedIsFront ||
            flashAvailable != lastNotifiedFlashAvailable ||
            torchActive != lastNotifiedTorchActive ||
            tapToFocusAvailable != lastNotifiedTapToFocusAvailable ||
            maxZoomRatio != lastNotifiedMaxZoom
        ) {
            lastNotifiedIsFront = isFront
            lastNotifiedFlashAvailable = flashAvailable
            lastNotifiedTorchActive = torchActive
            lastNotifiedTapToFocusAvailable = tapToFocusAvailable
            lastNotifiedMaxZoom = maxZoomRatio
            listener.onCameraStateChanged(
                isFront = isFront,
                flashAvailable = flashAvailable,
                torchActive = torchActive,
                tapToFocusAvailable = tapToFocusAvailable,
            )
        }
        cameraReadyForStart = state.cameraReady && !state.isBusy &&
            !state.isSwitchingCamera && !state.isRecording
        if (!cameraReadyForStart && startDelayScheduled) {
            // If camera reconfigures while waiting, restart the delay once it's ready again.
            Log.w(TAG, "Camera became not-ready while startDelayScheduled; cancelling delayed start")
            main.removeCallbacks(startRecordingAfterPreview)
            startDelayScheduled = false
        }
        if (state.cameraReady && !state.isBusy && !state.isSwitchingCamera) {
            if (!cameraReadyNotified) {
                cameraReadyNotified = true
                sessionMetrics?.onCameraReady()
                Log.i(TAG, "Camera ready for first time -> listener.onCameraReady()")
                listener.onCameraReady()
            }
        }
        scheduleRecordingStartIfReady()
    }

    private fun onRecordingFinished(file: File) {
        Log.i(
            TAG,
            "onRecordingFinished: file=$file exists=${file.exists()} len=${file.length()} completion=$completion"
        )
        if (recorder == null) {
            // This adapter no longer owns the session. Avoid stale callbacks.
            file.delete()
            return
        }
        val action = completion
        val durationMs = stoppedDurationMs
        sessionMetrics?.onRecordingFileReceived(
            fileSizeBytes = if (file.exists()) file.length() else 0L,
            durationMs = durationMs,
            isPause = action == Completion.PAUSE,
        )
        if (action == Completion.PAUSE) {
            completion = Completion.NONE
            recordStarted = false
            startedAt = 0L
            listener.onRecordingPaused(file, durationMs)
            return
        }
        disposeRecorder()
        if (action == Completion.SEND) {
            listener.onVideoNoteReady(file, durationMs)
        } else {
            file.delete()
            listener.onCancelled()
        }
    }

    private fun attachPreview(texture: SurfaceTexture?, width: Int, height: Int) {
        val activeRecorder = recorder
        if (BuildVars.LOGS_ENABLED) {
            Log.i(TAG, "attachPreview: recorder=${activeRecorder != null} texture=${texture != null} w=$width h=$height")
        }
        if (activeRecorder == null || texture == null || width <= 0 || height <= 0) return
        val bufferSide = computePreviewBufferSide(width, height)
        texture.setDefaultBufferSize(bufferSide, bufferSide)
        val oldSurface = surface
        if (oldSurface != null) {
            activeRecorder.detachPreview()
            oldSurface.release()
        }
        val newSurface = Surface(texture)
        surface = newSurface
        val display = preview.display
        val rotation = display?.rotation ?: Surface.ROTATION_0
        sessionMetrics?.onPreviewAttached(bufferSide, bufferSide)
        activeRecorder.attachPreview(newSurface, bufferSide, bufferSide, rotation)
    }

    private fun disposeRecorder() {
        main.removeCallbacks(startRecordingAfterPreview)
        startDelayScheduled = false
        cameraReadyForStart = false
        previewHasFrame = false
        pendingStart = false
        pendingMaxFileSizeBytes = 0L
        startRequested = false
        recordStarted = false
        val activeRecorder = recorder
        if (activeRecorder != null) {
            recorder = null
            activeRecorder.detachPreview()
            activeRecorder.onStop()
            activeRecorder.close()
        }
        val activeSurface = surface
        if (activeSurface != null) {
            activeSurface.release()
            surface = null
        }
        if (preview.surfaceTextureListener === this) {
            preview.surfaceTextureListener = null
        }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        if (BuildVars.LOGS_ENABLED) {
            Log.i(TAG, "onSurfaceTextureAvailable: w=$w h=$h")
        }
        attachPreview(st, w, h)
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
        if (BuildVars.LOGS_ENABLED) {
            Log.i(TAG, "onSurfaceTextureSizeChanged: w=$w h=$h surface=${surface != null}")
        }
        if (w <= 0 || h <= 0) return
        val existingSurface = surface
        if (existingSurface == null) {
            attachPreview(st, w, h)
        } else {
            val activeRecorder = recorder ?: return
            val bufferSide = computePreviewBufferSide(w, h)
            st.setDefaultBufferSize(bufferSide, bufferSide)
            val rotation = preview.display?.rotation ?: Surface.ROTATION_0
            activeRecorder.attachPreview(existingSurface, bufferSide, bufferSide, rotation)
        }
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        if (BuildVars.LOGS_ENABLED) {
            Log.i(TAG, "onSurfaceTextureDestroyed")
        }
        recorder?.detachPreview()
        surface?.release()
        surface = null
        return true // TextureView releases the SurfaceTexture itself.
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
        if (recorder == null || completion != Completion.NONE) return
        if (!previewHasFrame) {
            previewHasFrame = true
            sessionMetrics?.onFirstPreviewFrame()
            if (BuildVars.LOGS_ENABLED) {
                Log.i(TAG, "onSurfaceTextureUpdated: first preview frame received!")
            }
            scheduleRecordingStartIfReady()
        }
        listener.onPreviewFrameRendered()
    }

    companion object {
        private const val TAG = "RoundVideoDiag"
        internal const val MAX_PREVIEW_BUFFER_PX = 720

        internal fun computePreviewBufferSide(width: Int, height: Int): Int =
            max(1, min(MAX_PREVIEW_BUFFER_PX, min(width, height)))

        internal fun clampZoom(ratio: Float, minZoom: Float, maxZoom: Float): Float =
            max(minZoom, min(maxZoom, ratio))

        private fun requireMainThread() {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                throw IllegalStateException("VideoMessageRecorderAdapter must run on main thread")
            }
        }
    }
}
