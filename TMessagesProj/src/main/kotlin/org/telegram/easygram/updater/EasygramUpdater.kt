/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.updater

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.view.ViewGroup
import org.json.JSONObject
import org.telegram.easygram.core.EasygramBuild
import org.telegram.ui.ActionBar.AlertDialog
import java.lang.ref.WeakReference
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Independent APK updater; Telegram API ID/hash and login are not required. */
object EasygramUpdater {
    private const val CHECK_INTERVAL_MS = 60L * 60L * 1000L
    private const val PREFS_NAME = "easygram_updater"

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val checking = AtomicBoolean(false)
    private val downloading = AtomicBoolean(false)
    private val cancel = AtomicBoolean(false)

    private var layoutRef: WeakReference<EasygramUpdateLayout?> = WeakReference(null)
    private var hostRef: WeakReference<ViewGroup?> = WeakReference(null)
    private var sheetRef: WeakReference<EasygramUpdateSheet?> = WeakReference(null)

    @Volatile
    private var pendingUpdate: UpdateFeedClient.Update? = null

    @Volatile
    private var downloaded = false

    @Volatile
    private var progress = 0

    /** Called on the main thread after the activity's main container has been created. */
    @JvmStatic
    fun attach(activity: Activity?, host: ViewGroup?): EasygramUpdateLayout? {
        if (activity == null || host == null || activity.isFinishing) return null
        var layout = layoutRef.get()
        if (layout == null || hostRef.get() !== host) {
            // Use MainTabsActivity native UpdateLayoutWrapper; do not overlay bottom tabs.
            layout = EasygramUpdateLayout(activity, host)
            layout.setEasygramClickListener { onPanelClicked(activity) }
            // Attaching the hidden view keeps the layout alive until an update arrives.
            layout.createUpdateUI(0)
            layoutRef = WeakReference(layout)
            hostRef = WeakReference(host)
        }
        if (pendingUpdate == null) {
            try {
                val saved = activity.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString("last_manifest", null)
                if (!TextUtils.isEmpty(saved)) {
                    val cached = UpdateFeedClient.parseUpdate(JSONObject(saved!!))
                    if (activity.packageName == cached.packageName &&
                        cached.versionCode > UpdateApkInstaller.currentVersionCode(activity) &&
                        UpdateFeedClient.validUpdate(cached)
                    ) {
                        pendingUpdate = cached
                    }
                }
            } catch (_: Exception) {
                // Ignore an invalid or outdated cached manifest.
            }
        }
        render()
        return layout
    }

    /** Called on LaunchActivity.onResume() and from SettingsActivity. */
    @JvmStatic
    fun check(activity: Activity?, manual: Boolean) {
        if (activity == null || activity.isFinishing) return
        if (EasygramBuild.isPlayStore()) return // Google Play updates the app itself
        val app = activity.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!manual && System.currentTimeMillis() - prefs.getLong("checked_at", 0L) < CHECK_INTERVAL_MS) {
            return
        }
        if (!checking.compareAndSet(false, true)) return
        executor.execute {
            try {
                val name = app.packageName
                val update = UpdateFeedClient.fetchLatestUpdate(name)
                if (update != null && name != update.packageName) {
                    throw IllegalStateException("Канал обновлений настроен для другого пакета: ${update.packageName}")
                }
                val currentCode = UpdateApkInstaller.currentVersionCode(app)
                if (update != null && update.versionCode > currentCode && !UpdateFeedClient.validUpdate(update)) {
                    throw IllegalStateException("Манифест новой версии неполный или небезопасный.")
                }
                prefs.edit()
                    .putLong("checked_at", System.currentTimeMillis())
                    .putString("last_manifest", update?.let { UpdateFeedClient.toJson(it).toString() })
                    .apply()
                if (update == null || update.versionCode <= currentCode) {
                    pendingUpdate = null
                    downloaded = false
                    onUi(activity) {
                        render()
                        if (manual) info(activity, "Обновления easygram", "Установлена актуальная версия.")
                    }
                    return@execute
                }
                val existing = pendingUpdate
                if (existing == null || existing.versionCode != update.versionCode || existing.sha256 != update.sha256) {
                    downloaded = false
                }
                pendingUpdate = update
                onUi(activity) {
                    render()
                    if (manual) showReleaseNotes(activity, update)
                }
            } catch (e: Exception) {
                Log.w("EasygramUpdater", "Failed to check for updates", e)
                if (manual) {
                    onUi(activity) {
                        info(activity, "Не удалось проверить обновления", UpdateApkInstaller.reason(e))
                    }
                }
            } finally {
                checking.set(false)
            }
        }
    }

    private fun render() {
        layoutRef.get()?.updateEasygramState(
            available = pendingUpdate != null,
            downloading = downloading.get(),
            percent = progress,
            ready = downloaded
        )
    }

    private fun onPanelClicked(activity: Activity) {
        if (downloading.get()) {
            cancel.set(true)
            return
        }
        val update = pendingUpdate ?: return
        showReleaseNotes(activity, update)
    }

    private fun showReleaseNotes(activity: Activity, update: UpdateFeedClient.Update) {
        if (activity.isFinishing || activity.isDestroyed || downloading.get()) return
        val previous = sheetRef.get()
        if (previous != null && previous.isShowing) return
        val sheet = EasygramUpdateSheet(
            context = activity,
            version = update.versionName,
            notes = update.changelog,
            downloaded = downloaded
        ) {
            if (pendingUpdate !== update) {
                onPanelClicked(activity)
            } else if (downloaded) {
                UpdateApkInstaller.install(
                    activity,
                    UpdateApkInstaller.targetFile(activity.applicationContext, update),
                    ::info
                )
            } else {
                download(activity, update)
            }
        }
        sheetRef = WeakReference(sheet)
        sheet.show()
    }

    private fun download(activity: Activity, update: UpdateFeedClient.Update) {
        if (!downloading.compareAndSet(false, true)) return
        cancel.set(false)
        progress = 0
        render()
        // Only application Context is held during the long-running network request.
        val app = activity.applicationContext
        val activityRef = WeakReference(activity)
        executor.execute {
            try {
                val target = UpdateApkInstaller.downloadAndVerify(
                    app = app,
                    update = update,
                    isCancelled = { cancel.get() },
                    onProgress = { percent ->
                        progress = percent
                        mainHandler.post(::render)
                    }
                )
                downloaded = true
                activityRef.get()?.let { current ->
                    onUi(current) { UpdateApkInstaller.install(current, target, ::info) }
                }
            } catch (_: CancellationException) {
                // Cancellation is not an error.
            } catch (e: Exception) {
                Log.e("EasygramUpdater", "Unable to download/update", e)
                activityRef.get()?.let { current ->
                    onUi(current) { info(current, "Ошибка обновления", UpdateApkInstaller.reason(e)) }
                }
            } finally {
                downloading.set(false)
                mainHandler.post(::render)
            }
        }
    }

    private fun onUi(activity: Activity, action: () -> Unit) {
        mainHandler.post {
            if (!activity.isFinishing && !activity.isDestroyed) {
                action()
            }
        }
    }

    private fun info(activity: Activity, title: String, message: String) {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Понятно", null)
            .show()
    }
}
