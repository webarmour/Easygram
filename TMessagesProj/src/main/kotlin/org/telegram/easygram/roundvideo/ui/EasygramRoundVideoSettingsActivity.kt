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
import android.content.DialogInterface
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.webarmour.videomessagerecorder.RecordingMode
import io.github.webarmour.videomessagerecorder.camera.AberrationCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.AePrioritySetting
import io.github.webarmour.videomessagerecorder.camera.AntibandingSetting
import io.github.webarmour.videomessagerecorder.camera.AudioSourceSetting
import io.github.webarmour.videomessagerecorder.camera.AwbSetting
import io.github.webarmour.videomessagerecorder.camera.CameraRole
import io.github.webarmour.videomessagerecorder.camera.ColorCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.DistortionCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.DownscaleFilterSetting
import io.github.webarmour.videomessagerecorder.camera.EdgeSetting
import io.github.webarmour.videomessagerecorder.camera.ExposureMode
import io.github.webarmour.videomessagerecorder.camera.FocusSetting
import io.github.webarmour.videomessagerecorder.camera.HotPixelSetting
import io.github.webarmour.videomessagerecorder.camera.NoiseReductionSetting
import io.github.webarmour.videomessagerecorder.camera.OpticalStabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.RecordingConfig
import io.github.webarmour.videomessagerecorder.camera.ShadingSetting
import io.github.webarmour.videomessagerecorder.camera.StabilizationSetting
import io.github.webarmour.videomessagerecorder.camera.TonemapSetting
import io.github.webarmour.videomessagerecorder.camera.VideoBitrateModeSetting
import org.telegram.easygram.roundvideo.RoundVideoCameraSupport
import org.telegram.easygram.roundvideo.RoundVideoCameraSupportQuery
import org.telegram.easygram.roundvideo.RoundVideoPreferences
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
import org.telegram.easygram.roundvideo.RoundVideoPreferences.QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REAR_GL_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RECORDING_START_DELAY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SHADING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TONEMAP
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_BITRATE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.VIDEO_QP_MAX
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ZOOM
import org.telegram.easygram.roundvideo.RoundVideoSizeLimitRiskAnalyzer
import org.telegram.easygram.roundvideo.SizeLimitRiskAssessment
import org.telegram.easygram.roundvideo.SizeLimitRiskLevel
import org.telegram.easygram.roundvideo.asQuery
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.HeaderCell
import org.telegram.ui.Cells.RadioCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import kotlin.math.roundToInt

/** Easygram: all video-note controls in native Telegram settings cells (API 28+). */
open class EasygramRoundVideoSettingsActivity : BaseFragment() {

    private class Row(
        val type: Int,
        val key: String?,
        val title: String,
    )

    private val rows = ArrayList<Row>()
    private var listView: RecyclerListView? = null
    private var adapter: ListAdapter? = null
    private var cameraSupport: RoundVideoCameraSupport? = null
    private var cameraSupportQuery: RoundVideoCameraSupportQuery? = null
    private val automaticConfig: RecordingConfig = RecordingMode.Auto.preferredConfig

    private var previewEnabled: Boolean = false
    private var pendingPreviewAfterPermission: Boolean = false
    private var floatingPreviewView: RoundVideoFloatingPreviewView? = null
    private var previewController: RoundVideoLivePreviewController? = null
    private var currentSizeRisk: SizeLimitRiskAssessment = SizeLimitRiskAssessment.none()

    private fun automatic(): Boolean {
        val context = parentActivity ?: return false
        return RoundVideoPreferences.isAutomatic(context)
    }

    private fun recomputeSizeRisk(context: Context?): SizeLimitRiskAssessment {
        val ctx = context ?: return SizeLimitRiskAssessment.none()
        return RoundVideoSizeLimitRiskAnalyzer.analyze(ctx)
    }

    private fun getString(resource: Int): String = LocaleController.getString(resource)

    private fun addHeader(title: String) {
        rows.add(Row(HEADER, null, title))
    }

    private fun addValue(key: String, title: String) {
        rows.add(Row(VALUE, key, title))
    }

    private fun addCheck(key: String, title: String) {
        rows.add(Row(CHECK, key, title))
    }

