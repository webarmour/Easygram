/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.telemetry

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RoundVideoSessionMetricsTest {

    private lateinit var sink: RecordingTelemetrySink
    private var nowMs = 1_000L
    private lateinit var poster: FakeMainPoster

    @Before
    fun setUp() {
        sink = RecordingTelemetrySink()
        EasygramTelemetry.registerSink(sink, initiallyEnabled = true)
        nowMs = 1_000L
        poster = FakeMainPoster()
    }

    @After
    fun tearDown() {
        EasygramTelemetry.resetForTest()
    }

    @Test
    fun monotonicDelta_handlesResetsAfterSwitchOrResume() {
        assertEquals(3L, RoundVideoSessionMetrics.computeMonotonicDelta(-1L, 3L))
        assertEquals(2L, RoundVideoSessionMetrics.computeMonotonicDelta(3L, 5L))
        assertEquals(0L, RoundVideoSessionMetrics.computeMonotonicDelta(5L, 5L))
        // Counter reset to 1 on a new camera/segment adds 1 rather than dropping history.
        assertEquals(1L, RoundVideoSessionMetrics.computeMonotonicDelta(5L, 1L))
    }

    @Test
    fun suspiciousStatus_detectsFailuresAndIgnoresNormalStates() {
        assertTrue(RoundVideoSessionMetrics.isSuspiciousStatus("Camera error: device in use"))
        assertTrue(RoundVideoSessionMetrics.isSuspiciousStatus("Encoder fallback to software"))
        assertTrue(RoundVideoSessionMetrics.isSuspiciousStatus("Camera disconnected"))
        assertFalse(RoundVideoSessionMetrics.isSuspiciousStatus("Recording"))
        assertFalse(RoundVideoSessionMetrics.isSuspiciousStatus("Ready"))
        assertFalse(RoundVideoSessionMetrics.isSuspiciousStatus(""))
    }

    @Test
    fun happyPathSession_recordsTimingsLiveMetricsTracesAndZeroNonFatals() {
        val metrics = RoundVideoSessionMetrics(clockMs = { nowMs }, mainPoster = poster)
        metrics.startSessionForTest(targetFps = 60, soc = "SM8650")

        nowMs += 320L
        metrics.onCameraReady()
        nowMs += 80L
        metrics.onFirstPreviewFrame()
        nowMs += 200L
        metrics.onRecordingStartRequested()
        nowMs += 60L
        metrics.onRecordingStarted(resumed = false)

        for (i in 0 until 6) {
            metrics.recordLiveSampleForTest(
                actualFps = 58.0 + (i % 2),
                exposureMs = 8.5,
                iso = 200,
                lowLightBoost = false,
                rawSourceDrops = if (i < 3) 1L else 2L,
                rawEncoderBackpressure = 0L,
                isRecording = true,
            )
        }

        nowMs += 5_000L
        metrics.onStopRequested(RoundVideoSessionMetrics.StopAction.SEND)
        nowMs += 210L
        metrics.onRecordingFileReceived(fileSizeBytes = 1_024_000L, durationMs = 5_000L, isPause = false)
        metrics.onSessionFinished(
            outcome = RoundVideoSessionMetrics.Outcome.SENT,
            finalFileBytes = 1_024_000L,
            finalDurationMs = 5_000L,
            outputWidth = 640,
            outputHeight = 640,
        )
        // Idempotent duplicate call must not emit a second event.
        metrics.onSessionFinished(outcome = RoundVideoSessionMetrics.Outcome.CANCELLED_RECORDING)

        assertTrue("Healthy session must not emit non-fatals", sink.exceptions.isEmpty())
        assertEquals(2, sink.events.size)
        val (eventName, params) = sink.events[0]
        assertEquals(RoundVideoSessionMetrics.EVENT_ROUND_VIDEO_SESSION, eventName)
        assertTrue(params.size <= EasygramTelemetry.MAX_EVENT_PARAMS)
        assertEquals("sent", params["outcome"])
        assertEquals("default", params["cfg_diff"])
        assertEquals(320L, params["open_ready_ms"])
        assertEquals(400L, params["open_frame_ms"])
        assertEquals(260L, params["frame_rec_ms"])
        assertEquals(210L, params["stop_file_ms"])
        assertEquals(2L, params["source_drops"])
        assertEquals(0L, params["enc_backpressure"])
        assertEquals(585L, params["fps_avg_x10"])
        assertEquals(580L, params["fps_min_x10"])
        assertEquals(1000L, params["file_kb"])

        val (cfgEventName, cfgParams) = sink.events[1]
        assertEquals(RoundVideoConfigSnapshot.EVENT_ROUND_VIDEO_CONFIG, cfgEventName)
        assertTrue(cfgParams.size <= EasygramTelemetry.MAX_EVENT_PARAMS)
        assertEquals("sent", cfgParams["outcome"])
        assertEquals("none", cfgParams["anomaly"])
        assertEquals("SM8650", cfgParams["soc"])
        assertEquals("default", cfgParams["cfg_diff"])

        assertEquals("default", sink.customKeys["rv_cfg_diff"])
        assertTrue(sink.customKeys.containsKey("rv_cfg_video"))
        assertTrue(sink.customKeys.containsKey("rv_cfg_light"))
        assertTrue(sink.customKeys.containsKey("rv_cfg_isp"))

        val sessionTrace = sink.traces.first { it.name == RoundVideoSessionMetrics.TRACE_SESSION }
        assertEquals(1, sessionTrace.stopCount)
        assertEquals(5, sessionTrace.attributes.size)
        assertEquals("sent", sessionTrace.attributes["outcome"])
        assertEquals("SM8650", sessionTrace.attributes["soc"])
        assertFalse(RoundVideoSessionMetrics.isAnySessionActive())
    }

    @Test
    fun severeFpsDropOnSentVideo_emitsDegradationNonFatal() {
        val metrics = RoundVideoSessionMetrics(clockMs = { nowMs }, mainPoster = poster)
        metrics.startSessionForTest(targetFps = 60, soc = "Exynos2200")
        nowMs += 300L
        metrics.onCameraReady()
        metrics.onFirstPreviewFrame()
        metrics.onRecordingStartRequested()
        metrics.onRecordingStarted(resumed = false)

        repeat(6) {
            metrics.recordLiveSampleForTest(
                actualFps = 22.0,
                exposureMs = 33.0,
                iso = 1600,
                lowLightBoost = true,
                rawSourceDrops = 0L,
                rawEncoderBackpressure = 0L,
                isRecording = true,
            )
        }

        metrics.onStopRequested(RoundVideoSessionMetrics.StopAction.SEND)
        nowMs += 150L
        metrics.onRecordingFileReceived(512_000L, 4_000L, isPause = false)
        metrics.onSessionFinished(
            outcome = RoundVideoSessionMetrics.Outcome.SENT,
            finalFileBytes = 512_000L,
            finalDurationMs = 4_000L,
            outputWidth = 640,
            outputHeight = 640,
        )

        assertEquals(1, sink.exceptions.size)
        val ex = sink.exceptions.single() as RoundVideoDegradationException
        assertEquals("severe_fps_drop", ex.anomalyType)
        val cfgEvent = sink.events.first { it.first == RoundVideoConfigSnapshot.EVENT_ROUND_VIDEO_CONFIG }
        assertEquals("severe_fps_drop", cfgEvent.second["anomaly"])
    }

    @Test
    fun openTimeoutWatchdog_reclassifiesEarlyCancelAsOpenTimeoutFailure() {
        val metrics = RoundVideoSessionMetrics(clockMs = { nowMs }, mainPoster = poster)
        metrics.startSessionForTest(targetFps = 30)

        // Fire the scheduled open timeout watchdog without ever receiving onCameraReady().
        nowMs += RoundVideoSessionMetrics.OPEN_TIMEOUT_MS
        poster.runAllDue()

        metrics.onSessionFinished(outcome = RoundVideoSessionMetrics.Outcome.CANCELLED_EARLY)

        assertEquals(2, sink.events.size)
        assertEquals("error_open_timeout", sink.events[0].second["outcome"])
        assertEquals("error_open_timeout", sink.events[1].second["outcome"])
        assertEquals(1, sink.exceptions.size)
        val ex = sink.exceptions.single() as RoundVideoFailureException
        assertEquals("error_open_timeout", ex.code)
    }

    @Test
    fun stopTimeoutWatchdog_reportsImmediatelyWithoutDuplicatingOnLateCancel() {
        val metrics = RoundVideoSessionMetrics(clockMs = { nowMs }, mainPoster = poster)
        metrics.startSessionForTest(targetFps = 60)
        nowMs += 200L
        metrics.onCameraReady()
        nowMs += 200L
        metrics.onFirstPreviewFrame()
        metrics.onRecordingStartRequested()
        metrics.onRecordingStarted(resumed = false)
        metrics.onStopRequested(RoundVideoSessionMetrics.StopAction.SEND)

        nowMs += RoundVideoSessionMetrics.STOP_TIMEOUT_MS
        poster.runAllDue()
        assertEquals(1, sink.exceptions.size)
        assertEquals("error_stop_timeout", (sink.exceptions.single() as RoundVideoFailureException).code)

        // User eventually closes UI -> must not duplicate the stop_timeout non-fatal.
        metrics.onSessionFinished(outcome = RoundVideoSessionMetrics.Outcome.CANCELLED_RECORDING)
        assertEquals(1, sink.exceptions.size)
        assertEquals("error_stop_timeout", sink.events[0].second["outcome"])
        assertEquals("error_stop_timeout", sink.events[1].second["outcome"])
    }

    @Test
    fun maxFileSizeReached_marksOutcomeAsSentSizeCapAndPreservesAnomalyCheck() {
        val metrics = RoundVideoSessionMetrics(clockMs = { nowMs }, mainPoster = poster)
        metrics.startSessionForTest(targetFps = 60, soc = "SM8650")
        nowMs += 200L
        metrics.onCameraReady()
        metrics.onFirstPreviewFrame()
        metrics.onRecordingStartRequested()
        metrics.onRecordingStarted(resumed = false)

        metrics.onMaxFileSizeReached()
        metrics.onStopRequested(RoundVideoSessionMetrics.StopAction.SEND)
        nowMs += 150L
        metrics.onRecordingFileReceived(fileSizeBytes = 11_600_000L, durationMs = 24_000L, isPause = false)
        metrics.onSessionFinished(
            outcome = RoundVideoSessionMetrics.Outcome.SENT,
            finalFileBytes = 11_600_000L,
            finalDurationMs = 24_000L,
            outputWidth = 640,
            outputHeight = 640,
        )

        assertEquals(true, sink.customKeys["rv_size_capped"])
        assertEquals("sent_size_cap", sink.events[0].second["outcome"])
        assertEquals("sent_size_cap", sink.events[1].second["outcome"])
        assertTrue(sink.exceptions.isEmpty())
    }

    @Test
    fun detectPerformanceAnomaly_prioritizesFrozenFramesAndEncoderBackpressure() {
        val base = RoundVideoSessionMetrics.SessionSnapshot(
            outcome = RoundVideoSessionMetrics.Outcome.SENT,
            profile = "custom_max_60_h",
            soc = "SM8650",
            modeLabel = "custom",
            qualityLabel = "max",
            targetFps = 60,
            holdFpsRequested = true,
            holdFpsActive = true,
            bitrateKbps = 2000,
            startDelayMs = 200L,
            prewarmEnabled = false,
            faceMeteringEnabled = true,
            selectedFpsRange = "60-60",
            cameraRoleSummary = "front",
            openToReadyMs = 400L,
            openToFirstFrameMs = 450L,
            firstFrameToRecMs = 220L,
            switchCount = 0,
            maxSwitchMs = 0L,
            stopToFileMs = 200L,
            mergeMs = 0L,
            segmentCount = 1,
            pauseCount = 0,
            actualFpsAvgX10 = 595L,
            actualFpsMinX10 = 580L,
            fpsSamples = 10,
            lowFpsSamples = 0,
            totalSourceDrops = 0L,
            totalEncoderBackpressure = 0L,
            avgExposureMsX10 = 80L,
            avgIso = 200L,
            lowLightBoostActive = false,
            uiTotalFrames = 300L,
            uiSlowFrames = 2L,
            uiFrozenFrames = 0L,
            thermalMaxName = "none",
            thermalMaxLevel = 0,
            finalDurationMs = 5000L,
            finalFileKb = 1000L,
            outputWidth = 640,
            outputHeight = 640,
            openTimedOut = false,
            startTimedOut = false,
            stopTimedOut = false,
            lastStatus = "Ready",
            errorStatusSample = "",
            config = RoundVideoConfigSnapshot.defaultForTest(),
        )
        assertNull(RoundVideoSessionMetrics.detectPerformanceAnomaly(base))
        assertEquals("ui_frozen_frame", RoundVideoSessionMetrics.detectPerformanceAnomaly(base.copy(uiFrozenFrames = 1L)))
        assertEquals(
            "encoder_backpressure",
            RoundVideoSessionMetrics.detectPerformanceAnomaly(base.copy(totalEncoderBackpressure = 5L)),
        )
        assertEquals(
            "high_source_drops",
            RoundVideoSessionMetrics.detectPerformanceAnomaly(base.copy(totalSourceDrops = 15L)),
        )
        assertEquals(
            "slow_camera_open",
            RoundVideoSessionMetrics.detectPerformanceAnomaly(base.copy(openToReadyMs = 2500L)),
        )
        assertEquals(
            "slow_finalize",
            RoundVideoSessionMetrics.detectPerformanceAnomaly(base.copy(stopToFileMs = 1500L, mergeMs = 1600L)),
        )
    }

    private class FakeMainPoster : RoundVideoSessionMetrics.MainPoster {
        private val pending = ArrayList<Runnable>()

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            pending.add(runnable)
        }

        override fun removeCallbacks(runnable: Runnable) {
            pending.removeAll { it === runnable }
        }

        override fun post(runnable: Runnable) {
            runnable.run()
        }

        fun runAllDue() {
            val copy = ArrayList(pending)
            pending.clear()
            copy.forEach { it.run() }
        }
    }
}
