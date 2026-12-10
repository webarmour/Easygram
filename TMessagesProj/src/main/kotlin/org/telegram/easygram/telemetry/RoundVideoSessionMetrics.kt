/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import io.github.webarmour.videomessagerecorder.RecordingMode
import io.github.webarmour.videomessagerecorder.camera.CameraRole
import io.github.webarmour.videomessagerecorder.camera.CameraUiState
import org.telegram.easygram.roundvideo.RoundVideoPreferences
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToLong

/**
 * Per-session technical performance & reliability tracker for Easygram's custom round-video
 * pipeline (`video-message-recorder.aar`).
 *
 * Collects zero-PII metrics:
 * - Startup & transition latencies (open -> ready, open -> first preview frame, start delay,
 *   camera switch max duration, stop -> file ready, segment merge duration).
 * - Live Camera2 pipeline metrics from [CameraUiState.liveMetrics] (actual FPS avg/min,
 *   estimated source frame drops, encoder backpressure events, exposure, ISO, low-light boost).
 * - UI jank (slow / frozen frames via [Window.OnFrameMetricsAvailableListener] on API 24+).
 * - Thermal throttling level via [PowerManager.getCurrentThermalStatus] (API 29+).
 * - Watchdog timeouts (open / start / stop hangs) and severe performance anomalies reported
 *   as Crashlytics non-fatals alongside full Firebase Performance traces and Analytics events.
 */
