/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.TextureView
import io.github.webarmour.videomessagerecorder.DiagnosticsMode
import io.github.webarmour.videomessagerecorder.RecordingMode
import io.github.webarmour.videomessagerecorder.VideoMessageRecorder
import io.github.webarmour.videomessagerecorder.camera.CameraRole
import io.github.webarmour.videomessagerecorder.camera.CameraUiState
import org.telegram.easygram.roundvideo.RoundVideoPreferences

internal data class LivePreviewState(
    val running: Boolean = false,
    val cameraReady: Boolean = false,
    val isBusy: Boolean = false,
    val isSwitchingCamera: Boolean = false,
    val firstFrameRendered: Boolean = false,
    val activeCameraRole: CameraRole = CameraRole.FRONT,
    val cameraSwitchAvailable: Boolean = false,
    val outputWidth: Int = 0,
    val outputHeight: Int = 0,
    val targetFps: Int = 0,
    val actualFps: Double? = null,
    val iso: Int? = null,
    val tapToFocusAvailable: Boolean = false,
    val tapToFocusEnabled: Boolean = true,
    val portraitBokehActive: Boolean = false,
    val torchActive: Boolean = false,
)

/**
 * Owns a preview-only [VideoMessageRecorder] session for [EasygramRoundVideoSettingsActivity].
 *
 * Updates the active camera/GL pipeline in real time when settings change (via `updateMode`, or
 * by restarting the session if a pipeline-only option such as `rear_gl_zoom` changes). Never
 * starts recording or claims audio focus. All public methods must be called on the main thread.
 */
