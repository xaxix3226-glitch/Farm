package com.example.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class NetworkStatus(
    val label: String,
    val isOnline: Boolean,
    val isCellular: Boolean,
    val isWifi: Boolean
) {
    ONLINE_WIFI("Wi-Fi", isOnline = true, isCellular = false, isWifi = true),
    ONLINE_CELLULAR("Mobile data", isOnline = true, isCellular = true, isWifi = false),
    ONLINE_OTHER("Online", isOnline = true, isCellular = false, isWifi = false),
    OFFLINE("Offline", isOnline = false, isCellular = false, isWifi = false)
}

/**
 * Monitors active network transport (Mobile data vs Wi-Fi vs Offline) so online transcription,
 * microphone dictation, model downloads, and queue scheduling can use mobile data seamlessly
 * instead of forcing offline-only behavior.
 */
class NetworkMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _status = MutableStateFlow(queryCurrentStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refresh()
        }

        override fun onLost(network: Network) {
            refresh()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            refresh()
        }
    }

    init {
        try {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
        } catch (t: Throwable) {
            AppErrorReporter.report("NetworkMonitor.registerCallback", t, AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    fun refresh(): NetworkStatus {
        val current = queryCurrentStatus()
        _status.value = current
        return current
    }

    fun currentStatus(): NetworkStatus = refresh()

    fun isOnline(): Boolean = currentStatus().isOnline

    fun isCellular(): Boolean = currentStatus().isCellular

    fun isWifi(): Boolean = currentStatus().isWifi

    /**
     * Returns null if an online operation is permitted, or an actionable error message if
     * the device is offline or mobile data is disallowed by user preference.
     */
    fun checkOnlineAllowed(allowMobileData: Boolean, actionLabel: String): String? {
        val current = currentStatus()
        if (!current.isOnline) {
            return "No internet connection. Connect to mobile data or Wi-Fi for $actionLabel."
        }
        if (current.isCellular && !allowMobileData) {
            return "Mobile data is disabled. Turn on Mobile Data or connect to Wi-Fi for $actionLabel."
        }
        return null
    }

    private fun queryCurrentStatus(): NetworkStatus {
        return try {
            val cm = connectivityManager ?: return NetworkStatus.OFFLINE
            val network = cm.activeNetwork ?: return NetworkStatus.OFFLINE
            val caps = cm.getNetworkCapabilities(network) ?: return NetworkStatus.OFFLINE
            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
            if (!hasInternet) return NetworkStatus.OFFLINE

            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkStatus.ONLINE_WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkStatus.ONLINE_CELLULAR
                else -> NetworkStatus.ONLINE_OTHER
            }
        } catch (t: Throwable) {
            AppErrorReporter.report("NetworkMonitor.queryCurrentStatus", t, AppErrorSeverity.WARNING, showBanner = false)
            NetworkStatus.OFFLINE
        }
    }

    fun unregister() {
        try {
            connectivityManager?.unregisterNetworkCallback(networkCallback)
        } catch (t: Throwable) {
            AppErrorReporter.report("NetworkMonitor.unregisterCallback", t, AppErrorSeverity.WARNING, showBanner = false)
        }
    }
}
