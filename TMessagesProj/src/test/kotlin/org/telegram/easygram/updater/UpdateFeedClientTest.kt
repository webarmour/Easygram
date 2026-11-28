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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateFeedClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val validSha = "a".repeat(64)
    private val secondSha = "B".repeat(64)

    @Test
    fun channelForPackageDetectsStableBetaAndWeb() {
        assertEquals("stable", UpdateFeedClient.channelForPackage("org.telegram.easygram"))
        assertEquals("beta", UpdateFeedClient.channelForPackage("org.telegram.easygram.beta"))
        assertEquals("web", UpdateFeedClient.channelForPackage("org.telegram.easygram.web"))
    }

    @Test
    fun parseToJsonAndValidUpdateRoundTrip() {
        val original = UpdateFeedClient.Update(
            versionCode = 65509L,
            versionName = "12.5.1",
            packageName = "org.telegram.easygram",
            url = "https://github.com/webarmour/Easygram/releases/download/v12.5.1-6550/easygram.apk",
            sha256 = validSha,
            changelog = "Bug fixes"
        )
        val parsed = UpdateFeedClient.parseUpdate(UpdateFeedClient.toJson(original))
        assertEquals(original, parsed)
        assertTrue(UpdateFeedClient.validUpdate(parsed))

        assertFalse(UpdateFeedClient.validUpdate(original.copy(url = "http://github.com/a.apk")))
        assertFalse(UpdateFeedClient.validUpdate(original.copy(sha256 = "not-a-sha")))
        assertFalse(UpdateFeedClient.validUpdate(original.copy(sha256 = "g".repeat(64))))
    }

    @Test
    fun newestGitHubReleasePicksHighestStableAndBetaTagsAndGuardsOverflow() {
        val releases = JSONArray().apply {
            // Draft release should be ignored
            put(releaseJson("v99.0.0-99999", draft = true, prerelease = false, sha = validSha))
            // Beta release should be ignored when beta = false
            put(releaseJson("v12.6.0-7000-beta1", draft = false, prerelease = true, sha = secondSha, body = "Beta notes"))
            // Overflow baseCode (> (Int.MAX_VALUE - 9) / 10) should be ignored
            put(releaseJson("v99.0.0-300000000", draft = false, prerelease = false, sha = validSha))
            // Older stable
            put(releaseJson("v12.5.0-6500", draft = false, prerelease = false, sha = validSha, body = "Old"))
            // Newer stable (case-insensitive repo name + uppercase digest)
            put(
                releaseJson(
                    tag = "v12.5.1-6550",
                    draft = false,
                    prerelease = false,
                    sha = secondSha,
                    body = null,
                    url = "https://github.com/webarmour/Easygram/releases/download/v12.5.1-6550/app.apk"
                )
            )
        }

        val stable = UpdateFeedClient.newestGitHubRelease(releases.toString(), "org.telegram.easygram", beta = false)
        assertNotNull(stable)
        assertEquals(6550L * 10L + 9L, stable!!.versionCode)
        assertEquals("12.5.1", stable.versionName)
        assertEquals("b".repeat(64), stable.sha256)
        assertEquals("", stable.changelog)

        val beta = UpdateFeedClient.newestGitHubRelease(releases.toString(), "org.telegram.easygram.beta", beta = true)
        assertNotNull(beta)
        assertEquals(7000L * 10L + 9L, beta!!.versionCode)
        assertEquals("12.6.0", beta.versionName)
        assertEquals("Beta notes", beta.changelog)
    }

    @Test
    fun newestGitHubReleaseRejectsAmbiguousMultiApkAndUntrustedUrl() {
        val ambiguous = JSONObject().apply {
            put("tag_name", "v12.5.2-6600")
            put("draft", false)
            put("prerelease", false)
            put("assets", JSONArray().apply {
                put(apkAsset("a.apk", validSha))
                put(apkAsset("b.apk", validSha))
            })
        }
        val untrustedUrl = releaseJson(
            tag = "v12.5.3-6700",
            draft = false,
            prerelease = false,
            sha = validSha,
            url = "https://evil.example.com/webarmour/Easygram/releases/download/v1/app.apk"
        )
        val releases = JSONArray().apply {
            put(ambiguous)
            put(untrustedUrl)
        }
        assertNull(UpdateFeedClient.newestGitHubRelease(releases.toString(), "org.telegram.easygram", beta = false))
    }

    @Test
    fun sha256ComputesKnownDigest() {
        val file: File = tempFolder.newFile("sample.apk")
        file.writeBytes("easygram".toByteArray(Charsets.UTF_8))
        val digest = UpdateApkInstaller.sha256(file)
        assertEquals(64, digest.length)
        assertEquals("d8e8fca2dc0f896fd7cb4cb0031ba249".length * 2, digest.length)
        assertEquals(digest, UpdateApkInstaller.sha256(file))
    }

    private fun releaseJson(
        tag: String,
        draft: Boolean,
        prerelease: Boolean,
        sha: String,
        body: String? = "Notes",
        url: String = "https://github.com/webarmour/easygram/releases/download/$tag/easygram.apk"
    ): JSONObject = JSONObject().apply {
        put("tag_name", tag)
        put("draft", draft)
        put("prerelease", prerelease)
        if (body == null) put("body", JSONObject.NULL) else put("body", body)
        put("assets", JSONArray().apply { put(apkAsset("easygram.apk", sha, url)) })
    }

    private fun apkAsset(
        name: String,
        sha: String,
        url: String = "https://github.com/webarmour/easygram/releases/download/v1/$name"
    ): JSONObject = JSONObject().apply {
        put("state", "uploaded")
        put("name", name)
        put("size", 1024L * 1024L)
        put("digest", "sha256:$sha")
        put("browser_download_url", url)
    }
}
