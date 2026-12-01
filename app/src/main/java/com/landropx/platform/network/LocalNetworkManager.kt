package com.landropx.platform.network

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.landropx.engine.model.LinkBand
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.protocol.AdaptiveBufferAdvisor
import com.landropx.platform.LinkStatusProvider
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import java.net.Socket

data class NetworkSnapshot(
    val linkStatus: LocalLinkStatus,
    val wifiNetwork: Network?,
    val localAddress: InetAddress?,
    val broadcastAddress: InetAddress?,
    val recommendedChunkBytes: Int,
    val socketBufferBytes: Int,
    val hasValidatedInternet: Boolean
)

/**
 * Resolves active local Wi-Fi / Hotspot IPv4 interface, prevents Android cellular socket routing,
 * and computes adaptive stream chunk & socket buffer sizes via AdaptiveBufferAdvisor.
 */
class LocalNetworkManager(
    private val context: Context
) : LinkStatusProvider {

    fun snapshot(): NetworkSnapshot {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val wifiNetwork = findWifiNetwork(cm)
        val caps = if (wifiNetwork != null) cm?.getNetworkCapabilities(wifiNetwork) else null
        val activeCaps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val hasInternet = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

        val ifaceInfo = findBestLocalIpv4()
        val localIp = ifaceInfo?.address?.hostAddress
        val wifiInfo = extractWifiInfo(caps)

        val isLowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true

        val (band, label, linkSpeedMbps) = resolveBand(
            isWifiConnected = wifiNetwork != null,
            wifiInfo = wifiInfo,
            hasLocalInterface = ifaceInfo != null,
            ifaceName = ifaceInfo?.ifaceName
        )
        val bufferProfile = AdaptiveBufferAdvisor.advise(band, linkSpeedMbps, isLowRam)

        return NetworkSnapshot(
            linkStatus = LocalLinkStatus(
                band = band,
                label = label,
                localIp = localIp,
                isReady = ifaceInfo != null
            ),
            wifiNetwork = wifiNetwork,
            localAddress = ifaceInfo?.address,
            broadcastAddress = ifaceInfo?.broadcast,
            recommendedChunkBytes = bufferProfile.chunkSizeBytes,
            socketBufferBytes = bufferProfile.socketBufferBytes,
            hasValidatedInternet = hasInternet
        )
    }

    override fun currentLinkStatus(): LocalLinkStatus = snapshot().linkStatus

    fun bindToLocalWifi(socket: Socket) {
        val network = snapshot().wifiNetwork ?: return
        runCatching { network.bindSocket(socket) }
    }

    fun bindToLocalWifi(socket: DatagramSocket) {
        val network = snapshot().wifiNetwork ?: return
        runCatching { network.bindSocket(socket) }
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

    @Suppress("DEPRECATION")
    private fun extractWifiInfo(caps: NetworkCapabilities?): WifiInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val info = caps?.transportInfo as? WifiInfo
            if (info != null) return info
        }
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        return runCatching { wm?.connectionInfo }.getOrNull()
    }

    private fun resolveBand(
        isWifiConnected: Boolean,
        wifiInfo: WifiInfo?,
        hasLocalInterface: Boolean,
        ifaceName: String?
    ): Triple<LinkBand, String, Int> {
        if (!hasLocalInterface) {
            return Triple(LinkBand.OFFLINE, "Wi-Fi / Hotspot Off", 0)
        }

        val isApInterface = ifaceName?.let {
            it.startsWith("ap", ignoreCase = true) ||
                it.startsWith("swlan", ignoreCase = true) ||
                it.startsWith("softap", ignoreCase = true)
        } == true

        if (!isWifiConnected || isApInterface || wifiInfo == null) {
            return Triple(LinkBand.HOTSPOT, "Hotspot · Ready", 0)
        }

        val freqMhz = runCatching { wifiInfo.frequency }.getOrDefault(0)
        val linkSpeedMbps = runCatching { wifiInfo.linkSpeed }.getOrDefault(0)

        val band = when {
            freqMhz >= 5925 -> LinkBand.WIFI_6
            freqMhz >= 4900 -> LinkBand.WIFI_5_GHZ
            freqMhz > 0 -> LinkBand.WIFI_2_4_GHZ
            else -> LinkBand.WIFI_5_GHZ
        }

        val bandLabel = when (band) {
            LinkBand.WIFI_6 -> "Wi-Fi 6 · Ready"
            LinkBand.WIFI_5_GHZ -> "Wi-Fi 5 GHz · Ready"
            LinkBand.WIFI_2_4_GHZ -> "Wi-Fi 2.4 GHz · Ready"
            LinkBand.HOTSPOT -> "Hotspot · Ready"
            LinkBand.OFFLINE -> "Wi-Fi / Hotspot Off"
        }

        return Triple(band, bandLabel, linkSpeedMbps)
    }

    private data class IfaceEntry(
        val ifaceName: String,
        val address: InetAddress,
        val broadcast: InetAddress?,
        val priority: Int
    )

    private fun findBestLocalIpv4(): IfaceEntry? {
        return runCatching {
            val candidates = ArrayList<IfaceEntry>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.orEmpty().lowercase()
                if (name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun")) continue

                for (ifaceAddr: InterfaceAddress in iface.interfaceAddresses) {
                    val addr = ifaceAddr.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val priority = when {
                            name.startsWith("wlan") -> 0
                            name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 1
                            name.startsWith("eth") -> 2
                            else -> 3
                        }
                        candidates.add(IfaceEntry(name, addr, ifaceAddr.broadcast, priority))
                    }
                }
            }
            candidates.minByOrNull { it.priority }
        }.getOrNull()
    }
}
