package com.landropx.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkResolverTest {

    private val resolver = LocalNetworkResolver()

    @Test
    fun `isRfc1918PrivateIpv4 accepts private ranges and rejects public or link-local`() {
        assertTrue(resolver.isRfc1918PrivateIpv4(ipv4Bytes(10, 0, 0, 1)))
        assertTrue(resolver.isRfc1918PrivateIpv4(ipv4Bytes(10, 255, 255, 254)))
        assertTrue(resolver.isRfc1918PrivateIpv4(ipv4Bytes(172, 16, 0, 1)))
        assertTrue(resolver.isRfc1918PrivateIpv4(ipv4Bytes(172, 31, 255, 254)))
        assertTrue(resolver.isRfc1918PrivateIpv4(ipv4Bytes(192, 168, 1, 42)))

        assertFalse(resolver.isRfc1918PrivateIpv4(ipv4Bytes(172, 15, 255, 254)))
        assertFalse(resolver.isRfc1918PrivateIpv4(ipv4Bytes(172, 32, 0, 1)))
        assertFalse(resolver.isRfc1918PrivateIpv4(ipv4Bytes(192, 169, 1, 1)))
        assertFalse(resolver.isRfc1918PrivateIpv4(ipv4Bytes(169, 254, 10, 2)))
        assertFalse(resolver.isRfc1918PrivateIpv4(ipv4Bytes(8, 8, 8, 8)))
        assertFalse(resolver.isRfc1918PrivateIpv4(byteArrayOf(10, 0, 0)))
    }

    @Test
    fun `tablet and unfamiliar OEM interfaces are accepted while cellular and tunnels are excluded`() {
        val interfaces = listOf(
            iface("rmnet_data0", 10, 88, 12, 4),
            iface("tun0", 10, 8, 0, 2),
            iface("arc_oem0", 192, 168, 50, 17),
        )

        val state = resolver.resolve(interfaces, WifiRadioState.ON)
        assertEquals(
            LocalNetworkState.Ready(
                ipv4 = "192.168.50.17",
                interfaceName = "arc_oem0",
            ),
            state,
        )
    }

    @Test
    fun `prefers wlan or ap interface over eth or p2p when multiple valid IPs exist`() {
        val interfaces = listOf(
            iface("eth0", 10, 0, 2, 15),
            iface("p2p-wlan0-0", 192, 168, 49, 1),
            iface("swlan0", 192, 168, 43, 1),
        )

        val state = resolver.resolve(
            interfaces = interfaces,
            radioState = WifiRadioState.ON,
            linkMetrics = WifiLinkMetrics(frequencyMhz = 5180, linkSpeedMbps = 866),
        )
        assertEquals(
            LocalNetworkState.Ready(
                ipv4 = "192.168.43.1",
                interfaceName = "swlan0",
                frequencyMhz = 5180,
                linkSpeedMbps = 866,
            ),
            state,
        )
    }

    @Test
    fun `emits WifiOnNoNetwork when radio is ON or ENABLING without local IP`() {
        val cellularOnly = listOf(iface("rmnet_data1", 10, 110, 20, 3))
        assertTrue(resolver.resolve(cellularOnly, WifiRadioState.ON) is LocalNetworkState.WifiOnNoNetwork)
        assertTrue(resolver.resolve(emptyList(), WifiRadioState.ENABLING) is LocalNetworkState.WifiOnNoNetwork)
    }

    @Test
    fun `emits Off when radio is OFF and no local LAN IP exists`() {
        val downWlan = listOf(
            NetworkInterfaceSnapshot(
                name = "wlan0",
                isUp = false,
                isLoopback = false,
                addresses = listOf(addr("192.168.1.25", 192, 168, 1, 25)),
            ),
        )
        assertEquals(LocalNetworkState.Off, resolver.resolve(downWlan, WifiRadioState.OFF))
        assertEquals(LocalNetworkState.Off, resolver.resolve(emptyList(), WifiRadioState.UNKNOWN))
    }

    @Test
    fun `hotspot interface transitions to Ready even if STA radio reports OFF`() {
        val hotspotInterfaces = listOf(iface("ap0", 192, 168, 43, 1))
        val state = resolver.resolve(hotspotInterfaces, WifiRadioState.OFF)
        assertEquals(
            LocalNetworkState.Ready(ipv4 = "192.168.43.1", interfaceName = "ap0"),
            state,
        )
    }

    private fun iface(name: String, b0: Int, b1: Int, b2: Int, b3: Int): NetworkInterfaceSnapshot {
        val ip = "$b0.$b1.$b2.$b3"
        return NetworkInterfaceSnapshot(
            name = name,
            isUp = true,
            isLoopback = false,
            addresses = listOf(addr(ip, b0, b1, b2, b3)),
        )
    }

    private fun addr(ip: String, b0: Int, b1: Int, b2: Int, b3: Int) = InterfaceAddressSnapshot(
        hostAddress = ip,
        addressBytes = ipv4Bytes(b0, b1, b2, b3),
    )

    private fun ipv4Bytes(b0: Int, b1: Int, b2: Int, b3: Int) =
        byteArrayOf(b0.toByte(), b1.toByte(), b2.toByte(), b3.toByte())
}
