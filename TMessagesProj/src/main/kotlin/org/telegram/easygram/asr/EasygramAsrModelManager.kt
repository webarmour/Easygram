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
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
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

    private class Task(val model: EasygramAsrModels.Model) {
        @Volatile var cancelled = false
        @Volatile var downloaded = 0L
        @Volatile var total = model.totalSize()
        @Volatile var started = false
        @Volatile var allowMetered = false
    }

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val tasks = HashMap<String, Task>()
    private val lastErrors = HashMap<String, Int>()
    private val readyCache = HashMap<String, Boolean>()
    private var worker: Thread? = null

    @JvmStatic
    fun addListener(l: Listener) {
        listeners.add(l)
    }

    @JvmStatic
    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    private fun notifyChanged(id: String) {
        AndroidUtilities.runOnUIThread {
            for (l in listeners) {
                l.onAsrModelChanged(id)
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
            if (t != null) {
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
            val t = tasks[m.id] ?: return if (isReady(m)) 1f else 0f
            return min(1f, t.downloaded / max(1L, t.total).toFloat())
        }
    }

    @JvmStatic
    fun getLastError(m: EasygramAsrModels.Model): Int {
        synchronized(tasks) {
            return lastErrors[m.id] ?: ERROR_NONE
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
            if (tasks.containsKey(m.id) || getState(m) == STATE_READY) {
                return ERROR_NONE
            }
            val task = Task(m)
            task.allowMetered = allowMetered
            tasks[m.id] = task
            lastErrors.remove(m.id)
            if (worker == null) {
                val thread = Thread({ workLoop() }, "easygramAsrDownload")
                thread.priority = Thread.MIN_PRIORITY
                worker = thread
                thread.start()
            }
        }
        notifyChanged(m.id)
        return ERROR_NONE
    }

    @JvmStatic
    fun cancel(m: EasygramAsrModels.Model) {
        synchronized(tasks) {
            val t = tasks[m.id]
            if (t != null) {
                t.cancelled = true
                if (!t.started) {
                    tasks.remove(m.id)
                }
            }
        }
        notifyChanged(m.id)
    }

    @JvmStatic
    fun delete(m: EasygramAsrModels.Model) {
        cancel(m)
        EasygramAsrEngine.releaseIfLoaded(m)
        val base = baseDir()
        AsrModelDownloader.deleteRecursive(File(base, m.id))
        AsrModelDownloader.deleteRecursive(File(base, "${m.id}.a"))
        AsrModelDownloader.deleteRecursive(File(base, "${m.id}.b"))
        synchronized(readyCache) {
            readyCache[m.id] = false
        }
        notifyChanged(m.id)
    }

    @JvmStatic
    fun deleteAll() {
        for (m in EasygramAsrModels.all()) {
            cancel(m)
            EasygramAsrEngine.releaseIfLoaded(m)
        }
        AsrModelDownloader.deleteRecursive(baseDir())
        synchronized(readyCache) {
            readyCache.clear()
        }
        for (m in EasygramAsrModels.all()) {
            notifyChanged(m.id)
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
                    tasks.clear()
                    worker = null
                    return
                }
                current.started = true
            }
            val currentTask = task ?: return
            notifyChanged(currentTask.model.id)
            val error = try {
                run(currentTask)
            } catch (e: Exception) {
                FileLog.e(e)
                ERROR_NETWORK
            }
            synchronized(tasks) {
                tasks.remove(currentTask.model.id)
                if (error != ERROR_NONE && !currentTask.cancelled) {
                    lastErrors[currentTask.model.id] = error
                }
            }
            notifyChanged(currentTask.model.id)
        }
    }

    @Throws(Exception::class)
    private fun run(task: Task): Int {
        refreshCatalog()
        val catalog = prefs().getString("catalog", "") ?: ""
        val m = EasygramAsrCatalog.resolve(task.model, catalog)
        val previous = modelDir(m)
        val dir = File(baseDir(), AsrModelDownloader.nextSlotDirName(m.id, previous.name))
        task.total = m.totalSize()
        task.downloaded = AsrModelDownloader.partialBytes(m, dir)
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
