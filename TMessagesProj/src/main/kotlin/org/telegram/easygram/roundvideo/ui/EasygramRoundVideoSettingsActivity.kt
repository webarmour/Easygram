/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.roundvideo.ui

import android.content.Context
import android.content.DialogInterface
import android.content.SharedPreferences
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.webarmour.videomessagerecorder.RecordingMode
import io.github.webarmour.videomessagerecorder.camera.AberrationCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.AePrioritySetting
import io.github.webarmour.videomessagerecorder.camera.AntibandingSetting
import io.github.webarmour.videomessagerecorder.camera.AwbSetting
import io.github.webarmour.videomessagerecorder.camera.ColorCorrectionSetting
import io.github.webarmour.videomessagerecorder.camera.DistortionCorrectionSetting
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
import org.telegram.easygram.roundvideo.RoundVideoPreferences
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ABERRATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AE_LOCK
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AE_PRIORITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ANTIBANDING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AUDIO_BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AWB
import org.telegram.easygram.roundvideo.RoundVideoPreferences.AWB_LOCK
import org.telegram.easygram.roundvideo.RoundVideoPreferences.BITRATE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLOR_CORRECTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLOR_TEMPERATURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.CONCURRENT_PREWARM_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.DISTORTION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EDGE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ENABLE_CONCURRENT_PREWARM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.EXPOSURE_STEPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FACE_AWARE_EXPOSURE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FACE_AWARE_METERING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FOCUS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.HOLD_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.HOT_PIXEL
import org.telegram.easygram.roundvideo.RoundVideoPreferences.LOW_LIGHT_BOOST
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_EXPOSURE_US
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_FOCUS_DISTANCE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MANUAL_ISO
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MAX_DURATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.NOISE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.OPTICAL_STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.QUALITY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REAR_GL_ZOOM
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RECORDING_START_DELAY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SHADING
import org.telegram.easygram.roundvideo.RoundVideoPreferences.STABILIZATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.TONEMAP
import org.telegram.easygram.roundvideo.RoundVideoPreferences.ZOOM
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.HeaderCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.RoundVideoCameraSupport
import java.util.Locale
import kotlin.math.min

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
    private val automaticConfig: RecordingConfig = RecordingMode.Auto.preferredConfig

    private fun automatic(): Boolean {
        val context = parentActivity ?: return false
        return RoundVideoPreferences.isAutomatic(context)
    }

    private fun getString(resource: Int): String = LocaleController.getString(resource)

    private fun getString(resource: Int, vararg args: Any): String = LocaleController.formatString(resource, *args)

    private fun addHeader(title: String) {
        rows.add(Row(HEADER, null, title))
    }

    private fun addValue(key: String, title: String) {
        rows.add(Row(VALUE, key, title))
    }

    private fun addCheck(key: String, title: String) {
        rows.add(Row(CHECK, key, title))
    }

    private fun descriptionFor(key: String?): Int = when (key) {
        MODE -> R.string.RVDescMode
        REMEMBER_LAST_CAMERA -> R.string.RVDescRememberCamera
        ENABLE_CONCURRENT_PREWARM -> R.string.RVDescEnableConcurrentPrewarm
        CONCURRENT_PREWARM_FPS -> R.string.RVDescConcurrentPrewarmFps
        QUALITY -> R.string.RVDescQuality
        FPS -> R.string.RVDescFps
        BITRATE -> R.string.RVDescBitrate
        MAX_DURATION -> R.string.RVDescDuration
        LOW_LIGHT_BOOST -> R.string.RVDescLowLight
        HOLD_FPS -> R.string.RVDescHoldFps
        AE_PRIORITY -> R.string.RVDescAePriority
        EXPOSURE_MODE -> R.string.RVDescExposureMode
        AE_LOCK -> R.string.RVDescAeLock
        AWB_LOCK -> R.string.RVDescAwbLock
        FACE_AWARE_METERING -> R.string.RVDescFaceAwareMetering
        FACE_AWARE_EXPOSURE -> R.string.RVDescFaceAwareExposure
        EXPOSURE_STEPS -> R.string.RVDescExposureSteps
        AWB -> R.string.RVDescAwb
        FOCUS -> R.string.RVDescFocus
        MANUAL_ISO -> R.string.RVDescIso
        MANUAL_EXPOSURE_US -> R.string.RVDescShutter
        MANUAL_FOCUS_DISTANCE -> R.string.RVDescFocusDistance
        ANTIBANDING -> R.string.RVDescAntibanding
        ZOOM -> R.string.RVDescZoom
        REAR_GL_ZOOM -> R.string.RVDescRearGlZoom
        NOISE -> R.string.RVDescNoise
        STABILIZATION -> R.string.RVDescStabilization
        OPTICAL_STABILIZATION -> R.string.RVDescOpticalStabilization
        EDGE -> R.string.RVDescEdge
        COLOR_CORRECTION -> R.string.RVDescColorCorrection
        TONEMAP -> R.string.RVDescTonemap
        HOT_PIXEL -> R.string.RVDescHotPixel
        SHADING -> R.string.RVDescShading
        DISTORTION -> R.string.RVDescDistortion
        ABERRATION -> R.string.RVDescAberration
        COLOR_TEMPERATURE -> R.string.RVDescColorTemperature
        AUDIO_BITRATE -> R.string.RVDescAudioBitrate
        RECORDING_START_DELAY -> R.string.RVDescStartDelay
        else -> 0
    }

    private fun createRows() {
        rows.clear()
        addHeader(getString(R.string.RVHeaderMode))
        addValue(MODE, getString(R.string.RVMode))
        addHeader(getString(R.string.RVHeaderCamera))
        addCheck(REMEMBER_LAST_CAMERA, getString(R.string.RVRememberCamera))
        addHeader(getString(R.string.RVHeaderPrewarm))
        addCheck(ENABLE_CONCURRENT_PREWARM, getString(R.string.RVEnableConcurrentPrewarm))
        addValue(CONCURRENT_PREWARM_FPS, getString(R.string.RVConcurrentPrewarmFps))
        addHeader(getString(R.string.RVHeaderVideoQuality))
        addValue(QUALITY, getString(R.string.RVQuality))
        addValue(FPS, getString(R.string.RVFps))
        addValue(BITRATE, getString(R.string.RVBitrate))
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
        addHeader(getString(R.string.RVHeaderAudio))
        addValue(AUDIO_BITRATE, getString(R.string.RVAudioBitrate))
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
        cameraSupport = RoundVideoCameraSupport(context)
        // Ensure defaults exist and clamp any unsupported preferences to this device's capabilities.
        RoundVideoPreferences.recordingStartDelayMs(context)
        RoundVideoPreferences.sanitizePreferences(context, cameraSupport)
        createRows()
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(getString(R.string.EasygramVideoMessagesTitle))
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) finishFragment()
            }
        })

        val frameLayout = FrameLayout(context)
        frameLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray))
        fragmentView = frameLayout
        val recycler = RecyclerListView(context)
        recycler.setSections()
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
        return fragmentView
    }

    private fun editable(row: Row): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        if (row.type == ACTION || MODE == row.key) return true
        if (automatic()) return false
        val support = cameraSupport
        if (REMEMBER_LAST_CAMERA == row.key) {
            return support != null && support.hasMultipleCameras()
        }
        if (MAX_DURATION == row.key) return true
        if (ENABLE_CONCURRENT_PREWARM == row.key) {
            return support != null && support.isPrewarmAvailable
        }
        val p = prefs()
        if (CONCURRENT_PREWARM_FPS == row.key) {
            return support != null && support.rowAvailable(CONCURRENT_PREWARM_FPS) &&
                p.getBoolean(ENABLE_CONCURRENT_PREWARM, false)
        }
        val currentFps = p.getInt(FPS, 30)
        if (HOLD_FPS == row.key) {
            return support != null && support.canHoldFps(currentFps)
        }
        val manualExposure = "MANUAL" == p.getString(EXPOSURE_MODE, "AUTO")
        if (manualExposure && (
                EXPOSURE_STEPS == row.key || AE_PRIORITY == row.key ||
                    AE_LOCK == row.key || LOW_LIGHT_BOOST == row.key ||
                    FACE_AWARE_EXPOSURE == row.key
                )
        ) {
            return false
        }
        if (LOW_LIGHT_BOOST == row.key && currentFps > 30) return false
        if (AE_PRIORITY == row.key && p.getBoolean(LOW_LIGHT_BOOST, false)) return false
        val priority = p.getString(AE_PRIORITY, "OFF")
        if (MANUAL_ISO == row.key && !manualExposure && "ISO" != priority) return false
        if (MANUAL_EXPOSURE_US == row.key && !manualExposure && "SHUTTER" != priority) return false
        val colorCorrection = p.getString(COLOR_CORRECTION, "HIGH_QUALITY")
        if ((AWB == row.key || AWB_LOCK == row.key) && "CCT" == colorCorrection) return false
        if (MANUAL_FOCUS_DISTANCE == row.key && "MANUAL" != p.getString(FOCUS, "CONTINUOUS_VIDEO")) return false
        if (COLOR_TEMPERATURE == row.key && "CCT" != colorCorrection) return false
        // AE-by-face only has any effect while AF-by-face (the master face-detection switch) is
        // also on and AE is not locked.
        if (FACE_AWARE_EXPOSURE == row.key && (
                !p.getBoolean(FACE_AWARE_METERING, RoundVideoPreferences.DEFAULT_FACE_AWARE_METERING) ||
                    p.getBoolean(AE_LOCK, false)
                )
        ) {
            return false
        }
        return support != null && row.key != null && support.rowAvailable(row.key)
    }

    private fun refresh() {
        adapter?.notifyDataSetChanged()
    }

    private fun onRowClicked(position: Int) {
        if (position < 0 || position >= rows.size) return
        val row = rows[position]
        if ((row.type != VALUE && row.type != CHECK && row.type != ACTION) || !editable(row)) return
        val context = parentActivity ?: return
        val p = prefs()
        val key = row.key ?: return
        if (row.type == CHECK) {
            var fallback = HOLD_FPS == key || FACE_AWARE_METERING == key
            if (FACE_AWARE_EXPOSURE == key) fallback = false
            p.edit().putBoolean(key, !p.getBoolean(key, fallback)).apply()
            RoundVideoPreferences.sanitizePreferences(context, cameraSupport)
            refresh()
            return
        }
        when (key) {
            MODE -> choose(
                key,
                getString(R.string.RVHeaderMode),
                arrayOf(getString(R.string.RVAutomatic), getString(R.string.RVManualSettings)),
                arrayOf("false", "true"),
            )
            QUALITY -> choose(key, row.title, QUALITY_LABELS, QUALITIES)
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
                arrayOf(bitrateLabel(0.5f), bitrateLabel(1f), bitrateLabel(1.5f), bitrateLabel(2f)),
                arrayOf("500000", "1000000", "1500000", "2000000"),
            )
            MAX_DURATION -> {
                val maximum = RoundVideoPreferences.maxAllowedDurationSeconds(context)
                if (maximum == 30) {
                    choose(
                        key,
                        row.title,
                        secondsLabels(5, 10, 15, 20, 25, 30),
                        arrayOf("5", "10", "15", "20", "25", "30"),
                    )
                } else {
                    choose(
                        key,
                        row.title,
                        secondsLabels(5, 10, 15, 20, 25, 30, 45, 60),
                        arrayOf("5", "10", "15", "20", "25", "30", "45", "60"),
                    )
                }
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
                    fractionLabel(1000),
                    fractionLabel(500),
                    fractionLabel(250),
                    fractionLabel(125),
                    fractionLabel(100),
                    fractionLabel(60),
                    fractionLabel(30),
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
                    dioptersLabel(0.5f),
                    dioptersLabel(1f),
                    dioptersLabel(2f),
                    dioptersLabel(5f),
                    dioptersLabel(10f),
                ),
                arrayOf("0", "0.5", "1", "2", "5", "10"),
            )
            ANTIBANDING -> chooseEnums(key, row.title, AntibandingSetting.values())
            ZOOM -> choose(
                key,
                row.title,
                arrayOf(zoomLabel(0.8f), zoomLabel(1f), zoomLabel(1.2f), zoomLabel(1.5f), zoomLabel(2f)),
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
            AUDIO_BITRATE -> choose(
                key,
                row.title,
                arrayOf(
                    audioBitrateLabel(64),
                    audioBitrateLabel(96),
                    audioBitrateLabel(128),
                    audioBitrateLabel(192),
                ),
                arrayOf("64000", "96000", "128000", "192000"),
            )
            RECORDING_START_DELAY -> showDelay()
            RESET -> showReset()
        }
    }

    private fun <T : Enum<T>> chooseEnums(key: String, title: String, choices: Array<T>) {
        val values = Array(choices.size) { choices[it].name }
        val labels = Array(choices.size) { readableEnum(values[it]) }
        choose(key, title, labels, values)
    }

    private fun secondsLabels(vararg seconds: Int): Array<String> =
        Array(seconds.size) { getString(R.string.RVSeconds, seconds[it]) }

    private fun bitrateLabel(mbps: Float): String = getString(R.string.RVMbps, decimal(mbps))

    private fun audioBitrateLabel(kbps: Int): String = getString(R.string.RVKbps, kbps)

    private fun fractionLabel(denominator: Int): String = getString(R.string.RVShutterFraction, denominator)

    private fun dioptersLabel(value: Float): String = getString(R.string.RVDiopters, decimal(value))

    private fun zoomLabel(value: Float): String = getString(R.string.RVZoomValue, decimal(value))

    private fun decimal(value: Float): String = String.format(Locale.getDefault(), "%.1f", value)

    private fun choose(key: String, title: String, labels: Array<String>, values: Array<String>) {
        require(labels.size == values.size) { "Unequal choices" }
        val context = parentActivity ?: return
        // Filter choices strictly to values supported on this device.
        val availableLabels = ArrayList<String>(labels.size)
        val availableValues = ArrayList<String>(values.size)
        for (i in values.indices) {
            if (cameraSupport == null || cameraSupport!!.optionAvailable(key, values[i])) {
                availableLabels.add(labels[i])
                availableValues.add(values[i])
            }
        }
        if (availableValues.size <= 1 && MODE != key) {
            return
        }
        val display = availableLabels.toTypedArray()
        val selectableValues = availableValues.toTypedArray()
        val builder = AlertDialog.Builder(context)
        builder.setTitle(title)
        builder.setItems(display) { _, index ->
            if (index < 0 || index >= selectableValues.size) return@setItems
            val selected = selectableValues[index]
            val edit = prefs().edit()
            when (key) {
                MODE -> edit.putBoolean(key, selected.toBoolean())
                FPS, CONCURRENT_PREWARM_FPS, BITRATE, MAX_DURATION, EXPOSURE_STEPS,
                MANUAL_ISO, MANUAL_EXPOSURE_US, COLOR_TEMPERATURE, AUDIO_BITRATE,
                -> edit.putInt(key, selected.toInt())
                ZOOM, MANUAL_FOCUS_DISTANCE -> edit.putInt(key, java.lang.Float.floatToIntBits(selected.toFloat()))
                else -> edit.putString(key, selected)
            }
            edit.apply()
            RoundVideoPreferences.sanitizePreferences(parentActivity, cameraSupport)
            refresh()
        }
        showDialog(builder.create())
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
        }
        builder.setNegativeButton(getString(R.string.RVCancel), null)
        showDialog(builder.create())
    }

    private fun readableEnum(value: String?): String = when (value) {
        "OEM_DEFAULT" -> getString(R.string.RVOemDefault)
        "OFF" -> getString(R.string.RVOff)
        "ON" -> getString(R.string.RVOn)
        "AUTO" -> getString(R.string.RVAutomatic)
        "FAST" -> getString(R.string.RVFast)
        "HIGH_QUALITY" -> getString(R.string.RVHighQuality)
        "MINIMAL" -> getString(R.string.RVMinimal)
        "CONTINUOUS_VIDEO" -> getString(R.string.RVContinuousFocus)
        "MANUAL" -> getString(R.string.RVManual)
        "VIDEO" -> getString(R.string.RVForVideo)
        "PREVIEW" -> getString(R.string.RVForPreview)
        "ISO" -> getString(R.string.RVIsoPriority)
        "SHUTTER" -> getString(R.string.RVShutterPriority)
        "HZ_50" -> getString(R.string.RV50Hz)
        "HZ_60" -> getString(R.string.RV60Hz)
        "DAYLIGHT" -> getString(R.string.RVDaylight)
        "CLOUDY_DAYLIGHT" -> getString(R.string.RVCloudy)
        "INCANDESCENT" -> getString(R.string.RVIncandescent)
        "FLUORESCENT" -> getString(R.string.RVFluorescent)
        "WARM_FLUORESCENT" -> getString(R.string.RVWarmFluorescent)
        "TWILIGHT" -> getString(R.string.RVTwilight)
        "SHADE" -> getString(R.string.RVShade)
        "CCT" -> getString(R.string.RVColorTemperature)
        else -> (value ?: "").lowercase(Locale.ROOT).replace('_', ' ')
    }

    /** AUTO shows the shared preferred profile; actual capture may use device fallbacks. */
    private fun automaticValueFor(key: String?): String = when (key) {
        MODE -> getString(R.string.RVAutomatic)
        QUALITY -> "${automaticConfig.outputSize.width} × ${automaticConfig.outputSize.height}"
        FPS -> "${automaticConfig.frameRate} FPS"
        CONCURRENT_PREWARM_FPS -> "${automaticConfig.concurrentPrewarmFps} FPS"
        BITRATE -> bitrateLabel(automaticConfig.videoBitrate / 1_000_000f)
        AE_PRIORITY -> readableEnum(automaticConfig.aePriority.name)
        EXPOSURE_MODE -> readableEnum(automaticConfig.exposureMode.name)
        MANUAL_ISO -> "ISO ${automaticConfig.manualIso}"
        MANUAL_EXPOSURE_US -> getString(R.string.RVMicroseconds, automaticConfig.manualExposureTimeUs)
        MANUAL_FOCUS_DISTANCE -> dioptersLabel(automaticConfig.manualFocusDistance)
        EXPOSURE_STEPS -> getString(R.string.RVSteps, automaticConfig.exposureCompensationSteps)
        AWB -> readableEnum(automaticConfig.awb.name)
        FOCUS -> readableEnum(automaticConfig.focus.name)
        ANTIBANDING -> readableEnum(automaticConfig.antibanding.name)
        ZOOM -> zoomLabel(automaticConfig.zoomRatio)
        NOISE -> readableEnum(automaticConfig.noiseReduction.name)
        STABILIZATION -> readableEnum(automaticConfig.stabilization.name)
        OPTICAL_STABILIZATION -> readableEnum(automaticConfig.opticalStabilization.name)
        EDGE -> readableEnum(automaticConfig.edgeEnhancement.name)
        COLOR_CORRECTION -> readableEnum(automaticConfig.colorCorrection.name)
        TONEMAP -> readableEnum(automaticConfig.tonemap.name)
        HOT_PIXEL -> readableEnum(automaticConfig.hotPixelCorrection.name)
        SHADING -> readableEnum(automaticConfig.lensShading.name)
        DISTORTION -> readableEnum(automaticConfig.distortionCorrection.name)
        ABERRATION -> readableEnum(automaticConfig.aberrationCorrection.name)
        COLOR_TEMPERATURE -> "${automaticConfig.colorTemperatureKelvin} K"
        AUDIO_BITRATE -> audioBitrateLabel(automaticConfig.audioBitrate / 1000)
        RECORDING_START_DELAY -> getString(R.string.RVMilliseconds, RoundVideoPreferences.recordingStartDelayMs(parentActivity))
        MAX_DURATION -> getString(R.string.RVSeconds, RoundVideoPreferences.maxRecordingDurationSeconds(parentActivity))
        else -> ""
    }

    private fun checkedFor(key: String?): Boolean {
        if (!automatic()) {
            val p = prefs()
            val support = cameraSupport
            if (ENABLE_CONCURRENT_PREWARM == key && (support == null || !support.isPrewarmAvailable)) {
                return false
            }
            if (FACE_AWARE_METERING == key && (support == null || !support.isFaceMeteringAvailable)) {
                return false
            }
            if (FACE_AWARE_EXPOSURE == key && (
                    support == null || !support.isFaceExposureAvailable ||
                        !p.getBoolean(FACE_AWARE_METERING, RoundVideoPreferences.DEFAULT_FACE_AWARE_METERING)
                    )
            ) {
                return false
            }
            if (HOLD_FPS == key && (support == null || !support.canHoldFps(p.getInt(FPS, 30)))) {
                return false
            }
            if (LOW_LIGHT_BOOST == key && (
                    support == null || !support.optionAvailable(LOW_LIGHT_BOOST, "true") ||
                        p.getInt(FPS, 30) > 30
                    )
            ) {
                return false
            }
            if ((AE_LOCK == key || AWB_LOCK == key) && (support == null || !support.optionAvailable(key, "true"))) {
                return false
            }
            if (REAR_GL_ZOOM == key && (support == null || !support.rowAvailable(REAR_GL_ZOOM))) {
                return false
            }
            val fallback = HOLD_FPS == key || FACE_AWARE_METERING == key
            return p.getBoolean(key, fallback)
        }
        return when (key) {
            HOLD_FPS -> automaticConfig.holdFpsInLowLight
            LOW_LIGHT_BOOST -> automaticConfig.lowLightBoost
            AE_LOCK -> automaticConfig.aeLock
            AWB_LOCK -> automaticConfig.awbLock
            ENABLE_CONCURRENT_PREWARM -> automaticConfig.enableConcurrentPrewarm
            FACE_AWARE_METERING -> automaticConfig.faceAwareMetering
            FACE_AWARE_EXPOSURE -> automaticConfig.faceAwareExposure
            REMEMBER_LAST_CAMERA -> RoundVideoPreferences.rememberLastCamera(parentActivity)
            else -> false
        }
    }

    private fun valueFor(key: String?, p: SharedPreferences): String {
        if (automatic()) return automaticValueFor(key)
        return when (key) {
            MODE -> if (p.getBoolean(MODE, true)) getString(R.string.RVManualSettings) else getString(R.string.RVAutomatic)
            QUALITY -> {
                var value = p.getString(QUALITY, "MAX")
                // Display legacy selections from older Easygram versions as the new labels.
                if ("TELEGRAM" == value) value = "DEFAULT_TELEGRAM"
                if ("IPHONE_LIKE" == value) value = "MEDIUM"
                if ("TELEGRAM_NOTE_MAX" == value) value = "MAX"
                if ("QHD" == value) value = "MAX"
                for (i in QUALITIES.indices) {
                    if (QUALITIES[i] == value) return QUALITY_LABELS[i]
                }
                "640 × 640"
            }
            FPS -> "${p.getInt(FPS, 60)} FPS"
            CONCURRENT_PREWARM_FPS -> {
                var fps = 30
                try {
                    fps = p.getInt(CONCURRENT_PREWARM_FPS, 30)
                } catch (_: Exception) {
                    try {
                        fps = p.getString(CONCURRENT_PREWARM_FPS, "30")?.toInt() ?: 30
                    } catch (_: Exception) {
                    }
                    p.edit().putInt(CONCURRENT_PREWARM_FPS, fps).apply()
                }
                "$fps FPS"
            }
            BITRATE -> {
                val bps = min(2_000_000, p.getInt(BITRATE, 2_000_000))
                bitrateLabel(bps / 1_000_000f)
            }
            AE_PRIORITY -> readableEnum(p.getString(AE_PRIORITY, "OFF"))
            EXPOSURE_MODE -> readableEnum(p.getString(EXPOSURE_MODE, "AUTO"))
            AE_LOCK -> if (p.getBoolean(AE_LOCK, false)) getString(R.string.RVOn) else getString(R.string.RVOff)
            AWB_LOCK -> if (p.getBoolean(AWB_LOCK, false)) getString(R.string.RVOn) else getString(R.string.RVOff)
            MANUAL_ISO -> "ISO ${p.getInt(MANUAL_ISO, 400)}"
            MANUAL_EXPOSURE_US -> getString(R.string.RVMicroseconds, p.getInt(MANUAL_EXPOSURE_US, 10000))
            MANUAL_FOCUS_DISTANCE -> dioptersLabel(
                java.lang.Float.intBitsToFloat(p.getInt(MANUAL_FOCUS_DISTANCE, java.lang.Float.floatToIntBits(0f))),
            )
            EXPOSURE_STEPS -> getString(R.string.RVSteps, p.getInt(EXPOSURE_STEPS, -4))
            AWB -> readableEnum(p.getString(AWB, "AUTO"))
            FOCUS -> readableEnum(p.getString(FOCUS, "CONTINUOUS_VIDEO"))
            ANTIBANDING -> readableEnum(p.getString(ANTIBANDING, "AUTO"))
            ZOOM -> zoomLabel(
                java.lang.Float.intBitsToFloat(p.getInt(ZOOM, java.lang.Float.floatToIntBits(0.8f))),
            )
            NOISE -> readableEnum(p.getString(NOISE, "OFF"))
            STABILIZATION -> readableEnum(p.getString(STABILIZATION, "OEM_DEFAULT"))
            OPTICAL_STABILIZATION -> readableEnum(p.getString(OPTICAL_STABILIZATION, "ON"))
            EDGE -> readableEnum(p.getString(EDGE, "HIGH_QUALITY"))
            COLOR_CORRECTION -> readableEnum(p.getString(COLOR_CORRECTION, "HIGH_QUALITY"))
            TONEMAP -> readableEnum(p.getString(TONEMAP, "HIGH_QUALITY"))
            HOT_PIXEL -> readableEnum(p.getString(HOT_PIXEL, "FAST"))
            SHADING -> readableEnum(p.getString(SHADING, "FAST"))
            DISTORTION -> readableEnum(p.getString(DISTORTION, "FAST"))
            ABERRATION -> readableEnum(p.getString(ABERRATION, "FAST"))
            COLOR_TEMPERATURE -> "${p.getInt(COLOR_TEMPERATURE, 5000)} K"
            AUDIO_BITRATE -> audioBitrateLabel(p.getInt(AUDIO_BITRATE, 128_000) / 1000)
            RECORDING_START_DELAY -> getString(
                R.string.RVMilliseconds,
                RoundVideoPreferences.recordingStartDelayMs(parentActivity),
            )
            MAX_DURATION -> getString(
                R.string.RVSeconds,
                RoundVideoPreferences.maxRecordingDurationSeconds(parentActivity),
            )
            else -> ""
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
                                maxLines = 4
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
                        val capped = RoundVideoPreferences.isThirtySecondProfile(parentActivity)
                        var text = if (capped) {
                            getString(R.string.RVDurationCapInfo)
                        } else {
                            getString(R.string.RVDurationDefaultInfo)
                        }
                        text += getString(R.string.RVDurationSizeInfo)
                        (holder.itemView as TextInfoPrivacyCell).setText(text)
                    } else {
                        (holder.itemView as TextInfoPrivacyCell).setText(row.title)
                    }
                }
                CHECK -> {
                    val container = holder.itemView as LinearLayout
                    val cell = container.getChildAt(0) as TextCheckCell
                    val rowEditable = editable(row)
                    cell.setEnabled(rowEditable, null)
                    cell.setTextAndCheck(row.title, checkedFor(row.key), true)
                    val description = container.getChildAt(1) as TextView
                    description.text = getString(descriptionFor(row.key))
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
                    description.text = getString(descriptionFor(row.key))
                    description.alpha = if (rowEditable) 1f else 0.5f
                }
            }
        }

        override fun getItemViewType(position: Int): Int = rows[position].type
    }

    companion object {
        private const val LIMIT_INFO = "duration_limit_info"
        private const val RESET = "reset"
        private const val INFO = "info"

        private const val HEADER = 0
        private const val VALUE = 1
        private const val CHECK = 2
        private const val NOTE = 3
        private const val ACTION = 4

        private val QUALITIES = arrayOf(
            "COMPACT",
            "DEFAULT_TELEGRAM",
            "MEDIUM",
            "HIGH",
            "MAX",
        )
        private val QUALITY_LABELS = arrayOf(
            "320 × 320",
            "384 × 384",
            "400 × 400",
            "480 × 480",
            "640 × 640",
        )
    }
}
