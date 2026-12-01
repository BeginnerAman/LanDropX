package com.landropx.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.landropx.engine.model.LinkBand
import com.landropx.engine.model.LocalLinkStatus
import java.net.Inet4Address
import java.net.NetworkInterface

interface LinkStatusProvider {
    fun currentLinkStatus(): LocalLinkStatus
}

/**
 * Phase 1 lightweight local network probe using ACCESS_NETWORK_STATE only (no runtime permission).
 * Phase 2 upgrades this with band/speed detection and Hotspot AP socket binding.
 */
class ShellLinkStatusProvider(
    private val context: Context
) : LinkStatusProvider {

    override fun currentLinkStatus(): LocalLinkStatus {
        val localIp = findLocalIpv4()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = cm?.activeNetwork
        val caps = if (activeNetwork != null) cm.getNetworkCapabilities(activeNetwork) else null
        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

        return when {
            isWifi && localIp != null -> LocalLinkStatus(
                band = LinkBand.WIFI_5_GHZ,
                label = "Local Wi-Fi · Ready",
                localIp = localIp,
                isReady = true
            )
            localIp != null -> LocalLinkStatus(
                band = LinkBand.HOTSPOT,
                label = "Local Network · Ready",
                localIp = localIp,
                isReady = true
            )
            else -> LocalLinkStatus(
                band = LinkBand.OFFLINE,
                label = "Wi-Fi / Hotspot Off",
                localIp = null,
                isReady = false
            )
        }
    }

    private fun findLocalIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }
}
