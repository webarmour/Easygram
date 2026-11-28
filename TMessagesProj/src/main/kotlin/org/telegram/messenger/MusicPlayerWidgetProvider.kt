/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.messenger

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import org.telegram.easygram.widget.MusicWidgetUpdater

/** Home-screen music player widget (Easygram). Rendering and live updates: [MusicWidgetUpdater]. */
open class MusicPlayerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context?, appWidgetManager: AppWidgetManager?, appWidgetIds: IntArray?) {
        ApplicationLoader.postInitApplication()
        MusicWidgetUpdater.getInstance().start()
    }

    override fun onAppWidgetOptionsChanged(
        context: Context?,
        appWidgetManager: AppWidgetManager?,
        appWidgetId: Int,
        newOptions: Bundle?,
    ) {
        // resized: re-render the frames for the new width
        MusicWidgetUpdater.getInstance().start()
    }

    override fun onEnabled(context: Context?) {
        ApplicationLoader.postInitApplication()
        MusicWidgetUpdater.getInstance().start()
    }
}
