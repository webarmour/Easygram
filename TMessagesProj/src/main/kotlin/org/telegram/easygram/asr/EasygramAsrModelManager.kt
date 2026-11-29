/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.os.StatFs
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.UserConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min

/**
 * Downloads, verifies and deletes speech recognition models.
 *
 * Files live in `files/easygram/asr/<model id>/`, outside of the cache Telegram clears. A file is
 * downloaded into `<name>.part` (resumed with an HTTP Range request after an interruption), checked against
 * its size and SHA-256 and only then renamed; `ready` is written last, holding the hashes of the catalog
 * entry. A verified replacement becomes active by switching the saved directory.
 */
object EasygramAsrModelManager {

    const val STATE_NONE = 0
    const val STATE_QUEUED = 1
    const val STATE_DOWNLOADING = 2
    const val STATE_READY = 3
    const val STATE_UPDATE = 4

    const val ERROR_NONE = 0
    const val ERROR_NETWORK = 1
    const val ERROR_NO_SPACE = 2
    const val ERROR_CHECKSUM = 3
    const val ERROR_WIFI_REQUIRED = 4

    fun interface Listener {
        /** Called on the UI thread whenever the state, progress or error of a model changes. */
        fun onAsrModelChanged(modelId: String)
    }

    data class DownloadSnapshot(
        val activeModel: EasygramAsrModels.Model,
        val state: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val progress: Float,
        val completedInBatch: Int,
        val totalInBatch: Int,
        val queuedCount: Int,
    )

    internal data class BatchResult(
        val succeeded: List<EasygramAsrModels.Model>,
        val failed: Map<EasygramAsrModels.Model, Int>,
    )