class RoundVideoSessionMetrics(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val mainPoster: MainPoster = AndroidMainPoster,
) {

    enum class Outcome(val wireName: String, val isHardError: Boolean = false) {
        SENT("sent"),
        PAUSED_SENT("paused_sent"),
        SENT_SIZE_CAPPED("sent_size_cap"),
        CANCELLED_EARLY("cancelled_early"),
        CANCELLED_RECORDING("cancelled_recording"),
        TOO_SHORT("too_short"),
        ERROR_PERMISSION("error_perm", true),
        ERROR_UNSUPPORTED("error_unsupported", true),
        ERROR_OPEN_TIMEOUT("error_open_timeout", true),
        ERROR_START_TIMEOUT("error_start_timeout", true),
        ERROR_STOP_TIMEOUT("error_stop_timeout", true),
        ERROR_EMPTY_FILE("error_empty_file", true),
        ERROR_MERGE("error_merge", true),
        ERROR_LIMIT_1280("error_limit_1280", true),
        ERROR_RUNTIME("error_runtime", true),
    }

    enum class StopAction { SEND, PAUSE, DISCARD }

    interface MainPoster {
        fun postDelayed(runnable: Runnable, delayMs: Long)
        fun removeCallbacks(runnable: Runnable)
        fun post(runnable: Runnable)
    }

    private object AndroidMainPoster : MainPoster {
        private val handler = Handler(Looper.getMainLooper())
        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            handler.postDelayed(runnable, delayMs)
        }
        override fun removeCallbacks(runnable: Runnable) {
            handler.removeCallbacks(runnable)
        }
        override fun post(runnable: Runnable) {
            handler.post(runnable)
        }
    }

    internal data class SessionSnapshot(
        val outcome: Outcome,
        val profile: String,
        val soc: String,
        val modeLabel: String,
        val qualityLabel: String,
        val targetFps: Int,
        val holdFpsRequested: Boolean,
        val holdFpsActive: Boolean,
        val bitrateKbps: Int,
        val startDelayMs: Long,
        val prewarmEnabled: Boolean,
        val faceMeteringEnabled: Boolean,
        val selectedFpsRange: String,
        val cameraRoleSummary: String,
        val openToReadyMs: Long,
        val openToFirstFrameMs: Long,
        val firstFrameToRecMs: Long,
        val switchCount: Int,
        val maxSwitchMs: Long,
        val stopToFileMs: Long,
        val mergeMs: Long,
        val segmentCount: Int,
        val pauseCount: Int,
        val actualFpsAvgX10: Long,
        val actualFpsMinX10: Long,
        val fpsSamples: Int,
        val lowFpsSamples: Int,
        val totalSourceDrops: Long,
        val totalEncoderBackpressure: Long,
        val avgExposureMsX10: Long,
        val avgIso: Long,
        val lowLightBoostActive: Boolean,
        val uiTotalFrames: Long,
        val uiSlowFrames: Long,
        val uiFrozenFrames: Long,
        val thermalMaxName: String,
        val thermalMaxLevel: Int,
        val finalDurationMs: Long,
        val finalFileKb: Long,
        val outputWidth: Int,
        val outputHeight: Int,
        val openTimedOut: Boolean,
        val startTimedOut: Boolean,
        val stopTimedOut: Boolean,
        val lastStatus: String,
        val errorStatusSample: String,
        val config: RoundVideoConfigSnapshot,
    )

    private var appContext: Context? = null
    private var started = false
    private var finished = false
    private var countedAsActive = false

    private var sessionStartMs = 0L
    private var modeLabel = "unknown"
    private var qualityLabel = "unknown"
    private var targetFps = 30
    private var holdFpsRequested = false
    private var holdFpsActive = false
    private var bitrateKbps = 0
    private var configuredStartDelayMs = 0L
    private var prewarmEnabled = false
    private var faceMeteringEnabled = false
    private var socModel = "unknown"
    private var profileTag = "unknown"
    private var configSnapshot = RoundVideoConfigSnapshot.defaultForTest()

    private var selectedFpsRange = "unknown"
    private var initialCameraRole: CameraRole? = null
    private var currentCameraRole: CameraRole? = null
    private var cameraSwitched = false
    private var lastStatus = ""
    private var errorStatusSample = ""

    private var openToReadyMs = -1L
    private var openToFirstFrameMs = -1L
    private var firstFrameAtMs = 0L
    private var firstFrameToRecMs = -1L
    private var startRequestedAtMs = 0L
    private var recordingEverStarted = false
    private var segmentCount = 0
    private var pauseCount = 0

    private var switchInProgress = false
    private var switchStartMs = 0L
    private var switchCount = 0
    private var maxSwitchMs = 0L

    private var stopRequestedAtMs = 0L
    private var stopToFileMs = -1L
    private var mergeStartMs = 0L
    private var mergeMs = 0L

    private var fpsSum = 0.0
    private var fpsSamples = 0
    private var minActualFps = Double.MAX_VALUE
    private var lowFpsSamples = 0

    private var exposureSumMs = 0.0
    private var exposureSamples = 0
    private var isoSum = 0L
    private var isoSamples = 0
    private var lowLightBoostEverActive = false

    private var lastRawSourceDrops = -1L
    private var totalSourceDrops = 0L
    private var lastRawBackpressure = -1L
    private var totalEncoderBackpressure = 0L

    private var uiTotalFrames = 0L
    private var uiSlowFrames = 0L
    private var uiFrozenFrames = 0L
    private var frameBudgetNs = DEFAULT_FRAME_BUDGET_NS
    private var attachedWindowRef: WeakReference<Window>? = null
    private var frameMetricsListener: Window.OnFrameMetricsAvailableListener? = null

    private var lastThermalPollMs = 0L
    private var thermalMaxLevel = 0

    private var openTimedOut = false
    private var startTimedOut = false
    private var stopTimedOut = false
    private var stopTimeoutReported = false
    private var maxFileSizeReached = false

    private var lastKeyPhase = ""
    private var lastKeyRole = ""
    private var lastKeyFpsRange = ""

    private var sessionTrace: TelemetryTrace = EasygramTelemetry.NoOpTrace
    private var openTrace: TelemetryTrace = EasygramTelemetry.NoOpTrace
    private var firstFrameTrace: TelemetryTrace = EasygramTelemetry.NoOpTrace
    private var switchTrace: TelemetryTrace = EasygramTelemetry.NoOpTrace
    private var finalizeTrace: TelemetryTrace = EasygramTelemetry.NoOpTrace

    private val openTimeoutRunnable = Runnable { onOpenWatchdogFired() }
    private val startTimeoutRunnable = Runnable { onStartWatchdogFired() }
    private val stopTimeoutRunnable = Runnable { onStopWatchdogFired() }

    @Synchronized
    fun onSessionStart(
        context: Context,
        activity: Activity?,
        mode: RecordingMode,
        startDelayMs: Long,
    ) {
        if (started) return
        started = true
        finished = false
        appContext = context.applicationContext
        sessionStartMs = clockMs()
        configuredStartDelayMs = startDelayMs
        socModel = EasygramTelemetry.detectSocModel()

        when (mode) {
            is RecordingMode.Auto -> {
                modeLabel = "auto"
                val cfg = mode.preferredConfig
                qualityLabel = cfg.quality.name.lowercase(Locale.US)
                targetFps = cfg.frameRate
                holdFpsRequested = cfg.holdFpsInLowLight
                bitrateKbps = cfg.videoBitrate / 1000
                prewarmEnabled = cfg.enableConcurrentPrewarm
                faceMeteringEnabled = cfg.faceAwareMetering
            }
            is RecordingMode.Custom -> {
                modeLabel = "custom"
                val cfg = mode.config
                qualityLabel = cfg.quality.name.lowercase(Locale.US)
                targetFps = cfg.frameRate
                holdFpsRequested = cfg.holdFpsInLowLight
                bitrateKbps = cfg.videoBitrate / 1000
                prewarmEnabled = cfg.enableConcurrentPrewarm
                faceMeteringEnabled = cfg.faceAwareMetering
            }
        }
        profileTag = buildProfileTag(modeLabel, qualityLabel, targetFps, holdFpsRequested)
        val maxDurationSec = runCatching {
            RoundVideoPreferences.maxRecordingDurationSeconds(context)
        }.getOrDefault(RoundVideoPreferences.DEFAULT_MAX_DURATION_SECONDS)
        val rememberLastCamera = runCatching {
            RoundVideoPreferences.rememberLastCamera(context)
        }.getOrDefault(false)
        configSnapshot = RoundVideoConfigSnapshot.fromRecordingMode(
            mode = mode,
            startDelayMs = startDelayMs,
            maxDurationSec = maxDurationSec,
            rememberLastCamera = rememberLastCamera,
        )

        activeSessionCount.incrementAndGet()
        countedAsActive = true
        markActiveRoundVideoPid(appContext, active = true)
        pollThermalStatusLocked(force = true)

        sessionTrace = EasygramTelemetry.startTrace(TRACE_SESSION)
        openTrace = EasygramTelemetry.startTrace(TRACE_CAMERA_OPEN)
        firstFrameTrace = EasygramTelemetry.startTrace(TRACE_FIRST_FRAME)

        EasygramTelemetry.setCustomKey("rv_active", true)
        EasygramTelemetry.setCustomKey("rv_profile", profileTag)
        EasygramTelemetry.setCustomKey("rv_target_fps", targetFps)
        EasygramTelemetry.setCustomKey("rv_size_capped", false)
        configSnapshot.applyCrashlyticsKeys()
        updatePhaseKeyLocked("opening")
        EasygramTelemetry.logBreadcrumb(
            "rv: start profile=$profileTag diff=${configSnapshot.cfgDiff} delay=${startDelayMs}ms"
        )

        attachFrameMetricsLocked(activity)
        mainPoster.postDelayed(openTimeoutRunnable, OPEN_TIMEOUT_MS)
    }

    /** JVM-testable start entry point that bypasses Android Context/Activity APIs. */
    @Synchronized
    internal fun startSessionForTest(
        modeLabel: String = "custom",
        qualityLabel: String = "telegram_note_max",
        targetFps: Int = 60,
        holdFps: Boolean = true,
        bitrateKbps: Int = 2000,
        startDelayMs: Long = 200L,
        soc: String = "SM8650",
        config: RoundVideoConfigSnapshot? = null,
    ) {
        if (started) return
        started = true
        finished = false
        sessionStartMs = clockMs()
        this.modeLabel = modeLabel
        this.qualityLabel = qualityLabel
        this.targetFps = targetFps
        this.holdFpsRequested = holdFps
        this.bitrateKbps = bitrateKbps
        this.configuredStartDelayMs = startDelayMs
        this.socModel = soc
        this.profileTag = buildProfileTag(modeLabel, qualityLabel, targetFps, holdFps)
        this.configSnapshot = config ?: RoundVideoConfigSnapshot.defaultForTest(
            mode = modeLabel,
            quality = qualityLabel,
            fps = targetFps,
            holdFps = holdFps,
            bitrateKbps = bitrateKbps,
            startDelayMs = startDelayMs,
        )

        activeSessionCount.incrementAndGet()
        countedAsActive = true
        this.configSnapshot.applyCrashlyticsKeys()
        sessionTrace = EasygramTelemetry.startTrace(TRACE_SESSION)
        openTrace = EasygramTelemetry.startTrace(TRACE_CAMERA_OPEN)
        firstFrameTrace = EasygramTelemetry.startTrace(TRACE_FIRST_FRAME)
        mainPoster.postDelayed(openTimeoutRunnable, OPEN_TIMEOUT_MS)
    }

    @Synchronized
    fun onPreviewAttached(width: Int, height: Int) {
        if (!started || finished) return
        EasygramTelemetry.logBreadcrumb("rv: preview_attached ${width}x${height}")
    }

    @Synchronized
    fun onCameraReady() {
        if (!started || finished) return
        if (openToReadyMs < 0L) {
            openToReadyMs = (clockMs() - sessionStartMs).coerceAtLeast(0L)
            mainPoster.removeCallbacks(openTimeoutRunnable)
            openTrace.putAttribute("profile", profileTag)
            openTrace.putAttribute("soc", socModel)
            openTrace.putMetric("open_ms", openToReadyMs)
            openTrace.stop()
            openTrace = EasygramTelemetry.NoOpTrace
            updatePhaseKeyLocked("ready")
            EasygramTelemetry.logBreadcrumb("rv: camera_ready ${openToReadyMs}ms range=$selectedFpsRange")
        }
    }

    @Synchronized
    fun onFirstPreviewFrame() {
        if (!started || finished) return
        if (openToFirstFrameMs < 0L) {
            val now = clockMs()
            firstFrameAtMs = now
            openToFirstFrameMs = (now - sessionStartMs).coerceAtLeast(0L)
            firstFrameTrace.putAttribute("profile", profileTag)
            firstFrameTrace.putAttribute("soc", socModel)
            firstFrameTrace.putMetric("first_frame_ms", openToFirstFrameMs)
            firstFrameTrace.stop()
            firstFrameTrace = EasygramTelemetry.NoOpTrace
            EasygramTelemetry.logBreadcrumb("rv: first_frame ${openToFirstFrameMs}ms")
        }
    }

    @Synchronized
    fun onRecordingStartRequested() {
        if (!started || finished) return
        startRequestedAtMs = clockMs()
        updatePhaseKeyLocked("starting")
        mainPoster.removeCallbacks(startTimeoutRunnable)
        mainPoster.postDelayed(startTimeoutRunnable, START_TIMEOUT_MS)
    }

    @Synchronized
    fun onRecordingStarted(resumed: Boolean) {
        if (!started || finished) return
        val now = clockMs()
        mainPoster.removeCallbacks(startTimeoutRunnable)
        recordingEverStarted = true
        segmentCount++
        if (!resumed && firstFrameToRecMs < 0L) {
            val base = if (firstFrameAtMs > 0L) firstFrameAtMs else sessionStartMs
            firstFrameToRecMs = (now - base).coerceAtLeast(0L)
        }
        updatePhaseKeyLocked("recording")
        EasygramTelemetry.logBreadcrumb(
            "rv: rec_started seg=$segmentCount resumed=$resumed since_frame=${firstFrameToRecMs}ms"
        )
    }

    @Synchronized
    fun onCameraSwitchRequested() {
        if (!started || finished) return
        if (!switchInProgress) {
            switchInProgress = true
            switchStartMs = clockMs()
            switchTrace = EasygramTelemetry.startTrace(TRACE_CAMERA_SWITCH)
            EasygramTelemetry.logBreadcrumb("rv: switch_req from=${currentCameraRole?.name ?: "unknown"}")
        }
    }

    @Synchronized
    fun onRecorderState(state: CameraUiState) {
        if (!started || finished) return
        val now = clockMs()
        pollThermalStatusLocked(force = false)

        val role = state.activeCameraRole
        if (initialCameraRole == null) {
            initialCameraRole = role
        }
        if (currentCameraRole != null && currentCameraRole != role) {
            cameraSwitched = true
        }
        currentCameraRole = role
        val roleName = role.name.lowercase(Locale.US)
        if (roleName != lastKeyRole) {
            lastKeyRole = roleName
            EasygramTelemetry.setCustomKey("rv_camera_role", roleName)
        }

        val range = state.selectedFpsRange
        if (range != null) {
            val formatted = "${range.lower}-${range.upper}"
            selectedFpsRange = formatted
            if (formatted != lastKeyFpsRange) {
                lastKeyFpsRange = formatted
                EasygramTelemetry.setCustomKey("rv_fps_range", formatted)
            }
        }
        holdFpsActive = state.fpsHoldActive

        if (state.isSwitchingCamera) {
            if (!switchInProgress) {
                switchInProgress = true
                switchStartMs = now
                switchTrace = EasygramTelemetry.startTrace(TRACE_CAMERA_SWITCH)
            }
        } else if (switchInProgress && state.cameraReady) {
            val elapsed = (now - switchStartMs).coerceAtLeast(0L)
            switchInProgress = false
            switchCount++
            if (elapsed > maxSwitchMs) maxSwitchMs = elapsed
            switchTrace.putAttribute("profile", profileTag)
            switchTrace.putAttribute("soc", socModel)
            switchTrace.putMetric("switch_ms", elapsed)
            switchTrace.stop()
            switchTrace = EasygramTelemetry.NoOpTrace
            EasygramTelemetry.logBreadcrumb("rv: switch_done ${elapsed}ms to=$roleName")
        }

        val status = state.status
        if (status != lastStatus) {
            lastStatus = status
            if (isSuspiciousStatus(status)) {
                errorStatusSample = EasygramTelemetry.sanitizeStringValue(status, 80)
                EasygramTelemetry.setCustomKey("rv_last_status", errorStatusSample)
                EasygramTelemetry.logBreadcrumb("rv: status_warn=\"$errorStatusSample\"")
            }
        }

        val live = state.liveMetrics
        recordLiveSampleLocked(
            actualFps = live.actualFps,
            exposureMs = live.exposureMs,
            iso = live.iso,
            lowLightBoost = live.lowLightBoostActive,
            rawSourceDrops = live.estimatedSourceDrops,
            rawEncoderBackpressure = live.encoderBackpressureEvents,
            isRecording = state.isRecording,
        )
    }

    internal fun recordLiveSampleForTest(
        actualFps: Double?,
        exposureMs: Double?,
        iso: Int?,
        lowLightBoost: Boolean?,
        rawSourceDrops: Long,
        rawEncoderBackpressure: Long,
        isRecording: Boolean,
    ) {
        synchronized(this) {
            recordLiveSampleLocked(
                actualFps,
                exposureMs,
                iso,
                lowLightBoost,
                rawSourceDrops,
                rawEncoderBackpressure,
                isRecording,
            )
        }
    }

    private fun recordLiveSampleLocked(
        actualFps: Double?,
        exposureMs: Double?,
        iso: Int?,
        lowLightBoost: Boolean?,
        rawSourceDrops: Long,
        rawEncoderBackpressure: Long,
        isRecording: Boolean,
    ) {
        if (actualFps != null && actualFps.isFinite() && actualFps > 0.0 && isRecording) {
            fpsSum += actualFps
            fpsSamples++
            if (actualFps < minActualFps) minActualFps = actualFps
            if (actualFps < targetFps * LOW_FPS_SAMPLE_RATIO) {
                lowFpsSamples++
            }
        }
        if (exposureMs != null && exposureMs.isFinite() && exposureMs > 0.0) {
            exposureSumMs += exposureMs
            exposureSamples++
        }
        if (iso != null && iso > 0) {
            isoSum += iso.toLong()
            isoSamples++
        }
        if (lowLightBoost == true) {
            lowLightBoostEverActive = true
        }
        if (rawSourceDrops >= 0L) {
            totalSourceDrops += computeMonotonicDelta(lastRawSourceDrops, rawSourceDrops)
            lastRawSourceDrops = rawSourceDrops
        }
        if (rawEncoderBackpressure >= 0L) {
            totalEncoderBackpressure += computeMonotonicDelta(lastRawBackpressure, rawEncoderBackpressure)
            lastRawBackpressure = rawEncoderBackpressure
        }
    }

    @Synchronized
    fun onStopRequested(action: StopAction) {
        if (!started || finished) return
        stopRequestedAtMs = clockMs()
        if (action == StopAction.PAUSE) {
            pauseCount++
        }
        if (action == StopAction.SEND || action == StopAction.PAUSE) {
            updatePhaseKeyLocked("stopping")
            finalizeTrace.stop()
            finalizeTrace = EasygramTelemetry.startTrace(TRACE_FINALIZE)
            mainPoster.removeCallbacks(stopTimeoutRunnable)
            mainPoster.postDelayed(stopTimeoutRunnable, STOP_TIMEOUT_MS)
        }
    }

    @Synchronized
    fun onRecordingFileReceived(fileSizeBytes: Long, durationMs: Long, isPause: Boolean) {
        if (!started || finished) return
        mainPoster.removeCallbacks(stopTimeoutRunnable)
        if (stopRequestedAtMs > 0L) {
            val elapsed = (clockMs() - stopRequestedAtMs).coerceAtLeast(0L)
            stopToFileMs = if (stopToFileMs < 0L) elapsed else maxOf(stopToFileMs, elapsed)
            stopRequestedAtMs = 0L
        }
        EasygramTelemetry.logBreadcrumb(
            "rv: file_ready bytes=$fileSizeBytes dur=${durationMs}ms pause=$isPause stop_ms=$stopToFileMs"
        )
        if (isPause) {
            finalizeTrace.putAttribute("profile", profileTag)
            finalizeTrace.putAttribute("soc", socModel)
            finalizeTrace.putAttribute("mode", "pause")
            finalizeTrace.putMetric("stop_to_file_ms", stopToFileMs.coerceAtLeast(0L))
            finalizeTrace.stop()
            finalizeTrace = EasygramTelemetry.NoOpTrace
            updatePhaseKeyLocked("paused")
        }
    }

    @Synchronized
    fun onMergeStarted() {
        if (!started || finished) return
        mergeStartMs = clockMs()
        updatePhaseKeyLocked("merging")
    }

    @Synchronized
    fun onMergeFinished(success: Boolean, error: Throwable? = null) {
        if (!started || finished) return
        if (mergeStartMs > 0L) {
            mergeMs += (clockMs() - mergeStartMs).coerceAtLeast(0L)
            mergeStartMs = 0L
        }
        EasygramTelemetry.logBreadcrumb("rv: merge_done ok=$success ms=$mergeMs")
        if (!success && error != null) {
            onFailure(Outcome.ERROR_MERGE, "segment_merge_failed", error)
        }
    }

    @Synchronized
    fun onMaxFileSizeReached() {
        if (!started || finished) return
        maxFileSizeReached = true
        EasygramTelemetry.setCustomKey("rv_size_capped", true)
        EasygramTelemetry.logBreadcrumb("rv: max_file_size_reached")
    }

    @Synchronized
    fun onFailure(outcome: Outcome, detail: String, cause: Throwable? = null) {
        if (!started || finished) return
        val (snapshot, _) = finishInternalLocked(
            outcome = outcome,
            finalFileBytes = 0L,
            finalDurationMs = 0L,
            outputWidth = 0,
            outputHeight = 0,
        )
        val extras = buildCrashlyticsExtras(snapshot)
        EasygramTelemetry.recordNonFatal(
            tag = "round_video",
            throwable = RoundVideoFailureException(
                code = outcome.wireName,
                message = "$detail | profile=${snapshot.profile} diff=${snapshot.config.cfgDiff} soc=${snapshot.soc} status=${snapshot.errorStatusSample}",
                cause = cause,
            ),
            extras = extras,
        )
    }

    @Synchronized
    fun onSessionFinished(
        outcome: Outcome,
        finalFileBytes: Long = 0L,
        finalDurationMs: Long = 0L,
        outputWidth: Int = 0,
        outputHeight: Int = 0,
    ) {
        if (!started || finished) return
        val resolvedOutcome = resolveFinalOutcome(outcome)
        val (snapshot, anomaly) = finishInternalLocked(
            outcome = resolvedOutcome,
            finalFileBytes = finalFileBytes,
            finalDurationMs = finalDurationMs,
            outputWidth = outputWidth,
            outputHeight = outputHeight,
        )
        if (resolvedOutcome.isHardError) {
            if (!(resolvedOutcome == Outcome.ERROR_STOP_TIMEOUT && stopTimeoutReported)) {
                EasygramTelemetry.recordNonFatal(
                    tag = "round_video",
                    throwable = RoundVideoFailureException(
                        code = resolvedOutcome.wireName,
                        message = "profile=${snapshot.profile} diff=${snapshot.config.cfgDiff} soc=${snapshot.soc} status=${snapshot.errorStatusSample}",
                    ),
                    extras = buildCrashlyticsExtras(snapshot),
                )
            }
        } else if (anomaly != null) {
            EasygramTelemetry.recordNonFatal(
                tag = "round_video_perf",
                throwable = RoundVideoDegradationException(
                    anomalyType = anomaly,
                    message = buildDegradationSummary(snapshot),
                ),
                extras = buildCrashlyticsExtras(snapshot),
            )
        }
    }

    private fun resolveFinalOutcome(requested: Outcome): Outcome {
        if (requested.isHardError) return requested
        if ((requested == Outcome.SENT || requested == Outcome.PAUSED_SENT) && maxFileSizeReached) {
            return Outcome.SENT_SIZE_CAPPED
        }
        if (requested == Outcome.CANCELLED_EARLY || requested == Outcome.CANCELLED_RECORDING) {
            if (stopTimedOut) return Outcome.ERROR_STOP_TIMEOUT
            if (startTimedOut && !recordingEverStarted) return Outcome.ERROR_START_TIMEOUT
            if (openTimedOut && openToReadyMs < 0L) return Outcome.ERROR_OPEN_TIMEOUT
        }
        return requested
    }

    private fun finishInternalLocked(
        outcome: Outcome,
        finalFileBytes: Long,
        finalDurationMs: Long,
        outputWidth: Int,
        outputHeight: Int,
    ): Pair<SessionSnapshot, String?> {
        finished = true
        mainPoster.removeCallbacks(openTimeoutRunnable)
        mainPoster.removeCallbacks(startTimeoutRunnable)
        mainPoster.removeCallbacks(stopTimeoutRunnable)
        detachFrameMetricsLocked()
        pollThermalStatusLocked(force = true)

        if (countedAsActive) {
            countedAsActive = false
            activeSessionCount.updateAndGet { current -> maxOf(0, current - 1) }
        }
        markActiveRoundVideoPid(appContext, active = false)

        val snapshot = buildSnapshotLocked(
            outcome = outcome,
            finalFileBytes = finalFileBytes,
            finalDurationMs = finalDurationMs,
            outputWidth = outputWidth,
            outputHeight = outputHeight,
        )
        val anomaly = if (
            snapshot.outcome == Outcome.SENT ||
            snapshot.outcome == Outcome.PAUSED_SENT ||
            snapshot.outcome == Outcome.SENT_SIZE_CAPPED
        ) {
            detectPerformanceAnomaly(snapshot)
        } else {
            null
        }

        // Stop any dangling sub-traces cleanly without inflating metrics on cancelled starts.
        openTrace.stop()
        openTrace = EasygramTelemetry.NoOpTrace
        firstFrameTrace.stop()
        firstFrameTrace = EasygramTelemetry.NoOpTrace
        switchTrace.stop()
        switchTrace = EasygramTelemetry.NoOpTrace

        finalizeTrace.putAttribute("profile", snapshot.profile)
        finalizeTrace.putAttribute("soc", snapshot.soc)
        finalizeTrace.putAttribute("outcome", snapshot.outcome.wireName)
        finalizeTrace.putMetric("stop_to_file_ms", snapshot.stopToFileMs.coerceAtLeast(0L))
        finalizeTrace.putMetric("merge_ms", snapshot.mergeMs.coerceAtLeast(0L))
        finalizeTrace.stop()
        finalizeTrace = EasygramTelemetry.NoOpTrace

        // Complete the main session trace (strictly <= 5 attributes for Firebase Performance).
        sessionTrace.putAttribute("outcome", snapshot.outcome.wireName)
        sessionTrace.putAttribute("profile", snapshot.profile)
        sessionTrace.putAttribute("soc", snapshot.soc)
        sessionTrace.putAttribute("camera_role", snapshot.cameraRoleSummary)
        sessionTrace.putAttribute("thermal_max", snapshot.thermalMaxName)
        if (snapshot.openToReadyMs >= 0L) sessionTrace.putMetric("open_to_ready_ms", snapshot.openToReadyMs)
        if (snapshot.openToFirstFrameMs >= 0L) sessionTrace.putMetric("open_to_first_frame_ms", snapshot.openToFirstFrameMs)
        if (snapshot.firstFrameToRecMs >= 0L) sessionTrace.putMetric("first_frame_to_rec_ms", snapshot.firstFrameToRecMs)
        if (snapshot.stopToFileMs >= 0L) sessionTrace.putMetric("stop_to_file_ms", snapshot.stopToFileMs)
        if (snapshot.mergeMs > 0L) sessionTrace.putMetric("merge_ms", snapshot.mergeMs)
        if (snapshot.maxSwitchMs > 0L) sessionTrace.putMetric("switch_max_ms", snapshot.maxSwitchMs)
        if (snapshot.actualFpsAvgX10 >= 0L) sessionTrace.putMetric("actual_fps_x10", snapshot.actualFpsAvgX10)
        if (snapshot.actualFpsMinX10 >= 0L) sessionTrace.putMetric("min_fps_x10", snapshot.actualFpsMinX10)
        sessionTrace.putMetric("source_drops", snapshot.totalSourceDrops)
        sessionTrace.putMetric("enc_backpressure", snapshot.totalEncoderBackpressure)
        sessionTrace.putMetric("ui_slow_frames", snapshot.uiSlowFrames)
        sessionTrace.putMetric("ui_frozen_frames", snapshot.uiFrozenFrames)
        sessionTrace.putMetric("duration_ms", snapshot.finalDurationMs.coerceAtLeast(0L))
        sessionTrace.putMetric("file_kb", snapshot.finalFileKb.coerceAtLeast(0L))
        sessionTrace.stop()
        sessionTrace = EasygramTelemetry.NoOpTrace

        // Analytics events (strictly <= 25 params each):
        // 1) Performance/latency summary (`round_video_session`)
        // 2) Full effective user settings (`round_video_config`) paired with `outcome` & `anomaly`
        EasygramTelemetry.logEvent(EVENT_ROUND_VIDEO_SESSION, buildAnalyticsParams(snapshot))
        EasygramTelemetry.logEvent(
            RoundVideoConfigSnapshot.EVENT_ROUND_VIDEO_CONFIG,
            snapshot.config.buildConfigEventParams(
                outcome = snapshot.outcome.wireName,
                anomaly = anomaly ?: "none",
                soc = snapshot.soc,
            ),
        )

        // Update persistent Crashlytics keys with the finished session summary.
        EasygramTelemetry.setCustomKey("rv_active", false)
        EasygramTelemetry.setCustomKey("rv_phase", "idle")
        EasygramTelemetry.setCustomKey("rv_last_outcome", snapshot.outcome.wireName)
        EasygramTelemetry.setCustomKey("rv_last_drops", snapshot.totalSourceDrops)
        EasygramTelemetry.setCustomKey("rv_last_backpressure", snapshot.totalEncoderBackpressure)
        EasygramTelemetry.setCustomKey("rv_last_fps_x10", snapshot.actualFpsAvgX10)
        EasygramTelemetry.logBreadcrumb(
            "rv: done outcome=${snapshot.outcome.wireName}" +
                " open=${snapshot.openToReadyMs}ms" +
                " fps=${snapshot.actualFpsAvgX10 / 10.0}" +
                " drops=${snapshot.totalSourceDrops}" +
                " bp=${snapshot.totalEncoderBackpressure}" +
                " frozen=${snapshot.uiFrozenFrames}"
        )

        return snapshot to anomaly
    }

    private fun onOpenWatchdogFired() {
        synchronized(this) {
            if (finished || openToReadyMs >= 0L) return
            openTimedOut = true
            updatePhaseKeyLocked("open_timeout")
            EasygramTelemetry.logBreadcrumb("rv: watchdog open_timeout (>${OPEN_TIMEOUT_MS}ms) status=\"$lastStatus\"")
        }
    }

    private fun onStartWatchdogFired() {
        synchronized(this) {
            if (finished || recordingEverStarted) return
            startTimedOut = true
            updatePhaseKeyLocked("start_timeout")
            EasygramTelemetry.logBreadcrumb("rv: watchdog start_timeout (>${START_TIMEOUT_MS}ms) status=\"$lastStatus\"")
        }
    }

    private fun onStopWatchdogFired() {
        val snapshot: SessionSnapshot
        synchronized(this) {
            if (finished || stopRequestedAtMs == 0L) return
            stopTimedOut = true
            stopTimeoutReported = true
            updatePhaseKeyLocked("stop_timeout")
            EasygramTelemetry.logBreadcrumb("rv: watchdog stop_timeout (>${STOP_TIMEOUT_MS}ms) status=\"$lastStatus\"")
            snapshot = buildSnapshotLocked(
                outcome = Outcome.ERROR_STOP_TIMEOUT,
                finalFileBytes = 0L,
                finalDurationMs = 0L,
                outputWidth = 0,
                outputHeight = 0,
            )
        }
        EasygramTelemetry.recordNonFatal(
            tag = "round_video",
            throwable = RoundVideoFailureException(
                code = Outcome.ERROR_STOP_TIMEOUT.wireName,
                message = "stopRecording hung >${STOP_TIMEOUT_MS}ms | profile=${snapshot.profile} diff=${snapshot.config.cfgDiff} soc=${snapshot.soc}",
            ),
            extras = buildCrashlyticsExtras(snapshot),
        )
    }

    private fun attachFrameMetricsLocked(activity: Activity?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || activity == null) return
        val window = activity.window ?: return
        val refreshHz = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.display?.refreshRate
            } else {
                @Suppress("DEPRECATION")
                activity.windowManager?.defaultDisplay?.refreshRate
            }
        }.getOrNull()
        frameBudgetNs = if (refreshHz != null && refreshHz in 20f..240f) {
            (1_000_000_000.0 / refreshHz.toDouble()).toLong()
        } else {
            DEFAULT_FRAME_BUDGET_NS
        }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (totalNs > 0L) {
                synchronized(this) {
                    if (!finished) {
                        uiTotalFrames++
                        if (totalNs > frameBudgetNs) uiSlowFrames++
                        if (totalNs >= FROZEN_FRAME_THRESHOLD_NS) uiFrozenFrames++
                    }
                }
            }
        }
        attachedWindowRef = WeakReference(window)
        frameMetricsListener = listener
        runCatching {
            window.addOnFrameMetricsAvailableListener(listener, frameMetricsHandler())
        }.onFailure {
            attachedWindowRef = null
            frameMetricsListener = null
        }
    }

    private fun detachFrameMetricsLocked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val window = attachedWindowRef?.get()
        val listener = frameMetricsListener
        attachedWindowRef = null
        frameMetricsListener = null
        if (window != null && listener != null) {
            mainPoster.post {
                runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            }
        }
    }

    private fun pollThermalStatusLocked(force: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val ctx = appContext ?: return
        val now = clockMs()
        if (!force && now - lastThermalPollMs < THERMAL_POLL_INTERVAL_MS) return
        lastThermalPollMs = now
        val level = runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.currentThermalStatus ?: 0
        }.getOrDefault(0)
        if (level > thermalMaxLevel) {
            thermalMaxLevel = level
            EasygramTelemetry.setCustomKey("rv_thermal_max", thermalLevelName(level))
        }
    }

    private fun updatePhaseKeyLocked(phase: String) {
        if (phase != lastKeyPhase) {
            lastKeyPhase = phase
            EasygramTelemetry.setCustomKey("rv_phase", phase)
        }
    }

    private fun buildSnapshotLocked(
        outcome: Outcome,
        finalFileBytes: Long,
        finalDurationMs: Long,
        outputWidth: Int,
        outputHeight: Int,
    ): SessionSnapshot {
        val avgFpsX10 = if (fpsSamples > 0) ((fpsSum / fpsSamples) * 10.0).roundToLong() else -1L
        val minFpsX10 = if (fpsSamples > 0 && minActualFps != Double.MAX_VALUE) {
            (minActualFps * 10.0).roundToLong()
        } else {
            -1L
        }
        val avgExpX10 = if (exposureSamples > 0) ((exposureSumMs / exposureSamples) * 10.0).roundToLong() else -1L
        val avgIsoVal = if (isoSamples > 0) isoSum / isoSamples else -1L
        val roleSummary = when {
            cameraSwitched -> "switched"
            currentCameraRole != null -> currentCameraRole!!.name.lowercase(Locale.US)
            else -> "unknown"
        }
        return SessionSnapshot(
            outcome = outcome,
            profile = profileTag,
            soc = socModel,
            modeLabel = modeLabel,
            qualityLabel = qualityLabel,
            targetFps = targetFps,
            holdFpsRequested = holdFpsRequested,
            holdFpsActive = holdFpsActive,
            bitrateKbps = bitrateKbps,
            startDelayMs = configuredStartDelayMs,
            prewarmEnabled = prewarmEnabled,
            faceMeteringEnabled = faceMeteringEnabled,
            selectedFpsRange = selectedFpsRange,
            cameraRoleSummary = roleSummary,
            openToReadyMs = openToReadyMs,
            openToFirstFrameMs = openToFirstFrameMs,
            firstFrameToRecMs = firstFrameToRecMs,
            switchCount = switchCount,
            maxSwitchMs = maxSwitchMs,
            stopToFileMs = stopToFileMs,
            mergeMs = mergeMs,
            segmentCount = segmentCount,
            pauseCount = pauseCount,
            actualFpsAvgX10 = avgFpsX10,
            actualFpsMinX10 = minFpsX10,
            fpsSamples = fpsSamples,
            lowFpsSamples = lowFpsSamples,
            totalSourceDrops = totalSourceDrops,
            totalEncoderBackpressure = totalEncoderBackpressure,
            avgExposureMsX10 = avgExpX10,
            avgIso = avgIsoVal,
            lowLightBoostActive = lowLightBoostEverActive,
            uiTotalFrames = uiTotalFrames,
            uiSlowFrames = uiSlowFrames,
            uiFrozenFrames = uiFrozenFrames,
            thermalMaxName = thermalLevelName(thermalMaxLevel),
            thermalMaxLevel = thermalMaxLevel,
            finalDurationMs = finalDurationMs,
            finalFileKb = finalFileBytes / 1024L,
            outputWidth = outputWidth,
            outputHeight = outputHeight,
            openTimedOut = openTimedOut,
            startTimedOut = startTimedOut,
            stopTimedOut = stopTimedOut,
            lastStatus = EasygramTelemetry.sanitizeStringValue(lastStatus, 80),
            errorStatusSample = errorStatusSample,
            config = configSnapshot,
        )
    }

    companion object {
        internal const val EVENT_ROUND_VIDEO_SESSION = "round_video_session"
        internal const val TRACE_SESSION = "rv_session"
        internal const val TRACE_CAMERA_OPEN = "rv_camera_open"
        internal const val TRACE_FIRST_FRAME = "rv_camera_first_frame"
        internal const val TRACE_CAMERA_SWITCH = "rv_camera_switch"
        internal const val TRACE_FINALIZE = "rv_finalize"

        internal const val OPEN_TIMEOUT_MS = 4_000L
        internal const val START_TIMEOUT_MS = 3_500L
        internal const val STOP_TIMEOUT_MS = 5_000L

        internal const val SLOW_OPEN_THRESHOLD_MS = 2_500L
        internal const val SLOW_FINALIZE_THRESHOLD_MS = 3_000L
        internal const val LOW_FPS_ANOMALY_RATIO = 0.55
        internal const val LOW_FPS_SAMPLE_RATIO = 0.75
        internal const val MIN_FPS_SAMPLES_FOR_ANOMALY = 5
        internal const val HIGH_DROPS_THRESHOLD = 15L
        internal const val HIGH_BACKPRESSURE_THRESHOLD = 5L
        internal const val DEFAULT_FRAME_BUDGET_NS = 16_666_667L
        internal const val FROZEN_FRAME_THRESHOLD_NS = 700_000_000L
        private const val THERMAL_POLL_INTERVAL_MS = 1_000L

        internal const val TELEMETRY_PREFS_NAME = "easygram_telemetry"
        internal const val KEY_ACTIVE_RV_PID = "active_rv_pid"

        private val activeSessionCount = AtomicInteger(0)

        @Volatile
        private var sharedFrameMetricsHandler: Handler? = null

        @JvmStatic
        fun isAnySessionActive(): Boolean = activeSessionCount.get() > 0

        @JvmStatic
        fun recordPreStartFailure(outcome: Outcome, detail: String, cause: Throwable? = null) {
            val soc = EasygramTelemetry.detectSocModel()
            EasygramTelemetry.logEvent(
                EVENT_ROUND_VIDEO_SESSION,
                mapOf(
                    "outcome" to outcome.wireName,
                    "soc" to soc,
                    "profile" to "pre_start",
                ),
            )
            EasygramTelemetry.recordNonFatal(
                tag = "round_video",
                throwable = RoundVideoFailureException(
                    code = outcome.wireName,
                    message = "$detail | soc=$soc",
                    cause = cause,
                ),
                extras = mapOf(
                    "rv_outcome" to outcome.wireName,
                    "rv_soc" to soc,
                ),
            )
        }

        private fun frameMetricsHandler(): Handler {
            sharedFrameMetricsHandler?.let { return it }
            synchronized(this) {
                sharedFrameMetricsHandler?.let { return it }
                val thread = HandlerThread("EasygramFrameMetrics").apply {
                    isDaemon = true
                    start()
                }
                val handler = Handler(thread.looper)
                sharedFrameMetricsHandler = handler
                return handler
            }
        }

        private fun markActiveRoundVideoPid(context: Context?, active: Boolean) {
            if (context == null) return
            runCatching {
                val prefs = context.getSharedPreferences(TELEMETRY_PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putInt(KEY_ACTIVE_RV_PID, if (active) Process.myPid() else 0).apply()
            }
        }

        internal fun computeMonotonicDelta(previousRaw: Long, currentRaw: Long): Long {
            if (currentRaw < 0L) return 0L
            return when {
                previousRaw < 0L -> currentRaw
                currentRaw >= previousRaw -> currentRaw - previousRaw
                else -> currentRaw // Counter reset after camera switch or resume segment.
            }
        }

        internal fun buildProfileTag(
            modeLabel: String,
            qualityLabel: String,
            targetFps: Int,
            holdFps: Boolean,
        ): String {
            val holdSuffix = if (holdFps) "_h" else ""
            return "${modeLabel}_${qualityLabel}_${targetFps}${holdSuffix}".take(40)
        }

        internal fun isSuspiciousStatus(status: String): Boolean {
            if (status.isBlank()) return false
            val lower = status.lowercase(Locale.US)
            return lower.contains("error") ||
                lower.contains("fail") ||
                lower.contains("exception") ||
                lower.contains("denied") ||
                lower.contains("timeout") ||
                lower.contains("disconnect") ||
                lower.contains("lost") ||
                lower.contains("fallback")
        }

        internal fun thermalLevelName(level: Int): String = when (level) {
            0 -> "none"
            1 -> "light"
            2 -> "moderate"
            3 -> "severe"
            4 -> "critical"
            5 -> "emergency"
            6 -> "shutdown"
            else -> "unknown"
        }

        internal fun detectPerformanceAnomaly(snapshot: SessionSnapshot): String? {
            return when {
                snapshot.uiFrozenFrames >= 1L -> "ui_frozen_frame"
                snapshot.totalEncoderBackpressure >= HIGH_BACKPRESSURE_THRESHOLD -> "encoder_backpressure"
                snapshot.totalSourceDrops >= HIGH_DROPS_THRESHOLD -> "high_source_drops"
                snapshot.fpsSamples >= MIN_FPS_SAMPLES_FOR_ANOMALY &&
                    snapshot.actualFpsAvgX10 >= 0L &&
                    (snapshot.actualFpsAvgX10 / 10.0) < snapshot.targetFps * LOW_FPS_ANOMALY_RATIO ->
                    "severe_fps_drop"
                snapshot.openToReadyMs >= SLOW_OPEN_THRESHOLD_MS -> "slow_camera_open"
                (snapshot.stopToFileMs.coerceAtLeast(0L) + snapshot.mergeMs) >= SLOW_FINALIZE_THRESHOLD_MS ->
                    "slow_finalize"
                else -> null
            }
        }

        internal fun buildDegradationSummary(snapshot: SessionSnapshot): String {
            return "profile=${snapshot.profile}" +
                " diff=${snapshot.config.cfgDiff}" +
                " soc=${snapshot.soc}" +
                " open=${snapshot.openToReadyMs}ms" +
                " fps=${snapshot.actualFpsAvgX10 / 10.0}/${snapshot.targetFps}" +
                " minFps=${snapshot.actualFpsMinX10 / 10.0}" +
                " drops=${snapshot.totalSourceDrops}" +
                " bp=${snapshot.totalEncoderBackpressure}" +
                " stop=${snapshot.stopToFileMs}ms" +
                " merge=${snapshot.mergeMs}ms" +
                " frozen=${snapshot.uiFrozenFrames}" +
                " thermal=${snapshot.thermalMaxName}"
        }

        internal fun buildAnalyticsParams(snapshot: SessionSnapshot): Map<String, Any> {
            // Strictly <= 25 params (Firebase Analytics limit).
            val params = LinkedHashMap<String, Any>(25)
            params["outcome"] = snapshot.outcome.wireName
            params["profile"] = snapshot.profile
            params["soc"] = snapshot.soc
            params["camera_role"] = snapshot.cameraRoleSummary
            params["fps_range"] = snapshot.selectedFpsRange
            params["target_fps"] = snapshot.targetFps
            params["hold_fps_active"] = snapshot.holdFpsActive
            params["cfg_diff"] = snapshot.config.cfgDiff
            params["bitrate_kbps"] = snapshot.bitrateKbps
            params["open_ready_ms"] = snapshot.openToReadyMs
            params["open_frame_ms"] = snapshot.openToFirstFrameMs
            params["frame_rec_ms"] = snapshot.firstFrameToRecMs
            params["stop_file_ms"] = snapshot.stopToFileMs
            params["merge_ms"] = snapshot.mergeMs
            params["switch_count"] = snapshot.switchCount
            params["switch_max_ms"] = snapshot.maxSwitchMs
            params["fps_avg_x10"] = snapshot.actualFpsAvgX10
            params["fps_min_x10"] = snapshot.actualFpsMinX10
            params["source_drops"] = snapshot.totalSourceDrops
            params["enc_backpressure"] = snapshot.totalEncoderBackpressure
            params["ui_slow_frames"] = snapshot.uiSlowFrames
            params["ui_frozen_frames"] = snapshot.uiFrozenFrames
            params["thermal_max"] = snapshot.thermalMaxName
            params["duration_ms"] = snapshot.finalDurationMs
            params["file_kb"] = snapshot.finalFileKb
            return params
        }

        internal fun buildCrashlyticsExtras(snapshot: SessionSnapshot): Map<String, String> = buildMap {
            put("rv_outcome", snapshot.outcome.wireName)
            put("rv_profile", snapshot.profile)
            put("rv_soc", snapshot.soc)
            put("rv_camera_role", snapshot.cameraRoleSummary)
            put("rv_fps_range", snapshot.selectedFpsRange)
            put("rv_open_ms", snapshot.openToReadyMs.toString())
            put("rv_first_frame_ms", snapshot.openToFirstFrameMs.toString())
            put("rv_stop_ms", snapshot.stopToFileMs.toString())
            put("rv_merge_ms", snapshot.mergeMs.toString())
            put("rv_fps_avg_x10", snapshot.actualFpsAvgX10.toString())
            put("rv_fps_min_x10", snapshot.actualFpsMinX10.toString())
            put("rv_drops", snapshot.totalSourceDrops.toString())
            put("rv_backpressure", snapshot.totalEncoderBackpressure.toString())
            put("rv_ui_frozen", snapshot.uiFrozenFrames.toString())
            put("rv_thermal", snapshot.thermalMaxName)
            put("rv_last_status", snapshot.errorStatusSample.ifEmpty { snapshot.lastStatus })
            put("rv_size", "${snapshot.outputWidth}x${snapshot.outputHeight}")
            putAll(snapshot.config.buildCrashlyticsKeys())
        }
    }
}
