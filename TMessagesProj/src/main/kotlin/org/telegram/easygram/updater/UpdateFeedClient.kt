/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.updater

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.regex.Pattern

internal object UpdateFeedClient {

    data class Update(
        val versionCode: Long,
        val versionName: String,
        val packageName: String,
        val url: String,
        val sha256: String,
        val changelog: String
    )

    // Public GitHub feed; no token required. Releases are fetched by the numeric repository
    // ID so renaming the repo (including case-only renames) never breaks update checks.
    private const val FEED_BASE =
        "https://raw.githubusercontent.com/webarmour/easygram/easygram-dev/updates/"
    private const val RELEASES_URL =
        "https://api.github.com/repositories/1423703156/releases?per_page=100" // webarmour/Easygram

    // Any repo name of this owner, any case: GitHub builds asset URLs from the current repo name.
    // The APK is still verified by SHA-256 from the API and by the installed signing certificate.
    private val RELEASE_ASSET_URL: Pattern = Pattern.compile(
        "^https://github\\.com/webarmour/[A-Za-z0-9._-]+/releases/download/[^?#]+\\.apk$",
        Pattern.CASE_INSENSITIVE
    )
    private val RELEASE_TAG_STABLE: Pattern =
        Pattern.compile("^v?(\\d+(?:\\.\\d+){1,3})-(\\d+)$")
    private val RELEASE_TAG_BETA: Pattern =
        Pattern.compile("^v?(\\d+(?:\\.\\d+){1,3})-(\\d+)-beta.*$")
    private val SHA256_HEX_REGEX = Regex("[0-9a-f]{64}")
    private val GITHUB_DIGEST_REGEX = Regex("sha256:[0-9a-fA-F]{64}")

    const val MAX_APK_BYTES = 300L * 1024L * 1024L
    const val MAX_JSON_BYTES = 2 * 1024 * 1024

    fun channelForPackage(packageName: String): String = when {
        packageName.endsWith(".beta") -> "beta"
        packageName.endsWith(".web") -> "web"
        else -> "stable"
    }

    @Throws(Exception::class)
    fun fetchLatestUpdate(packageName: String): Update? {
        val channel = channelForPackage(packageName)
        return if (channel == "web") {
            parseUpdate(JSONObject(fetchText("$FEED_BASE$channel.json")))
        } else {
            newestGitHubRelease(fetchText(RELEASES_URL), packageName, channel == "beta")
        }
    }

    @Throws(Exception::class)
    fun parseUpdate(json: JSONObject): Update = Update(
        versionCode = json.getLong("version_code"),
        versionName = json.optString("version_name", ""),
        packageName = json.optString("package_name", ""),
        url = json.optString("apk_url", ""),
        sha256 = json.optString("sha256", "").lowercase(Locale.ROOT),
        changelog = json.optString("changelog", "")
    )

    @Throws(Exception::class)
    fun toJson(update: Update): JSONObject = JSONObject().apply {
        put("version_code", update.versionCode)
        put("version_name", update.versionName)
        put("package_name", update.packageName)
        put("apk_url", update.url)
        put("sha256", update.sha256)
        put("changelog", update.changelog)
    }

    fun validUpdate(update: Update): Boolean =
        update.url.startsWith("https://") && SHA256_HEX_REGEX.matches(update.sha256)

    @Throws(Exception::class)
    fun newestGitHubRelease(response: String, packageName: String, beta: Boolean): Update? {
        val releases = JSONArray(response)
        var newest: Update? = null
        val pattern = if (beta) RELEASE_TAG_BETA else RELEASE_TAG_STABLE
        for (i in 0 until releases.length()) {
            val release = releases.getJSONObject(i)
            if (release.optBoolean("draft") || release.optBoolean("prerelease") != beta) continue
            val tag = pattern.matcher(release.optString("tag_name", ""))
            if (!tag.matches()) continue
            val baseCode = tag.group(2)?.toLongOrNull() ?: continue
            if (baseCode > (Int.MAX_VALUE - 9L) / 10L) continue
            val versionCode = baseCode * 10L + 9L // afat APK's Gradle versionCode
            if (newest != null && versionCode <= newest.versionCode) continue

            val assets = release.optJSONArray("assets") ?: continue
            var apk: JSONObject? = null
            for (j in 0 until assets.length()) {
                val asset = assets.getJSONObject(j)
                if (asset.optString("state") != "uploaded" ||
                    !asset.optString("name").lowercase(Locale.ROOT).endsWith(".apk")
                ) {
                    continue
                }
                if (apk != null) { // An ambiguous release must not choose the wrong package or ABI.
                    apk = null
                    break
                }
                apk = asset
            }
            if (apk == null || apk.optLong("size") <= 0L || apk.optLong("size") > MAX_APK_BYTES) {
                continue
            }
            val digest = apk.optString("digest", "")
            val url = apk.optString("browser_download_url", "")
            if (!GITHUB_DIGEST_REGEX.matches(digest) || !RELEASE_ASSET_URL.matcher(url).matches()) {
                continue
            }

            newest = Update(
                versionCode = versionCode,
                versionName = tag.group(1) ?: "",
                packageName = packageName,
                url = url,
                sha256 = digest.substring(7).lowercase(Locale.ROOT),
                changelog = if (release.isNull("body")) "" else release.optString("body", "")
            )
        }
        return newest
    }

    @Throws(Exception::class)
    fun fetchText(url: String): String {
        val connection = openHttps(url)
        try {
            connection.inputStream.use { input ->
                val bytes = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    val read = input.read(chunk)
                    if (read == -1) break
                    if (bytes.size() + read > MAX_JSON_BYTES) {
                        throw IllegalStateException("Манифест слишком большой.")
                    }
                    bytes.write(chunk, 0, read)
                }
                return bytes.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }

    @Throws(Exception::class)
    fun openHttps(url: String): HttpURLConnection {
        if (!url.startsWith("https://")) {
            throw SecurityException("Обновления доступны только по HTTPS.")
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "Easygram-Updater/1")
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        val code = connection.responseCode
        if (code != 200) {
            connection.disconnect()
            throw IllegalStateException("HTTP $code при загрузке обновления.")
        }
        if (!"https".equals(connection.url.protocol, ignoreCase = true)) {
            connection.disconnect()
            throw SecurityException("Сервер перенаправил загрузку на небезопасный адрес.")
        }
        return connection
    }
}
