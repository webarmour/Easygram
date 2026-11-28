/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Based on UpdateLayout from Telegram for Android (TMessagesProj_AppStandalone),
 * Copyright Nikolai Kudashov and Telegram for Android contributors.
 * Modifications Copyright webarmour, 2026.
 */

package org.telegram.easygram.updater

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedTextView
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.MediaActionDrawable
import org.telegram.ui.Components.RadialProgress2
import org.telegram.ui.IUpdateLayout

class EasygramUpdateLayout(
    private val activity: Activity,
    private val sideMenuContainer: ViewGroup?
) : IUpdateLayout(activity, sideMenuContainer) {

    private var updateLayout: FrameLayout? = null
    private var updateLayoutIcon: RadialProgress2? = null
    private var updateTextView: AnimatedTextView? = null
    private var updateSizeTextView: AnimatedTextView.AnimatedTextDrawable? = null
    private var easygramMode = false
    private var easygramClick: Runnable? = null

    /** Enables the Easygram updater without changing Telegram's standalone update flow. */
    fun setEasygramClickListener(listener: Runnable?) {
        easygramMode = true
        easygramClick = listener
    }

    /** Render the same native bottom update bar from Easygram's independent update state. */
    fun updateEasygramState(available: Boolean, downloading: Boolean, percent: Int, ready: Boolean) {
        if (!easygramMode || sideMenuContainer == null) return
        if (available) {
            createUpdateUI(0)
            val icon = updateLayoutIcon ?: return
            val textView = updateTextView ?: return
            val sizeView = updateSizeTextView ?: return
            val container = updateLayout ?: return
            icon.setIcon(
                when {
                    downloading -> MediaActionDrawable.ICON_CANCEL
                    ready -> MediaActionDrawable.ICON_UPDATE
                    else -> MediaActionDrawable.ICON_DOWNLOAD
                },
                true,
                true
            )
            icon.setProgress(if (downloading) percent / 100.0f else 0f, true)
            textView.setText(
                when {
                    downloading -> "Скачивание $percent%"
                    ready -> "Установить easygram"
                    else -> "Обновить easygram"
                },
                true
            )
            sizeView.setText(null, true)
            if (container.tag == null) {
                container.visibility = View.VISIBLE
                container.tag = 1
                container.animate()
                    .translationY(0f)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT)
                    .setDuration(180)
                    .start()
            }
        } else {
            val container = updateLayout ?: return
            if (container.tag != null) {
                container.tag = null
                container.animate()
                    .translationY(dp(44f).toFloat())
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT)
                    .setDuration(180)
                    .withEndAction {
                        if (container.tag == null) {
                            container.visibility = View.INVISIBLE
                        }
                    }
                    .start()
            }
        }
    }

    override fun updateFileProgress(args: Array<Any>?) {
        if (easygramMode || updateTextView == null || args == null) return
        if (SharedConfig.isAppUpdateAvailable()) {
            val location = args[0] as? String
            val fileName = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document)
            if (fileName != null && fileName == location) {
                val loadedSize = args[1] as Long
                val totalSize = args[2] as Long
                val loadProgress = loadedSize / totalSize.toFloat()
                updateLayoutIcon?.setProgress(loadProgress, true)
                updateTextView?.setText(
                    LocaleController.formatString(
                        R.string.AppUpdateDownloading,
                        (loadProgress * 100).toInt()
                    )
                )
            }
        }
    }

    override fun createUpdateUI(currentAccount: Int) {
        val host = sideMenuContainer ?: return
        if (updateLayout != null) return

        val container = FrameLayout(activity)
        container.visibility = View.INVISIBLE
        container.translationY = dp(44f).toFloat()
        container.background = if (easygramMode) {
            Theme.AdaptiveRipple.filledRectByKey(Theme.key_featuredStickers_addButton, 0f)
        } else {
            Theme.getSelectorDrawable(0x40ffffff, false)
        }
        host.addView(
            container,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 44, Gravity.LEFT or Gravity.BOTTOM)
        )
        container.setOnClickListener {
            if (easygramMode) {
                easygramClick?.run()
                return@setOnClickListener
            }
            if (!SharedConfig.isAppUpdateAvailable()) {
                return@setOnClickListener
            }
            val icon = updateLayoutIcon ?: return@setOnClickListener
            when (icon.icon) {
                MediaActionDrawable.ICON_DOWNLOAD -> {
                    FileLoader.getInstance(currentAccount)
                        .loadFile(SharedConfig.pendingAppUpdate.document, "update", FileLoader.PRIORITY_NORMAL, 1)
                    updateAppUpdateViews(currentAccount, true)
                }
                MediaActionDrawable.ICON_CANCEL -> {
                    FileLoader.getInstance(currentAccount)
                        .cancelLoadFile(SharedConfig.pendingAppUpdate.document)
                    updateAppUpdateViews(currentAccount, true)
                }
                else -> {
                    AndroidUtilities.openForView(SharedConfig.pendingAppUpdate.document, true, activity)
                }
            }
        }
        updateLayout = container

        val textView = object : AnimatedTextView(activity, true, true, true) {
            override fun onDraw(canvas: Canvas) {
                updateSizeTextView?.let { sizeView ->
                    sizeView.setBounds(0, 0, measuredWidth - dp(20f), measuredHeight)
                    sizeView.draw(canvas)
                }

                canvas.save()
                canvas.translate(dp(15f).toFloat(), 0f)
                super.onDraw(canvas)
                canvas.translate((measuredWidth - width()) / 2f - dp(30f), dp(11f).toFloat())
                updateLayoutIcon?.draw(canvas)
                canvas.restore()
            }

            override fun verifyDrawable(who: Drawable): Boolean {
                return super.verifyDrawable(who) || who === updateSizeTextView
            }
        }
        textView.setTextSize(dp(15f).toFloat())
        textView.setTypeface(AndroidUtilities.bold())
        textView.setTextColor(0xffffffff.toInt())
        textView.setGravity(Gravity.CENTER)
        container.addView(textView, LayoutHelper.createFrameMatchParent())
        textView.setText(LocaleController.getString(R.string.AppUpdateBeta), false)
        updateTextView = textView

        val icon = RadialProgress2(textView)
        // MediaActionDrawable defaults to ICON_PLAY (0). Without explicit initialization,
        // the first animated transition calls Theme.playPauseAnimator before it is ready.
        icon.setIcon(MediaActionDrawable.ICON_NONE, false, false)
        icon.setColors(
            0xffffffff.toInt(),
            0xffffffff.toInt(),
            Theme.getColor(Theme.key_featuredStickers_addButton),
            Theme.getColor(Theme.key_featuredStickers_addButton)
        )
        icon.setProgressRect(0, 0, dp(22f), dp(22f))
        icon.setCircleRadius(dp(11f))
        icon.setAsMini()
        updateLayoutIcon = icon

        val sizeView = AnimatedTextView.AnimatedTextDrawable(true, true, true)
        sizeView.callback = textView
        sizeView.setTextSize(dp(14f).toFloat())
        sizeView.setTypeface(AndroidUtilities.bold())
        sizeView.setGravity(Gravity.RIGHT or Gravity.CENTER_VERTICAL)
        sizeView.setTextColor(0xccffffff.toInt())
        updateSizeTextView = sizeView
    }

    override fun updateAppUpdateViews(currentAccount: Int, animated: Boolean) {
        if (easygramMode) return // GitHub update state is rendered separately.
        if (sideMenuContainer == null) return
        if (SharedConfig.isAppUpdateAvailable()) {
            createUpdateUI(currentAccount)
            val icon = updateLayoutIcon ?: return
            val sizeView = updateSizeTextView ?: return
            val container = updateLayout ?: return

            val fileName = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document)
            val path = FileLoader.getInstance(currentAccount)
                .getPathToAttach(SharedConfig.pendingAppUpdate.document, true)
            val showSize: Boolean
            if (path.exists()) {
                icon.setIcon(MediaActionDrawable.ICON_UPDATE, true, animated)
                setUpdateText(LocaleController.getString(R.string.AppUpdateNow), animated)
                showSize = false
            } else {
                if (FileLoader.getInstance(currentAccount).isLoadingFile(fileName)) {
                    icon.setIcon(MediaActionDrawable.ICON_CANCEL, true, animated)
                    icon.setProgress(0f, false)
                    val p = ImageLoader.getInstance().getFileProgress(fileName)
                    setUpdateText(
                        LocaleController.formatString(
                            R.string.AppUpdateDownloading,
                            ((p ?: 0.0f) * 100).toInt()
                        ),
                        animated
                    )
                    showSize = false
                } else {
                    icon.setIcon(MediaActionDrawable.ICON_DOWNLOAD, true, animated)
                    setUpdateText(LocaleController.getString(R.string.AppUpdate), animated)
                    showSize = true
                }
            }
            sizeView.setText(
                if (showSize) AndroidUtilities.formatFileSize(SharedConfig.pendingAppUpdate.document.size) else null,
                animated
            )
            if (container.tag != null) {
                return
            }
            container.visibility = View.VISIBLE
            container.tag = 1
            if (animated) {
                container.animate()
                    .translationY(0f)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT)
                    .setListener(null)
                    .setDuration(180)
                    .start()
            } else {
                container.translationY = 0f
            }
        } else {
            val container = updateLayout
            if (container == null || container.tag == null) {
                return
            }
            container.tag = null
            if (animated) {
                container.animate()
                    .translationY(dp(44f).toFloat())
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT)
                    .setListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (container.tag == null) {
                                container.visibility = View.INVISIBLE
                            }
                        }
                    })
                    .setDuration(180)
                    .start()
            } else {
                container.translationY = dp(44f).toFloat()
                container.visibility = View.INVISIBLE
            }
        }
    }

    private fun setUpdateText(text: String, animate: Boolean) {
        updateTextView?.setText(text, animate)
    }
}