    private fun createRows() {
        rows.clear()
        addHeader(getString(R.string.RVHeaderPreview))
        addCheck(LIVE_PREVIEW, getString(R.string.RVLivePreview))
        addHeader(getString(R.string.RVHeaderMode))
        addValue(MODE, getString(R.string.RVMode))
        if (currentSizeRisk.hasWarning) {
            rows.add(Row(WARNING, SIZE_RISK_WARNING, ""))
        }
        addHeader(getString(R.string.RVHeaderCamera))
        addCheck(REMEMBER_LAST_CAMERA, getString(R.string.RVRememberCamera))
        addHeader(getString(R.string.RVHeaderPrewarm))
        addCheck(ENABLE_CONCURRENT_PREWARM, getString(R.string.RVEnableConcurrentPrewarm))
        addValue(CONCURRENT_PREWARM_FPS, getString(R.string.RVConcurrentPrewarmFps))
        addHeader(getString(R.string.RVHeaderVideoQuality))
        addValue(QUALITY, getString(R.string.RVQuality))
        addValue(FPS, getString(R.string.RVFps))
        addValue(BITRATE, getString(R.string.RVBitrate))
        addCheck(OVERSAMPLE_SOURCE, getString(R.string.RVOversampleSource))
        addHeader(getString(R.string.RVHeaderDuration))
        addValue(MAX_DURATION, getString(R.string.RVDuration))
        rows.add(Row(NOTE, LIMIT_INFO, ""))
        addHeader(getString(R.string.RVHeaderLightFocus))
        addCheck(LOW_LIGHT_BOOST, getString(R.string.RVLowLight))
        addCheck(HOLD_FPS, getString(R.string.RVHoldFps))
        addValue(AE_PRIORITY, getString(R.string.RVAePriority))
        addValue(EXPOSURE_MODE, getString(R.string.RVExposureMode))
        addCheck(AE_LOCK, getString(R.string.RVAeLock))
        addCheck(AWB_LOCK, getString(R.string.RVAwbLock))
        addCheck(FACE_AWARE_METERING, getString(R.string.RVFaceAwareMetering))
        addCheck(FACE_AWARE_EXPOSURE, getString(R.string.RVFaceAwareExposure))
        addValue(EXPOSURE_STEPS, getString(R.string.RVExposureSteps))
        addValue(AWB, getString(R.string.RVAwb))
        addValue(FOCUS, getString(R.string.RVFocus))
        addValue(MANUAL_ISO, getString(R.string.RVIso))
        addValue(MANUAL_EXPOSURE_US, getString(R.string.RVShutter))
        addValue(MANUAL_FOCUS_DISTANCE, getString(R.string.RVFocusDistance))
        addValue(ANTIBANDING, getString(R.string.RVAntibanding))
        addValue(ZOOM, getString(R.string.RVZoom))
        addHeader(getString(R.string.RVHeaderProcessing))
        addCheck(REAR_GL_ZOOM, getString(R.string.RVRearGlZoom))
        addValue(DOWNSCALE_FILTER, getString(R.string.RVDownscaleFilter))
        addValue(GL_SHARPENING, getString(R.string.RVGlSharpening))
        addValue(NOISE, getString(R.string.RVNoise))
        addValue(STABILIZATION, getString(R.string.RVStabilization))
        addValue(OPTICAL_STABILIZATION, getString(R.string.RVOpticalStabilization))
        addValue(EDGE, getString(R.string.RVEdge))
        addValue(COLOR_CORRECTION, getString(R.string.RVColorCorrection))
        addValue(TONEMAP, getString(R.string.RVTonemap))
        addValue(HOT_PIXEL, getString(R.string.RVHotPixel))
        addValue(SHADING, getString(R.string.RVShading))
        addValue(DISTORTION, getString(R.string.RVDistortion))
        addValue(ABERRATION, getString(R.string.RVAberration))
        addValue(COLOR_TEMPERATURE, getString(R.string.RVColorTemperature))
        addHeader(getString(R.string.RVHeaderEncoder))
        addValue(I_FRAME_INTERVAL, getString(R.string.RVIFrameInterval))
        addValue(VIDEO_BITRATE_MODE, getString(R.string.RVVideoBitrateMode))
        addCheck(ENCODER_MAX_COMPLEXITY, getString(R.string.RVEncoderMaxComplexity))
        addCheck(ENCODER_OPERATING_RATE, getString(R.string.RVEncoderOperatingRate))
        addValue(VIDEO_QP_MAX, getString(R.string.RVVideoQpMax))
        addHeader(getString(R.string.RVHeaderAudio))
        addValue(AUDIO_SOURCE, getString(R.string.RVAudioSource))
        addValue(AUDIO_CHANNELS, getString(R.string.RVAudioChannels))
        addValue(AUDIO_BITRATE, getString(R.string.RVAudioBitrate))
        addCheck(AUDIO_NOISE_SUPPRESSOR, getString(R.string.RVAudioNoiseSuppressor))
        addCheck(AUDIO_AUTO_GAIN_CONTROL, getString(R.string.RVAudioAutoGainControl))
        addHeader(getString(R.string.RVHeaderStart))
        addValue(RECORDING_START_DELAY, getString(R.string.RVStartDelay))
        rows.add(Row(ACTION, RESET, getString(R.string.RVReset)))
        rows.add(Row(NOTE, INFO, getString(R.string.RVInfo)))
    }

