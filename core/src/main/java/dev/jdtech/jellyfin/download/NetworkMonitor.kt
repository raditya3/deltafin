package dev.jdtech.jellyfin.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.NetworkType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

data class NetworkStatus(
    val isConnected: Boolean,
    val isMetered: Boolean = false,
    val isRoaming: Boolean = false,
) {
    fun meets(networkType: NetworkType): Boolean =
        isConnected &&
            when (networkType) {
                NetworkType.UNMETERED -> !isMetered
                NetworkType.NOT_ROAMING -> !isRoaming
                else -> true
            }
}

@Singleton
class NetworkMonitor @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)

    val status: Flow<NetworkStatus> =
        callbackFlow {
                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onCapabilitiesChanged(
                            network: Network,
                            networkCapabilities: NetworkCapabilities,
                        ) {
                            trySend(networkCapabilities.toNetworkStatus())
                        }

                        override fun onLost(network: Network) {
                            trySend(NetworkStatus(isConnected = false))
                        }
                    }
                // The callback is not called when there is no network
                trySend(
                    connectivityManager
                        .getNetworkCapabilities(connectivityManager.activeNetwork)
                        .toNetworkStatus()
                )
                connectivityManager.registerDefaultNetworkCallback(callback)
                awaitClose { connectivityManager.unregisterNetworkCallback(callback) }
            }
            .conflate()
            .distinctUntilChanged()

    private fun NetworkCapabilities?.toNetworkStatus(): NetworkStatus {
        if (this == null || !hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkStatus(isConnected = false)
        }
        return NetworkStatus(
            isConnected = true,
            isMetered = !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            isRoaming = !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
        )
    }
}
