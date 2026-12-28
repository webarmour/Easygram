/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network

import org.json.JSONObject
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection

/**
 * Resolves cryptographic subscription proofs without requiring any custom account login:
 * 1. Telegram WebApp `initData` (`TL_messages_requestSimpleWebView`) across all logged-in accounts,
 *    allowing the VPS gateway to verify membership in the Boosty private Telegram group.
 * 2. Cached Google Play `easygram_support_monthly` subscription receipt (`originalJson` + `signature`).
 */
object EasygramSubscriptionAuthHelper {

    private val authExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "EasygramNetworkAuth").apply { isDaemon = true }
    }

    /**
     * Collects currently cached `initData` strings for all activated Telegram accounts.
     */
    fun collectCachedInitData(): List<String> {
        val result = ArrayList<String>(UserConfig.MAX_ACCOUNT_COUNT)
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            val userConfig = UserConfig.getInstance(account)
            if (!userConfig.isClientActivated) continue
            val uid = userConfig.getClientUserId()
            val cached = EasygramNetworkPreferences.getCachedInitData(uid)
            if (!cached.isNullOrBlank()) {
                result.add(cached)
            }
        }
        return result
    }

    /**
     * Refreshes missing/expired Telegram `initData` for all logged-in accounts in the background,
     * then invokes [onComplete] on the main thread.
     */
    fun refreshAllAccountsInitData(force: Boolean = false, onComplete: (() -> Unit)? = null) {
        if (!EasygramNetworkConfig.isAuthBotConfigured()) {
            if (onComplete != null) AndroidUtilities.runOnUIThread(onComplete)
            return
        }

        val targetAccounts = ArrayList<Int>()
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            val uc = UserConfig.getInstance(account)
            if (!uc.isClientActivated) continue
            val uid = uc.getClientUserId()
            if (force || EasygramNetworkPreferences.getCachedInitData(uid) == null) {
                targetAccounts.add(account)
            }
        }

        if (targetAccounts.isEmpty()) {
            if (onComplete != null) AndroidUtilities.runOnUIThread(onComplete)
            return
        }

        val remaining = AtomicInteger(targetAccounts.size)
        fun markOneDone() {
            if (remaining.decrementAndGet() == 0 && onComplete != null) {
                AndroidUtilities.runOnUIThread(onComplete)
            }
        }

        for (account in targetAccounts) {
            requestAccountInitData(account) { markOneDone() }
        }
    }

    private fun requestAccountInitData(account: Int, onDone: () -> Unit) {
        val instance = AccountInstance.getInstance(account)
        val userId = instance.userConfig.getClientUserId()
        if (userId <= 0L) {
            onDone()
            return
        }

        val botUsername = EasygramNetworkConfig.AUTH_BOT_USERNAME.trim().removePrefix("@")
        val existingUser = instance.messagesController.getUser(botUsername)
        if (existingUser != null) {
            requestSimpleWebViewForBot(instance, userId, existingUser, onDone)
            return
        }

        val resolveReq = TLRPC.TL_contacts_resolveUsername().apply {
            username = botUsername
        }
        instance.connectionsManager.sendRequest(resolveReq) { response, _ ->
            val resolved = response as? TLRPC.TL_contacts_resolvedPeer
            val botUser = resolved?.users?.firstOrNull()
            if (botUser != null) {
                AndroidUtilities.runOnUIThread {
                    instance.messagesController.putUsers(resolved.users, false)
                }
                requestSimpleWebViewForBot(instance, userId, botUser, onDone)
            } else {
                onDone()
            }
        }
    }

    private fun requestSimpleWebViewForBot(
        instance: AccountInstance,
        userId: Long,
        botUser: TLRPC.User,
        onDone: () -> Unit,
    ) {
        val inputUser = instance.messagesController.getInputUser(botUser)
        val inputPeer = TLRPC.TL_inputPeerUser().apply {
            user_id = botUser.id
            access_hash = botUser.access_hash
        }
        if (inputUser == null || inputUser is TLRPC.TL_inputUserEmpty || botUser.id == 0L) {
            FileLog.d("EasygramNetworkAuth: empty inputUser for auth bot")
            onDone()
            return
        }
        val req = TLRPC.TL_messages_requestWebView().apply {
            flags = flags or TLObject.FLAG_1 // url
            peer = inputPeer
            bot = inputUser
            url = "https://${EasygramNetworkConfig.GATEWAY_HOST}/auth"
            platform = "android"
        }
        instance.connectionsManager.sendRequest(
            req,
            { response, error ->
                try {
                    if (error != null) {
                        FileLog.d("EasygramNetworkAuth: requestWebView failed code=${error.code} text=${error.text}")
                    }
                    val webResult = response as? TLRPC.TL_webViewResultUrl
                    val initData = extractTgWebAppData(webResult?.url)
                    if (!initData.isNullOrBlank()) {
                        EasygramNetworkPreferences.setCachedInitData(userId, initData)
                        FileLog.d("EasygramNetworkAuth: refreshed initData for uid=$userId (len=${initData.length})")
                    } else {
                        FileLog.d("EasygramNetworkAuth: empty tgWebAppData in response=${response?.javaClass?.simpleName}")
                    }
                } catch (e: Throwable) {
                    FileLog.e(e)
                } finally {
                    onDone()
                }
            },
            ConnectionsManager.RequestFlagFailOnServerErrors,
        )
    }

    /**
     * Queries `/v1/status` on the gateway (after refreshing `initData` if needed) to immediately
     * check Boosty / Play subscription status when the user taps "Check subscription".
     */
    fun checkSubscriptionStatusWithGateway(
        forceRefresh: Boolean,
        callback: (Result<EasygramNetworkTier>) -> Unit,
    ) {
        if (!EasygramNetworkConfig.isGatewayConfigured()) {
            // Even before the VPS domain is configured, honor a locally verified Play subscription.
            val localTier = if (EasygramNetworkPreferences.getPlaySubscriptionProof() != null) {
                EasygramNetworkTier.PLUS
            } else {
                EasygramNetworkPreferences.getCachedTier()
            }
            AndroidUtilities.runOnUIThread { callback(Result.success(localTier)) }
            return
        }

        refreshAllAccountsInitData(force = forceRefresh) {
            authExecutor.execute {
                val outcome = runCatching {
                    val urlString = buildString {
                        append("https://")
                        append(EasygramNetworkConfig.GATEWAY_HOST)
                        if (EasygramNetworkConfig.GATEWAY_PORT != 443) {
                            append(':').append(EasygramNetworkConfig.GATEWAY_PORT)
                        }
                        append(EasygramNetworkConfig.STATUS_PATH)
                        if (forceRefresh) append("?refresh=1")
                    }
                    val conn = (URL(urlString).openConnection() as HttpsURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8_000
                        readTimeout = 8_000
                        useCaches = false
                        setRequestProperty("X-Client-Key", EasygramNetworkConfig.CLIENT_PREAUTH_KEY)
                        val initDataList = collectCachedInitData()
                        if (initDataList.isNotEmpty()) {
                            setRequestProperty(
                                "X-Tg-Init-Data",
                                initDataList.joinToString(",") { URLEncoder.encode(it, "UTF-8") },
                            )
                        }
                        EasygramNetworkPreferences.getPlaySubscriptionProof()?.let { (json, sig) ->
                            val jsonB64 = EasygramLocalTunnelProxy.encodeBase64NoWrap(
                                json.toByteArray(StandardCharsets.UTF_8)
                            )
                            setRequestProperty("X-Play-Purchase-B64", jsonB64)
                            setRequestProperty("X-Play-Sig", sig)
                        }
                    }
                    try {
                        val code = conn.responseCode
                        if (code != HttpURLConnection.HTTP_OK) {
                            throw IllegalStateException("HTTP $code")
                        }
                        val body = InputStreamReader(conn.inputStream, StandardCharsets.UTF_8).use { it.readText() }
                        val json = JSONObject(body)
                        EasygramNetworkTier.fromWire(json.optString("tier", "free"))
                    } finally {
                        conn.disconnect()
                    }
                }
                AndroidUtilities.runOnUIThread {
                    outcome.onSuccess { tier ->
                        EasygramNetworkController.onServerTierReported(tier)
                    }
                    callback(outcome)
                }
            }
        }
    }

    internal fun extractTgWebAppData(resultUrl: String?): String? {
        if (resultUrl.isNullOrBlank()) return null
        return try {
            val hashIdx = resultUrl.indexOf('#')
            if (hashIdx >= 0 && hashIdx + 1 < resultUrl.length) {
                val fragment = resultUrl.substring(hashIdx + 1)
                parseUrlParam(fragment, "tgWebAppData")?.let { if (it.isNotBlank()) return it }
            }
            val qIdx = resultUrl.indexOf('?')
            if (qIdx >= 0) {
                val endIdx = if (hashIdx > qIdx) hashIdx else resultUrl.length
                if (qIdx + 1 < endIdx) {
                    val query = resultUrl.substring(qIdx + 1, endIdx)
                    parseUrlParam(query, "tgWebAppData")?.let { if (it.isNotBlank()) return it }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseUrlParam(encodedPairs: String, targetKey: String): String? {
        for (part in encodedPairs.split('&')) {
            val eq = part.indexOf('=')
            if (eq > 0 && part.substring(0, eq) == targetKey) {
                val rawVal = part.substring(eq + 1).replace("+", "%2B")
                return URLDecoder.decode(rawVal, "UTF-8")
            }
        }
        return null
    }
}
