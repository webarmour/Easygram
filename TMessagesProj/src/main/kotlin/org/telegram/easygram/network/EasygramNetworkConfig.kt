/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network

import org.telegram.messenger.BuildConfig

/**
 * Endpoint and Boosty/Bot configuration for easygram Network Settings.
 *
 * Gateway host, port, and client key are injected at build time from `local.properties`
 * (or CI environment variables) via `BuildConfig` so no private infrastructure keys are
 * committed to version control.
 */
object EasygramNetworkConfig {

    /**
     * Public HTTPS domain of the network gateway (valid TLS 1.3 certificate).
     * Configured via `EASYGRAM_NETWORK_HOST` in `local.properties` / CI env.
     */
    @JvmField
    val GATEWAY_HOST: String = BuildConfig.EASYGRAM_NETWORK_HOST

    @JvmField
    val GATEWAY_PORT: Int = BuildConfig.EASYGRAM_NETWORK_PORT

    /** HTTP Upgrade path terminated by Nginx and forwarded to the gateway. */
    const val TUNNEL_PATH: String = "/v1/tunnel"

    /** Status verification endpoint used by the "Check subscription" action. */
    const val STATUS_PATH: String = "/v1/status"

    /**
     * Shared client key allowing pre-login (`LoginActivity`) and Free-tier text connections.
     * Configured via `EASYGRAM_NETWORK_CLIENT_KEY` in `local.properties` / CI env.
     */
    @JvmField
    val CLIENT_PREAUTH_KEY: String = BuildConfig.EASYGRAM_NETWORK_CLIENT_KEY

    /**
     * Username (without '@') of your helper Telegram bot added to the Boosty private Telegram group.
     * Used via `TL_messages_requestSimpleWebView` to obtain cryptographically signed `initData`
     * without requiring any manual login or password from the user.
     */
    const val AUTH_BOT_USERNAME: String = "easygram_network_bot"

    /** Direct Boosty subscription tier URL (150 RUB/month) for standalone builds. */
    const val BOOSTY_SUBSCRIBE_URL: String =
        "https://boosty.to/webarmour/purchase/4232404?ssource=DIRECT&share=subscription_link"

    /** Boosty subscriptions management page (renewal date, cancel/renew). */
    const val BOOSTY_MANAGE_SUBSCRIPTIONS_URL: String = "https://boosty.to/app/settings/subscriptions"

    /** Official Boosty Telegram bot that issues invite links to the private subscriber group. */
    const val BOOSTY_BOT_URL: String = "https://t.me/boosty_to_bot"

    /** Delay on LoginActivity before suggesting EasyGram Network when connection is stuck. */
    const val LOGIN_SUGGEST_TIMEOUT_MS: Long = 5_500L

    @JvmStatic
    fun isGatewayConfigured(): Boolean =
        GATEWAY_HOST.isNotBlank() &&
            !GATEWAY_HOST.endsWith(".example", ignoreCase = true) &&
            !GATEWAY_HOST.contains("REPLACE_", ignoreCase = true)

    @JvmStatic
    fun isAuthBotConfigured(): Boolean =
        AUTH_BOT_USERNAME.isNotBlank() &&
            !AUTH_BOT_USERNAME.contains("REPLACE_", ignoreCase = true)
}
