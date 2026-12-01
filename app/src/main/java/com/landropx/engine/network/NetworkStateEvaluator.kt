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
)

/**
 * Pure-Kotlin offline-first Wi-Fi & Hotspot readiness evaluator.
 * Never requires internet capability (NET_CAPABILITY_INTERNET / NET_CAPABILITY_VALIDATED) for transfers.
 */
object NetworkStateEvaluator {

    fun evaluate(input: LocalNetworkInput): LocalNetworkState {
        val cleanWifiIp = input.wifiIpv4?.takeIf { it.isNotBlank() }
        val cleanHotspotIp = input.hotspotIpv4?.takeIf { it.isNotBlank() }

        val hasWifiLink = (input.hasWifiTransport || input.isWifiEnabled) && cleanWifiIp != null
        val hasHotspotLink = (input.isHotspotApActive || cleanHotspotIp != null) &&
            (cleanHotspotIp != null || cleanWifiIp != null)

        return when {
            hasWifiLink && !input.isHotspotApActive -> {
                val band = resolveWifiBand(input.wifiFrequencyMhz)
                val label = when (band) {
                    LinkBand.WIFI_6 -> "Wi-Fi 6 · Ready"
                    LinkBand.WIFI_5_GHZ -> "Wi-Fi 5 GHz · Ready"
                    LinkBand.WIFI_2_4_GHZ -> "Wi-Fi 2.4 GHz · Ready"
                    LinkBand.HOTSPOT -> "Hotspot · Ready"
                    LinkBand.OFFLINE -> "Wi-Fi · Ready"
                }
                val profile = AdaptiveBufferAdvisor.advise(band, input.wifiLinkSpeedMbps, input.isLowRamDevice)
                LocalNetworkState(
                    linkStatus = LocalLinkStatus(band = band, label = label, localIp = cleanWifiIp, isReady = true),
                    isWifiEnabled = true,
                    isHotspotActive = false,
                    localIp = cleanWifiIp,
                    isReadyForTransfer = true,
                    recommendedChunkBytes = profile.chunkSizeBytes,
                    socketBufferBytes = profile.socketBufferBytes,
                    hasValidatedInternet = input.hasValidatedInternet
                )
            }

            hasHotspotLink -> {
                val ip = cleanHotspotIp ?: cleanWifiIp
                val profile = AdaptiveBufferAdvisor.advise(LinkBand.HOTSPOT, 0, input.isLowRamDevice)
                LocalNetworkState(
                    linkStatus = LocalLinkStatus(
                        band = LinkBand.HOTSPOT,
                        label = "Hotspot · Ready",
                        localIp = ip,
                        isReady = true
                    ),
                    isWifiEnabled = input.isWifiEnabled,
                    isHotspotActive = true,
                    localIp = ip,
                    isReadyForTransfer = true,
                    recommendedChunkBytes = profile.chunkSizeBytes,
                    socketBufferBytes = profile.socketBufferBytes,
                    hasValidatedInternet = input.hasValidatedInternet
                )
            }

            input.isWifiEnabled -> {
                val profile = AdaptiveBufferAdvisor.advise(LinkBand.WIFI_2_4_GHZ, 0, input.isLowRamDevice)
                LocalNetworkState(
                    linkStatus = LocalLinkStatus(
                        band = LinkBand.OFFLINE,
                        label = "Wi-Fi On · Connecting",
                        localIp = null,
                        isReady = false
                    ),
                    isWifiEnabled = true,
                    isHotspotActive = false,
                    localIp = null,
                    isReadyForTransfer = false,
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
                        label = "Wi-Fi / Hotspot Off",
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
