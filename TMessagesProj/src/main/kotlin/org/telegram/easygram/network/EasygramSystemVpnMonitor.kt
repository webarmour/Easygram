/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import org.telegram.messenger.FileLog
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Monitors active system-wide VPN interfaces (`TRANSPORT_VPN`) on the device so easygram's
 * internal tunnel can automatically stand by while the user's own VPN is running and
 * automatically resume the instant their external VPN disconnects.
 *
 * Uses both `registerDefaultNetworkCallback` (API 24+, instant and accurate for the app's
 * active route) and a `TRANSPORT_VPN` `NetworkRequest` callback so toggling any third-party
 * VPN (WireGuard, AmneziaWG, V2Ray/Xray, Outline, IPsec, etc.) updates immediately.
 */
class EasygramSystemVpnMonitor(
    context: Context,
    private val onVpnStateChanged: (Boolean) -> Unit,
    private val onUnderlyingNetworkChanged: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val activeVpnNetworks = ConcurrentHashMap.newKeySet<Network>()
    private val started = AtomicBoolean(false)

    @Volatile
    private var defaultNetwork: Network? = null

    @Volatile
    private var lastNonVpnDefaultNetwork: Network? = null

    @Volatile
    private var defaultNetworkIsVpn: Boolean = false

    @Volatile
    var isSystemVpnActive: Boolean = false
        private set

    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            defaultNetwork = network
            val isVpn = isRealVpnCapability(safeCapabilities(network))
            defaultNetworkIsVpn = isVpn
            val stateChanged = recomputeAndNotify()
            if (!isVpn && network != lastNonVpnDefaultNetwork) {
                lastNonVpnDefaultNetwork = network
                if (!stateChanged) {
                    onUnderlyingNetworkChanged()
                }
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            defaultNetwork = network
            val isVpn = isRealVpnCapability(networkCapabilities)
            defaultNetworkIsVpn = isVpn
            val stateChanged = recomputeAndNotify()
            if (!isVpn && network != lastNonVpnDefaultNetwork) {
                lastNonVpnDefaultNetwork = network
                if (!stateChanged) {
                    onUnderlyingNetworkChanged()
                }
            }
        }

        override fun onLost(network: Network) {
            if (defaultNetwork == network) {
                defaultNetwork = null
                defaultNetworkIsVpn = false
            }
            activeVpnNetworks.remove(network)
            recomputeAndNotify(lostNetwork = network)
        }
    }

    private val vpnNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (isRealVpnCapability(safeCapabilities(network))) {
                activeVpnNetworks.add(network)
            }
            recomputeAndNotify()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            if (isRealVpnCapability(networkCapabilities)) {
                activeVpnNetworks.add(network)
            } else {
                activeVpnNetworks.remove(network)
            }
            recomputeAndNotify()
        }

        override fun onLost(network: Network) {
            activeVpnNetworks.remove(network)
            if (defaultNetwork == network) {
                defaultNetwork = null
                defaultNetworkIsVpn = false
            }
            recomputeAndNotify(lostNetwork = network)
        }
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        isSystemVpnActive = querySnapshot(excludeNetwork = null)
        val cm = connectivityManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                cm.registerDefaultNetworkCallback(defaultNetworkCallback)
                return
            } catch (e: Throwable) {
                FileLog.e(e)
            }
        }
        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(request, vpnNetworkCallback)
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    fun refreshNow(): Boolean {
        val current = querySnapshot(excludeNetwork = null)
        if (!current) {
            activeVpnNetworks.clear()
            defaultNetworkIsVpn = false
        }
        val previous = isSystemVpnActive
        isSystemVpnActive = current
        if (current != previous) {
            onVpnStateChanged(current)
        }
        return current
    }

    private fun recomputeAndNotify(lostNetwork: Network? = null): Boolean {
        val current = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            defaultNetworkIsVpn || queryActiveNetworkIsVpn(excludeNetwork = lostNetwork)
        } else {
            defaultNetworkIsVpn ||
                activeVpnNetworks.isNotEmpty() ||
                querySnapshot(excludeNetwork = lostNetwork)
        }
        val previous = isSystemVpnActive
        if (current != previous) {
            isSystemVpnActive = current
            FileLog.d("EasygramNetwork: system VPN state changed -> active=$current")
            onVpnStateChanged(current)
            return true
        }
        return false
    }

    private fun queryActiveNetworkIsVpn(excludeNetwork: Network?): Boolean {
        val cm = connectivityManager ?: return false
        return try {
            val active = cm.activeNetwork
            active != null && active != excludeNetwork && isRealVpnCapability(safeCapabilities(active))
        } catch (e: Throwable) {
            FileLog.e(e)
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun querySnapshot(excludeNetwork: Network?): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return queryActiveNetworkIsVpn(excludeNetwork)
        }
        val cm = connectivityManager ?: return false
        return try {
            val active = cm.activeNetwork
            if (active != null && active != excludeNetwork && isRealVpnCapability(safeCapabilities(active))) {
                return true
            }
            val networks = cm.allNetworks ?: return false
            networks.any { net -> net != excludeNetwork && isRealVpnCapability(safeCapabilities(net)) }
        } catch (e: Throwable) {
            FileLog.e(e)
            false
        }
    }

    private fun safeCapabilities(network: Network): NetworkCapabilities? {
        val cm = connectivityManager ?: return null
        return try {
            cm.getNetworkCapabilities(network)
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        internal fun isRealVpnCapability(caps: NetworkCapabilities?): Boolean {
            if (caps == null) return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
    }
}
