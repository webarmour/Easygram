/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import org.telegram.easygram.network.ui.EasygramNetworkSettingsActivity
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DownloadController
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.LaunchActivity
import org.telegram.utils.proxy.ProxySettings
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates EasyGram's built-in TLS network tunnel, device VPN auto-bypass monitor,
 * coexistence with user-defined custom proxies, and Free-tier heavy-media gating.
 */
object EasygramNetworkController {

    interface StateListener {
        fun onEasygramNetworkStateChanged(state: EasygramNetworkState, tier: EasygramNetworkTier)
    }

    private val initialized = AtomicBoolean(false)
    private val listeners = CopyOnWriteArraySet<StateListener>()
    private var vpnMonitor: EasygramSystemVpnMonitor? = null

    private val localProxy = EasygramLocalTunnelProxy(
        credentialsProvider = ::buildTunnelCredentials,
        onTierReported = ::onServerTierReported,
    )

    @Volatile
    private var currentState: EasygramNetworkState = EasygramNetworkState.DISABLED

    @Volatile
    private var currentTier: EasygramNetworkTier = EasygramNetworkTier.FREE

    @Volatile
    private var lastBlockedMediaBulletinAtMs: Long = 0L

    private val deferredReconnectRunnable = Runnable {
        if (currentState == EasygramNetworkState.ACTIVE && !isManualCustomProxyActive()) {
            val port = localProxy.localPort
            if (port > 0) {
                localProxy.closeActiveConnections()
                applyNativeLoopbackProxy(port)
            }
        }
    }

