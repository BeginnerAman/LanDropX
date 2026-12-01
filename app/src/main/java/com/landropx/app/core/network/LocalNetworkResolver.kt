package com.landropx.app.core.network

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

/**
 * Pure JVM resolver for offline-first local Wi-Fi and tablet IPv4 discovery.
 * Never rejects unfamiliar tablet/OEM physical interface names; only excludes
 * virtual tunnels and cellular interfaces that do not represent local LAN/AP links.
 */
class LocalNetworkResolver {

    fun isRfc1918PrivateIpv4(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return when (b0) {
            10 -> true
            172 -> b1 in 16..31
            192 -> b1 == 168
            else -> false
        }
    }

    fun isExcludedVirtualOrCellularInterface(name: String): Boolean {
        val normalized = name.lowercase(Locale.US).trim()
        return EXCLUDED_PREFIXES.any { prefix -> normalized.startsWith(prefix) }
    }

    fun interfacePriority(name: String): Int {
        val normalized = name.lowercase(Locale.US).trim()
        if (isExcludedVirtualOrCellularInterface(normalized)) return -1
        return when {
            WLAN_AP_PREFIXES.any { normalized.startsWith(it) } -> 100
            WIRED_BRIDGE_PREFIXES.any { normalized.startsWith(it) } -> 70
            normalized.startsWith("p2p") -> 40
            else -> 60 // Any unfamiliar non-tunnel tablet/OEM physical interface stays valid.
        }
    }

    fun selectBestCandidate(interfaces: List<NetworkInterfaceSnapshot>): SelectedLocalInterface? {
        var best: SelectedLocalInterface? = null
        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback) continue
            val priority = interfacePriority(iface.name)
            if (priority < 0) continue

            for (addr in iface.addresses) {
                if (addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
                if (!isRfc1918PrivateIpv4(addr.addressBytes)) continue

                val candidate = SelectedLocalInterface(
                    ipv4 = addr.hostAddress,
                    interfaceName = iface.name,
                    priority = priority,
                )
                if (best == null || candidate.priority > best.priority) {
                    best = candidate
                }
            }
        }
        return best
    }

    fun resolve(
        interfaces: List<NetworkInterfaceSnapshot>,
        radioState: WifiRadioState,
        linkMetrics: WifiLinkMetrics? = null,
    ): LocalNetworkState {
        val selected = selectBestCandidate(interfaces)
        if (selected != null) {
            return LocalNetworkState.Ready(
                ipv4 = selected.ipv4,
                interfaceName = selected.interfaceName,
                frequencyMhz = linkMetrics?.frequencyMhz?.takeIf { it > 0 },
                linkSpeedMbps = linkMetrics?.linkSpeedMbps?.takeIf { it > 0 },
            )
        }
        return when (radioState) {
            WifiRadioState.ON,
            WifiRadioState.ENABLING,
            -> LocalNetworkState.WifiOnNoNetwork()

            WifiRadioState.OFF,
            WifiRadioState.UNKNOWN,
            -> LocalNetworkState.Off
        }
    }

    fun readSystemInterfaces(): List<NetworkInterfaceSnapshot> {
        return runCatching {
            val rawInterfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            buildList {
                while (rawInterfaces.hasMoreElements()) {
                    val iface = rawInterfaces.nextElement()
                    val up = runCatching { iface.isUp }.getOrDefault(false)
                    val loopback = runCatching { iface.isLoopback }.getOrDefault(true)
                    if (!up || loopback) continue

                    val addresses = buildList {
                        val rawAddrs = iface.inetAddresses
                        while (rawAddrs.hasMoreElements()) {
                            val addr = rawAddrs.nextElement()
                            if (addr is Inet4Address) {
                                val host = addr.hostAddress ?: continue
                                add(
                                    InterfaceAddressSnapshot(
                                        hostAddress = host,
                                        addressBytes = addr.address,
                                        isLoopbackAddress = addr.isLoopbackAddress,
                                        isLinkLocalAddress = addr.isLinkLocalAddress,
                                    ),
                                )
                            }
                        }
                    }
                    if (addresses.isNotEmpty()) {
                        add(
                            NetworkInterfaceSnapshot(
                                name = iface.name.orEmpty(),
                                isUp = up,
                                isLoopback = loopback,
                                addresses = addresses,
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private val EXCLUDED_PREFIXES = listOf(
            "rmnet",
            "ccmni",
            "v4-",
            "clat",
            "tun",
            "tap",
            "ppp",
            "dummy",
            "lo",
        )
        private val WLAN_AP_PREFIXES = listOf("wlan", "swlan", "ap", "wifi", "mlan", "wl")
        private val WIRED_BRIDGE_PREFIXES = listOf("eth", "en", "rndis", "usb", "br")
    }
}