internal class RoundVideoLivePreviewController(
    context: Context,
    private val textureView: TextureView,
    private val onStateChanged: (LivePreviewState) -> Unit,
) : TextureView.SurfaceTextureListener {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recorder: VideoMessageRecorder? = null
    private var previewSurface: Surface? = null
    private var lastAttachedWidth: Int = 0
    private var lastAttachedHeight: Int = 0
    private var activeRole: CameraRole? = null
    private var lastRearGlZoom: Boolean? = null
    private var currentState: LivePreviewState = LivePreviewState()

    val isRunning: Boolean
        get() = recorder != null

    fun start(): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        if (appContext.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        if (recorder != null) return true

        val mode = RoundVideoPreferences.recordingMode(appContext)
        lastRearGlZoom = (mode as? RecordingMode.Custom)?.config?.enableRearGlZoom
        val initialRole = activeRole ?: if (
            RoundVideoPreferences.rememberLastCamera(appContext) &&
            RoundVideoPreferences.lastCameraWasRear(appContext)
        ) {
            CameraRole.REAR_WIDE
        } else {
            CameraRole.FRONT
        }

        val initialConfig = when (mode) {
            is RecordingMode.Custom -> mode.config
            RecordingMode.Auto -> RecordingMode.Auto.preferredConfig
        }
        emitState(
            LivePreviewState(
                running = true,
                cameraReady = false,
                isBusy = true,
                isSwitchingCamera = false,
                firstFrameRendered = false,
                activeCameraRole = initialRole,
                cameraSwitchAvailable = false,
                outputWidth = initialConfig.outputSize.width,
                outputHeight = initialConfig.outputSize.height,
                targetFps = initialConfig.frameRate,
            ),
        )

        var initializing = true
        lateinit var created: VideoMessageRecorder
        try {
            created = VideoMessageRecorder(
                context = appContext,
                mode = mode,
                diagnosticsMode = DiagnosticsMode.Disabled,
                onState = { uiState ->
                    if (!initializing && Looper.myLooper() == Looper.getMainLooper()) {
                        if (recorder === created) {
                            handleRecorderState(uiState)
                        }
                    } else {
                        mainHandler.post {
                            if (recorder !== created) return@post
                            handleRecorderState(uiState)
                        }
                    }
                },
            )
            recorder = created
            created.restoreLastCamera(initialRole)
            textureView.surfaceTextureListener = this
            if (textureView.isAvailable) {
                attachPreview(textureView.surfaceTexture, textureView.width, textureView.height)
            }
            created.setPermissionGranted(true)
            created.onStart()
        } finally {
            initializing = false
        }
        return true
    }

    /**
     * Pushes updated settings into the live preview immediately.
     * Pass [changedKey] = `null` after a full settings reset.
     */
    fun applySettingsChange(changedKey: String?) {
        val active = recorder ?: return
        val newMode = RoundVideoPreferences.recordingMode(appContext)
        val newRearGlZoom = (newMode as? RecordingMode.Custom)?.config?.enableRearGlZoom
        val needsFullRestart = changedKey == RoundVideoPreferences.REAR_GL_ZOOM ||
            (changedKey == null && newRearGlZoom != lastRearGlZoom)
        if (needsFullRestart) {
            restart()
            return
        }
        lastRearGlZoom = newRearGlZoom
        active.updateMode(newMode)
    }

    fun switchCamera() {
        recorder?.switchCamera()
    }

    fun focusAt(normalizedX: Float, normalizedY: Float) {
        recorder?.focusAt(normalizedX, normalizedY)
    }

    fun restart() {
        if (recorder == null) return
        stopInternal()
        start()
    }

    fun stop() {
        stopInternal()
    }

    private fun stopInternal() {
        mainHandler.removeCallbacksAndMessages(null)
        val active = recorder
        recorder = null
        if (active != null) {
            runCatching { active.detachPreview() }
                .onFailure { Log.w(TAG, "Preview detach failed", it) }
            runCatching { active.onStop() }
                .onFailure { Log.w(TAG, "Preview onStop failed", it) }
            runCatching { active.close() }
                .onFailure { Log.w(TAG, "Preview close failed", it) }
        }
        val surface = previewSurface
        previewSurface = null
        lastAttachedWidth = 0
        lastAttachedHeight = 0
        if (surface != null) {
            runCatching { surface.release() }
        }
        if (textureView.surfaceTextureListener === this) {
            textureView.surfaceTextureListener = null
        }
        emitState(LivePreviewState(running = false))
    }

    private fun handleRecorderState(uiState: CameraUiState) {
        activeRole = uiState.activeCameraRole
        emitState(
            currentState.copy(
                running = true,
                cameraReady = uiState.cameraReady,
                isBusy = uiState.isBusy,
                isSwitchingCamera = uiState.isSwitchingCamera,
                activeCameraRole = uiState.activeCameraRole,
                cameraSwitchAvailable = uiState.cameraSwitchAvailable,
                outputWidth = uiState.config.outputSize.width,
                outputHeight = uiState.config.outputSize.height,
                targetFps = uiState.config.frameRate,
                actualFps = uiState.liveMetrics.actualFps,
                iso = uiState.liveMetrics.iso,
                tapToFocusAvailable = uiState.capabilities.tapToFocusAvailable,
                tapToFocusEnabled = uiState.config.tapToFocusEnabled,
                portraitBokehActive = uiState.portraitBokehActive,
                torchActive = uiState.torchActive,
            ),
        )
    }

    private fun attachPreview(texture: SurfaceTexture?, width: Int, height: Int) {
        val active = recorder ?: return
        if (texture == null || width <= 0 || height <= 0) return
        if (previewSurface != null && width == lastAttachedWidth && height == lastAttachedHeight) {
            return
        }
        val oldSurface = previewSurface
        if (oldSurface != null) {
            runCatching { active.detachPreview() }
            runCatching { oldSurface.release() }
            previewSurface = null
        }
        val newSurface = Surface(texture)
        previewSurface = newSurface
        lastAttachedWidth = width
        lastAttachedHeight = height
        val rotation = textureView.display?.rotation ?: Surface.ROTATION_0
        active.attachPreview(newSurface, width, height, rotation)
    }

    private fun emitState(newState: LivePreviewState) {
        if (newState == currentState) return
        currentState = newState
        onStateChanged(newState)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        attachPreview(surface, width, height)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        attachPreview(surface, width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        val active = recorder
        if (active != null) {
            runCatching { active.detachPreview() }
        }
        previewSurface?.release()
        previewSurface = null
        lastAttachedWidth = 0
        lastAttachedHeight = 0
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        if (recorder != null && !currentState.firstFrameRendered) {
            emitState(currentState.copy(firstFrameRendered = true))
        }
    }

    companion object {
        private const val TAG = "RoundVideoPreview"
    }
}
