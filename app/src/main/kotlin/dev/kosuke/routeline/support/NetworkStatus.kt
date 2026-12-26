package dev.kosuke.routeline.support

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dev.kosuke.routeline.core.PollingPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Distinguishes local device connectivity failures from remote server errors or timeouts.
 */
object NetworkStatusClassifier {
    fun isConnectivityError(error: Throwable): Boolean {
        if (error is CancellationException) return false
        if (error is SocketTimeoutException) return false
        return when (error) {
            is UnknownHostException,
            is ConnectException,
            is NoRouteToHostException,
            is SocketException,
            -> true
            else -> {
                val cause = error.cause
                if (cause != null && cause !== error) isConnectivityError(cause) else false
            }
        }
    }
}

/**
 * Monitors Android network connectivity, metered connection state, and Data Saver status via
 * [ConnectivityManager].
 */
class AndroidNetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _isMetered = MutableStateFlow(false)
    val isMetered: StateFlow<Boolean> = _isMetered.asStateFlow()

    private val _isDataSaver = MutableStateFlow(false)
    val isDataSaver: StateFlow<Boolean> = _isDataSaver.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshState()
        }

        override fun onLost(network: Network) {
            refreshState()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            refreshState()
        }

        // A network that comes back while the app is in the background can be reported as blocked for it,
        // and lifting that block is the only event that follows.
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            refreshState()
        }
    }

    init {
        refreshState()
        try {
            connectivityManager?.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) {
            // Ignore in restricted or test environments.
        }
    }

    fun refreshState() {
        val cm = connectivityManager ?: return
        try {
            val active = cm.activeNetwork
            val caps = active?.let { cm.getNetworkCapabilities(it) }
            val online = caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val metered = cm.isActiveNetworkMetered
            val dataSaver =
                cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            _isOnline.value = online
            _isMetered.value = metered
            _isDataSaver.value = dataSaver
        } catch (_: Exception) {
            _isOnline.value = true
        }
    }

    fun slowdown(savingMobileData: Boolean): Double =
        PollingPolicy.slowdown(
            savingMobileData = savingMobileData,
            isMetered = _isMetered.value,
            isDataSaver = _isDataSaver.value,
        )

    fun close() {
        try {
            connectivityManager?.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Already unregistered.
        }
    }
}
