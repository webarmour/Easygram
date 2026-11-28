/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.picker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddedPhotoPickerControllerTest {

    private class FakeScheduler : EmbeddedPhotoPickerController.UiScheduler {
        val posted = ArrayList<Runnable>()
        var cancelCount = 0

        override fun post(runnable: Runnable) {
            posted.add(runnable)
        }

        override fun cancel(runnable: Runnable) {
            if (posted.remove(runnable)) {
                cancelCount++
            }
        }

        fun runAll() {
            val snapshot = ArrayList(posted)
            posted.clear()
            snapshot.forEach { it.run() }
        }
    }

    private class FakeHost : EmbeddedPhotoPickerController.OffscreenCameraHost {
        var opened = false
        var animating = false
        var openAfterInit = false
        var standalone = false
        var cameraView: Any? = Any()
        var canReopen = true
        var hideCount = 0
        var showCount = 0
        var clearStaleCount = 0

        override fun isCameraOpened() = opened
        override fun isCameraAnimationInProgress() = animating
        override fun isOpenCameraAfterInit() = openAfterInit
        override fun isStandaloneCamera() = standalone
        override fun getCurrentCameraView(): Any? = cameraView
        override fun clearStaleCameraView() {
            clearStaleCount++
            cameraView = null
        }

        override fun hideCamera() {
            hideCount++
        }

        override fun canReopenCamera() = canReopen
        override fun showCamera() {
            showCount++
            cameraView = Any()
        }
    }

    @Test
    fun isEmbeddedPickerSupported_requiresChatActivitySdk34AndExt15() {
        assertTrue(EmbeddedPhotoPickerController.isEmbeddedPickerSupported(true, 34, 15))
        assertTrue(EmbeddedPhotoPickerController.isEmbeddedPickerSupported(true, 35, 16))
        assertFalse(EmbeddedPhotoPickerController.isEmbeddedPickerSupported(false, 34, 15))
        assertFalse(EmbeddedPhotoPickerController.isEmbeddedPickerSupported(true, 33, 15))
        assertFalse(EmbeddedPhotoPickerController.isEmbeddedPickerSupported(true, 34, 14))
    }

    @Test
    fun applyOrderedSelectionDelta_preservesSelectionOrderAndRemovesRevoked() {
        val selection = LinkedHashSet<String>()
        EmbeddedPhotoPickerController.applyOrderedSelectionDelta(selection, listOf("a", "b", "c"), null)
        EmbeddedPhotoPickerController.applyOrderedSelectionDelta(selection, listOf("b", "d"), listOf("a", "c"))
        assertEquals(listOf("b", "d"), selection.toList())
    }

    @Test
    fun offscreenCamera_scrollOutSchedulesOnceAndCancelsIfScrolledBackBeforeFlush() {
        val scheduler = FakeScheduler()
        val host = FakeHost()
        val controller = EmbeddedPhotoPickerController(scheduler)

        controller.setCameraCellVisible(false, host)
        controller.setCameraCellVisible(false, host)
        assertEquals(1, scheduler.posted.size)
        assertEquals(0, host.hideCount)

        // Scrolling back before the posted runnable fires cancels the close cleanly
        controller.setCameraCellVisible(true, host)
        assertEquals(0, scheduler.posted.size)
        assertEquals(1, scheduler.cancelCount)
        assertFalse(controller.isCameraClosedOffscreen())
        assertEquals(0, host.hideCount)
    }

    @Test
    fun offscreenCamera_closesOffscreenAndReopensWithStaleViewCleared() {
        val scheduler = FakeScheduler()
        val host = FakeHost()
        val originalView = host.cameraView
        val controller = EmbeddedPhotoPickerController(scheduler)

        controller.setCameraCellVisible(false, host)
        scheduler.runAll()

        assertTrue(controller.isCameraClosedOffscreen())
        assertEquals(1, host.hideCount)
        assertEquals(originalView, host.cameraView)

        // Scroll back into view while delayed removal of originalView hasn't happened yet
        controller.setCameraCellVisible(true, host)
        assertFalse(controller.isCameraClosedOffscreen())
        assertEquals(1, host.clearStaleCount)
        assertEquals(1, host.showCount)
    }

    @Test
    fun offscreenCamera_skipsCloseForStandaloneOrPendingInitAndRespectsCanReopen() {
        val scheduler = FakeScheduler()
        val host = FakeHost().apply { standalone = true }
        val controller = EmbeddedPhotoPickerController(scheduler)

        controller.setCameraCellVisible(false, host)
        scheduler.runAll()
        assertFalse(controller.isCameraClosedOffscreen())
        assertEquals(0, host.hideCount)

        host.standalone = false
        host.canReopen = false
        controller.setCameraCellVisible(false, host)
        scheduler.runAll()
        assertTrue(controller.isCameraClosedOffscreen())
        assertEquals(1, host.hideCount)

        controller.setCameraCellVisible(true, host)
        assertFalse(controller.isCameraClosedOffscreen())
        assertNull(host.cameraView)
        assertEquals(0, host.showCount)
    }
}