    private fun prefs(): SharedPreferences {
        val context = parentActivity
        return context.applicationContext.getSharedPreferences(RoundVideoPreferences.PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun createView(context: Context): View {
        val support = RoundVideoCameraSupport(context)
        cameraSupport = support
        cameraSupportQuery = support.asQuery()
        // Ensure defaults exist and clamp any unsupported preferences to this device's capabilities.
        RoundVideoPreferences.recordingStartDelayMs(context)
        RoundVideoPreferences.sanitizePreferences(context, support)
        currentSizeRisk = recomputeSizeRisk(context)
        createRows()
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(getString(R.string.EasygramVideoMessagesTitle))
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) finishFragment()
            }
        })

        val frameLayout = FrameLayout(context).apply {
            setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray))
            clipChildren = false
        }
        fragmentView = frameLayout

        val recycler = RecyclerListView(context)
        recycler.setSections()
        recycler.clipToPadding = false
        actionBar.setAdaptiveBackground(recycler)
        recycler.layoutManager = LinearLayoutManager(context)
        recycler.isVerticalScrollBarEnabled = false
        val listAdapter = ListAdapter(context)
        adapter = listAdapter
        recycler.adapter = listAdapter
        recycler.setOnItemClickListener { _, position -> onRowClicked(position) }
        listView = recycler
        frameLayout.addView(
            recycler,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()),
        )

        val floating = RoundVideoFloatingPreviewView(
            context = context,
            resourcesProvider = resourceProvider,
            onSwitchCamera = { previewController?.switchCamera() },
            onClose = { setLivePreviewEnabled(false) },
        ).apply {
            visibility = View.GONE
            setSwitchCameraState(
                visible = support.hasMultipleCameras(),
                enabled = false,
            )
        }
        floatingPreviewView = floating
        previewController = RoundVideoLivePreviewController(
            context = context,
            textureView = floating.textureView,
            onStateChanged = ::renderPreviewState,
        )
        frameLayout.addView(
            floating,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            ),
        )
        return fragmentView
    }

    private fun renderPreviewState(state: LivePreviewState) {
        val floating = floatingPreviewView ?: return
        val loading = !state.cameraReady || state.isBusy || state.isSwitchingCamera || !state.firstFrameRendered
        floating.setLoading(loading)

        val canSwitch = (cameraSupport?.hasMultipleCameras() == true) &&
            (state.cameraSwitchAvailable || !state.cameraReady)
        val switchEnabled = state.cameraReady && !state.isBusy && !state.isSwitchingCamera
        floating.setSwitchCameraState(visible = canSwitch, enabled = switchEnabled)

        val statusText = when {
            !state.running -> ""
            !state.cameraReady && !state.firstFrameRendered -> getString(R.string.RVPreviewStarting)
            state.isBusy || state.isSwitchingCamera -> getString(R.string.RVPreviewReconfiguring)
            else -> buildLiveMetricsLabel(state)
        }
        floating.setStatusText(statusText)
    }

    private fun buildLiveMetricsLabel(state: LivePreviewState): String {
        val parts = ArrayList<String>(4)
        parts.add(
            if (state.activeCameraRole == CameraRole.REAR_WIDE) {
                getString(R.string.RVPreviewRearCamera)
            } else {
                getString(R.string.RVPreviewFrontCamera)
            },
        )
        if (state.outputWidth > 0 && state.outputHeight > 0) {
            parts.add("${state.outputWidth}×${state.outputHeight}")
        }
        val fpsValue = state.actualFps?.takeIf { it > 0.5 }?.roundToInt() ?: state.targetFps
        if (fpsValue > 0) {
            parts.add("$fpsValue FPS")
        }
        val iso = state.iso
        if (iso != null && iso > 0) {
            parts.add("ISO $iso")
        }
        return parts.joinToString(" · ")
    }

    private fun updateListTopClearance(enabled: Boolean) {
        val recycler = listView ?: return
        val topPadding = if (enabled) floatingPreviewView?.initialReservedTopPx ?: 0 else 0
        if (recycler.paddingTop != topPadding) {
            recycler.setPadding(recycler.paddingLeft, topPadding, recycler.paddingRight, recycler.paddingBottom)
            if (enabled) {
                recycler.scrollToPosition(0)
            }
        }
    }

    private fun setLivePreviewEnabled(enabled: Boolean) {
        if (!enabled) {
            previewEnabled = false
            pendingPreviewAfterPermission = false
            previewController?.stop()
            floatingPreviewView?.visibility = View.GONE
            updateListTopClearance(false)
            refresh()
            return
        }
        if (Build.VERSION.SDK_INT < 28 || cameraSupport?.rowAvailable(LIVE_PREVIEW) != true) {
            return
        }
        val activity = parentActivity ?: return
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingPreviewAfterPermission = true
            activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA_PERMISSION)
            return
        }
        previewEnabled = true
        pendingPreviewAfterPermission = false
        floatingPreviewView?.visibility = View.VISIBLE
        floatingPreviewView?.resetPositionToTopCenter()
        updateListTopClearance(true)
        previewController?.start()
        refresh()
    }

    private fun notifyPreviewSettingsChanged(changedKey: String?) {
        if (previewEnabled) {
            previewController?.applySettingsChange(changedKey)
        }
    }

    override fun onRequestPermissionsResultFragment(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        if (requestCode != REQUEST_CAMERA_PERMISSION) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (granted && pendingPreviewAfterPermission) {
            setLivePreviewEnabled(true)
        } else {
            pendingPreviewAfterPermission = false
            previewEnabled = false
            floatingPreviewView?.visibility = View.GONE
            updateListTopClearance(false)
            refresh()
            BulletinFactory.of(this)
                .createErrorBulletin(getString(R.string.RVPreviewPermissionRequired))
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        if (previewEnabled) {
            val activity = parentActivity
            if (activity != null &&
                Build.VERSION.SDK_INT >= 28 &&
                activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            ) {
                floatingPreviewView?.visibility = View.VISIBLE
                previewController?.start()
            } else {
                setLivePreviewEnabled(false)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        previewController?.stop()
    }

    override fun onFragmentDestroy() {
        previewController?.stop()
        previewController = null
        floatingPreviewView = null
        super.onFragmentDestroy()
    }

    private fun editable(row: Row): Boolean = RoundVideoSettingsFormatter.isRowEditable(
        sdkInt = Build.VERSION.SDK_INT,
        isActionRow = row.type == ACTION,
        key = row.key,
        isAutomatic = automatic(),
        prefs = prefs(),
        support = cameraSupportQuery,
    )

    private fun refresh(notifyOnRiskIncrease: Boolean = false) {
        val previousRisk = currentSizeRisk
        currentSizeRisk = recomputeSizeRisk(parentActivity)
        if (previousRisk.hasWarning != currentSizeRisk.hasWarning) {
            createRows()
        }
        adapter?.notifyDataSetChanged()
        if (notifyOnRiskIncrease &&
            RoundVideoSizeLimitRiskAnalyzer.shouldNotifyOnChange(previousRisk, currentSizeRisk)
        ) {
            showSizeRiskBulletin(currentSizeRisk)
        }
    }

    private fun showSizeRiskBulletin(assessment: SizeLimitRiskAssessment) {
        val title = RoundVideoSettingsFormatter.formatSizeLimitRiskTitle(assessment)
        val subtitle = RoundVideoSettingsFormatter.formatSizeLimitRiskBulletinSubtitle(assessment)
        if (title.isEmpty()) return
        BulletinFactory.of(this)
            .createSimpleBulletin(R.raw.info, title, subtitle)
            .show()
    }

    private fun onRowClicked(position: Int) {
        if (position < 0 || position >= rows.size) return
        val row = rows[position]
        if ((row.type != VALUE && row.type != CHECK && row.type != ACTION) || !editable(row)) return
        val context = parentActivity ?: return
        val p = prefs()
        val key = row.key ?: return
        if (key == LIVE_PREVIEW) {
            setLivePreviewEnabled(!previewEnabled)
            return
        }
        if (row.type == CHECK) {
            val fallback = RoundVideoSettingsFormatter.checkFallbackFor(key)
            p.edit().putBoolean(key, !p.getBoolean(key, fallback)).apply()
            RoundVideoPreferences.sanitizePreferences(context, cameraSupport)
            refresh(notifyOnRiskIncrease = true)
            notifyPreviewSettingsChanged(key)
            return
        }
        when (key) {
            MODE -> choose(
                key,
                getString(R.string.RVHeaderMode),
                arrayOf(getString(R.string.RVAutomatic), getString(R.string.RVManualSettings)),
                arrayOf("false", "true"),
            )
            QUALITY -> choose(
                key,
                row.title,
                RoundVideoSettingsFormatter.QUALITY_LABELS,
                RoundVideoSettingsFormatter.QUALITIES,
            )
            FPS -> choose(
                key,
                row.title,
                arrayOf("24 FPS", "30 FPS", "60 FPS"),
                arrayOf("24", "30", "60"),
            )
            CONCURRENT_PREWARM_FPS -> choose(
                key,
                row.title,
                arrayOf("15 FPS", "30 FPS", "60 FPS"),
                arrayOf("15", "30", "60"),
            )
            BITRATE -> choose(
                key,
                row.title,
                arrayOf(
                    RoundVideoSettingsFormatter.bitrateLabel(0.5f),
                    RoundVideoSettingsFormatter.bitrateLabel(1f),
                    RoundVideoSettingsFormatter.bitrateLabel(1.5f),
                    RoundVideoSettingsFormatter.bitrateLabel(2f),
                ),
                arrayOf("500000", "1000000", "1500000", "2000000"),
            )
            MAX_DURATION -> {
                val maximum = RoundVideoPreferences.maxAllowedDurationSeconds(context)
                val allowedSeconds = intArrayOf(5, 10, 15, 20, 25, 30, 45, 60)
                    .filter { it <= maximum }
                    .toIntArray()
                choose(
                    key,
                    row.title,
                    RoundVideoSettingsFormatter.secondsLabels(*allowedSeconds),
                    Array(allowedSeconds.size) { allowedSeconds[it].toString() },
                )
            }
            AE_PRIORITY -> chooseEnums(key, row.title, AePrioritySetting.values())
            EXPOSURE_MODE -> chooseEnums(key, row.title, ExposureMode.values())
            MANUAL_ISO -> choose(
                key,
                row.title,
                arrayOf("ISO 100", "ISO 200", "ISO 400", "ISO 800", "ISO 1600", "ISO 3200"),
                arrayOf("100", "200", "400", "800", "1600", "3200"),
            )
            MANUAL_EXPOSURE_US -> choose(
                key,
                row.title,
                arrayOf(
                    RoundVideoSettingsFormatter.fractionLabel(1000),
                    RoundVideoSettingsFormatter.fractionLabel(500),
                    RoundVideoSettingsFormatter.fractionLabel(250),
                    RoundVideoSettingsFormatter.fractionLabel(125),
                    RoundVideoSettingsFormatter.fractionLabel(100),
                    RoundVideoSettingsFormatter.fractionLabel(60),
                    RoundVideoSettingsFormatter.fractionLabel(30),
                ),
                arrayOf("1000", "2000", "4000", "8000", "10000", "16667", "33333"),
            )
            EXPOSURE_STEPS -> choose(
                key,
                row.title,
                arrayOf("−7", "−6", "−5", "−4", "−3", "−2", "−1", "0", "+1", "+2", "+3"),
                arrayOf("-7", "-6", "-5", "-4", "-3", "-2", "-1", "0", "1", "2", "3"),
            )
            AWB -> chooseEnums(key, row.title, AwbSetting.values())
            FOCUS -> chooseEnums(key, row.title, FocusSetting.values())
            MANUAL_FOCUS_DISTANCE -> choose(
                key,
                row.title,
                arrayOf(
                    "∞ (0)",
                    RoundVideoSettingsFormatter.dioptersLabel(0.5f),
                    RoundVideoSettingsFormatter.dioptersLabel(1f),
                    RoundVideoSettingsFormatter.dioptersLabel(2f),
                    RoundVideoSettingsFormatter.dioptersLabel(5f),
                    RoundVideoSettingsFormatter.dioptersLabel(10f),
                ),
                arrayOf("0", "0.5", "1", "2", "5", "10"),
            )
            ANTIBANDING -> chooseEnums(key, row.title, AntibandingSetting.values())
            ZOOM -> choose(
                key,
                row.title,
                arrayOf(
                    RoundVideoSettingsFormatter.zoomLabel(0.8f),
                    RoundVideoSettingsFormatter.zoomLabel(1f),
                    RoundVideoSettingsFormatter.zoomLabel(1.2f),
                    RoundVideoSettingsFormatter.zoomLabel(1.5f),
                    RoundVideoSettingsFormatter.zoomLabel(2f),
                ),
                arrayOf("0.8", "1.0", "1.2", "1.5", "2.0"),
            )
            NOISE -> chooseEnums(key, row.title, NoiseReductionSetting.values())
            STABILIZATION -> chooseEnums(key, row.title, StabilizationSetting.values())
            OPTICAL_STABILIZATION -> chooseEnums(key, row.title, OpticalStabilizationSetting.values())
            EDGE -> chooseEnums(key, row.title, EdgeSetting.values())
            COLOR_CORRECTION -> chooseEnums(key, row.title, ColorCorrectionSetting.values())
            TONEMAP -> chooseEnums(key, row.title, TonemapSetting.values())
            HOT_PIXEL -> chooseEnums(key, row.title, HotPixelSetting.values())
            SHADING -> chooseEnums(key, row.title, ShadingSetting.values())
            DISTORTION -> chooseEnums(key, row.title, DistortionCorrectionSetting.values())
            ABERRATION -> chooseEnums(key, row.title, AberrationCorrectionSetting.values())
            COLOR_TEMPERATURE -> choose(
                key,
                row.title,
                arrayOf("2700 K", "3200 K", "4000 K", "5000 K", "5600 K", "6500 K", "7500 K"),
                arrayOf("2700", "3200", "4000", "5000", "5600", "6500", "7500"),
            )
            DOWNSCALE_FILTER -> chooseEnums(key, row.title, DownscaleFilterSetting.values())
            GL_SHARPENING -> choose(
                key,
                row.title,
                arrayOf(
                    RoundVideoSettingsFormatter.sharpeningLabel(0),
                    RoundVideoSettingsFormatter.sharpeningLabel(10),
                    RoundVideoSettingsFormatter.sharpeningLabel(20),
                    RoundVideoSettingsFormatter.sharpeningLabel(30),
                    RoundVideoSettingsFormatter.sharpeningLabel(40),
                    RoundVideoSettingsFormatter.sharpeningLabel(50),
                    RoundVideoSettingsFormatter.sharpeningLabel(70),
                    RoundVideoSettingsFormatter.sharpeningLabel(100),
                ),
                arrayOf("0", "10", "20", "30", "40", "50", "70", "100"),
            )
            I_FRAME_INTERVAL -> choose(
                key,
                row.title,
                RoundVideoSettingsFormatter.secondsLabels(1, 2, 3, 5),
                arrayOf("1", "2", "3", "5"),
            )
            VIDEO_BITRATE_MODE -> chooseEnums(key, row.title, VideoBitrateModeSetting.values())
            VIDEO_QP_MAX -> choose(
                key,
                row.title,
                arrayOf(
                    RoundVideoSettingsFormatter.qpMaxLabel(0),
                    RoundVideoSettingsFormatter.qpMaxLabel(36),
                    RoundVideoSettingsFormatter.qpMaxLabel(40),
                    RoundVideoSettingsFormatter.qpMaxLabel(44),
                ),
                arrayOf("0", "36", "40", "44"),
            )
            AUDIO_SOURCE -> chooseEnums(key, row.title, AudioSourceSetting.values())
            AUDIO_CHANNELS -> choose(
                key,
                row.title,
                arrayOf(
                    RoundVideoSettingsFormatter.audioChannelsLabel(1),
                    RoundVideoSettingsFormatter.audioChannelsLabel(2),
                ),
                arrayOf("1", "2"),
            )
            AUDIO_BITRATE -> choose(
                key,
                row.title,
                arrayOf(
                    RoundVideoSettingsFormatter.audioBitrateLabel(64),
                    RoundVideoSettingsFormatter.audioBitrateLabel(96),
                    RoundVideoSettingsFormatter.audioBitrateLabel(128),
                    RoundVideoSettingsFormatter.audioBitrateLabel(192),
                ),
                arrayOf("64000", "96000", "128000", "192000"),
            )
            RECORDING_START_DELAY -> showDelay()
            RESET -> showReset()
        }
    }

    private fun <T : Enum<T>> chooseEnums(key: String, title: String, choices: Array<T>) {
        val values = Array(choices.size) { choices[it].name }
        val labels = Array(choices.size) { RoundVideoSettingsFormatter.readableEnum(values[it]) }
        choose(key, title, labels, values)
    }

    private fun choose(key: String, title: String, labels: Array<String>, values: Array<String>) {
        val context = parentActivity ?: return
        val (display, selectableValues) = RoundVideoSettingsFormatter.filterAvailableChoices(
            key,
            labels,
            values,
            cameraSupportQuery,
        )
        if (selectableValues.size <= 1 && MODE != key) {
            return
        }
        if (previewEnabled) {
            showLiveChoiceSheet(context, key, title, display, selectableValues)
            return
        }
        val builder = AlertDialog.Builder(context, resourceProvider)
        builder.setTitle(title)
        builder.setItems(display) { _, index ->
            if (index < 0 || index >= selectableValues.size) return@setItems
            RoundVideoSettingsFormatter.saveChoice(prefs(), key, selectableValues[index])
            RoundVideoPreferences.sanitizePreferences(parentActivity, cameraSupport)
            refresh(notifyOnRiskIncrease = true)
        }
        showDialog(builder.create())
    }

    /**
     * Non-dimmed bottom sheet picker used while live preview is active.
     *
     * Keeping `dimBehind = false` leaves the large floating circular preview at full brightness
     * and true color, while tapping any [RadioCell] applies the option immediately so the user
     * can compare multiple values live without reopening the dialog.
     */
    private fun showLiveChoiceSheet(
        context: Context,
        key: String,
        title: String,
        display: Array<String>,
        selectableValues: Array<String>,
    ) {
        val maxDurationSec = if (key == MAX_DURATION) {
            RoundVideoPreferences.maxRecordingDurationSeconds(context)
        } else {
            RoundVideoPreferences.DEFAULT_MAX_DURATION_SECONDS
        }
        var selectedIndex = RoundVideoSettingsFormatter.selectedChoiceIndex(
            key = key,
            values = selectableValues,
            prefs = prefs(),
            maxDurationSec = maxDurationSec,
        )

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val header = FrameLayout(context)
        val titleView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f)
            typeface = AndroidUtilities.bold()
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider))
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            text = title
        }
        header.addView(
            titleView,
            LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.MATCH_PARENT.toFloat(),
                Gravity.START or Gravity.CENTER_VERTICAL,
                22f,
                0f,
                56f,
                0f,
            ),
        )

        val closeButton = ImageView(context).apply {
            setImageResource(R.drawable.msg_close)
            scaleType = ImageView.ScaleType.CENTER
            colorFilter = PorterDuffColorFilter(
                Theme.getColor(Theme.key_dialogIcon, resourceProvider),
                PorterDuff.Mode.MULTIPLY,
            )
            background = Theme.createSelectorDrawable(
                Theme.getColor(Theme.key_listSelector, resourceProvider),
                Theme.RIPPLE_MASK_CIRCLE_20DP,
            )
            contentDescription = getString(R.string.RVCancel)
        }
        header.addView(
            closeButton,
            LayoutHelper.createFrame(36, 36f, Gravity.END or Gravity.CENTER_VERTICAL, 0f, 0f, 10f, 0f),
        )
        root.addView(
            header,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(52f)),
        )

        val divider = View(context).apply {
            setBackgroundColor(Theme.getColor(Theme.key_divider, resourceProvider))
        }
        root.addView(
            divider,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1),
        )

        val liveWarningBanner = SizeRiskBannerView(context, inDialog = true).apply {
            bind(currentSizeRisk)
        }
        root.addView(
            liveWarningBanner,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val maxListHeightPx = (context.resources.displayMetrics.heightPixels * 0.36f)
            .toInt()
            .coerceAtLeast(AndroidUtilities.dp(180f))
        val scrollView = MaxHeightScrollView(context, maxListHeightPx).apply {
            isVerticalScrollBarEnabled = true
        }
        val itemsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, AndroidUtilities.dp(8f))
        }
        val radioCells = ArrayList<RadioCell>(display.size)
        for (i in display.indices) {
            val cell = RadioCell(context, true, 21, resourceProvider).apply {
                background = Theme.getSelectorDrawable(false)
                setText(display[i], i == selectedIndex, i < display.lastIndex)
                setOnClickListener {
                    if (selectedIndex == i) return@setOnClickListener
                    selectedIndex = i
                    for (j in radioCells.indices) {
                        radioCells[j].setChecked(j == i, true)
                    }
                    RoundVideoSettingsFormatter.saveChoice(prefs(), key, selectableValues[i])
                    RoundVideoPreferences.sanitizePreferences(parentActivity, cameraSupport)
                    refresh(notifyOnRiskIncrease = false)
                    liveWarningBanner.bind(currentSizeRisk)
                    notifyPreviewSettingsChanged(key)
                }
            }
            radioCells.add(cell)
            itemsContainer.addView(
                cell,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        scrollView.addView(
            itemsContainer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            scrollView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val sheet = BottomSheet.Builder(context, false, resourceProvider)
            .setCustomView(root)
            .setApplyTopPadding(false)
            .create()
        sheet.setDimBehind(false)
        closeButton.setOnClickListener { sheet.dismiss() }

        val estimatedSheetHeight = AndroidUtilities.dp(64f) +
            minOf(maxListHeightPx, display.size * AndroidUtilities.dp(50f))
        floatingPreviewView?.ensureAboveBottomRegion(estimatedSheetHeight)

        showDialog(sheet)
    }

    private fun showDelay() {
        val context = parentActivity ?: return
        val input = EditText(context)
        input.inputType = InputType.TYPE_CLASS_NUMBER
        input.isSingleLine = true
        input.setText(RoundVideoPreferences.recordingStartDelayMs(context).toString())
        input.setSelectAllOnFocus(true)
        input.setSelection(input.length())
        val dialog = AlertDialog.Builder(context)
            .setTitle(getString(R.string.RVStartDelay))
            .setMessage(getString(R.string.RVDelayDialogInfo))
            .setView(input)
            .setPositiveButton(getString(R.string.RVSave), null)
            .setNegativeButton(getString(R.string.RVCancel), null)
            .create()
        dialog.setOnShowListener {
            val save = dialog.getButton(DialogInterface.BUTTON_POSITIVE) ?: return@setOnShowListener
            save.setOnClickListener {
                val ms = try {
                    input.text.toString().trim().toInt()
                } catch (_: NumberFormatException) {
                    input.error = getString(R.string.RVDelayInvalid)
                    return@setOnClickListener
                }
                if (ms < 0 || ms > RoundVideoPreferences.MAX_RECORDING_START_DELAY_MS) {
                    input.error = getString(R.string.RVDelayRange)
                    return@setOnClickListener
                }
                prefs().edit().putInt(RECORDING_START_DELAY, ms).apply()
                dialog.dismiss()
                refresh()
            }
        }
        showDialog(dialog)
    }

    private fun showReset() {
        val context = parentActivity ?: return
        val builder = AlertDialog.Builder(context)
        builder.setTitle(getString(R.string.RVResetConfirm))
        builder.setMessage(getString(R.string.RVResetInfo))
        builder.setPositiveButton(getString(R.string.RVResetAction)) { _, _ ->
            prefs().edit().clear().apply()
            // Re-create defaults immediately and clamp them to hardware capabilities.
            val currentContext = parentActivity ?: return@setPositiveButton
            RoundVideoPreferences.recordingStartDelayMs(currentContext)
            RoundVideoPreferences.sanitizePreferences(currentContext, cameraSupport)
            refresh()
            notifyPreviewSettingsChanged(null)
        }
        builder.setNegativeButton(getString(R.string.RVCancel), null)
        showDialog(builder.create())
    }

    private fun checkedFor(key: String?): Boolean {
        if (key == LIVE_PREVIEW) return previewEnabled
        return RoundVideoSettingsFormatter.isRowChecked(
            key = key,
            isAutomatic = automatic(),
            prefs = prefs(),
            support = cameraSupportQuery,
            automaticConfig = automaticConfig,
        )
    }

    private fun valueFor(key: String?, p: SharedPreferences): String {
        val startDelayMs = if (key == RECORDING_START_DELAY) {
            RoundVideoPreferences.recordingStartDelayMs(parentActivity)
        } else {
            0L
        }
        val maxDurationSec = if (key == MAX_DURATION) {
            RoundVideoPreferences.maxRecordingDurationSeconds(parentActivity)
        } else {
            0
        }
        return if (automatic()) {
            RoundVideoSettingsFormatter.formatAutomaticValue(key, automaticConfig, startDelayMs, maxDurationSec)
        } else {
            RoundVideoSettingsFormatter.formatManualValue(key, p, startDelayMs, maxDurationSec)
        }
    }

    private class MaxHeightScrollView(
        context: Context,
        private val maxHeightPx: Int,
    ) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val cappedHeightSpec = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
            super.onMeasure(widthMeasureSpec, cappedHeightSpec)
        }
    }

    private inner class SizeRiskBannerView(
        context: Context,
        private val inDialog: Boolean,
    ) : FrameLayout(context) {

        private val card: LinearLayout
        private val iconView: ImageView
        private val titleView: TextView
        private val bodyView: TextView

        init {
            val horizontalPad = AndroidUtilities.dp(16f)
            val topPad = AndroidUtilities.dp(if (inDialog) 10f else 4f)
            val bottomPad = AndroidUtilities.dp(if (inDialog) 4f else 12f)
            setPadding(horizontalPad, topPad, horizontalPad, bottomPad)

            card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPadding(
                    AndroidUtilities.dp(14f),
                    AndroidUtilities.dp(10f),
                    AndroidUtilities.dp(14f),
                    AndroidUtilities.dp(10f),
                )
            }

            iconView = ImageView(context).apply {
                setImageResource(R.drawable.msg_info)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val iconParams = LinearLayout.LayoutParams(AndroidUtilities.dp(20f), AndroidUtilities.dp(20f)).apply {
                topMargin = AndroidUtilities.dp(1f)
                marginEnd = AndroidUtilities.dp(10f)
            }
            card.addView(iconView, iconParams)

            val textColumn = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            titleView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                typeface = AndroidUtilities.bold()
            }
            textColumn.addView(
                titleView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            bodyView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                setLineSpacing(AndroidUtilities.dp(2f).toFloat(), 1f)
            }
            val bodyParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = AndroidUtilities.dp(3f)
            }
            textColumn.addView(bodyView, bodyParams)

            card.addView(
                textColumn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(
                card,
                LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat()),
            )
        }

        fun bind(assessment: SizeLimitRiskAssessment) {
            if (!assessment.hasWarning) {
                visibility = View.GONE
                return
            }
            visibility = View.VISIBLE
            val accentColor = when (assessment.level) {
                SizeLimitRiskLevel.HIGH -> Theme.getColor(Theme.key_text_RedRegular, resourceProvider)
                else -> Theme.getColor(Theme.key_color_orange, resourceProvider)
            }
            val bodyColorKey = if (inDialog) {
                Theme.key_dialogTextBlack
            } else {
                Theme.key_windowBackgroundWhiteBlackText
            }
            card.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = AndroidUtilities.dp(12f).toFloat()
                setColor(ColorUtils.setAlphaComponent(accentColor, 26))
                setStroke(AndroidUtilities.dp(1f), ColorUtils.setAlphaComponent(accentColor, 64))
            }
            iconView.colorFilter = PorterDuffColorFilter(accentColor, PorterDuff.Mode.MULTIPLY)
            titleView.setTextColor(accentColor)
            bodyView.setTextColor(Theme.getColor(bodyColorKey, resourceProvider))
            titleView.text = RoundVideoSettingsFormatter.formatSizeLimitRiskTitle(assessment)
            bodyView.text = RoundVideoSettingsFormatter.formatSizeLimitRiskBody(assessment)
        }
    }

    private inner class ListAdapter(
        private val context: Context,
    ) : RecyclerListView.SelectionAdapter() {

        override fun getItemCount(): Int = rows.size

        override fun isEnabled(holder: RecyclerView.ViewHolder): Boolean {
            val position = holder.adapterPosition
            if (position < 0 || position >= rows.size) return false
            val row = rows[position]
            return (row.type == VALUE || row.type == CHECK || row.type == ACTION) && editable(row)
        }

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val view: View = when (type) {
                HEADER -> HeaderCell(context)
                NOTE -> TextInfoPrivacyCell(context)
                WARNING -> SizeRiskBannerView(context, inDialog = false)
                else -> {
                    val cell: View = if (type == CHECK) {
                        TextCheckCell(context)
                    } else {
                        TextSettingsCell(context).apply { setCanDisable(true) }
                    }
                    if (type == ACTION) {
                        cell
                    } else {
                        LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(
                                cell,
                                LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                ),
                            )
                            val description = TextView(context).apply {
                                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                                setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2))
                                maxLines = 8
                                ellipsize = TextUtils.TruncateAt.END
                            }
                            val params = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            )
                            params.setMargins(
                                AndroidUtilities.dp(21f),
                                0,
                                AndroidUtilities.dp(21f),
                                AndroidUtilities.dp(10f),
                            )
                            addView(description, params)
                        }
                    }
                }
            }
            view.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            return RecyclerListView.Holder(view)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            when (row.type) {
                HEADER -> (holder.itemView as HeaderCell).setText(row.title)
                NOTE -> {
                    if (LIMIT_INFO == row.key) {
                        val maxSec = RoundVideoPreferences.maxAllowedDurationSeconds(parentActivity)
                        (holder.itemView as TextInfoPrivacyCell).setText(
                            RoundVideoSettingsFormatter.formatDurationLimitInfo(maxSec),
                        )
                    } else {
                        (holder.itemView as TextInfoPrivacyCell).setText(row.title)
                    }
                }
                WARNING -> (holder.itemView as SizeRiskBannerView).bind(currentSizeRisk)
                CHECK -> {
                    val container = holder.itemView as LinearLayout
                    val cell = container.getChildAt(0) as TextCheckCell
                    val rowEditable = editable(row)
                    cell.setEnabled(rowEditable, null)
                    cell.setTextAndCheck(row.title, checkedFor(row.key), true)
                    val description = container.getChildAt(1) as TextView
                    description.text = getString(RoundVideoSettingsFormatter.descriptionResFor(row.key))
                    description.alpha = if (rowEditable) 1f else 0.5f
                }
                ACTION -> {
                    val cell = holder.itemView as TextSettingsCell
                    cell.isEnabled = editable(row)
                    cell.setText(row.title, false)
                }
                else -> {
                    val container = holder.itemView as LinearLayout
                    val cell = container.getChildAt(0) as TextSettingsCell
                    val rowEditable = editable(row)
                    cell.isEnabled = rowEditable
                    cell.setTextAndValue(row.title, valueFor(row.key, prefs()), true)
                    val description = container.getChildAt(1) as TextView
                    description.text = getString(RoundVideoSettingsFormatter.descriptionResFor(row.key))
                    description.alpha = if (rowEditable) 1f else 0.5f
                }
            }
        }

        override fun getItemViewType(position: Int): Int = rows[position].type
    }

    companion object {
        private const val REQUEST_CAMERA_PERMISSION = 20841

        private const val SIZE_RISK_WARNING = "size_risk_warning"
        private const val LIMIT_INFO = "duration_limit_info"
        private const val RESET = "reset"
        private const val INFO = "info"

        private const val HEADER = 0
        private const val VALUE = 1
        private const val CHECK = 2
        private const val NOTE = 3
        private const val ACTION = 4
        private const val WARNING = 5
    }
}
