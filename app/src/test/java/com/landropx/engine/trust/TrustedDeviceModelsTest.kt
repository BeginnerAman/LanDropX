package com.landropx.engine.trust

import com.landropx.engine.model.PeerDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustedDeviceModelsTest {

    @Test
    fun `trusted device list encodes and decodes losslessly`() {
        val records = listOf(
            TrustedDeviceRecord(
                deviceId = "dev-aaa111",
                name = "Pixel Work",
                authToken = "tok-secret-01",
                lastIp = "192.168.1.24",
                lastPort = 47822,
                lastSeenMs = 1700000000000L,
                p2pAddress = "02:1a:11:22:33:44"
            )
        )
        val json = TrustedDeviceCodec.encodeList(records)
        val decoded = TrustedDeviceCodec.decodeList(json)
        assertEquals(records, decoded)
    }

    @Test
    fun `auth proof verification succeeds for matching token and rejects tampering`() {
        val record = TrustedDeviceRecord("peer-1", "Pixel", "shared-secret-token")
        val proof = TrustedDeviceCodec.computeAuthProof("shared-secret-token", "receiver-xyz")
        assertTrue(TrustedDeviceCodec.verifyAuthProof(record, "receiver-xyz", proof))
        assertFalse(TrustedDeviceCodec.verifyAuthProof(record, "wrong-receiver", proof))
        assertFalse(TrustedDeviceCodec.verifyAuthProof(record, "receiver-xyz", "tampered"))
    }

    @Test
    fun `merge prioritizes online trusted devices ahead of offline trusted and untrusted peers`() {
        val trusted = listOf(
            TrustedDeviceRecord("t-offline", "Old Tablet", "tok1", "192.168.1.5", 47822, 200L),
            TrustedDeviceRecord("t-online", "Pixel Work", "tok2", "192.168.1.9", 47822, 100L)
        )
        val discovered = listOf(
            PeerDevice("u-nearby", "Guest Phone", isTrusted = false, isOnline = true, ipAddress = "192.168.1.18"),
            PeerDevice("t-online", "Pixel Work", isTrusted = false, isOnline = true, ipAddress = "192.168.1.22")
        )

        val merged = TrustedDeviceCodec.mergeWithDiscovered(trusted, discovered)
        assertEquals(3, merged.size)
        assertEquals("t-online", merged[0].deviceId)
        assertTrue(merged[0].isTrusted)
        assertTrue(merged[0].isOnline)
        assertEquals("192.168.1.22", merged[0].ipAddress)

        assertEquals("t-offline", merged[1].deviceId)
        assertTrue(merged[1].isTrusted)
        assertFalse(merged[1].isOnline)

        assertEquals("u-nearby", merged[2].deviceId)
        assertFalse(merged[2].isTrusted)
        assertTrue(merged[2].isOnline)
    }

    @Test
    fun `merge matches trusted device by wifi direct p2pAddress when discovered offline of router`() {
        val trusted = listOf(
            TrustedDeviceRecord("t-p2p", "Galaxy Phone", "tok3", null, 47822, 300L, p2pAddress = "02:aa:bb:cc:dd:ee")
        )
        val discovered = listOf(
            PeerDevice("p2p:02:aa:bb:cc:dd:ee", "Galaxy Phone", isTrusted = false, isOnline = true, p2pAddress = "02:aa:bb:cc:dd:ee")
        )
        val merged = TrustedDeviceCodec.mergeWithDiscovered(trusted, discovered)
        assertEquals(1, merged.size)
        assertEquals("t-p2p", merged[0].deviceId)
        assertTrue(merged[0].isTrusted)
        assertTrue(merged[0].isOnline)
        assertEquals("02:aa:bb:cc:dd:ee", merged[0].p2pAddress)
    }
}
