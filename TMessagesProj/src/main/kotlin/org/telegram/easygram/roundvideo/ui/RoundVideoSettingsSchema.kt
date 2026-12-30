/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo.ui

import org.telegram.easygram.roundvideo.RoundVideoPreferences.ABERRATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AE_LOCK
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AE_PRIORITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ANTIBANDING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_AUTO_GAIN_CONTROL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_CHANNELS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_NOISE_SUPPRESSOR
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_SOURCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AWB
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AWB_LOCK
import org.telegram.easygram.roundvideo.RoundVideoPreferences.BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLOR_CORRECTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLOR_TEMPERATURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.CONCURRENT_PREWARM_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DISTORTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DOWNSCALE_FILTER
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EDGE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ENCODER_MAX_COMPLEXITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ENCODER_OPERATING_RATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_STEPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FACE_AWARE_EXPOSURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FACE_AWARE_METERING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.GL_SHARPENING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.HOLD_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.HOT_PIXEL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.INSTANT_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.I_FRAME_INTERVAL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.LIVE_PREVIEW
import org.telegram.easygram.roundvideo.RoundVideoPreferences.LOW_LIGHT_BOOST
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_EXPOSURE_US
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_FOCUS_DISTANCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_ISO
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MAX_DURATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.NOISE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.OPTICAL_STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.OVERSAMPLE_SOURCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.PORTRAIT_BOKEH
import org.telegram.easygram.roundvideo.RoundVideoPreferences.PREVIEW_30_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REAR_GL_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RECORDING_START_DELAY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RIGHT_VERTICAL_CONTROLS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SHADING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TAP_TO_FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TONEMAP
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TORCH_ENABLED
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_BITRATE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_QP_MAX
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ZOOM
import org.telegram.messenger.R

internal enum class RoundVideoSettingRowKind {
    CHECK,
    VALUE,
}

internal data class RoundVideoSettingItem(
    val key: String,
    val titleResId: Int,
    val kind: RoundVideoSettingRowKind,
)

internal data class RoundVideoSettingsSection(
    val headerResId: Int,
    val noteResId: Int,
    val isDurationLimitNote: Boolean = false,
    val includeSizeRiskBanner: Boolean = false,
    val items: List<RoundVideoSettingItem>,
)

/**
 * Exhaustive set of click actions for every [RoundVideoSettingRowKind.VALUE] setting row.
 * Using an enum forces compile-time exhaustiveness in [EasygramRoundVideoSettingsActivity].
 */
internal enum class RoundVideoValueClickAction {
    MODE,
    QUALITY,
    BITRATE,
    FPS,
    MAX_DURATION,
    VIDEO_BITRATE_MODE,
    VIDEO_QP_MAX,
    I_FRAME_INTERVAL,
    EXPOSURE_MODE,
    EXPOSURE_STEPS,
    AE_PRIORITY,
    MANUAL_ISO,
    MANUAL_EXPOSURE_US,
    ANTIBANDING,
    FOCUS,
    MANUAL_FOCUS_DISTANCE,
    ZOOM,
    OPTICAL_STABILIZATION,
    STABILIZATION,
    DOWNSCALE_FILTER,
    GL_SHARPENING,
    NOISE,
    EDGE,
    TONEMAP,
    COLOR_CORRECTION,
    AWB,
    COLOR_TEMPERATURE,
    DISTORTION,
    SHADING,
    ABERRATION,
    HOT_PIXEL,
    AUDIO_SOURCE,
    AUDIO_BITRATE,
    AUDIO_CHANNELS,
    RECORDING_START_DELAY,
    CONCURRENT_PREWARM_FPS,
}

/**
 * Single source of truth for the Video Messages settings layout:
 * - Grouped into 9 logical sections, each with an explanatory footer note.
 * - Within every group, settings are ordered from highest impact on quality/output to lowest.
 * - Pure Kotlin so JVM unit tests can assert completeness, uniqueness, and click-dispatch parity.
 */
internal object RoundVideoSettingsSchema {

    private fun check(key: String, titleResId: Int) =
        RoundVideoSettingItem(key, titleResId, RoundVideoSettingRowKind.CHECK)

    private fun value(key: String, titleResId: Int) =
        RoundVideoSettingItem(key, titleResId, RoundVideoSettingRowKind.VALUE)

