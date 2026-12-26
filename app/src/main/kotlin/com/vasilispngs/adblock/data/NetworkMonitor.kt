package com.vasilispngs.adblock.data

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

data class NetworkState(val network: Network?, val online: Boolean)

class NetworkMonitor(private val connectivity: ConnectivityManager) {
    val privateDnsServer: Flow<String?> = callbackFlow {
        var current: Network? = connectivity.activeNetwork
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                current = network
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                current = network
                trySend(linkProperties.privateDnsServerName)
            }

            override fun onLost(network: Network) {
                if (current == null || current == network) {
                    current = null
                    trySend(null)
                }
            }
        }
        trySend(connectivity.getLinkProperties(current)?.privateDnsServerName)
        connectivity.registerDefaultNetworkCallback(callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    val networkState: Flow<NetworkState> = callbackFlow {
        var current: Network? = connectivity.activeNetwork
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                current = network
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                current = network
                trySend(NetworkState(network, networkCapabilities.hasValidatedInternet()))
            }

            override fun onLost(network: Network) {
                if (current == null || current == network) {
                    current = null
                    trySend(NetworkState(null, false))
                }
            }
        }
        trySend(currentNetworkState())
        connectivity.registerDefaultNetworkCallback(callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    fun currentNetworkState(): NetworkState {
        val active = connectivity.activeNetwork
        val online = connectivity.getNetworkCapabilities(active)?.hasValidatedInternet() == true
        return NetworkState(active, online)
    }

    private fun NetworkCapabilities.hasValidatedInternet(): Boolean =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
