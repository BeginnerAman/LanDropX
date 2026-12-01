package com.landropx.app.core.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.landropx.app.core.common.DispatcherProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * Reactive offline-first local Wi-Fi monitor.
 * Explicitly NEVER requires NET_CAPABILITY_INTERNET or NET_CAPABILITY_VALIDATED.
 */
class LocalNetworkMonitor(
    context: Context,
    dispatchers: DispatcherProvider,
    private val resolver: LocalNetworkResolver = LocalNetworkResolver(),
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val probeTriggers = MutableSharedFlow<Boolean>(
        replay = 1,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val latestLinkMetrics = AtomicReference<WifiLinkMetrics?>(null)

    private val _state = MutableStateFlow(computeCurrentState())
    val state: StateFlow<LocalNetworkState> = _state.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            reprobe()
        }

        override fun onLost(network: Network) {
            latestLinkMetrics.set(null)
            reprobe()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            reprobe()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val info = networkCapabilities.transportInfo as? WifiInfo
                if (info != null) {
                    latestLinkMetrics.set(
                        WifiLinkMetrics(
                            frequencyMhz = info.frequency.takeIf { it > 0 },
                            linkSpeedMbps = info.linkSpeed.takeIf { it > 0 },
                        ),
                    )
                }
            }
            reprobe()
        }
    }

    private val wifiStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            reprobe()
        }
    }

    init {
        startObserving()
    }

    fun reprobe() {
        probeTriggers.tryEmit(true)
    }

    fun close() {
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        runCatching { appContext.unregisterReceiver(wifiStateReceiver) }
        scope.cancel()
    }

    private fun startObserving() {
        scope.launch {
            probeTriggers.collectLatest { debounced ->
                if (debounced) {
                    delay(PROBE_DEBOUNCE_MS)
                }
                _state.value = computeCurrentState()
            }
        }

        runCatching {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            connectivityManager?.registerNetworkCallback(request, networkCallback)
        }

        runCatching {
            val filter = IntentFilter().apply {
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(ACTION_WIFI_AP_STATE_CHANGED)
            }
            ContextCompat.registerReceiver(
                appContext,
                wifiStateReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    private fun computeCurrentState(): LocalNetworkState {
        val interfaces = resolver.readSystemInterfaces()
        val radioState = readWifiRadioState()
        val metrics = readBestLinkMetrics()
        return resolver.resolve(
            interfaces = interfaces,
            radioState = radioState,
            linkMetrics = metrics,
        )
    }

    private fun readWifiRadioState(): WifiRadioState {
        val rawState = runCatching { wifiManager?.wifiState }.getOrNull() ?: return WifiRadioState.UNKNOWN
        return when (rawState) {
            WifiManager.WIFI_STATE_ENABLED -> WifiRadioState.ON
            WifiManager.WIFI_STATE_ENABLING -> WifiRadioState.ENABLING
            WifiManager.WIFI_STATE_DISABLED,
            WifiManager.WIFI_STATE_DISABLING,
            -> WifiRadioState.OFF

            else -> WifiRadioState.UNKNOWN
        }
    }

    @Suppress("DEPRECATION")
    private fun readBestLinkMetrics(): WifiLinkMetrics? {
        latestLinkMetrics.get()?.let { return it }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val info = runCatching { wifiManager?.connectionInfo }.getOrNull()
            if (info != null && info.networkId != -1) {
                return WifiLinkMetrics(
                    frequencyMhz = info.frequency.takeIf { it > 0 },
                    linkSpeedMbps = info.linkSpeed.takeIf { it > 0 },
                )
            }
        }
        return null
    }

    companion object {
        private const val PROBE_DEBOUNCE_MS = 80L
        private const val ACTION_WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
    }
}
