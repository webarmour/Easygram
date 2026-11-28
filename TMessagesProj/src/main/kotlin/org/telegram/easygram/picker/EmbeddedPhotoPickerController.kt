/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.picker

import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.photopicker.EmbeddedPhotoPickerFeatureInfo
import android.widget.photopicker.EmbeddedPhotoPickerSession
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import androidx.photopicker.EmbeddedPhotoPickerView
import androidx.photopicker.ExperimentalPhotoPickerApi
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.ui.Components.LayoutHelper

/**
 * Manages Easygram's Android Embedded Photo Picker session and the offscreen gallery-camera
 * lifecycle extracted from [org.telegram.ui.Components.ChatAttachAlertPhotoLayout].
 *
 * The camera is closed while its grid cell is scrolled out of view: keeping an open camera
 * (even with the preview stopped) makes some vendors (OnePlus/ColorOS) cap the display at 60 Hz,
 * causing gallery scrolling to lose 120 Hz.
 */
class EmbeddedPhotoPickerController internal constructor(
    private val scheduler: UiScheduler,
) {

    constructor() : this(DefaultUiScheduler)

    interface UiScheduler {
        fun post(runnable: Runnable)
        fun cancel(runnable: Runnable)
    }

    interface PickerCallbacks {
        fun onSessionErrorFallback()
        fun onMediaSelected(uris: ArrayList<Uri>)
    }

    interface OffscreenCameraHost {
        fun isCameraOpened(): Boolean
        fun isCameraAnimationInProgress(): Boolean
        fun isOpenCameraAfterInit(): Boolean
        fun isStandaloneCamera(): Boolean
        fun getCurrentCameraView(): Any?
        fun clearStaleCameraView()
        fun hideCamera()
        fun canReopenCamera(): Boolean
        fun showCamera()
    }

    private var embeddedPickerContainer: FrameLayout? = null
    private var embeddedPhotoPickerView: View? = null
    private val embeddedPickerSelection = LinkedHashSet<Uri>()

    private var cameraCellVisible = true
    private var cameraClosedOffscreen = false
    private var cameraViewClosedOffscreen: Any? = null
    private var closeCameraOffscreenScheduled = false
    private var activeCameraHost: OffscreenCameraHost? = null

    private val closeCameraOffscreenRunnable = Runnable {
        closeCameraOffscreenScheduled = false
        activeCameraHost?.let { closeCameraOffscreen(it) }
    }

    fun show(
        container: ViewGroup,
        isChatActivity: Boolean,
        backgroundColor: Int,
        callbacks: PickerCallbacks,
    ): Boolean {
        if (!isChatActivity || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return false
        }
        return try {
            val extVersion = SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            if (extVersion < MIN_EMBEDDED_PICKER_EXT_VERSION ||
                !isEmbeddedPickerSupported(
                    isChatActivity = true,
                    sdkInt = Build.VERSION.SDK_INT,
                    extensionVersion34 = extVersion,
                )
            ) {
                return false
            }
            val existingContainer = embeddedPickerContainer
            if (existingContainer != null) {
                existingContainer.visibility = View.VISIBLE
                existingContainer.bringToFront()
                return true
            }

            embeddedPickerSelection.clear()
            val pickerView = createPickerView(container, callbacks)
            embeddedPhotoPickerView = pickerView

            val overlay = FrameLayout(container.context)
            overlay.setBackgroundColor(backgroundColor)
            overlay.addView(pickerView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            container.addView(overlay, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            overlay.bringToFront()
            embeddedPickerContainer = overlay
            true
        } catch (error: Throwable) {
            FileLog.e(error)
            close(container)
            false
        }
    }

    @OptIn(ExperimentalPhotoPickerApi::class)
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @RequiresExtension(extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, version = MIN_EMBEDDED_PICKER_EXT_VERSION)
    private fun createPickerView(
        container: ViewGroup,
        callbacks: PickerCallbacks,
    ): View {
        val pickerView = EmbeddedPhotoPickerView(container.context)
        pickerView.addEmbeddedPhotoPickerStateChangeListener(
            object : EmbeddedPhotoPickerView.EmbeddedPhotoPickerStateChangeListener {
                override fun onSessionOpened(newSession: EmbeddedPhotoPickerSession) {
                }

                override fun onSessionError(throwable: Throwable) {
                    FileLog.e(throwable)
                    AndroidUtilities.runOnUIThread {
                        close(container)
                        callbacks.onSessionErrorFallback()
                    }
                }

                override fun onUriPermissionGranted(uris: List<Uri>) {
                    applyOrderedSelectionDelta(embeddedPickerSelection, granted = uris, revoked = null)
                }

                override fun onUriPermissionRevoked(uris: List<Uri>) {
                    applyOrderedSelectionDelta(embeddedPickerSelection, granted = null, revoked = uris)
                }

                override fun onSelectionComplete() {
                    val selected = ArrayList(embeddedPickerSelection)
                    if (selected.isEmpty()) {
                        close(container)
                    } else {
                        callbacks.onMediaSelected(selected)
                    }
                }
            },
        )
        pickerView.setEmbeddedPhotoPickerFeatureInfo(
            EmbeddedPhotoPickerFeatureInfo.Builder()
                .setMimeTypes(listOf("image/*", "video/*"))
                .setOrderedSelection(true)
                .build(),
        )
        return pickerView
    }

    fun close(container: ViewGroup) {
        val overlay = embeddedPickerContainer
        if (overlay != null) {
            container.removeView(overlay)
            embeddedPickerContainer = null
            embeddedPhotoPickerView = null
            embeddedPickerSelection.clear()
        }
    }

    fun handleBackPressed(container: ViewGroup): Boolean {
        if (embeddedPickerContainer != null) {
            close(container)
            return true
        }
        return false
    }

    fun isCameraClosedOffscreen(): Boolean = cameraClosedOffscreen

    fun onCameraCreated() {
        cameraClosedOffscreen = false
        cameraViewClosedOffscreen = null
    }

    fun setCameraCellVisible(visible: Boolean, host: OffscreenCameraHost) {
        cameraCellVisible = visible
        updateCameraForCellVisibility(host)
    }

    fun updateCameraForCellVisibility(host: OffscreenCameraHost) {
        activeCameraHost = host
        val shouldClose = shouldScheduleOffscreenClose(
            cameraCellVisible = cameraCellVisible,
            cameraOpened = host.isCameraOpened(),
            cameraAnimationInProgress = host.isCameraAnimationInProgress(),
        )
        if (!shouldClose) {
            if (closeCameraOffscreenScheduled) {
                closeCameraOffscreenScheduled = false
                scheduler.cancel(closeCameraOffscreenRunnable)
            }
            if (cameraClosedOffscreen) {
                reopenCameraAfterOffscreen(host)
            }
        } else if (!cameraClosedOffscreen && host.getCurrentCameraView() != null && !closeCameraOffscreenScheduled) {
            // Posted (not run inline): called from onScrolled/onCameraInit; scheduled once per transition.
            closeCameraOffscreenScheduled = true
            scheduler.post(closeCameraOffscreenRunnable)
        }
    }

    fun closeCameraOffscreen(host: OffscreenCameraHost) {
        val currentView = host.getCurrentCameraView()
        if (!shouldCloseCameraOffscreen(
                cameraCellVisible = cameraCellVisible,
                cameraOpened = host.isCameraOpened(),
                cameraAnimationInProgress = host.isCameraAnimationInProgress(),
                cameraClosedOffscreen = cameraClosedOffscreen,
                hasCameraView = currentView != null,
                openCameraAfterInit = host.isOpenCameraAfterInit(),
                isStandaloneCamera = host.isStandaloneCamera(),
            )
        ) {
            return
        }
        cameraClosedOffscreen = true
        cameraViewClosedOffscreen = currentView
        host.hideCamera()
    }

    fun reopenCameraAfterOffscreen(host: OffscreenCameraHost) {
        cameraClosedOffscreen = false
        val currentView = host.getCurrentCameraView()
        if (currentView != null && currentView === cameraViewClosedOffscreen) {
            // Still waiting for delayed removal in hideCamera: let showCamera create a fresh view now.
            host.clearStaleCameraView()
        }
        cameraViewClosedOffscreen = null
        if (!host.canReopenCamera()) {
            return
        }
        host.showCamera()
    }

    private object DefaultUiScheduler : UiScheduler {
        override fun post(runnable: Runnable) {
            AndroidUtilities.runOnUIThread(runnable)
        }

        override fun cancel(runnable: Runnable) {
            AndroidUtilities.cancelRunOnUIThread(runnable)
        }
    }

    companion object {
        const val MIN_EMBEDDED_PICKER_SDK = 34
        const val MIN_EMBEDDED_PICKER_EXT_VERSION = 15

        @JvmStatic
        fun isEmbeddedPickerSupported(
            isChatActivity: Boolean,
            sdkInt: Int,
            extensionVersion34: Int,
        ): Boolean {
            return isChatActivity &&
                sdkInt >= MIN_EMBEDDED_PICKER_SDK &&
                extensionVersion34 >= MIN_EMBEDDED_PICKER_EXT_VERSION
        }

        @JvmStatic
        fun <T> applyOrderedSelectionDelta(
            selection: MutableSet<T>,
            granted: Collection<T>?,
            revoked: Collection<T>?,
        ) {
            if (granted != null) {
                selection.addAll(granted)
            }
            if (revoked != null) {
                selection.removeAll(revoked.toSet())
            }
        }

        @JvmStatic
        fun shouldScheduleOffscreenClose(
            cameraCellVisible: Boolean,
            cameraOpened: Boolean,
            cameraAnimationInProgress: Boolean,
        ): Boolean {
            return !cameraCellVisible && !cameraOpened && !cameraAnimationInProgress
        }

        @JvmStatic
        fun shouldCloseCameraOffscreen(
            cameraCellVisible: Boolean,
            cameraOpened: Boolean,
            cameraAnimationInProgress: Boolean,
            cameraClosedOffscreen: Boolean,
            hasCameraView: Boolean,
            openCameraAfterInit: Boolean,
            isStandaloneCamera: Boolean,
        ): Boolean {
            return !cameraCellVisible &&
                !cameraOpened &&
                !cameraAnimationInProgress &&
                !cameraClosedOffscreen &&
                hasCameraView &&
                !openCameraAfterInit &&
                !isStandaloneCamera
        }
    }
}
