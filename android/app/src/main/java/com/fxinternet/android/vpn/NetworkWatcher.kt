package com.fxinternet.android.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.fxinternet.android.data.NetworkKind

class NetworkWatcher(
    context: Context,
    private val onUnderlyingNetworkChanged: (Network?, NetworkKind) -> Unit
) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var registered = false
    private var lastNetwork: Network? = null
    private var lastKind: NetworkKind = NetworkKind.NONE

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            evaluate(network)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return
            val kind = classify(caps)
            if (network != lastNetwork || kind != lastKind) {
                lastNetwork = network
                lastKind = kind
                onUnderlyingNetworkChanged(network, kind)
            }
        }

        override fun onLost(network: Network) {
            if (network == lastNetwork) {
                val active = findBestUnderlyingNetwork()
                val kind = active?.let { classify(cm.getNetworkCapabilities(it)) } ?: NetworkKind.NONE
                lastNetwork = active
                lastKind = kind
                onUnderlyingNetworkChanged(active, kind)
            }
        }
    }

    fun start() {
        if (registered) return
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching {
            cm.registerNetworkCallback(req, callback)
            registered = true
        }
        val active = findBestUnderlyingNetwork()
        val kind = active?.let { classify(cm.getNetworkCapabilities(it)) } ?: NetworkKind.NONE
        lastNetwork = active
        lastKind = kind
        onUnderlyingNetworkChanged(active, kind)
    }

    fun stop() {
        if (!registered) return
        runCatching { cm.unregisterNetworkCallback(callback) }
        registered = false
    }

    fun currentKind(): NetworkKind = lastKind

    private fun evaluate(candidate: Network) {
        val caps = cm.getNetworkCapabilities(candidate) ?: return
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return
        val kind = classify(caps)
        // Prefer Wi-Fi over cellular when both are up
        if (lastKind == NetworkKind.WIFI && kind == NetworkKind.CELLULAR && lastNetwork != null) {
            val prevCaps = cm.getNetworkCapabilities(lastNetwork!!)
            if (prevCaps != null && prevCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return
            }
        }
        if (candidate != lastNetwork || kind != lastKind) {
            lastNetwork = candidate
            lastKind = kind
            onUnderlyingNetworkChanged(candidate, kind)
        }
    }

    @Suppress("DEPRECATION")
    private fun findBestUnderlyingNetwork(): Network? {
        val networks = cm.allNetworks
        var cellular: Network? = null
        var other: Network? = null
        for (net in networks) {
            val caps = cm.getNetworkCapabilities(net) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> return net
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> cellular = net
                else -> other = net
            }
        }
        return cellular ?: other
    }

    private fun classify(caps: NetworkCapabilities?): NetworkKind {
        if (caps == null) return NetworkKind.NONE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkKind.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkKind.OTHER
            else -> NetworkKind.OTHER
        }
    }
}
