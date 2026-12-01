package com.landropx.engine.network

import com.landropx.engine.model.LinkBand
import com.landropx.engine.protocol.AdaptiveBufferAdvisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkStateEvaluatorTest {

    @Test
    fun `offline wifi router without internet is detected as ready`() {
        val state = NetworkStateEvaluator.evaluate(
            LocalNetworkInput(
                isWifiEnabled = true,
                hasWifiTransport = true,
                wifiIpv4 = "192.168.1.42",
                hotspotIpv4 = null,
                isHotspotApActive = false,
                wifiFrequencyMhz = 5180,
                wifiLinkSpeedMbps = 866,
                isLowRamDevice = false,
                hasValidatedInternet = false
            )
        )

        assertTrue(state.isReadyForTransfer)
        assertTrue(state.linkStatus.isReady)
        assertEquals(LinkBand.WIFI_5_GHZ, state.linkStatus.band)
        assertEquals("192.168.1.42", state.localIp)
        assertEquals(AdaptiveBufferAdvisor.CHUNK_HIGH_KB, state.recommendedChunkBytes)
    }

    @Test
    fun `hotspot mode without wifi client or internet is detected as ready`() {
        val state = NetworkStateEvaluator.evaluate(
            LocalNetworkInput(
                isWifiEnabled = false,
                hasWifiTransport = false,
                wifiIpv4 = null,
                hotspotIpv4 = "192.168.43.1",
                isHotspotApActive = true,
                wifiFrequencyMhz = 0,
                wifiLinkSpeedMbps = 0,
                isLowRamDevice = false,
                hasValidatedInternet = false
            )
        )

        assertTrue(state.isReadyForTransfer)
        assertTrue(state.isHotspotActive)
        assertEquals(LinkBand.HOTSPOT, state.linkStatus.band)
        assertEquals("Hotspot · Ready", state.linkStatus.label)
        assertEquals("192.168.43.1", state.localIp)
        assertEquals(AdaptiveBufferAdvisor.CHUNK_MED_KB, state.recommendedChunkBytes)
    }

    @Test
    fun `wifi enabled without ipv4 prompts connecting to network and blocks transfer until ready`() {
        val state = NetworkStateEvaluator.evaluate(
            LocalNetworkInput(
                isWifiEnabled = true,
                hasWifiTransport = false,
                wifiIpv4 = null,
                hotspotIpv4 = null,
                isHotspotApActive = false,
                wifiFrequencyMhz = 0,
                wifiLinkSpeedMbps = 0,
                isLowRamDevice = false,
                hasValidatedInternet = false
            )
        )

        assertFalse(state.isReadyForTransfer)
        assertTrue(state.isWifiEnabled)
        assertEquals("Wi-Fi On · Connect to a network", state.linkStatus.label)
        assertNull(state.localIp)
    }

    @Test
    fun `tablet or non-standard interface with private ipv4 is ready even without frequency or transport flag`() {
        val state = NetworkStateEvaluator.evaluate(
            LocalNetworkInput(
                isWifiEnabled = false,
                hasWifiTransport = false,
                wifiIpv4 = "10.42.0.18",
                hotspotIpv4 = null,
                isHotspotApActive = false,
                wifiFrequencyMhz = 0,
                wifiLinkSpeedMbps = 0,
                isLowRamDevice = false,
                hasValidatedInternet = false
            )
        )

        assertTrue(state.isReadyForTransfer)
        assertEquals("Wi-Fi · Ready", state.linkStatus.label)
        assertEquals("10.42.0.18", state.localIp)
    }

    @Test
    fun `non-private or carrier nat ipv4 addresses are rejected by rfc1918 check`() {
        assertTrue(NetworkStateEvaluator.isPrivateRfc1918Ipv4("192.168.1.42"))
        assertTrue(NetworkStateEvaluator.isPrivateRfc1918Ipv4("10.0.0.5"))
        assertTrue(NetworkStateEvaluator.isPrivateRfc1918Ipv4("172.16.0.1"))
        assertTrue(NetworkStateEvaluator.isPrivateRfc1918Ipv4("172.31.255.254"))

        assertFalse(NetworkStateEvaluator.isPrivateRfc1918Ipv4("100.64.0.2"))
        assertFalse(NetworkStateEvaluator.isPrivateRfc1918Ipv4("169.254.12.5"))
        assertFalse(NetworkStateEvaluator.isPrivateRfc1918Ipv4("172.32.0.1"))
        assertFalse(NetworkStateEvaluator.isPrivateRfc1918Ipv4("8.8.8.8"))

        val state = NetworkStateEvaluator.evaluate(
            LocalNetworkInput(
                isWifiEnabled = false,
                hasWifiTransport = false,
                wifiIpv4 = "100.64.0.2",
                hotspotIpv4 = null,
                isHotspotApActive = false,
                wifiFrequencyMhz = 0,
                wifiLinkSpeedMbps = 0,
                isLowRamDevice = false,
                hasValidatedInternet = false
            )
        )

        assertFalse(state.isReadyForTransfer)
        assertEquals("Wi-Fi / Hotspot Off", state.linkStatus.label)
        assertNull(state.localIp)
    }

    @Test
    fun `wifi and hotspot both off reports offline and not ready`() {
        val state = NetworkStateEvaluator.evaluate(
            LocalNetworkInput(
                isWifiEnabled = false,
                hasWifiTransport = false,
                wifiIpv4 = null,
                hotspotIpv4 = null,
                isHotspotApActive = false,
                wifiFrequencyMhz = 0,
                wifiLinkSpeedMbps = 0,
                isLowRamDevice = false,
                hasValidatedInternet = false
            )
        )

        assertFalse(state.isReadyForTransfer)
        assertFalse(state.isWifiEnabled)
        assertEquals(LinkBand.OFFLINE, state.linkStatus.band)
        assertEquals("Wi-Fi / Hotspot Off", state.linkStatus.label)
    }
}
