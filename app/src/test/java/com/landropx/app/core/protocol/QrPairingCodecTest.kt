package com.landropx.app.core.protocol

import com.landropx.app.core.storage.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPairingCodecTest {

    @Test
    fun `encode and decode preserves IP, port, PIN, and default SENDER hostRole`() {
        val original = QrPairingPayload(
            ipv4 = "192.168.1.45",
            port = 49200,
            pin = "482910",
            hostRole = TransferRole.SENDER,
        )
        val uri = QrPairingCodec.encode(original)
        val decoded = QrPairingCodec.decode(uri)

        assertEquals(original, decoded)
        assertEquals(TransferRole.RECEIVER, decoded?.expectedConnectorRole())
    }

    @Test
    fun `broken-camera swap sets hostRole to RECEIVER while expecting connector SENDER`() {
        val original = QrPairingPayload(
            ipv4 = "10.0.0.14",
            port = 51123,
            pin = "903122",
            hostRole = TransferRole.RECEIVER,
        )
        val decoded = QrPairingCodec.decode(QrPairingCodec.encode(original))

        assertNotNull(decoded)
        assertEquals(TransferRole.RECEIVER, decoded?.hostRole)
        assertEquals(TransferRole.SENDER, decoded?.expectedConnectorRole())
    }

    @Test
    fun `decode rejects malformed URIs, invalid IPv4, or invalid port`() {
        assertNull(QrPairingCodec.decode("https://example.com?ip=192.168.1.1"))
        assertNull(QrPairingCodec.decode("ldx://v2?ip=999.1.1.1&port=49200&pin=123456&hostRole=S"))
        assertNull(QrPairingCodec.decode("ldx://v2?ip=192.168.1.1&port=70000&pin=123456&hostRole=S"))
        assertNull(QrPairingCodec.decode("ldx://v2?ip=192.168.1.1&port=49200&pin=12&hostRole=S"))
        assertNull(QrPairingCodec.decode("ldx://v2?ip=192.168.1.1&port=49200&pin=123456&hostRole=X"))
    }

    @Test
    fun `parseManualInput resolves optional port and opposite hostRole`() {
        val withoutPort = QrPairingCodec.parseManualInput(
            ipAndOptionalPort = "192.168.43.1",
            pin = "123456",
            localTransferRole = TransferRole.RECEIVER,
        )
        assertEquals(
            QrPairingPayload("192.168.43.1", QrPairingCodec.DEFAULT_CONTROL_PORT, "123456", TransferRole.SENDER),
            withoutPort,
        )

        val withPort = QrPairingCodec.parseManualInput(
            ipAndOptionalPort = "172.16.0.9:50500",
            pin = "654321",
            localTransferRole = TransferRole.SENDER,
        )
        assertEquals(
            QrPairingPayload("172.16.0.9", 50500, "654321", TransferRole.RECEIVER),
            withPort,
        )
        assertTrue(QrPairingCodec.generatePin().length == 6)
    }
}
