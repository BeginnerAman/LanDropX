package com.landropx.engine.network

import com.landropx.engine.model.LinkBand
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.protocol.AdaptiveBufferAdvisor

data class LocalNetworkInput(
    val isWifiEnabled: Boolean,
    val hasWifiTransport: Boolean,
    val wifiIpv4: String?,
    val hotspotIpv4: String?,
    val isHotspotApActive: Boolean,
    val wifiFrequencyMhz: Int,
    val wifiLinkSpeedMbps: Int,
    val isLowRamDevice: Boolean,
    val hasValidatedInternet: Boolean
)

data class LocalNetworkState(
    val linkStatus: LocalLinkStatus,
    val isWifiEnabled: Boolean,
    val isHotspotActive: Boolean,
    val localIp: String?,
    val isReadyForTransfer: Boolean,
    val recommendedChunkBytes: Int,
    val socketBufferBytes: Int,
    val hasValidatedInternet: Boolean
) {
    val hasLocalNetworkIp: Boolean get() = !localIp.isNullOrBlank()
}

/**
 * Pure-Kotlin offline-first Wi-Fi & Hotspot readiness evaluator.
 * Never requires internet capability (NET_CAPABILITY_INTERNET / NET_CAPABILITY_VALIDATED) for transfers.
 */
object NetworkStateEvaluator {

    fun isPrivateRfc1918Ipv4(ip: String?): Boolean {
        if (ip.isNullOrBlank()) return false
        val parts = ip.trim().split('.')
        if (parts.size != 4) return false
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val value = parts[i].toIntOrNull() ?: return false
            if (value !in 0..255) return false
            octets[i] = value
        }
        val a = octets[0]
        val b = octets[1]
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
    }

    fun evaluate(input: LocalNetworkInput): LocalNetworkState {
        val cleanWifiIp = input.wifiIpv4?.trim()?.takeIf { isPrivateRfc1918Ipv4(it) }
        val cleanHotspotIp = input.hotspotIpv4?.trim()?.takeIf { isPrivateRfc1918Ipv4(it) }

        val hasWifiLink = cleanWifiIp != null
        val hotspotIp = cleanHotspotIp ?: cleanWifiIp
        val hasHotspotLink = (input.isHotspotApActive || cleanHotspotIp != null) && hotspotIp != null

        return when {
            hasWifiLink && !input.isHotspotApActive -> {
                val band = resolveWifiBand(input.wifiFrequencyMhz)
                val label = when {
                    input.wifiFrequencyMhz >= 5925 -> "Wi-Fi 6 · Ready"
                    input.wifiFrequencyMhz >= 4900 -> "Wi-Fi 5 GHz · Ready"
                    input.wifiFrequencyMhz > 0 -> "Wi-Fi 2.4 GHz · Ready"
                    else -> "Wi-Fi · Ready"
                }
                val profile = AdaptiveBufferAdvisor.advise(band, input.wifiLinkSpeedMbps, input.isLowRamDevice)
                LocalNetworkState(
                    linkStatus = LocalLinkStatus(band = band, label = label, localIp = cleanWifiIp, isReady = true),
                    isWifiEnabled = input.isWifiEnabled || input.hasWifiTransport,
                    isHotspotActive = false,
                    localIp = cleanWifiIp,
                    isReadyForTransfer = true,
                    recommendedChunkBytes = profile.chunkSizeBytes,
                    socketBufferBytes = profile.socketBufferBytes,
                    hasValidatedInternet = input.hasValidatedInternet
                )
            }

            hasHotspotLink -> {
                val profile = AdaptiveBufferAdvisor.advise(LinkBand.HOTSPOT, 0, input.isLowRamDevice)
                LocalNetworkState(
                    linkStatus = LocalLinkStatus(
                        band = LinkBand.HOTSPOT,
                        label = "Hotspot · Ready",
                        localIp = hotspotIp,
                        isReady = true
                    ),
                    isWifiEnabled = input.isWifiEnabled,
                    isHotspotActive = true,
                    localIp = hotspotIp,
                    isReadyForTransfer = true,
                    recommendedChunkBytes = profile.chunkSizeBytes,
                    socketBufferBytes = profile.socketBufferBytes,
                    hasValidatedInternet = input.hasValidatedInternet
                )
            }

            input.isWifiEnabled || input.hasWifiTransport -> {
                val profile = AdaptiveBufferAdvisor.advise(LinkBand.WIFI_5_GHZ, 0, input.isLowRamDevice)
                LocalNetworkState(
                    linkStatus = LocalLinkStatus(
                        band = LinkBand.WIFI_5_GHZ,
                        label = "Wi-Fi Direct · Ready",
                        localIp = null,
                        isReady = true
                    ),
                    isWifiEnabled = true,
                    isHotspotActive = false,
                    localIp = null,
                    isReadyForTransfer = true,
                    recommendedChunkBytes = profile.chunkSizeBytes,
                    socketBufferBytes = profile.socketBufferBytes,
                    hasValidatedInternet = input.hasValidatedInternet
                )
            }

            else -> {
                val profile = AdaptiveBufferAdvisor.advise(LinkBand.OFFLINE, 0, input.isLowRamDevice)
                LocalNetworkState(
                    linkStatus = LocalLinkStatus(
                        band = LinkBand.OFFLINE,
                        label = "Wi-Fi Off",
                        localIp = null,
                        isReady = false
                    ),
                    isWifiEnabled = false,
                    isHotspotActive = false,
                    localIp = null,
                    isReadyForTransfer = false,
                    recommendedChunkBytes = profile.chunkSizeBytes,
                    socketBufferBytes = profile.socketBufferBytes,
                    hasValidatedInternet = input.hasValidatedInternet
                )
            }
        }
    }

    private fun resolveWifiBand(freqMhz: Int): LinkBand {
        return when {
            freqMhz >= 5925 -> LinkBand.WIFI_6
            freqMhz >= 4900 -> LinkBand.WIFI_5_GHZ
            freqMhz > 0 -> LinkBand.WIFI_2_4_GHZ
            else -> LinkBand.WIFI_5_GHZ
        }
    }
}
