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
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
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
import org.telegram.easygram.roundvideo.RoundVideoDeviceTier
import org.telegram.easygram.roundvideo.RoundVideoPreferences
import org.telegram.easygram.roundvideo.RoundVideoPresets
import org.telegram.easygram.roundvideo.RoundVideoPreferences.COLLAPSED_SECTIONS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.LIVE_PREVIEW
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MAX_DURATION
import org.telegram.easygram.roundvideo.RoundVideoPreferences.MODE
import org.telegram.easygram.roundvideo.RoundVideoPreferences.SELECTED_PRESET
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RECORDING_START_DELAY
import org.telegram.easygram.roundvideo.RoundVideoPreferences.REMEMBER_LAST_CAMERA
import org.telegram.easygram.roundvideo.RoundVideoPreferences.PREVIEW_30_FPS
import org.telegram.easygram.roundvideo.RoundVideoPreferences.RIGHT_VERTICAL_CONTROLS
import org.telegram.easygram.roundvideo.RoundVideoSettingsCodec
import org.telegram.easygram.roundvideo.RoundVideoSizeLimitRiskAnalyzer
import org.telegram.easygram.roundvideo.SizeLimitRiskAssessment
import org.telegram.easygram.roundvideo.SizeLimitRiskBannerState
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
import org.telegram.ui.Cells.ShadowSectionCell
import org.telegram.ui.Cells.TextCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Cells.TextSettingsCell
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.DiffUtil
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.OutlineTextContainerView
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import kotlin.math.roundToInt

/** Easygram: all video-note controls in native Telegram settings cells (API 28+). */
open class EasygramRoundVideoSettingsActivity : BaseFragment() {

    private class Row(
        val type: Int,
        val key: String?,
        val title: String,
        val collapsed: Boolean = false,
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
    private var currentSizeRiskState: SizeLimitRiskBannerState = SizeLimitRiskBannerState.none()
    private var pendingCodeInput: String = ""
    private val collapsedSections = LinkedHashSet<String>()

    private fun automatic(): Boolean {
        val context = parentActivity ?: return false
        return RoundVideoPreferences.isAutomatic(context)
    }

    private fun activePreset(): RoundVideoDeviceTier? {
        val context = parentActivity ?: return null
        return RoundVideoPreferences.activePreset(context)
    }

    private fun isPresetOrAutomatic(): Boolean = automatic() || activePreset() != null

    private fun effectiveNonManualConfig(): RecordingConfig {
        val preset = activePreset() ?: return automaticConfig
        return RoundVideoPresets.presetConfigForDevice(preset, cameraSupportQuery)
    }

    private fun recomputeSizeRiskState(context: Context?): SizeLimitRiskBannerState {
        val ctx = context ?: return SizeLimitRiskBannerState.none()
        return RoundVideoSizeLimitRiskAnalyzer.evaluateBannerState(ctx)
    }

    private fun getString(resource: Int): String = LocaleController.getString(resource)

    private fun addHeader(sectionId: String, title: String, collapsed: Boolean) {
        rows.add(Row(HEADER, sectionId, title, collapsed))
    }

    private fun addValue(key: String, title: String) {
        rows.add(Row(VALUE, key, title))
    }

    private fun addCheck(key: String, title: String) {
        rows.add(Row(CHECK, key, title))
    }

    private fun loadCollapsedSections() {
        collapsedSections.clear()
        val saved = prefs().getStringSet(COLLAPSED_SECTIONS, null)
        if (saved != null) {
            collapsedSections.addAll(saved)
        }
    }

    private fun toggleSectionCollapsed(sectionId: String) {
        val oldRows = ArrayList(rows)
        if (!collapsedSections.add(sectionId)) {
            collapsedSections.remove(sectionId)
        }
        prefs().edit()
            .putStringSet(COLLAPSED_SECTIONS, HashSet(collapsedSections))
            .apply()
        createRows()
        val listAdapter = adapter ?: return
        val newRows = rows
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldRows.size
            override fun getNewListSize(): Int = newRows.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val oldRow = oldRows[oldItemPosition]
                val newRow = newRows[newItemPosition]
                return oldRow.type == newRow.type && oldRow.key == newRow.key
            }

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val oldRow = oldRows[oldItemPosition]
                val newRow = newRows[newItemPosition]
                return oldRow.title == newRow.title && oldRow.collapsed == newRow.collapsed
            }

