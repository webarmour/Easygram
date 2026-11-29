/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import org.telegram.ui.LaunchActivity
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Foreground service (`dataSync`) that keeps on-device ASR model downloads alive when the user leaves
 * [org.telegram.easygram.asr.ui.EasygramAsrSettingsActivity], minimizes the app, or turns off the screen.
 */
class EasygramAsrDownloadService : Service(), EasygramAsrModelManager.Listener {

    private var isForeground = false
    private var listenerRegistered = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private var lastNotifyMs = 0L
    private var lastModelId: String? = null
    private var lastState = -1
    private var lastPercent = -1
    private var lastBatchIndex = -1
    private var lastBatchTotal = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_ALL) {
            EasygramAsrModelManager.cancelAll()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        instance = this
        val snapshot = EasygramAsrModelManager.getDownloadSnapshot()
        val notification = buildProgressNotification(snapshot)

        if (!isForeground) {
            if (!startForegroundCompat(notification)) {
                // OS denied FGS start (e.g. quota exhausted); the download worker still continues in-process.
                stopSelf()
                return START_NOT_STICKY
            }
            isForeground = true
        }

        if (snapshot == null) {
            // Queue emptied between startForegroundService() and onStartCommand(); stop immediately after
            // satisfying the Android foreground-service start contract.
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        acquireLocks()
        registerListenerIfNeeded()
        updateProgressNotification(snapshot, force = true)
        return START_NOT_STICKY
    }

    override fun onAsrModelChanged(modelId: String) {
        val snapshot = EasygramAsrModelManager.getDownloadSnapshot()
        if (snapshot == null) {
            // Final stop + optional completion notification is handled by onBatchFinished().
            return
        }
        if (snapshot.activeModel.id != lastModelId) {
            // Refresh the finite WakeLock window when moving to the next queued model.
            acquireLocks()
        }
        updateProgressNotification(snapshot, force = false)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ enforces a 6-hour daily background limit on dataSync foreground services.
        // Stop cleanly while leaving .part files intact so the user can resume later.
        FileLog.d("EasygramAsrDownloadService timeout, type=$fgsType")
        EasygramAsrModelManager.cancelAll()
        stopForegroundCompat()
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        unregisterListenerIfNeeded()
        releaseLocks()
        stopForegroundCompat()
        try {
            NotificationManagerCompat.from(applicationContext).cancel(NOTIFICATION_ID_PROGRESS)
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    private fun finishAndStop(result: EasygramAsrModelManager.BatchResult) {
        if (EasygramAsrModelManager.hasActiveDownloads()) {
            // User queued another model right as the previous batch completed.
            EasygramAsrModelManager.getDownloadSnapshot()?.let { updateProgressNotification(it, force = true) }
            return
        }
        stopForegroundCompat()
        stopSelf()
        maybeShowResultNotification(applicationContext, result)
    }

    private fun registerListenerIfNeeded() {
        if (!listenerRegistered) {
            listenerRegistered = true
            EasygramAsrModelManager.addListener(this)
        }
    }

    private fun unregisterListenerIfNeeded() {
        if (listenerRegistered) {
            listenerRegistered = false
            EasygramAsrModelManager.removeListener(this)
        }
    }

    private fun acquireLocks() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                    setReferenceCounted(false)
                    wakeLock = this
                }
                wl.acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                val lock = wifiLock ?: wm.createWifiLock(mode, WIFI_LOCK_TAG).apply {
                    setReferenceCounted(false)
                    wifiLock = this
                }
                if (!lock.isHeld) {
                    lock.acquire()
                }
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (e: Throwable) {
            FileLog.e(e)
        } finally {
            wakeLock = null
        }
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (e: Throwable) {
            FileLog.e(e)
        } finally {
            wifiLock = null
        }
    }

    private fun startForegroundCompat(notification: Notification): Boolean {
        return try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID_PROGRESS, notification, type)
            true
        } catch (e: Throwable) {
            // ForegroundServiceStartNotAllowedException or OEM restriction.
            FileLog.e(e)
            false
        }
    }

    private fun stopForegroundCompat() {
        if (!isForeground) {
            return
        }
        isForeground = false
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    private fun updateProgressNotification(snapshot: EasygramAsrModelManager.DownloadSnapshot, force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val percent = (snapshot.progress * 100f).roundToInt().coerceIn(0, 100)
        val batchIndex = snapshot.completedInBatch + 1
        val structuralChange = snapshot.activeModel.id != lastModelId ||
            snapshot.state != lastState ||
            batchIndex != lastBatchIndex ||
            snapshot.totalInBatch != lastBatchTotal

        if (!force && !structuralChange && percent == lastPercent && now - lastNotifyMs < NOTIFY_INTERVAL_MS) {
            return
        }
        if (!force && !structuralChange && percent < 100 && now - lastNotifyMs < NOTIFY_INTERVAL_MS) {
            return
        }

        lastNotifyMs = now
        lastModelId = snapshot.activeModel.id
        lastState = snapshot.state
        lastPercent = percent
        lastBatchIndex = batchIndex
        lastBatchTotal = snapshot.totalInBatch

        notifySafely(applicationContext, NOTIFICATION_ID_PROGRESS, buildProgressNotification(snapshot))
    }

    private fun buildProgressNotification(snapshot: EasygramAsrModelManager.DownloadSnapshot?): Notification {
        val channelId = ensureNotificationChannel()
        val title: String
        val text: String
        val percent: Int
        val indeterminate: Boolean

        if (snapshot == null) {
            title = LocaleController.getString(R.string.EasygramLocalAiTitle)
            text = LocaleController.getString(R.string.EasygramAsrNotifPreparing)
            percent = 0
            indeterminate = true
        } else {
            val currentIndex = (snapshot.completedInBatch + 1).coerceAtMost(max(1, snapshot.totalInBatch))
            title = if (snapshot.totalInBatch > 1) {
                LocaleController.formatString(
                    R.string.EasygramAsrNotifDownloadingMulti,
                    currentIndex,
                    snapshot.totalInBatch,
                    snapshot.activeModel.title,
                )
            } else {
                LocaleController.formatString(
                    R.string.EasygramAsrNotifDownloading,
                    snapshot.activeModel.title,
                )
            }

            if (snapshot.state == EasygramAsrModelManager.STATE_QUEUED || snapshot.totalBytes <= 0L) {
                text = LocaleController.getString(R.string.EasygramAsrNotifPreparing)
                percent = 0
                indeterminate = true
            } else {
                percent = (snapshot.progress * 100f).roundToInt().coerceIn(0, 100)
                indeterminate = snapshot.downloadedBytes <= 0L && percent == 0
                text = LocaleController.formatString(
                    R.string.EasygramAsrNotifProgress,
                    percent,
                    AndroidUtilities.formatFileSize(snapshot.downloadedBytes),
                    AndroidUtilities.formatFileSize(snapshot.totalBytes),
                )
            }
        }

        val cancelIntent = Intent(applicationContext, EasygramAsrDownloadService::class.java).apply {
            action = ACTION_CANCEL_ALL
        }
        val cancelPendingIntent = PendingIntent.getService(
            applicationContext,
            REQUEST_CODE_CANCEL,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(createOpenSettingsIntent(applicationContext))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, percent, indeterminate)
            .addAction(0, LocaleController.getString(R.string.Cancel), cancelPendingIntent)
            .build()
    }

    companion object {
        const val ACTION_OPEN_ASR_SETTINGS = "org.telegram.easygram.OPEN_ASR_SETTINGS"
        private const val ACTION_START = "org.telegram.easygram.ASR_DOWNLOAD_START"
        private const val ACTION_CANCEL_ALL = "org.telegram.easygram.ASR_DOWNLOAD_CANCEL_ALL"

        private const val NOTIFICATION_ID_PROGRESS = 73501
        private const val NOTIFICATION_ID_RESULT = 73502
        private const val REQUEST_CODE_OPEN = 73501
        private const val REQUEST_CODE_CANCEL = 73502

        private const val NOTIFY_INTERVAL_MS = 500L
        private const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
        private const val WAKE_LOCK_TAG = "easygram:asrModelDownload"
        private const val WIFI_LOCK_TAG = "easygram:asrModelDownloadWifi"

        @Volatile
        private var instance: EasygramAsrDownloadService? = null

        @JvmStatic
        fun start(context: Context) {
            val app = context.applicationContext
            clearResultNotification(app)
            val intent = Intent(app, EasygramAsrDownloadService::class.java).apply {
                action = ACTION_START
            }
            try {
                ContextCompat.startForegroundService(app, intent)
            } catch (e: Throwable) {
                // ForegroundServiceStartNotAllowedException: keep download running in-process without crashing.
                FileLog.e(e)
            }
        }

        @JvmStatic
        internal fun onBatchFinished(context: Context, result: EasygramAsrModelManager.BatchResult) {
            val app = context.applicationContext
            AndroidUtilities.runOnUIThread {
                val running = instance
                if (running != null) {
                    running.finishAndStop(result)
                } else if (!EasygramAsrModelManager.hasActiveDownloads()) {
                    maybeShowResultNotification(app, result)
                }
            }
        }

        /**
         * Re-posts the ongoing progress notification, e.g. right after the user grants POST_NOTIFICATIONS
         * (Android 13+ hides FGS notifications posted while the permission was missing).
         */
        @JvmStatic
        fun refreshNotification() {
            AndroidUtilities.runOnUIThread {
                val running = instance ?: return@runOnUIThread
                val snapshot = EasygramAsrModelManager.getDownloadSnapshot() ?: return@runOnUIThread
                running.updateProgressNotification(snapshot, force = true)
            }
        }

        @JvmStatic
        fun clearResultNotification(context: Context) {
            try {
                NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID_RESULT)
            } catch (e: Throwable) {
                FileLog.e(e)
            }
        }

        private fun ensureNotificationChannel(): String {
            try {
                NotificationsController.checkOtherNotificationsChannel()
            } catch (e: Throwable) {
                // Never let channel bookkeeping prevent startForeground() from being called.
                FileLog.e(e)
            }
            return NotificationsController.OTHER_NOTIFICATIONS_CHANNEL ?: "Other3"
        }

        private fun createOpenSettingsIntent(context: Context): PendingIntent {
            val intent = Intent(context, LaunchActivity::class.java).apply {
                action = ACTION_OPEN_ASR_SETTINGS
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun maybeShowResultNotification(context: Context, result: EasygramAsrModelManager.BatchResult) {
            if (result.succeeded.isEmpty() && result.failed.isEmpty()) {
                return
            }
            // Don't clutter the shade when the user is already watching the model screen in the foreground.
            if (!ApplicationLoader.mainInterfacePaused && EasygramAsrModelManager.isSettingsScreenVisible()) {
                return
            }

            val channelId = ensureNotificationChannel()
            val title: String
            val text: String
            val icon: Int
            if (result.failed.isNotEmpty()) {
                val firstFailure = result.failed.entries.first()
                val reasonRes = when (firstFailure.value) {
                    EasygramAsrModelManager.ERROR_NO_SPACE -> R.string.EasygramAsrErrorNoSpace
                    EasygramAsrModelManager.ERROR_CHECKSUM -> R.string.EasygramAsrErrorChecksum
                    EasygramAsrModelManager.ERROR_WIFI_REQUIRED -> R.string.EasygramAsrErrorWifiRequired
                    else -> R.string.EasygramAsrErrorNetwork
                }
                title = LocaleController.getString(R.string.EasygramAsrNotifFailedTitle)
                text = LocaleController.formatString(
                    R.string.EasygramAsrNotifFailedText,
                    firstFailure.key.title,
                    LocaleController.getString(reasonRes),
                )
                icon = android.R.drawable.stat_notify_error
            } else {
                title = LocaleController.getString(
                    if (result.succeeded.size > 1) R.string.EasygramAsrNotifDoneTitleMulti else R.string.EasygramAsrNotifDoneTitle,
                )
                text = result.succeeded.joinToString(", ") { it.title }
                icon = android.R.drawable.stat_sys_download_done
            }

            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(icon)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(createOpenSettingsIntent(context))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .build()

            notifySafely(context, NOTIFICATION_ID_RESULT, notification)
        }

        private fun canPostNotifications(context: Context): Boolean {
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        }

        @SuppressLint("MissingPermission")
        private fun notifySafely(context: Context, id: Int, notification: Notification) {
            if (!canPostNotifications(context)) {
                return
            }
            try {
                NotificationManagerCompat.from(context).notify(id, notification)
            } catch (e: SecurityException) {
                FileLog.e(e)
            } catch (e: Throwable) {
                FileLog.e(e)
            }
        }
    }
}