    val sections: List<RoundVideoSettingsSection> = listOf(
        // 1. Preview & Mode
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderPreviewMode,
            noteResId = R.string.RVGroupNotePreviewMode,
            includeSizeRiskBanner = true,
            items = listOf(
                check(LIVE_PREVIEW, R.string.RVLivePreview),
                value(MODE, R.string.RVMode),
            ),
        ),
        // 2. Video Quality & Duration (highest impact on sharpness, smoothness, file size)
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderVideoQuality,
            noteResId = R.string.RVGroupNoteVideoQuality,
            isDurationLimitNote = true,
            items = listOf(
                value(QUALITY, R.string.RVQuality),
                value(BITRATE, R.string.RVBitrate),
                value(FPS, R.string.RVFps),
                value(MAX_DURATION, R.string.RVDuration),
            ),
        ),
        // 3. Video Encoder (H.264 / AVC compression fidelity & stability)
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderEncoder,
            noteResId = R.string.RVGroupNoteEncoder,
            items = listOf(
                value(VIDEO_BITRATE_MODE, R.string.RVVideoBitrateMode),
                value(I_FRAME_INTERVAL, R.string.RVIFrameInterval),
                check(ENCODER_OPERATING_RATE, R.string.RVEncoderOperatingRate),
            ),
        ),
        // 4. Light & Exposure (brightness, low-light noise, motion blur, flicker)
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderLightExposure,
            noteResId = R.string.RVGroupNoteLightExposure,
            items = listOf(
                value(EXPOSURE_MODE, R.string.RVExposureMode),
                value(EXPOSURE_STEPS, R.string.RVExposureSteps),
                check(LOW_LIGHT_BOOST, R.string.RVLowLight),
                check(TORCH_ENABLED, R.string.RVTorchEnabled),
                check(HOLD_FPS, R.string.RVHoldFps),
                value(AE_PRIORITY, R.string.RVAePriority),
                value(MANUAL_ISO, R.string.RVIso),
                value(MANUAL_EXPOSURE_US, R.string.RVShutter),
                check(AE_LOCK, R.string.RVAeLock),
                value(ANTIBANDING, R.string.RVAntibanding),
            ),
        ),
        // 5. Focus & Zoom (subject sharpness, face tracking, tap focus, framing)
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderFocusZoom,
            noteResId = R.string.RVGroupNoteFocusZoom,
            items = listOf(
                value(FOCUS, R.string.RVFocus),
                check(FACE_AWARE_METERING, R.string.RVFaceAwareMetering),
                check(FACE_AWARE_EXPOSURE, R.string.RVFaceAwareExposure),
                check(TAP_TO_FOCUS, R.string.RVTapToFocus),
                value(MANUAL_FOCUS_DISTANCE, R.string.RVFocusDistance),
                value(ZOOM, R.string.RVZoom),
                check(REAR_GL_ZOOM, R.string.RVRearGlZoom),
                check(INSTANT_ZOOM, R.string.RVInstantZoom),
            ),
        ),
        // 6. Stabilization & Frame Effects (OIS/EIS, bokeh, OpenGL downscaling & CAS)
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderStabilizationEffects,
            noteResId = R.string.RVGroupNoteStabilizationEffects,
            items = listOf(
                value(OPTICAL_STABILIZATION, R.string.RVOpticalStabilization),
                value(STABILIZATION, R.string.RVStabilization),
                check(PORTRAIT_BOKEH, R.string.RVPortraitBokeh),
            ),
        ),
        // 7. Color & Camera ISP (ISP noise, edges, contrast, white balance, lens corrections)
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderColorIsp,
            noteResId = R.string.RVGroupNoteColorIsp,
            items = listOf(
                value(NOISE, R.string.RVNoise),
                value(EDGE, R.string.RVEdge),
                value(TONEMAP, R.string.RVTonemap),
                value(COLOR_CORRECTION, R.string.RVColorCorrection),
                value(AWB, R.string.RVAwb),
                value(COLOR_TEMPERATURE, R.string.RVColorTemperature),
                check(AWB_LOCK, R.string.RVAwbLock),
                value(DISTORTION, R.string.RVDistortion),
                value(SHADING, R.string.RVShading),
                value(ABERRATION, R.string.RVAberration),
                value(HOT_PIXEL, R.string.RVHotPixel),
            ),
        ),
        // 8. Audio (mic source, bitrate, channels, voice effects)
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderAudio,
            noteResId = R.string.RVGroupNoteAudio,
            items = listOf(
                value(AUDIO_SOURCE, R.string.RVAudioSource),
                value(AUDIO_BITRATE, R.string.RVAudioBitrate),
                value(AUDIO_CHANNELS, R.string.RVAudioChannels),
                check(AUDIO_NOISE_SUPPRESSOR, R.string.RVAudioNoiseSuppressor),
                check(AUDIO_AUTO_GAIN_CONTROL, R.string.RVAudioAutoGainControl),
            ),
        ),
        // 9. Camera & Startup (start smoothness, prewarm switch speed, remembered camera)
        RoundVideoSettingsSection(
            headerResId = R.string.RVHeaderCameraStartup,
            noteResId = R.string.RVGroupNoteCameraStartup,
            items = listOf(
                value(RECORDING_START_DELAY, R.string.RVStartDelay),
                check(ENABLE_CONCURRENT_PREWARM, R.string.RVEnableConcurrentPrewarm),
                value(CONCURRENT_PREWARM_FPS, R.string.RVConcurrentPrewarmFps),
                check(REMEMBER_LAST_CAMERA, R.string.RVRememberCamera),
                check(RIGHT_VERTICAL_CONTROLS, R.string.RVRightVerticalControls),
                check(PREVIEW_30_FPS, R.string.RVPreview30Fps),
            ),
        ),
    )

    val allItems: List<RoundVideoSettingItem> = sections.flatMap { it.items }

    /**
     * Heavy / low-ROI GPU and encoder preferences intentionally hidden from the Easygram UI.
     * Their fixed bit-positions remain in [org.telegram.easygram.roundvideo.RoundVideoSettingsCodec]
     * for EGV1 code compatibility, while Easygram always normalizes them to safe defaults.
     */
    val HIDDEN_LEGACY_KEYS: Set<String> = setOf(
        OVERSAMPLE_SOURCE,
        VIDEO_QP_MAX,
        ENCODER_MAX_COMPLEXITY,
        DOWNSCALE_FILTER,
        GL_SHARPENING,
    )

    fun valueClickActionFor(key: String?): RoundVideoValueClickAction? = when (key) {
        MODE -> RoundVideoValueClickAction.MODE
        QUALITY -> RoundVideoValueClickAction.QUALITY
        BITRATE -> RoundVideoValueClickAction.BITRATE
        FPS -> RoundVideoValueClickAction.FPS
        MAX_DURATION -> RoundVideoValueClickAction.MAX_DURATION
        VIDEO_BITRATE_MODE -> RoundVideoValueClickAction.VIDEO_BITRATE_MODE
        VIDEO_QP_MAX -> RoundVideoValueClickAction.VIDEO_QP_MAX
        I_FRAME_INTERVAL -> RoundVideoValueClickAction.I_FRAME_INTERVAL
        EXPOSURE_MODE -> RoundVideoValueClickAction.EXPOSURE_MODE
        EXPOSURE_STEPS -> RoundVideoValueClickAction.EXPOSURE_STEPS
        AE_PRIORITY -> RoundVideoValueClickAction.AE_PRIORITY
        MANUAL_ISO -> RoundVideoValueClickAction.MANUAL_ISO
        MANUAL_EXPOSURE_US -> RoundVideoValueClickAction.MANUAL_EXPOSURE_US
        ANTIBANDING -> RoundVideoValueClickAction.ANTIBANDING
        FOCUS -> RoundVideoValueClickAction.FOCUS
        MANUAL_FOCUS_DISTANCE -> RoundVideoValueClickAction.MANUAL_FOCUS_DISTANCE
        ZOOM -> RoundVideoValueClickAction.ZOOM
        OPTICAL_STABILIZATION -> RoundVideoValueClickAction.OPTICAL_STABILIZATION
        STABILIZATION -> RoundVideoValueClickAction.STABILIZATION
        DOWNSCALE_FILTER -> RoundVideoValueClickAction.DOWNSCALE_FILTER
        GL_SHARPENING -> RoundVideoValueClickAction.GL_SHARPENING
        NOISE -> RoundVideoValueClickAction.NOISE
        EDGE -> RoundVideoValueClickAction.EDGE
        TONEMAP -> RoundVideoValueClickAction.TONEMAP
        COLOR_CORRECTION -> RoundVideoValueClickAction.COLOR_CORRECTION
        AWB -> RoundVideoValueClickAction.AWB
        COLOR_TEMPERATURE -> RoundVideoValueClickAction.COLOR_TEMPERATURE
        DISTORTION -> RoundVideoValueClickAction.DISTORTION
        SHADING -> RoundVideoValueClickAction.SHADING
        ABERRATION -> RoundVideoValueClickAction.ABERRATION
        HOT_PIXEL -> RoundVideoValueClickAction.HOT_PIXEL
        AUDIO_SOURCE -> RoundVideoValueClickAction.AUDIO_SOURCE
        AUDIO_BITRATE -> RoundVideoValueClickAction.AUDIO_BITRATE
        AUDIO_CHANNELS -> RoundVideoValueClickAction.AUDIO_CHANNELS
        RECORDING_START_DELAY -> RoundVideoValueClickAction.RECORDING_START_DELAY
        CONCURRENT_PREWARM_FPS -> RoundVideoValueClickAction.CONCURRENT_PREWARM_FPS
        else -> null
    }
}
