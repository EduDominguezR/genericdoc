package com.genericdoc.app.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Locale

enum class NetworkState {
    /** Sin red o sin NET_CAPABILITY_VALIDATED. */
    NONE,

    /** Wi-Fi o Ethernet con NET_CAPABILITY_NOT_METERED. */
    UNMETERED,

    /** Datos móviles o red Wi-Fi marcada como de uso medido (hotspot). */
    METERED;

    companion object {
        fun formatMegabytes(sizeBytes: Long): String {
            if (sizeBytes <= 0L) return "0.0"
            val mb = sizeBytes / (1024.0 * 1024.0)
            return if (mb < 0.1) "0.1" else String.format(Locale.US, "%.1f", mb)
        }
    }
}

/**
 * Proveedor abstracto de capacidades de red para poder probar [NetworkChecker] sin dispositivo.
 */
interface NetworkCapabilitiesProvider {
    fun hasActiveNetwork(): Boolean
    fun isValidated(): Boolean
    fun isWifiOrEthernet(): Boolean
    fun isNotMetered(): Boolean
}

class NetworkChecker(
    private val provider: NetworkCapabilitiesProvider
) {
    fun getNetworkState(): NetworkState {
        if (!provider.hasActiveNetwork() || !provider.isValidated()) {
            return NetworkState.NONE
        }
        return if (provider.isWifiOrEthernet() && provider.isNotMetered()) {
            NetworkState.UNMETERED
        } else {
            NetworkState.METERED
        }
    }
}

class AndroidNetworkCapabilitiesProvider(
    context: Context
) : NetworkCapabilitiesProvider {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private fun activeCapabilities(): NetworkCapabilities? {
        val cm = connectivityManager ?: return null
        val network = cm.activeNetwork ?: return null
        return cm.getNetworkCapabilities(network)
    }

    override fun hasActiveNetwork(): Boolean = connectivityManager?.activeNetwork != null

    override fun isValidated(): Boolean =
        activeCapabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    override fun isWifiOrEthernet(): Boolean {
        val caps = activeCapabilities() ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    override fun isNotMetered(): Boolean =
        activeCapabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true

    fun observeNetworkState(checker: NetworkChecker): Flow<NetworkState> = callbackFlow {
        val cm = connectivityManager
        trySend(checker.getNetworkState())
        if (cm == null) {
            close()
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(checker.getNetworkState())
            }

            override fun onLost(network: Network) {
                trySend(checker.getNetworkState())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(checker.getNetworkState())
            }

            override fun onUnavailable() {
                trySend(NetworkState.NONE)
            }
        }
        val registered = runCatching {
            cm.registerDefaultNetworkCallback(callback)
            true
        }.getOrDefault(false)
        awaitClose {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }.distinctUntilChanged()
}
