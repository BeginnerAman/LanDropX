package com.landropx.platform.network

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.network.LocalNetworkInput
import com.landropx.engine.network.LocalNetworkState
import com.landropx.engine.network.NetworkStateEvaluator
import com.landropx.platform.LinkStatusProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import java.net.Socket

data class NetworkSnapshot(
    val state: LocalNetworkState,
    val wifiNetwork: Network?,
    val localAddress: InetAddress?,
    val broadcastAddress: InetAddress?
) {
    val linkStatus: LocalLinkStatus get() = state.linkStatus
    val recommendedChunkBytes: Int get() = state.recommendedChunkBytes
    val socketBufferBytes: Int get() = state.socketBufferBytes
    val hasValidatedInternet: Boolean get() = state.hasValidatedInternet
}

/**
 * Reactive offline-first Wi-Fi & Hotspot monitor.
 * Never requires internet capability (NET_CAPABILITY_INTERNET / NET_CAPABILITY_VALIDATED) for transfers.
 * Uses NetworkCallback (TRANSPORT_WIFI), WIFI_STATE_CHANGED / WIFI_AP_STATE_CHANGED broadcasts,
 * and onAppResumed() probes across ConnectivityManager LinkProperties + NetworkInterface fallback.
 */
class LocalNetworkManager(
    context: Context
) : LinkStatusProvider {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    @Volatile
    private var apStateFromBroadcast: Boolean? = null

    private val _snapshotFlow = MutableStateFlow(probeSnapshot())
    val snapshotFlow: StateFlow<NetworkSnapshot> = _snapshotFlow.asStateFlow()

    private val _networkState = MutableStateFlow(_snapshotFlow.value.state)
    val networkState: StateFlow<LocalNetworkState> = _networkState.asStateFlow()

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiReceiver: BroadcastReceiver? = null

    init {
        registerMonitors()
    }

    fun snapshot(): NetworkSnapshot {
        val fresh = probeSnapshot()
        publishSnapshot(fresh)
        return fresh
    }

    fun refreshAsync() {
        scope.launch {
            publishSnapshot(probeSnapshot())
        }
    }

    fun onAppResumed() {
        refreshAsync()
    }

    override fun currentLinkStatus(): LocalLinkStatus = _networkState.value.linkStatus

    fun bindToLocalWifi(socket: Socket) {
        val network = _snapshotFlow.value.wifiNetwork ?: snapshot().wifiNetwork ?: return
        runCatching { network.bindSocket(socket) }
    }

    fun bindToLocalWifi(socket: DatagramSocket) {
        val network = _snapshotFlow.value.wifiNetwork ?: snapshot().wifiNetwork ?: return
        runCatching { network.bindSocket(socket) }
    }

    fun dispose() {
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null

        wifiReceiver?.let { receiver ->
            runCatching { appContext.unregisterReceiver(receiver) }
        }
        wifiReceiver = null
        scope.cancel()
    }

    private fun registerMonitors() {
        val cm = connectivityManager
        if (cm != null) {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    refreshAsync()
                }
                override fun onLost(network: Network) {
                    refreshAsync()
                }
                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    refreshAsync()
                }
                override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
                    refreshAsync()
                }
            }
            runCatching {
                cm.registerNetworkCallback(request, callback)
                networkCallback = callback
            }
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == ACTION_WIFI_AP_STATE_CHANGED) {
                    val state = intent.getIntExtra(EXTRA_WIFI_AP_STATE, -1)
                    if (state == WIFI_AP_STATE_ENABLED) {
                        apStateFromBroadcast = true
                    } else if (state == WIFI_AP_STATE_DISABLED) {
                        apStateFromBroadcast = false
                    }
                }
                refreshAsync()
            }
        }
        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(ACTION_WIFI_AP_STATE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            wifiReceiver = receiver
        }
    }

    private fun publishSnapshot(snap: NetworkSnapshot) {
        _snapshotFlow.value = snap
        _networkState.value = snap.state
    }

    private fun probeSnapshot(): NetworkSnapshot {
        val cm = connectivityManager
        val wifiNetwork = findWifiNetwork(cm)
        val wifiCaps = if (wifiNetwork != null) cm?.getNetworkCapabilities(wifiNetwork) else null
        val activeCaps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val hasInternet = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

        val isWifiEnabled = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)
        val linkPropsWifiIp = extractIpv4FromLinkProperties(cm, wifiNetwork)
        val ifaceScan = scanNetworkInterfaces()

        val apEnabled = apStateFromBroadcast ?: isWifiApEnabledReflect() || ifaceScan.hotspot != null
        val wifiIpv4 = linkPropsWifiIp?.hostAddress ?: ifaceScan.wifi?.address?.hostAddress
        val hotspotIpv4 = ifaceScan.hotspot?.address?.hostAddress
            ?: if (apEnabled && !isWifiEnabled) ifaceScan.wifi?.address?.hostAddress else null

        val wifiInfo = extractWifiInfo(wifiCaps)
        val freqMhz = runCatching { wifiInfo?.frequency ?: 0 }.getOrDefault(0)
        val linkSpeedMbps = runCatching { wifiInfo?.linkSpeed ?: 0 }.getOrDefault(0)
        val isLowRam = (appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true

        val evaluated = NetworkStateEvaluator.evaluate(
            LocalNetworkInput(
                isWifiEnabled = isWifiEnabled,
                hasWifiTransport = wifiNetwork != null,
                wifiIpv4 = wifiIpv4,
                hotspotIpv4 = hotspotIpv4,
                isHotspotApActive = apEnabled,
                wifiFrequencyMhz = freqMhz,
                wifiLinkSpeedMbps = linkSpeedMbps,
                isLowRamDevice = isLowRam,
                hasValidatedInternet = hasInternet
            )
        )

        val chosenEntry = if (evaluated.isHotspotActive) {
            ifaceScan.hotspot ?: ifaceScan.wifi
        } else {
            ifaceScan.wifi ?: ifaceScan.hotspot
        }
        val resolvedAddress = chosenEntry?.address ?: linkPropsWifiIp

        return NetworkSnapshot(
            state = evaluated,
            wifiNetwork = wifiNetwork,
            localAddress = resolvedAddress,
            broadcastAddress = chosenEntry?.broadcast
        )
    }

    @Suppress("DEPRECATION")
    private fun findWifiNetwork(cm: ConnectivityManager?): Network? {
        if (cm == null) return null
        val active = cm.activeNetwork
        if (active != null && cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            return active
        }
        return cm.allNetworks.firstOrNull { net ->
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    private fun extractIpv4FromLinkProperties(cm: ConnectivityManager?, network: Network?): InetAddress? {
        if (cm == null || network == null) return null
        val lp = runCatching { cm.getLinkProperties(network) }.getOrNull() ?: return null
        return lp.linkAddresses
            .mapNotNull { it.address as? Inet4Address }
            .firstOrNull { !it.isLoopbackAddress && !it.isMulticastAddress }
    }

    @Suppress("DEPRECATION")
    private fun extractWifiInfo(caps: NetworkCapabilities?): WifiInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val info = caps?.transportInfo as? WifiInfo
            if (info != null) return info
        }
        return runCatching { wifiManager?.connectionInfo }.getOrNull()
    }

    private fun isWifiApEnabledReflect(): Boolean {
        val wm = wifiManager ?: return false
        return runCatching {
            val method = wm.javaClass.getDeclaredMethod("isWifiApEnabled")
            method.isAccessible = true
            (method.invoke(wm) as? Boolean) == true
        }.getOrDefault(false)
    }

    private data class IfaceEntry(
        val ifaceName: String,
        val address: InetAddress,
        val broadcast: InetAddress?,
        val priority: Int
    )

    private data class InterfaceScanResult(
        val wifi: IfaceEntry?,
        val hotspot: IfaceEntry?
    )

    private fun scanNetworkInterfaces(): InterfaceScanResult {
        return runCatching {
            val wifiList = ArrayList<IfaceEntry>()
            val hotspotList = ArrayList<IfaceEntry>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return InterfaceScanResult(null, null)

            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.orEmpty().lowercase()
                if (
                    name.startsWith("rmnet") ||
                    name.startsWith("ccmni") ||
                    name.startsWith("tun") ||
                    name.startsWith("dummy") ||
                    name.startsWith("v4-")
                ) continue

                for (ifaceAddr: InterfaceAddress in iface.interfaceAddresses) {
                    val addr = ifaceAddr.address
                    if (addr !is Inet4Address || addr.isLoopbackAddress || addr.isMulticastAddress) continue
                    val siteRank = if (addr.isSiteLocalAddress) 0 else 10

                    when {
                        name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> {
                            hotspotList.add(IfaceEntry(name, addr, ifaceAddr.broadcast, siteRank))
                        }
                        name == "wlan1" || name == "wlan2" -> {
                            hotspotList.add(IfaceEntry(name, addr, ifaceAddr.broadcast, siteRank + 2))
                        }
                        name.startsWith("wlan") -> {
                            wifiList.add(IfaceEntry(name, addr, ifaceAddr.broadcast, siteRank))
                        }
                        name.startsWith("eth") -> {
                            wifiList.add(IfaceEntry(name, addr, ifaceAddr.broadcast, siteRank + 1))
                        }
                    }
                }
            }
            InterfaceScanResult(
                wifi = wifiList.minByOrNull { it.priority },
                hotspot = hotspotList.minByOrNull { it.priority }
            )
        }.getOrDefault(InterfaceScanResult(null, null))
    }

    companion object {
        private const val ACTION_WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        private const val EXTRA_WIFI_AP_STATE = "wifi_state"
        private const val WIFI_AP_STATE_DISABLED = 11
        private const val WIFI_AP_STATE_ENABLED = 13
    }
}