    private class Task(val model: EasygramAsrModels.Model) {
        @Volatile var cancelled = false
        @Volatile var downloaded = 0L
        @Volatile var total = model.totalSize()
        @Volatile var started = false
        @Volatile var allowMetered = false
        @Volatile var activeConnection: HttpURLConnection? = null
        val finished = CountDownLatch(1)
    }

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val tasks = LinkedHashMap<String, Task>()
    private val lastErrors = HashMap<String, Int>()
    private val readyCache = HashMap<String, Boolean>()
    private val batchSucceeded = ArrayList<EasygramAsrModels.Model>()
    private val batchFailed = LinkedHashMap<EasygramAsrModels.Model, Int>()
    private var batchTotal = 0
    private var batchCompleted = 0
    private var worker: Thread? = null
    private val visibleSettingsScreens = AtomicInteger(0)
    private val controlExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "easygramAsrControl").apply { isDaemon = true }
    }

    @JvmStatic
    fun addListener(l: Listener) {
        listeners.add(l)
    }

    @JvmStatic
    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    @JvmStatic
    fun onSettingsScreenVisibilityChanged(visible: Boolean) {
        if (visible) {
            visibleSettingsScreens.incrementAndGet()
        } else {
            visibleSettingsScreens.updateAndGet { current -> max(0, current - 1) }
        }
    }

    @JvmStatic
    fun isSettingsScreenVisible(): Boolean = visibleSettingsScreens.get() > 0

    private fun notifyChanged(id: String) {
        AndroidUtilities.runOnUIThread {
            for (l in listeners) {
                l.onAsrModelChanged(id)
            }
        }
    }

    private fun notifyChats() {
        AndroidUtilities.runOnUIThread {
            for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
                if (UserConfig.getInstance(a).isClientActivated) {
                    NotificationCenter.getInstance(a).postNotificationName(
                        NotificationCenter.updateInterfaces,
                        MessagesController.UPDATE_MASK_ALL,
                    )
                }
            }
        }
    }

    internal fun baseDir(): File = File(ApplicationLoader.getFilesDirFixed(), "easygram/asr")

    @JvmStatic
    fun modelDir(m: EasygramAsrModels.Model): File =
        File(baseDir(), prefs().getString("dir_${m.id}", m.id) ?: m.id)

    private fun prefs(): SharedPreferences =
        ApplicationLoader.applicationContext.getSharedPreferences("asr_versions", Context.MODE_PRIVATE)

    internal fun latest(model: EasygramAsrModels.Model): EasygramAsrModels.Model =
        EasygramAsrCatalog.resolve(model, prefs().getString("catalog", "") ?: "")

    @JvmStatic
    fun downloadSize(model: EasygramAsrModels.Model): Long = latest(model).totalSize()

    @JvmStatic
    fun checkUpdates() {
        Thread({
            try {
                refreshCatalog()
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }, "asrCatalog").start()
    }

    @Synchronized
    @Throws(Exception::class)
    private fun refreshCatalog() {
        val json = EasygramAsrCatalog.fetch()
        if (json != null && json != (prefs().getString("catalog", "") ?: "")) {
            prefs().edit().putString("catalog", json).apply()
            for (model in EasygramAsrModels.all()) {
                notifyChanged(model.id)
            }
        }
    }

    @JvmStatic
    fun isReady(m: EasygramAsrModels.Model): Boolean {
        synchronized(readyCache) {
            readyCache[m.id]?.let { return it }
        }
        val dir = modelDir(m)
        val resolved = EasygramAsrCatalog.resolve(m, prefs().getString("installed_${m.id}", "") ?: "")
        val ready = AsrModelDownloader.verifyInstalledDir(dir, resolved)
        synchronized(readyCache) {
            readyCache[m.id] = ready
        }
        return ready
    }

    @JvmStatic
    fun getState(m: EasygramAsrModels.Model): Int {
        synchronized(tasks) {
            val t = tasks[m.id]
            if (t != null && !t.cancelled) {
                return if (t.started) STATE_DOWNLOADING else STATE_QUEUED
            }
        }
        if (!isReady(m)) return STATE_NONE
        val installed = EasygramAsrCatalog.resolve(m, prefs().getString("installed_${m.id}", "") ?: "")
        return if (AsrModelDownloader.readySignature(installed) == AsrModelDownloader.readySignature(latest(m))) {
            STATE_READY
        } else {
            STATE_UPDATE
        }
    }

    /** Downloaded part of the model, 0..1, while it downloads. */
    @JvmStatic
    fun getProgress(m: EasygramAsrModels.Model): Float {
        synchronized(tasks) {
            val t = tasks[m.id]
            if (t == null || t.cancelled) {
                return if (isReady(m)) 1f else 0f
            }
            return min(1f, t.downloaded / max(1L, t.total).toFloat())
        }
    }

    @JvmStatic
    fun getLastError(m: EasygramAsrModels.Model): Int {
        synchronized(tasks) {
            return lastErrors[m.id] ?: ERROR_NONE
        }
    }

    @JvmStatic
    fun hasActiveDownloads(): Boolean {
        synchronized(tasks) {
            return tasks.values.any { !it.cancelled }
        }
    }

    @JvmStatic
    fun getDownloadSnapshot(): DownloadSnapshot? {
        synchronized(tasks) {
            var active: Task? = null
            var queued = 0
            for (t in tasks.values) {
                if (t.cancelled) continue
                if (t.started) {
                    active = t
                } else {
                    if (active == null) {
                        active = t
                    }
                    queued++
                }
            }
            val current = active ?: return null
            val total = max(1L, current.total)
            val downloaded = current.downloaded.coerceIn(0L, total)
            return DownloadSnapshot(
                activeModel = current.model,
                state = if (current.started) STATE_DOWNLOADING else STATE_QUEUED,
                downloadedBytes = downloaded,
                totalBytes = total,
                progress = min(1f, downloaded / total.toFloat()),
                completedInBatch = batchCompleted,
                totalInBatch = max(batchTotal, batchCompleted + 1),
                queuedCount = queued,
            )
        }
    }

    /** Bytes taken by all downloaded and partially downloaded models. */
    @JvmStatic
    fun getUsedSpace(): Long = AsrModelDownloader.dirSize(baseDir())

    @JvmStatic
    fun isOnMeteredNetwork(): Boolean {
        return try {
            val cm = ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.isActiveNetworkMetered
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Queues the model. Returns [ERROR_WIFI_REQUIRED] without queueing when "Wi-Fi only" is on and the
     * network is metered, unless [allowMetered] (the user confirmed the download over mobile data).
     */
    @JvmStatic
    fun download(m: EasygramAsrModels.Model, allowMetered: Boolean): Int {
        if (!allowMetered && EasygramAsrSettings.isWifiOnly() && isOnMeteredNetwork()) {
            return ERROR_WIFI_REQUIRED
        }
        synchronized(tasks) {
            val existing = tasks[m.id]
            if ((existing != null && !existing.cancelled) || getState(m) == STATE_READY) {
                return ERROR_NONE
            }
            val task = Task(m)
            task.allowMetered = allowMetered
            tasks[m.id] = task
            lastErrors.remove(m.id)
            batchFailed.remove(m)
            batchTotal++
            if (worker == null) {
                val thread = Thread({ workLoop() }, "easygramAsrDownload")
                thread.priority = max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1)
                worker = thread
                thread.start()
            }
        }
        EasygramAsrDownloadService.start(ApplicationLoader.applicationContext)
        notifyChanged(m.id)
        return ERROR_NONE
    }

    @JvmStatic
    fun cancel(m: EasygramAsrModels.Model) {
        var connectionToClose: HttpURLConnection? = null
        synchronized(tasks) {
            val t = tasks[m.id]
            if (t != null && !t.cancelled) {
                t.cancelled = true
                connectionToClose = t.activeConnection
                if (!t.started) {
                    tasks.remove(m.id)
                    batchTotal = max(batchCompleted, batchTotal - 1)
                    t.finished.countDown()
                }
            }
        }
        disconnectAsync(connectionToClose)
        notifyChanged(m.id)
    }

    @JvmStatic
    fun cancelAll() {
        val connectionsToClose = ArrayList<HttpURLConnection>()
        val changedIds = ArrayList<String>()
        synchronized(tasks) {
            val iterator = tasks.values.iterator()
            while (iterator.hasNext()) {
                val t = iterator.next()
                if (!t.cancelled) {
                    t.cancelled = true
                    changedIds.add(t.model.id)
                    t.activeConnection?.let { connectionsToClose.add(it) }
                }
                if (!t.started) {
                    iterator.remove()
                    batchTotal = max(batchCompleted, batchTotal - 1)
                    t.finished.countDown()
                }
            }
        }
        for (conn in connectionsToClose) {
            disconnectAsync(conn)
        }
        for (id in changedIds) {
            notifyChanged(id)
        }
    }

    @JvmStatic
    fun delete(m: EasygramAsrModels.Model) {
        val taskToAwait: Task?
        synchronized(tasks) {
            taskToAwait = tasks[m.id]
        }
        cancel(m)
        EasygramAsrEngine.releaseIfLoaded(m)
        synchronized(readyCache) {
            readyCache[m.id] = false
        }
        notifyChanged(m.id)
        notifyChats()
        controlExecutor.execute {
            try {
                taskToAwait?.finished?.await(5, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            synchronized(tasks) {
                val active = tasks[m.id]
                if (active != null && active !== taskToAwait && !active.cancelled) {
                    return@execute
                }
            }
            val base = baseDir()
            AsrModelDownloader.deleteRecursive(File(base, m.id))
            AsrModelDownloader.deleteRecursive(File(base, "${m.id}.a"))
            AsrModelDownloader.deleteRecursive(File(base, "${m.id}.b"))
            synchronized(readyCache) {
                readyCache[m.id] = false
            }
            notifyChanged(m.id)
            notifyChats()
        }
    }

    @JvmStatic
    fun deleteAll() {
        val tasksToAwait: List<Task>
        synchronized(tasks) {
            tasksToAwait = ArrayList(tasks.values)
        }
        cancelAll()
        for (m in EasygramAsrModels.all()) {
            EasygramAsrEngine.releaseIfLoaded(m)
        }
        synchronized(readyCache) {
            readyCache.clear()
        }
        for (m in EasygramAsrModels.all()) {
            notifyChanged(m.id)
        }
        notifyChats()
        controlExecutor.execute {
            for (t in tasksToAwait) {
                try {
                    t.finished.await(5, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            synchronized(tasks) {
                if (tasks.values.any { !it.cancelled }) {
                    return@execute
                }
            }
            AsrModelDownloader.deleteRecursive(baseDir())
            synchronized(readyCache) {
                readyCache.clear()
            }
            for (m in EasygramAsrModels.all()) {
                notifyChanged(m.id)
            }
            notifyChats()
        }
    }

    private fun disconnectAsync(conn: HttpURLConnection?) {
        if (conn == null) return
        controlExecutor.execute {
            try {
                conn.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    @JvmStatic
    @Throws(Exception::class)
    fun sha256(file: File): String = AsrModelDownloader.sha256(file)

    @JvmStatic
    fun readyModelFor(lang: String): EasygramAsrModels.Model? =
        AsrModelDownloader.selectReadyModel(
            lang = lang,
            selectedId = EasygramAsrSettings.getSelectedModelId(lang),
            isReady = { isReady(it) },
        )

    // worker ------------------------------------------------------------------------------------------------------

    private fun workLoop() {
        var batchResult: BatchResult? = null
        try {
            while (true) {
                var task: Task? = null
                synchronized(tasks) {
                    for (t in tasks.values) {
                        if (!t.cancelled) {
                            task = t
                            break
                        }
                    }
                    val current = task
                    if (current == null) {
                        batchResult = resetBatchLocked()
                        return
                    }
                    current.started = true
                }
                val currentTask = task ?: return
                notifyChanged(currentTask.model.id)
                var error = ERROR_NETWORK
                try {
                    error = run(currentTask)
                } catch (e: Exception) {
                    FileLog.e(e)
                    error = ERROR_NETWORK
                } finally {
                    val succeeded: Boolean
                    synchronized(tasks) {
                        if (tasks[currentTask.model.id] === currentTask) {
                            tasks.remove(currentTask.model.id)
                        }
                        if (currentTask.cancelled) {
                            batchTotal = max(batchCompleted, batchTotal - 1)
                            succeeded = false
                        } else {
                            batchCompleted++
                            if (error == ERROR_NONE) {
                                batchSucceeded.add(currentTask.model)
                                succeeded = true
                            } else {
                                lastErrors[currentTask.model.id] = error
                                batchFailed[currentTask.model] = error
                                succeeded = false
                            }
                        }
                    }
                    currentTask.activeConnection = null
                    currentTask.finished.countDown()
                    if (succeeded) {
                        notifyChats()
                    }
                    notifyChanged(currentTask.model.id)
                }
            }
        } finally {
            val result = batchResult ?: synchronized(tasks) {
                if (worker === Thread.currentThread()) {
                    resetBatchLocked()
                } else {
                    null
                }
            }
            if (result != null) {
                EasygramAsrDownloadService.onBatchFinished(ApplicationLoader.applicationContext, result)
            }
        }
    }

    private fun resetBatchLocked(): BatchResult {
        val result = BatchResult(
            succeeded = ArrayList(batchSucceeded),
            failed = LinkedHashMap(batchFailed),
        )
        for (t in tasks.values) {
            t.finished.countDown()
        }
        tasks.clear()
        batchSucceeded.clear()
        batchFailed.clear()
        batchTotal = 0
        batchCompleted = 0
        worker = null
        return result
    }

    @Throws(Exception::class)
    private fun run(task: Task): Int {
        // Best-effort catalog refresh: a transient catalog timeout should not abort a resumable download.
        try {
            refreshCatalog()
        } catch (e: Exception) {
            FileLog.e(e)
        }
        val catalog = prefs().getString("catalog", "") ?: ""
        val m = EasygramAsrCatalog.resolve(task.model, catalog)
        val previous = modelDir(m)
        val dir = File(baseDir(), AsrModelDownloader.nextSlotDirName(m.id, previous.name))
        task.total = m.totalSize()
        task.downloaded = AsrModelDownloader.partialBytes(m, dir)
        notifyChanged(task.model.id)
        if (!dir.isDirectory && !dir.mkdirs()) {
            return ERROR_NO_SPACE
        }
        val remaining = m.totalSize() - task.downloaded
        if (StatFs(dir.absolutePath).availableBytes < remaining + 64L * 1024 * 1024) {
            return ERROR_NO_SPACE
        }
        for (f in m.files) {
            if (task.cancelled) {
                return ERROR_NONE
            }
            val target = File(dir, f.name)
            if (target.length() == f.size && AsrModelDownloader.sha256(target) == f.sha256) {
                continue
            }
            target.delete()
            var error = ERROR_NETWORK
            for (url in f.urls) {
                error = AsrModelDownloader.downloadFile(
                    fileSpec = f,
                    initialUrl = url,
                    part = File(dir, "${f.name}.${f.sha256}.part"),
                    target = target,
                    currentDownloaded = task.downloaded,
                    isCancelled = { task.cancelled },
                    shouldAbortForMeteredNetwork = {
                        !task.allowMetered && EasygramAsrSettings.isWifiOnly() && isOnMeteredNetwork()
                    },
                    onDownloadedUpdate = { task.downloaded = it },
                    onProgressNotify = { notifyChanged(task.model.id) },
                    onConnectionChanged = { task.activeConnection = it },
                )
                if (error == ERROR_NONE || task.cancelled || error == ERROR_WIFI_REQUIRED) {
                    break
                }
            }
            if (error != ERROR_NONE || task.cancelled) {
                return if (task.cancelled) ERROR_NONE else error
            }
        }
        FileOutputStream(File(dir, "ready")).use { out ->
            out.write(AsrModelDownloader.readySignature(m).toByteArray(StandardCharsets.UTF_8))
        }
        synchronized(tasks) {
            if (task.cancelled) return ERROR_NONE
            if (!prefs().edit()
                    .putString("dir_${m.id}", dir.name)
                    .putString("installed_${m.id}", catalog)
                    .commit()
            ) {
                return ERROR_NO_SPACE
            }
            EasygramAsrEngine.releaseIfLoaded(task.model)
            AsrModelDownloader.deleteRecursive(previous)
            synchronized(readyCache) {
                readyCache[m.id] = true
            }
        }
        return ERROR_NONE
    }
}
