/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network

import android.content.Context
import android.content.SharedPreferences
import org.telegram.messenger.ApplicationLoader

enum class EasygramNetworkTier {
    FREE,
    PLUS;

    companion object {
        fun fromWire(value: String?): EasygramNetworkTier =
            if (value.equals("plus", ignoreCase = true) || value.equals("premium", ignoreCase = true)) {
                PLUS
            } else {
                FREE
            }
    }
}

/**
 * Effective runtime routing state of EasyGram Network Settings.
 */
enum class EasygramNetworkState {
    /** Toggle is turned off by the user. */
    DISABLED,
    /** Toggle is on, but a system-wide external VPN is active on the device (auto-bypassed). */
    BYPASSED_BY_SYSTEM_VPN,
    /** Toggle is on, but the user explicitly enabled their own custom proxy in ProxyListActivity. */
    BYPASSED_BY_CUSTOM_PROXY,
    /** Toggle is on, but [EasygramNetworkConfig.GATEWAY_HOST] is still a placeholder. */
    NOT_CONFIGURED,
    /** Toggle is on and actively routing Telegram traffic through the built-in TLS tunnel. */
    ACTIVE,
}

object EasygramNetworkPreferences {

    const val PREFS_NAME = "easygram_network"

    private const val KEY_ENABLED = "enabled"
    private const val KEY_AUTO_BYPASS_VPN = "auto_bypass_system_vpn"
    private const val KEY_SERVER_TIER = "server_tier"
    private const val KEY_LAST_TIER_CHECK_MS = "last_tier_check_ms"
    private const val KEY_PLAY_SUB_JSON = "play_sub_json"
    private const val KEY_PLAY_SUB_SIG = "play_sub_sig"
    private const val KEY_INIT_DATA_PREFIX = "tg_init_data_"
    private const val KEY_INIT_DATA_TS_PREFIX = "tg_init_data_ts_"

    @JvmStatic
    fun prefs(context: Context = ApplicationLoader.applicationContext): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @JvmStatic
    fun isEnabled(prefs: SharedPreferences = prefs()): Boolean =
        prefs.getBoolean(KEY_ENABLED, false)

    @JvmStatic
    fun setEnabled(enabled: Boolean, prefs: SharedPreferences = prefs()) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    @JvmStatic
    fun isAutoBypassOnSystemVpn(prefs: SharedPreferences = prefs()): Boolean =
        prefs.getBoolean(KEY_AUTO_BYPASS_VPN, true)

    @JvmStatic
    fun setAutoBypassOnSystemVpn(autoBypass: Boolean, prefs: SharedPreferences = prefs()) {
        prefs.edit().putBoolean(KEY_AUTO_BYPASS_VPN, autoBypass).apply()
    }

    @JvmStatic
    fun getCachedTier(prefs: SharedPreferences = prefs()): EasygramNetworkTier =
        EasygramNetworkTier.fromWire(prefs.getString(KEY_SERVER_TIER, "free"))

    @JvmStatic
    fun setCachedTier(tier: EasygramNetworkTier, prefs: SharedPreferences = prefs()) {
        prefs.edit()
            .putString(KEY_SERVER_TIER, tier.name.lowercase())
            .putLong(KEY_LAST_TIER_CHECK_MS, System.currentTimeMillis())
            .apply()
    }

    @JvmStatic
    fun getCachedInitData(userId: Long, prefs: SharedPreferences = prefs()): String? {
        if (userId <= 0L) return null
        val savedAt = prefs.getLong("$KEY_INIT_DATA_TS_PREFIX$userId", 0L)
        // Refresh WebView initData at least every 12 hours so auth_date stays fresh.
        if (System.currentTimeMillis() - savedAt > 12L * 60L * 60L * 1000L) {
            return null
        }
        return prefs.getString("$KEY_INIT_DATA_PREFIX$userId", null)?.takeIf { it.isNotBlank() }
    }

    @JvmStatic
    fun setCachedInitData(userId: Long, initData: String?, prefs: SharedPreferences = prefs()) {
        if (userId <= 0L) return
        val editor = prefs.edit()
        if (initData.isNullOrBlank()) {
            editor.remove("$KEY_INIT_DATA_PREFIX$userId")
            editor.remove("$KEY_INIT_DATA_TS_PREFIX$userId")
        } else {
            editor.putString("$KEY_INIT_DATA_PREFIX$userId", initData)
            editor.putLong("$KEY_INIT_DATA_TS_PREFIX$userId", System.currentTimeMillis())
        }
        editor.apply()
    }

    @JvmStatic
    fun getPlaySubscriptionProof(prefs: SharedPreferences = prefs()): Pair<String, String>? {
        val json = prefs.getString(KEY_PLAY_SUB_JSON, null)?.takeIf { it.isNotBlank() } ?: return null
        val sig = prefs.getString(KEY_PLAY_SUB_SIG, null)?.takeIf { it.isNotBlank() } ?: return null
        return json to sig
    }

    @JvmStatic
    fun setPlaySubscriptionProof(originalJson: String?, signature: String?, prefs: SharedPreferences = prefs()) {
        val editor = prefs.edit()
        if (originalJson.isNullOrBlank() || signature.isNullOrBlank()) {
            editor.remove(KEY_PLAY_SUB_JSON)
            editor.remove(KEY_PLAY_SUB_SIG)
        } else {
            editor.putString(KEY_PLAY_SUB_JSON, originalJson)
            editor.putString(KEY_PLAY_SUB_SIG, signature)
        }
        editor.apply()
    }
}
