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
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CancellationException

internal object UpdateApkInstaller {

    fun targetFile(app: Context, update: UpdateFeedClient.Update): File =
        File(File(app.filesDir, "cache/updates"), "easygram-${update.versionCode}.apk")

    @Throws(Exception::class)
    fun downloadAndVerify(
        app: Context,
        update: UpdateFeedClient.Update,
        isCancelled: () -> Boolean,
        onProgress: (Int) -> Unit
    ): File {
        val target = targetFile(app, update)
        val dir = target.parentFile
            ?: throw IllegalStateException("Не удалось создать папку обновлений.")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("Не удалось создать папку обновлений.")
        }
        if (!target.isFile || update.sha256 != sha256(target)) {
            val temp = File(dir, "incoming.part")
            try {
                fetchApk(update.url, temp, isCancelled, onProgress)
                if (isCancelled()) throw CancellationException()
                if (update.sha256 != sha256(temp)) {
                    throw SecurityException("SHA-256 скачанного APK не совпадает с релизом.")
                }
                if (target.exists() && !target.delete()) {
                    throw IllegalStateException("Не удалось заменить старый файл.")
                }
                if (!temp.renameTo(target)) {
                    throw IllegalStateException("Не удалось сохранить APK.")
                }
            } finally {
                temp.delete()
            }
        }
        if (isCancelled()) throw CancellationException()
        verifyApk(app, target, update.versionCode)
        return target
    }

    @Throws(Exception::class)
    private fun fetchApk(
        url: String,
        destination: File,
        isCancelled: () -> Boolean,
        onProgress: (Int) -> Unit
    ) {
        val connection = UpdateFeedClient.openHttps(url)
        try {
            val length = connection.contentLengthLong
            if (length > UpdateFeedClient.MAX_APK_BYTES) {
                throw IllegalStateException("APK превышает максимальный размер.")
            }
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        if (isCancelled()) throw CancellationException()
                        total += read
                        if (total > UpdateFeedClient.MAX_APK_BYTES) {
                            throw IllegalStateException("APK превышает максимальный размер.")
                        }
                        output.write(buffer, 0, read)
                        if (length > 0L) {
                            val percent = (total * 100L / length).toInt()
                            if (percent >= lastPercent + 1) {
                                lastPercent = percent
                                onProgress(minOf(100, percent))
                            }
                        }
                    }
                    if (total == 0L) {
                        throw IllegalStateException("Сервер вернул пустой APK.")
                    }
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    fun install(activity: Activity, apk: File, showInfo: (Activity, String, String) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            showInfo(
                activity,
                "Разрешение на установку",
                "Разреши easygram устанавливать приложения, затем снова открой проверку обновлений. Файл уже скачан."
            )
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            try {
                activity.startActivity(settings)
            } catch (_: Exception) {
            }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.provider",
                apk
            )
            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(uri, "application/vnd.android.package-archive")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(intent)
        } catch (e: Exception) {
            showInfo(activity, "Ошибка установки", reason(e))
        }
    }

    @Suppress("DEPRECATION")
    @Throws(Exception::class)
    fun verifyApk(context: Context, apk: File, expectedVersion: Long) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
        val installed = pm.getPackageInfo(context.packageName, flags)
        if (archive == null || context.packageName != archive.packageName) {
            throw SecurityException("Неверный пакет внутри APK.")
        }
        val version = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            archive.versionCode.toLong()
        }
        if (version != expectedVersion || version <= currentVersionCode(context)) {
            throw SecurityException("Version Code APK не совпадает с опубликованной версией.")
        }
        val source = signatures(installed)
        val destination = signatures(archive)
        if (source == null || destination == null || source.size != destination.size || source.isEmpty()) {
            throw SecurityException("Не удалось проверить подпись APK.")
        }
        // Fail closed if signing certificates differ; supports the normal single-signer scenario.
        for (dest in destination) {
            var found = false
            for (src in source) {
                if (MessageDigest.isEqual(dest.toByteArray(), src.toByteArray())) {
                    found = true
                    break
                }
            }
            if (!found) {
                throw SecurityException("Сертификат APK отличается от установленного приложения.")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun signatures(packageInfo: PackageInfo): Array<Signature>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.signingInfo?.apkContentsSigners
        } else {
            packageInfo.signatures
        }
    }

    @Suppress("DEPRECATION")
    @Throws(PackageManager.NameNotFoundException::class)
    fun currentVersionCode(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
    }

    @Throws(Exception::class)
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        val hex = StringBuilder(64)
        for (value in digest.digest()) {
            hex.append(String.format(Locale.ROOT, "%02x", value.toInt() and 0xff))
        }
        return hex.toString()
    }

    fun reason(e: Exception): String = e.message ?: e.javaClass.simpleName
}