            override fun getChangePayload(oldItemPosition: Int, newItemPosition: Int): Any? {
                val oldRow = oldRows[oldItemPosition]
                val newRow = newRows[newItemPosition]
                return if (oldRow.type == HEADER && oldRow.collapsed != newRow.collapsed) {
                    PAYLOAD_COLLAPSE
                } else {
                    null
                }
            }
        }, false)
        diff.dispatchUpdatesTo(listAdapter)
        listView?.invalidate()
    }

    private fun createRows() {
        rows.clear()
        for ((index, section) in RoundVideoSettingsSchema.sections.withIndex()) {
            val sectionId = "section_$index"
            val collapsed = sectionId in collapsedSections
            addHeader(sectionId, getString(section.headerResId), collapsed)
            if (!collapsed) {
                for (item in section.items) {
                    when (item.kind) {
                        RoundVideoSettingRowKind.CHECK -> addCheck(item.key, getString(item.titleResId))
                        RoundVideoSettingRowKind.VALUE -> addValue(item.key, getString(item.titleResId))
                    }
                }
            }
            if (section.includeSizeRiskBanner && currentSizeRiskState.visible) {
                rows.add(Row(WARNING, SIZE_RISK_WARNING, ""))
            }
            if (!collapsed) {
                if (section.isDurationLimitNote) {
                    rows.add(Row(NOTE, LIMIT_INFO, ""))
                } else {
                    rows.add(Row(NOTE, "note_$sectionId", getString(section.noteResId)))
                }
            } else {
                rows.add(Row(SHADOW, "shadow_$sectionId", ""))
            }
            if (index == 0) {
                val codeCollapsed = SETTINGS_CODE_SECTION in collapsedSections
                addHeader(SETTINGS_CODE_SECTION, getString(R.string.RVHeaderSettingsCode), codeCollapsed)
                if (!codeCollapsed) {
                    rows.add(Row(CODE_INPUT, SETTINGS_CODE_INPUT, ""))
                    rows.add(Row(CODE_COPY, SETTINGS_CODE_COPY, getString(R.string.RVSettingsCodeCopy)))
                    rows.add(Row(NOTE, SETTINGS_CODE_INFO, getString(R.string.RVSettingsCodeInfo)))
                } else {
                    rows.add(Row(SHADOW, "shadow_$SETTINGS_CODE_SECTION", ""))
                }
            }
        }
        rows.add(Row(ACTION, RESET, getString(R.string.RVReset)))
        rows.add(Row(NOTE, INFO, getString(R.string.RVInfo)))
    }

    private fun prefs(): SharedPreferences {
        val context = parentActivity
        return context.applicationContext.getSharedPreferences(RoundVideoPreferences.PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun createView(context: Context): View {
        val support = RoundVideoCameraSupport.get(context)
        cameraSupport = support
        cameraSupportQuery = support.asQuery()
        // Ensure defaults exist and clamp any unsupported preferences to this device's capabilities.
        RoundVideoPreferences.recordingStartDelayMs(context)
        RoundVideoPreferences.sanitizePreferences(context, support)
        loadCollapsedSections()
        currentSizeRiskState = recomputeSizeRiskState(context)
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
        recycler.itemAnimator = DefaultItemAnimator().apply {
            supportsChangeAnimations = false
            setDelayAnimations(false)
            addDuration = 240L
            removeDuration = 200L
            moveDuration = 260L
            setTranslationInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
        }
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
            onTapFocus = { nx, ny -> previewController?.focusAt(nx, ny) },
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
        floating.tapToFocusEnabled = state.cameraReady && !state.isBusy &&
            state.tapToFocusEnabled && state.tapToFocusAvailable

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
        fragmentView?.let { AndroidUtilities.hideKeyboard(it) }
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
        isActionRow = row.type == ACTION || row.type == CODE_COPY,
        key = row.key,
        isAutomatic = isPresetOrAutomatic(),
        prefs = prefs(),
        support = cameraSupportQuery,
    )

    private fun refresh() {
        val previousVisible = currentSizeRiskState.visible
        currentSizeRiskState = recomputeSizeRiskState(parentActivity)
        if (previousVisible != currentSizeRiskState.visible) {
            createRows()
        }
        adapter?.notifyDataSetChanged()
    }

    private fun dismissSizeRiskWarning() {
        val context = parentActivity ?: return
        RoundVideoSizeLimitRiskAnalyzer.dismissWarning(context)
        refresh()
    }

    private fun copyCurrentSettingsCode() {
        if (Build.VERSION.SDK_INT < 28 || parentActivity == null) return
        val code = RoundVideoSettingsCodec.encode(prefs())
        if (AndroidUtilities.addToClipboard(code) && BulletinFactory.canShowBulletin(this)) {
            BulletinFactory.of(this)
                .createCopyBulletin(getString(R.string.RVSettingsCodeCopied))
                .show()
        }
    }

    private fun applySettingsCode(rawCode: String, inputView: SettingsCodeInputView) {
        val context = parentActivity ?: return
        if (Build.VERSION.SDK_INT < 28) return
        if (rawCode.isBlank()) {
            inputView.showError()
            return
        }
        when (val result = RoundVideoSettingsCodec.applyCode(context, rawCode, cameraSupport)) {
            is RoundVideoSettingsCodec.ApplyResult.Error -> {
                inputView.showError()
                val errorRes = when (result.reason) {
                    RoundVideoSettingsCodec.ErrorReason.UNSUPPORTED_VERSION ->
                        R.string.RVSettingsCodeUnsupportedVersion
                    else -> R.string.RVSettingsCodeInvalid
                }
                if (BulletinFactory.canShowBulletin(this)) {
                    BulletinFactory.of(this)
                        .createErrorBulletin(getString(errorRes))
                        .show()
                }
            }
            is RoundVideoSettingsCodec.ApplyResult.Success -> {
                prefs().edit().remove(SELECTED_PRESET).apply()
                pendingCodeInput = ""
                inputView.clearInputAndFocus()
                refresh()
                notifyPreviewSettingsChanged(null)
                if (BulletinFactory.canShowBulletin(this)) {
                    val bulletin = if (result.adjustedToDefaultCount > 0) {
                        BulletinFactory.of(this).createSimpleBulletin(
                            R.raw.contact_check,
                            getString(R.string.RVSettingsCodeApplied),
                            LocaleController.formatString(
                                R.string.RVSettingsCodeAppliedFallback,
                                result.adjustedToDefaultCount,
                            ),
                        )
                    } else {
                        BulletinFactory.of(this).createSimpleBulletin(
                            R.raw.contact_check,
                            getString(R.string.RVSettingsCodeApplied),
                        )
                    }
                    bulletin.show()
                }
            }
        }
    }

    private fun onRowClicked(position: Int) {
        if (position < 0 || position >= rows.size) return
        val row = rows[position]
        if (row.type == HEADER && row.key != null) {
            toggleSectionCollapsed(row.key)
            return
        }
        if (row.type == CODE_COPY) {
            if (editable(row)) {
                copyCurrentSettingsCode()
            }
            return
        }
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
            val edit = p.edit().putBoolean(key, !p.getBoolean(key, fallback))
            if (key != REMEMBER_LAST_CAMERA && key != RIGHT_VERTICAL_CONTROLS && key != PREVIEW_30_FPS) {
                edit.remove(SELECTED_PRESET)
            }
            edit.apply()
            RoundVideoPreferences.sanitizePreferences(context, cameraSupport)
            refresh()
            notifyPreviewSettingsChanged(key)
            return
        }
        if (row.type == ACTION) {
            if (key == RESET) {
                showReset()
            }
            return
        }
        val action = RoundVideoSettingsSchema.valueClickActionFor(key) ?: return
        val handled: Unit = when (action) {
            RoundVideoValueClickAction.MODE -> showModePicker(context)
            RoundVideoValueClickAction.QUALITY -> choose(
                key,
                row.title,
                RoundVideoSettingsFormatter.QUALITY_LABELS,
                RoundVideoSettingsFormatter.QUALITIES,
            )
            RoundVideoValueClickAction.FPS -> choose(
                key,
                row.title,
                arrayOf("24 FPS", "30 FPS", "60 FPS"),
                arrayOf("24", "30", "60"),
            )
            RoundVideoValueClickAction.CONCURRENT_PREWARM_FPS -> choose(
                key,
                row.title,
                arrayOf("15 FPS", "30 FPS", "60 FPS"),
                arrayOf("15", "30", "60"),
            )
            RoundVideoValueClickAction.BITRATE -> choose(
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
            RoundVideoValueClickAction.MAX_DURATION -> {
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
            RoundVideoValueClickAction.AE_PRIORITY -> chooseEnums(key, row.title, AePrioritySetting.values())
            RoundVideoValueClickAction.EXPOSURE_MODE -> chooseEnums(key, row.title, ExposureMode.values())
            RoundVideoValueClickAction.MANUAL_ISO -> choose(
                key,
                row.title,
                arrayOf("ISO 100", "ISO 200", "ISO 400", "ISO 800", "ISO 1600", "ISO 3200"),
                arrayOf("100", "200", "400", "800", "1600", "3200"),
            )
            RoundVideoValueClickAction.MANUAL_EXPOSURE_US -> choose(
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
            RoundVideoValueClickAction.EXPOSURE_STEPS -> choose(
                key,
                row.title,
                arrayOf("−7", "−6", "−5", "−4", "−3", "−2", "−1", "0", "+1", "+2", "+3"),
                arrayOf("-7", "-6", "-5", "-4", "-3", "-2", "-1", "0", "1", "2", "3"),
            )
            RoundVideoValueClickAction.AWB -> chooseEnums(key, row.title, AwbSetting.values())
            RoundVideoValueClickAction.FOCUS -> chooseEnums(key, row.title, FocusSetting.values())
            RoundVideoValueClickAction.MANUAL_FOCUS_DISTANCE -> choose(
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
            RoundVideoValueClickAction.ANTIBANDING -> chooseEnums(key, row.title, AntibandingSetting.values())
            RoundVideoValueClickAction.ZOOM -> choose(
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
            RoundVideoValueClickAction.NOISE -> chooseEnums(key, row.title, NoiseReductionSetting.values())
            RoundVideoValueClickAction.STABILIZATION -> chooseEnums(key, row.title, StabilizationSetting.values())
            RoundVideoValueClickAction.OPTICAL_STABILIZATION -> chooseEnums(key, row.title, OpticalStabilizationSetting.values())
            RoundVideoValueClickAction.EDGE -> chooseEnums(key, row.title, EdgeSetting.values())
            RoundVideoValueClickAction.COLOR_CORRECTION -> chooseEnums(key, row.title, ColorCorrectionSetting.values())
            RoundVideoValueClickAction.TONEMAP -> chooseEnums(key, row.title, TonemapSetting.values())
            RoundVideoValueClickAction.HOT_PIXEL -> chooseEnums(key, row.title, HotPixelSetting.values())
            RoundVideoValueClickAction.SHADING -> chooseEnums(key, row.title, ShadingSetting.values())
            RoundVideoValueClickAction.DISTORTION -> chooseEnums(key, row.title, DistortionCorrectionSetting.values())
            RoundVideoValueClickAction.ABERRATION -> chooseEnums(key, row.title, AberrationCorrectionSetting.values())
            RoundVideoValueClickAction.COLOR_TEMPERATURE -> choose(
                key,
                row.title,
                arrayOf("2700 K", "3200 K", "4000 K", "5000 K", "5600 K", "6500 K", "7500 K"),
                arrayOf("2700", "3200", "4000", "5000", "5600", "6500", "7500"),
            )
            RoundVideoValueClickAction.DOWNSCALE_FILTER -> chooseEnums(key, row.title, DownscaleFilterSetting.values())
            RoundVideoValueClickAction.GL_SHARPENING -> choose(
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
            RoundVideoValueClickAction.I_FRAME_INTERVAL -> choose(
                key,
                row.title,
                RoundVideoSettingsFormatter.secondsLabels(1, 2, 3, 5),
                arrayOf("1", "2", "3", "5"),
            )
            RoundVideoValueClickAction.VIDEO_BITRATE_MODE -> chooseEnums(key, row.title, VideoBitrateModeSetting.values())
            RoundVideoValueClickAction.VIDEO_QP_MAX -> choose(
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
            RoundVideoValueClickAction.AUDIO_SOURCE -> chooseEnums(key, row.title, AudioSourceSetting.values())
            RoundVideoValueClickAction.AUDIO_CHANNELS -> choose(
                key,
                row.title,
                arrayOf(
                    RoundVideoSettingsFormatter.audioChannelsLabel(1),
                    RoundVideoSettingsFormatter.audioChannelsLabel(2),
                ),
                arrayOf("1", "2"),
            )
            RoundVideoValueClickAction.AUDIO_BITRATE -> choose(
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
            RoundVideoValueClickAction.RECORDING_START_DELAY -> showDelay()
        }
        return handled
    }

    private fun <T : Enum<T>> chooseEnums(key: String, title: String, choices: Array<T>) {
        val values = Array(choices.size) { choices[it].name }
        val labels = Array(choices.size) { RoundVideoSettingsFormatter.readableEnum(values[it], key = key) }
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
            refresh()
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
                    refresh()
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

    private fun showModePicker(context: Context) {
        val detectedTier = RoundVideoPresets.detectDeviceTier(context, cameraSupportQuery)
        val p = prefs()
        val isManual = p.getBoolean(MODE, RoundVideoPreferences.DEFAULT_MANUAL_MODE)
        val activePreset = if (isManual) {
            RoundVideoDeviceTier.fromStorageValue(p.getString(SELECTED_PRESET, null))
        } else {
            null
        }

        // Order: Automatic, Flagship, Midrange, Budget, Manual.
        val optionIds = arrayOf(
            "auto",
            RoundVideoDeviceTier.FLAGSHIP.storageValue,
            RoundVideoDeviceTier.MIDRANGE.storageValue,
            RoundVideoDeviceTier.BUDGET.storageValue,
            "manual",
        )
        val optionLabels = arrayOf(
            getString(R.string.RVAutomatic),
            getString(R.string.RVPresetFlagship),
            getString(R.string.RVPresetMidrange),
            getString(R.string.RVPresetBudget),
            getString(R.string.RVManualSettings),
        )
        var selectedIndex = when {
            !isManual -> 0
            activePreset == RoundVideoDeviceTier.FLAGSHIP -> 1
            activePreset == RoundVideoDeviceTier.MIDRANGE -> 2
            activePreset == RoundVideoDeviceTier.BUDGET -> 3
            else -> 4
        }

        val itemsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, AndroidUtilities.dp(4f), 0, AndroidUtilities.dp(8f))
        }
        val radioCells = ArrayList<RadioCell>(optionIds.size)
        var dialogToDismiss: DialogInterface? = null

        for (i in optionIds.indices) {
            val tierForRow = RoundVideoDeviceTier.fromStorageValue(optionIds[i])
            if (tierForRow != null && tierForRow == detectedTier) {
                val badge = TextView(context).apply {
                    text = getString(R.string.RVPresetYourDevice)
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                    typeface = AndroidUtilities.bold()
                    setTextColor(Theme.getColor(Theme.key_dialogTextBlue2, resourceProvider))
                    gravity = (if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL
                    setPadding(
                        AndroidUtilities.dp(21f),
                        AndroidUtilities.dp(8f),
                        AndroidUtilities.dp(21f),
                        0,
                    )
                }
                itemsContainer.addView(
                    badge,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }

            val cell = RadioCell(context, true, 21, resourceProvider).apply {
                background = Theme.getSelectorDrawable(false)
                setText(optionLabels[i], i == selectedIndex, i < optionIds.lastIndex)
                setOnClickListener {
                    if (selectedIndex != i) {
                        selectedIndex = i
                        for (j in radioCells.indices) {
                            radioCells[j].setChecked(j == i, true)
                        }
                        when (optionIds[i]) {
                            "auto" -> {
                                prefs().edit()
                                    .putBoolean(MODE, false)
                                    .remove(SELECTED_PRESET)
                                    .apply()
                            }
                            "manual" -> {
                                prefs().edit()
                                    .putBoolean(MODE, true)
                                    .remove(SELECTED_PRESET)
                                    .apply()
                            }
                            else -> {
                                val chosenTier = RoundVideoDeviceTier.fromStorageValue(optionIds[i])
                                if (chosenTier != null) {
                                    RoundVideoPresets.selectPreset(prefs(), chosenTier)
                                }
                            }
                        }
                        RoundVideoPreferences.sanitizePreferences(parentActivity, cameraSupport)
                        refresh()
                        notifyPreviewSettingsChanged(MODE)
                    }
                    dialogToDismiss?.dismiss()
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

        if (previewEnabled) {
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
                text = getString(R.string.RVHeaderMode)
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
            val maxListHeightPx = (context.resources.displayMetrics.heightPixels * 0.42f)
                .toInt()
                .coerceAtLeast(AndroidUtilities.dp(220f))
            val scrollView = MaxHeightScrollView(context, maxListHeightPx).apply {
                isVerticalScrollBarEnabled = true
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
            val estimatedSheetHeight = AndroidUtilities.dp(72f) +
                minOf(maxListHeightPx, optionIds.size * AndroidUtilities.dp(50f) + AndroidUtilities.dp(26f))
            floatingPreviewView?.ensureAboveBottomRegion(estimatedSheetHeight)
            showDialog(sheet)
            return
        }

        val dialog = AlertDialog.Builder(context, resourceProvider)
            .setTitle(getString(R.string.RVHeaderMode))
            .setView(itemsContainer)
            .create()
        dialogToDismiss = dialog
        showDialog(dialog)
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
                prefs().edit()
                    .putInt(RECORDING_START_DELAY, ms)
                    .remove(SELECTED_PRESET)
                    .apply()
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
            RoundVideoPreferences.invalidateRecordingModeCache()
            collapsedSections.clear()
            // Re-create defaults immediately and clamp them to hardware capabilities.
            val currentContext = parentActivity ?: return@setPositiveButton
            RoundVideoPreferences.recordingStartDelayMs(currentContext)
            RoundVideoPreferences.sanitizePreferences(currentContext, cameraSupport)
            createRows()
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
            isAutomatic = isPresetOrAutomatic(),
            prefs = prefs(),
            support = cameraSupportQuery,
            automaticConfig = effectiveNonManualConfig(),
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
        val preset = activePreset()
        return if (automatic() || preset != null) {
            RoundVideoSettingsFormatter.formatAutomaticValue(
                key = key,
                automaticConfig = effectiveNonManualConfig(),
                startDelayMs = startDelayMs,
                maxDurationSec = maxDurationSec,
                activePreset = preset,
            )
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
    ) : FrameLayout(context) {

        private val card: LinearLayout
        private val iconView: ImageView
        private val titleView: TextView
        private val bodyView: TextView
        private val closeButton: ImageView

        init {
            val horizontalPad = AndroidUtilities.dp(16f)
            setPadding(horizontalPad, AndroidUtilities.dp(4f), horizontalPad, AndroidUtilities.dp(12f))

            card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPaddingRelative(
                    AndroidUtilities.dp(14f),
                    AndroidUtilities.dp(6f),
                    AndroidUtilities.dp(6f),
                    AndroidUtilities.dp(10f),
                )
            }

            iconView = ImageView(context).apply {
                setImageResource(R.drawable.msg_info)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val iconParams = LinearLayout.LayoutParams(AndroidUtilities.dp(20f), AndroidUtilities.dp(20f)).apply {
                topMargin = AndroidUtilities.dp(5f)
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

            val textColumnParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                topMargin = AndroidUtilities.dp(4f)
            }
            card.addView(textColumn, textColumnParams)

            closeButton = ImageView(context).apply {
                setImageResource(R.drawable.msg_close)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val iconPad = AndroidUtilities.dp(7f)
                setPadding(iconPad, iconPad, iconPad, iconPad)
                contentDescription = getString(R.string.RVSizeRiskDismiss)
                isClickable = true
                isFocusable = true
                setOnClickListener { dismissSizeRiskWarning() }
            }
            val closeParams = LinearLayout.LayoutParams(AndroidUtilities.dp(32f), AndroidUtilities.dp(32f)).apply {
                marginStart = AndroidUtilities.dp(4f)
            }
            card.addView(closeButton, closeParams)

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
            card.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = AndroidUtilities.dp(12f).toFloat()
                setColor(ColorUtils.setAlphaComponent(accentColor, 26))
                setStroke(AndroidUtilities.dp(1f), ColorUtils.setAlphaComponent(accentColor, 64))
            }
            iconView.colorFilter = PorterDuffColorFilter(accentColor, PorterDuff.Mode.MULTIPLY)
            closeButton.colorFilter = PorterDuffColorFilter(
                ColorUtils.setAlphaComponent(accentColor, 200),
                PorterDuff.Mode.MULTIPLY,
            )
            closeButton.background = Theme.createSelectorDrawable(
                ColorUtils.setAlphaComponent(accentColor, 36),
                Theme.RIPPLE_MASK_CIRCLE_20DP,
            )
            titleView.setTextColor(accentColor)
            bodyView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider))
            titleView.text = RoundVideoSettingsFormatter.formatSizeLimitRiskTitle(assessment)
            bodyView.text = RoundVideoSettingsFormatter.formatSizeLimitRiskBody(assessment)
        }
    }

    private inner class SettingsCodeInputView(
        context: Context,
    ) : LinearLayout(context) {

        private val outlineContainer: OutlineTextContainerView
        private val editText: EditTextBoldCursor
        private val clearButton: ImageView
        private val applyButton: ButtonWithCounterView
        private val bottomDivider: View
        private var isBinding: Boolean = false
        private var controlsEnabled: Boolean = true

        init {
            orientation = VERTICAL

            val content = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(
                    AndroidUtilities.dp(16f),
                    AndroidUtilities.dp(6f),
                    AndroidUtilities.dp(16f),
                    AndroidUtilities.dp(14f),
                )
            }

            outlineContainer = OutlineTextContainerView(context, resourceProvider).apply {
                setText(getString(R.string.RVSettingsCodeHint))
            }

            editText = EditTextBoldCursor(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
                setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider))
                setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, resourceProvider))
                setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourceProvider))
                setCursorSize(AndroidUtilities.dp(20f))
                setCursorWidth(1.5f)
                background = null
                isSingleLine = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                textDirection = View.TEXT_DIRECTION_LTR
                gravity = Gravity.CENTER_VERTICAL or (if (LocaleController.isRTL) Gravity.END else Gravity.START)
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                imeOptions = EditorInfo.IME_ACTION_DONE
                setPaddingRelative(
                    AndroidUtilities.dp(15f),
                    AndroidUtilities.dp(14f),
                    AndroidUtilities.dp(44f),
                    AndroidUtilities.dp(14f),
                )
                setOnFocusChangeListener { _, hasFocus ->
                    outlineContainer.animateSelection(hasFocus, hasFocus || length() > 0)
                }
                setOnEditorActionListener { _, actionId, event ->
                    val isEnter = event != null &&
                        event.keyCode == KeyEvent.KEYCODE_ENTER &&
                        event.action == KeyEvent.ACTION_DOWN
                    if (actionId == EditorInfo.IME_ACTION_DONE || isEnter) {
                        val currentText = text?.toString().orEmpty()
                        pendingCodeInput = currentText
                        if (currentText.isNotBlank()) {
                            applySettingsCode(currentText, this@SettingsCodeInputView)
                        } else {
                            AndroidUtilities.hideKeyboard(this)
                        }
                        true
                    } else {
                        false
                    }
                }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        if (isBinding) return
                        val text = s?.toString().orEmpty()
                        pendingCodeInput = text
                        outlineContainer.animateError(0f)
                        outlineContainer.animateSelection(isFocused, isFocused || text.isNotEmpty())
                        updateActionStates(text)
                    }
                })
            }
            outlineContainer.attachEditText(editText)
            outlineContainer.addView(
                editText,
                LayoutHelper.createFrame(
                    LayoutHelper.MATCH_PARENT,
                    LayoutHelper.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL,
                ),
            )

            clearButton = ImageView(context).apply {
                setImageResource(R.drawable.msg_close)
                scaleType = ImageView.ScaleType.CENTER
                colorFilter = PorterDuffColorFilter(
                    Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, resourceProvider),
                    PorterDuff.Mode.MULTIPLY,
                )
                background = Theme.createSelectorDrawable(
                    Theme.getColor(Theme.key_listSelector, resourceProvider),
                    Theme.RIPPLE_MASK_CIRCLE_20DP,
                )
                contentDescription = getString(R.string.RVSettingsCodeClear)
                visibility = View.GONE
                setOnClickListener {
                    pendingCodeInput = ""
                    editText.setText("")
                    outlineContainer.animateError(0f)
                }
            }
            outlineContainer.addView(
                clearButton,
                FrameLayout.LayoutParams(
                    AndroidUtilities.dp(36f),
                    AndroidUtilities.dp(36f),
                    Gravity.END or Gravity.CENTER_VERTICAL,
                ).apply {
                    marginEnd = AndroidUtilities.dp(6f)
                },
            )

            content.addView(
                outlineContainer,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )

            applyButton = ButtonWithCounterView(context, resourceProvider).setRound().apply {
                setText(getString(R.string.RVSettingsCodeApply), false)
                setOnClickListener {
                    val currentText = editText.text?.toString().orEmpty()
                    pendingCodeInput = currentText
                    applySettingsCode(currentText, this@SettingsCodeInputView)
                }
            }
            val buttonParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                AndroidUtilities.dp(44f),
            ).apply {
                topMargin = AndroidUtilities.dp(10f)
            }
            content.addView(applyButton, buttonParams)

            addView(
                content,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )

            bottomDivider = View(context).apply {
                setBackgroundColor(Theme.getColor(Theme.key_divider, resourceProvider))
            }
            val dividerParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                1,
            ).apply {
                marginStart = AndroidUtilities.dp(20f)
            }
            addView(bottomDivider, dividerParams)
        }

        fun bind(currentInput: String, enabled: Boolean) {
            controlsEnabled = enabled
            isBinding = true
            try {
                if (editText.text?.toString() != currentInput) {
                    editText.setText(currentInput)
                    editText.setSelection(currentInput.length)
                }
                editText.isEnabled = enabled
                editText.isFocusable = enabled
                editText.isFocusableInTouchMode = enabled
                outlineContainer.alpha = if (enabled) 1f else 0.5f
                outlineContainer.animateSelection(
                    editText.isFocused,
                    editText.isFocused || currentInput.isNotEmpty(),
                    false,
                )
                updateActionStates(currentInput)
            } finally {
                isBinding = false
            }
        }

        fun showError() {
            outlineContainer.animateError(1f)
            AndroidUtilities.shakeView(outlineContainer)
        }

        fun clearInputAndFocus() {
            isBinding = true
            try {
                editText.setText("")
                editText.clearFocus()
                outlineContainer.animateError(0f)
                outlineContainer.animateSelection(false, false)
                updateActionStates("")
            } finally {
                isBinding = false
            }
            AndroidUtilities.hideKeyboard(editText)
        }

        private fun updateActionStates(text: String) {
            val hasText = text.isNotEmpty()
            clearButton.visibility = if (controlsEnabled && hasText) View.VISIBLE else View.GONE
            applyButton.isEnabled = controlsEnabled && text.isNotBlank()
        }
    }

    private inner class CollapsibleHeaderCell(context: Context) : FrameLayout(context) {
        private val headerCell = HeaderCell(
            context,
            Theme.key_windowBackgroundWhiteBlueHeader,
            20,
            0,
            0,
            false,
            resourceProvider,
        )
        private val chevronView = ImageView(context).apply {
            setImageResource(R.drawable.news_chevron_down)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            colorFilter = PorterDuffColorFilter(
                Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, resourceProvider),
                PorterDuff.Mode.SRC_IN,
            )
        }

        init {
            background = Theme.getSelectorDrawable(false)
            setPadding(0, AndroidUtilities.dp(4f), 0, AndroidUtilities.dp(4f))
            addView(
                headerCell,
                LayoutHelper.createFrame(
                    LayoutHelper.MATCH_PARENT,
                    LayoutHelper.WRAP_CONTENT.toFloat(),
                    Gravity.FILL_HORIZONTAL or Gravity.CENTER_VERTICAL,
                    0f,
                    0f,
                    if (LocaleController.isRTL) 0f else 36f,
                    0f,
                ),
            )
            addView(
                chevronView,
                LayoutHelper.createFrame(
                    16,
                    16f,
                    (if (LocaleController.isRTL) Gravity.LEFT else Gravity.RIGHT) or Gravity.CENTER_VERTICAL,
                    if (LocaleController.isRTL) 20f else 0f,
                    0f,
                    if (LocaleController.isRTL) 0f else 20f,
                    0f,
                ),
            )
        }

        fun bind(title: String, collapsed: Boolean, animated: Boolean = false) {
            headerCell.setText(title)
            val targetRotation = if (collapsed) {
                if (LocaleController.isRTL) 90f else -90f
            } else {
                0f
            }
            chevronView.animate().cancel()
            if (animated) {
                chevronView.animate()
                    .rotation(targetRotation)
                    .setDuration(220L)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
                    .start()
            } else {
                chevronView.rotation = targetRotation
            }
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
            if (row.type == HEADER && row.key != null) return true
            return (row.type == VALUE || row.type == CHECK || row.type == ACTION || row.type == CODE_COPY) &&
                editable(row)
        }

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val view: View = when (type) {
                HEADER -> CollapsibleHeaderCell(context)
                SHADOW -> ShadowSectionCell(context, 12)
                NOTE -> TextInfoPrivacyCell(context)
                WARNING -> SizeRiskBannerView(context)
                CODE_INPUT -> SettingsCodeInputView(context)
                CODE_COPY -> TextCell(context, resourceProvider).apply {
                    heightDp = 58
                    setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton)
                }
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

        override fun onBindViewHolder(
            holder: RecyclerView.ViewHolder,
            position: Int,
            payloads: MutableList<Any?>,
        ) {
            if (payloads.contains(PAYLOAD_COLLAPSE) && holder.itemView is CollapsibleHeaderCell) {
                val row = rows[position]
                holder.itemView.bind(
                    title = row.title,
                    collapsed = row.collapsed,
                    animated = true,
                )
                return
            }
            super.onBindViewHolder(holder, position, payloads)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            when (row.type) {
                HEADER -> (holder.itemView as CollapsibleHeaderCell).bind(
                    title = row.title,
                    collapsed = row.collapsed,
                    animated = false,
                )
                SHADOW -> Unit
                NOTE -> {
                    if (LIMIT_INFO == row.key) {
                        val maxSec = RoundVideoPreferences.maxAllowedDurationSeconds(parentActivity)
                        (holder.itemView as TextInfoPrivacyCell).setText(
                            RoundVideoSettingsFormatter.formatVideoQualityGroupNote(maxSec),
                        )
                    } else {
                        (holder.itemView as TextInfoPrivacyCell).setText(row.title)
                    }
                }
                WARNING -> (holder.itemView as SizeRiskBannerView).bind(currentSizeRiskState.assessment)
                CODE_INPUT -> (holder.itemView as SettingsCodeInputView).bind(
                    currentInput = pendingCodeInput,
                    enabled = Build.VERSION.SDK_INT >= 28,
                )
                CODE_COPY -> {
                    val cell = holder.itemView as TextCell
                    val rowEditable = editable(row)
                    cell.setTextAndIcon(row.title, R.drawable.msg_copy, false)
                    cell.setSubtitle(
                        if (rowEditable) RoundVideoSettingsCodec.encode(prefs()) else "",
                    )
                    cell.setEnabled(rowEditable, false)
                }
                CHECK -> {
                    val container = holder.itemView as LinearLayout
                    val cell = container.getChildAt(0) as TextCheckCell
                    val rowEditable = editable(row)
                    cell.setEnabled(rowEditable, null)
                    cell.setTextAndCheck(row.title, checkedFor(row.key), true)
                    val description = container.getChildAt(1) as TextView
                    description.text = RoundVideoSettingsFormatter.formatRowDescription(
                        key = row.key,
                        isAutomatic = isPresetOrAutomatic(),
                        prefs = prefs(),
                        support = cameraSupportQuery,
                        automaticConfig = effectiveNonManualConfig(),
                    )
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
                    description.text = RoundVideoSettingsFormatter.formatRowDescription(
                        key = row.key,
                        isAutomatic = isPresetOrAutomatic(),
                        prefs = prefs(),
                        support = cameraSupportQuery,
                        automaticConfig = effectiveNonManualConfig(),
                    )
                    description.alpha = if (rowEditable) 1f else 0.5f
                }
            }
        }

        override fun getItemViewType(position: Int): Int = rows[position].type
    }

    companion object {
        private const val REQUEST_CAMERA_PERMISSION = 20841
        private const val PAYLOAD_COLLAPSE = "collapse"

        private const val SIZE_RISK_WARNING = "size_risk_warning"
        private const val SETTINGS_CODE_SECTION = "settings_code_section"
        private const val SETTINGS_CODE_INPUT = "settings_code_input"
        private const val SETTINGS_CODE_COPY = "settings_code_copy"
        private const val SETTINGS_CODE_INFO = "settings_code_info"
        private const val LIMIT_INFO = "duration_limit_info"
        private const val RESET = "reset"
        private const val INFO = "info"

        private const val HEADER = 0
        private const val VALUE = 1
        private const val CHECK = 2
        private const val NOTE = 3
        private const val ACTION = 4
        private const val WARNING = 5
        private const val CODE_INPUT = 6
        private const val CODE_COPY = 7
        private const val SHADOW = 8
    }
}