    @JvmStatic
    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        currentTier = resolveEffectiveTier()
        val monitor = EasygramSystemVpnMonitor(
            context = appContext,
            onVpnStateChanged = {
                AndroidUtilities.runOnUIThread { syncRoutingState(applyToNative = true) }
            },
            onUnderlyingNetworkChanged = {
                AndroidUtilities.runOnUIThread { onUnderlyingNetworkBecameAvailable() }
            },
        )
        vpnMonitor = monitor
        monitor.start()
        syncRoutingState(applyToNative = false)
        if (EasygramNetworkPreferences.isEnabled()) {
            EasygramSubscriptionAuthHelper.refreshAllAccountsInitData(force = false)
        }
    }

    @JvmStatic
    fun addListener(listener: StateListener) {
        listeners.add(listener)
    }

    @JvmStatic
    fun removeListener(listener: StateListener) {
        listeners.remove(listener)
    }

    @JvmStatic
    fun isEnabled(): Boolean = EasygramNetworkPreferences.isEnabled()

    @JvmStatic
    fun setEnabled(enabled: Boolean) {
        ensureInitialized()
        EasygramNetworkPreferences.setEnabled(enabled)
        if (enabled) {
            // If user turns on EasyGram Network, turn off manual custom proxy toggle without
            // deleting any of their saved SharedConfig.proxyList entries.
            val mainPrefs = ApplicationLoader.applicationContext
                ?.getSharedPreferences("mainconfig", Activity.MODE_PRIVATE)
            if (mainPrefs != null && mainPrefs.getBoolean("proxy_enabled", false)) {
                mainPrefs.edit().putBoolean("proxy_enabled", false).apply()
                ConnectionsManager.setProxySettings(false, null)
                AndroidUtilities.runOnUIThread {
                    NotificationCenter.getGlobalInstance()
                        .postNotificationName(NotificationCenter.proxySettingsChanged)
                }
            }
            EasygramSubscriptionAuthHelper.refreshAllAccountsInitData(force = false)
        }
        syncRoutingState(applyToNative = true)
    }

    @JvmStatic
    fun isAutoBypassOnSystemVpn(): Boolean = true

    @JvmStatic
    fun isSystemVpnCurrentlyActive(): Boolean {
        val monitor = vpnMonitor ?: return false
        return monitor.isSystemVpnActive
    }

    @JvmStatic
    fun getState(): EasygramNetworkState = currentState

    @JvmStatic
    fun getTier(): EasygramNetworkTier = currentTier

    /**
     * True when EasyGram Network is actively carrying traffic right now (not bypassed by user's VPN).
     */
    @JvmStatic
    fun isActivelyRouting(): Boolean = currentState == EasygramNetworkState.ACTIVE

    /**
     * True when heavy media (photos, videos, round videos, voice, files) must be paused/gated:
     * only when EasyGram Network is actively carrying traffic AND the user is on the Free tier.
     * As soon as the user enables their own VPN (auto-bypass) or upgrades to Plus, media flows freely.
     */
    @JvmStatic
    fun shouldRestrictHeavyMedia(): Boolean =
        currentState == EasygramNetworkState.ACTIVE && currentTier == EasygramNetworkTier.FREE

    /**
     * Called by `ConnectionsManager.init(...)` for a specific [account] when manual `"proxy_enabled"`
     * is false, returning the active local loopback port (`> 0`) if EasyGram Network should be applied.
     */
    @JvmStatic
    fun getActiveLocalProxyPortForInit(): Int {
        if (!initialized.get()) {
            val ctx = ApplicationLoader.applicationContext
            if (ctx != null) init(ctx)
        }
        if (currentState != EasygramNetworkState.ACTIVE) return 0
        val port = localProxy.localPort
        return if (port > 0) port else localProxy.start()
    }

    /**
     * Notifies the controller that upstream `ConnectionsManager.setProxySettings(...)` was called
     * (e.g. user toggled a manual proxy in `ProxyListActivity`).
     */
    @JvmStatic
    fun onManualProxySettingsChanged(manualProxyEnabled: Boolean) {
        syncRoutingState(applyToNative = !manualProxyEnabled, manualProxyOverride = manualProxyEnabled)
    }

    @JvmStatic
    fun shouldSuggestOnLoginTimeout(): Boolean =
        EasygramNetworkConfig.isGatewayConfigured() &&
            !isEnabled() &&
            !isSystemVpnCurrentlyActive() &&
            !isManualCustomProxyActive()

    @JvmStatic
    fun onAccountLoggedIn() {
        ensureInitialized()
        if (!EasygramNetworkPreferences.isEnabled()) return
        EasygramSubscriptionAuthHelper.checkSubscriptionStatusWithGateway(forceRefresh = true) {}
    }

    /**
     * Updates cached Google Play `easygram_support_monthly` subscription receipt.
     */
    @JvmStatic
    fun updatePlaySubscriptionProof(originalJson: String?, signature: String?) {
        EasygramNetworkPreferences.setPlaySubscriptionProof(originalJson, signature)
        val newTier = resolveEffectiveTier()
        if (newTier != currentTier) {
            currentTier = newTier
            AndroidUtilities.runOnUIThread {
                rebindActiveTunnelForTierChange()
                refreshDownloadControllers()
                notifyListeners()
            }
        }
    }

    internal fun onServerTierReported(reported: EasygramNetworkTier) {
        EasygramNetworkPreferences.setCachedTier(reported)
        val effective = resolveEffectiveTier()
        if (effective != currentTier) {
            currentTier = effective
            AndroidUtilities.runOnUIThread {
                rebindActiveTunnelForTierChange()
                refreshDownloadControllers()
                notifyListeners()
            }
        }
    }

    private fun rebindActiveTunnelForTierChange() {
        if (currentState != EasygramNetworkState.ACTIVE || isManualCustomProxyActive()) return
        val port = localProxy.localPort
        if (port > 0) {
            localProxy.closeActiveConnections()
            applyNativeLoopbackProxy(port)
        }
    }

    /**
     * Shows a debounced native Telegram Bulletin when the user explicitly taps to load heavy media
     * while in the Free text-only mode.
     */
    @JvmStatic
    fun notifyHeavyMediaBlockedByFreeTier() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBlockedMediaBulletinAtMs < 3_500L) return
        lastBlockedMediaBulletinAtMs = now
        AndroidUtilities.runOnUIThread {
            if (!shouldRestrictHeavyMedia()) return@runOnUIThread
            val fragment = LaunchActivity.getSafeLastFragment() ?: return@runOnUIThread
            if (fragment is EasygramNetworkSettingsActivity) return@runOnUIThread
            if (!BulletinFactory.canShowBulletin(fragment)) return@runOnUIThread
            val ctx = fragment.context ?: ApplicationLoader.applicationContext ?: return@runOnUIThread
            val icon = ContextCompat.getDrawable(ctx, R.drawable.settings_network_globe)
            BulletinFactory.of(fragment)
                .createSimpleBulletin(
                    icon,
                    LocaleController.getString(R.string.EasygramNetworkMediaRestrictedBulletin),
                    LocaleController.getString(R.string.EasygramNetworkOpenAction),
                ) {
                    fragment.presentFragment(EasygramNetworkSettingsActivity())
                }
                .show()
        }
    }

    @JvmStatic
    fun refreshVpnAndRoutingState() {
        ensureInitialized()
        vpnMonitor?.refreshNow()
        syncRoutingState(applyToNative = true)
    }

    private fun ensureInitialized() {
        if (!initialized.get()) {
            val ctx = ApplicationLoader.applicationContext
            if (ctx != null) init(ctx)
        }
    }

    internal fun computeDesiredState(
        enabled: Boolean,
        autoBypassVpn: Boolean,
        systemVpnActive: Boolean,
        manualProxyActive: Boolean,
        gatewayConfigured: Boolean,
    ): EasygramNetworkState {
        if (!enabled) return EasygramNetworkState.DISABLED
        if (manualProxyActive) return EasygramNetworkState.BYPASSED_BY_CUSTOM_PROXY
        if (autoBypassVpn && systemVpnActive) return EasygramNetworkState.BYPASSED_BY_SYSTEM_VPN
        if (!gatewayConfigured) return EasygramNetworkState.NOT_CONFIGURED
        return EasygramNetworkState.ACTIVE
    }

    private fun resolveEffectiveTier(): EasygramNetworkTier {
        if (EasygramNetworkPreferences.getPlaySubscriptionProof() != null) {
            return EasygramNetworkTier.PLUS
        }
        return EasygramNetworkPreferences.getCachedTier()
    }

    private fun isManualCustomProxyActive(): Boolean {
        val ctx = ApplicationLoader.applicationContext ?: return false
        val mainPrefs = ctx.getSharedPreferences("mainconfig", Activity.MODE_PRIVATE)
        if (!mainPrefs.getBoolean("proxy_enabled", false)) return false
        return ProxySettings.fromSharedPreferences(mainPrefs).isValid
    }

    private fun syncRoutingState(applyToNative: Boolean, manualProxyOverride: Boolean? = null) {
        val manualActive = manualProxyOverride ?: isManualCustomProxyActive()
        val nextState = computeDesiredState(
            enabled = EasygramNetworkPreferences.isEnabled(),
            autoBypassVpn = true,
            systemVpnActive = vpnMonitor?.isSystemVpnActive == true,
            manualProxyActive = manualActive,
            gatewayConfigured = EasygramNetworkConfig.isGatewayConfigured(),
        )
        val prevState = currentState
        currentState = nextState
        currentTier = resolveEffectiveTier()

        var port = 0
        if (nextState == EasygramNetworkState.ACTIVE) {
            try {
                port = localProxy.start()
            } catch (e: Throwable) {
                FileLog.e(e)
            }
        } else {
            localProxy.stop()
        }

        if (applyToNative && !manualActive) {
            AndroidUtilities.cancelRunOnUIThread(deferredReconnectRunnable)
            applyNativeLoopbackProxy(if (nextState == EasygramNetworkState.ACTIVE) port else 0)
            // When returning from an external VPN to direct Wi-Fi/cellular, Android can take
            // ~300-700ms to finish restoring the underlying route; schedule a one-shot rebind
            // so tgnet never gets stuck in backoff if the first dial raced the VPN teardown.
            if (nextState == EasygramNetworkState.ACTIVE && prevState == EasygramNetworkState.BYPASSED_BY_SYSTEM_VPN) {
                AndroidUtilities.runOnUIThread(deferredReconnectRunnable, 900L)
            }
        }

        if (prevState != nextState) {
            AndroidUtilities.runOnUIThread {
                refreshDownloadControllers()
                notifyListeners()
            }
        }
    }

    private fun onUnderlyingNetworkBecameAvailable() {
        if (currentState != EasygramNetworkState.ACTIVE || isManualCustomProxyActive()) return
        val port = localProxy.localPort
        if (port > 0) {
            AndroidUtilities.cancelRunOnUIThread(deferredReconnectRunnable)
            localProxy.closeActiveConnections()
            applyNativeLoopbackProxy(port)
        }
    }

    private fun applyNativeLoopbackProxy(port: Int) {
        try {
            for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
                if (port > 0) {
                    ConnectionsManager.native_setProxySettings(account, "127.0.0.1", port, "", "", "")
                } else {
                    ConnectionsManager.native_setProxySettings(account, "", 1080, "", "", "")
                }
                try {
                    val instance = AccountInstance.getInstance(account)
                    if (instance.userConfig.isClientActivated || account == UserConfig.selectedAccount) {
                        instance.connectionsManager.checkConnection()
                    }
                } catch (_: Throwable) {
                }
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    private fun refreshDownloadControllers() {
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            try {
                val instance = AccountInstance.getInstance(account)
                if (instance.userConfig.isClientActivated) {
                    DownloadController.getInstance(account).checkAutodownloadSettings()
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun notifyListeners() {
        val stateSnapshot = currentState
        val tierSnapshot = currentTier
        for (listener in listeners) {
            listener.onEasygramNetworkStateChanged(stateSnapshot, tierSnapshot)
        }
    }

    private fun buildTunnelCredentials(): EasygramLocalTunnelProxy.TunnelCredentials {
        val playProof = EasygramNetworkPreferences.getPlaySubscriptionProof()
        return EasygramLocalTunnelProxy.TunnelCredentials(
            gatewayHost = EasygramNetworkConfig.GATEWAY_HOST,
            gatewayPort = EasygramNetworkConfig.GATEWAY_PORT,
            tunnelPath = EasygramNetworkConfig.TUNNEL_PATH,
            clientPreauthKey = EasygramNetworkConfig.CLIENT_PREAUTH_KEY,
            telegramInitDataList = EasygramSubscriptionAuthHelper.collectCachedInitData(),
            playPurchaseJson = playProof?.first,
            playPurchaseSignature = playProof?.second,
        )
    }
}
