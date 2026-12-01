package com.landropx.app.core.protocol

import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.SocketRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HandshakeCoordinatorTest {

    @Test
    fun `broken-camera role swap keeps RECEIVER on listener host and SENDER on scanning client`() {
        val hostRegistry = SocketRegistry()
        val clientRegistry = SocketRegistry()
        val hostCoord = HandshakeCoordinator(hostRegistry)
        val clientCoord = HandshakeCoordinator(clientRegistry)

        val listeners = hostCoord.bindListeners("127.0.0.1", preferredControlPort = 0)
        val pin = "741852"
        val qrPayload = QrPairingPayload(
            ipv4 = "127.0.0.1",
            port = listeners.controlPort,
            pin = pin,
            hostRole = TransferRole.RECEIVER,
        )

        val executor = Executors.newSingleThreadExecutor()
        try {
            val hostFuture = executor.submit<PairedSession> {
                hostCoord.awaitHostPairing(
                    listeners = listeners,
                    expectedPin = pin,
                    hostTransferRole = TransferRole.RECEIVER,
                    localDeviceName = "Tablet Receiver",
                    chunkBytes = 131_072,
                )
            }

            val clientSession = clientCoord.connectAsClient(
                target = qrPayload,
                localTransferRole = TransferRole.SENDER,
                localDeviceName = "Phone Sender",
            )
            val hostSession = hostFuture.get(5, TimeUnit.SECONDS)

            assertEquals(TransferRole.RECEIVER, hostSession.localTransferRole)
            assertEquals(ConnectionTopology.HOST_LISTENER, hostSession.topology)
            assertEquals(TransferRole.SENDER, clientSession.localTransferRole)
            assertEquals(ConnectionTopology.CLIENT_CONNECTOR, clientSession.topology)
            assertTrue(hostSession.primaryDataChannel.isConnected)
            assertTrue(clientSession.primaryDataChannel.isConnected)
        } finally {
            hostRegistry.closeAllImmediately(false)
            clientRegistry.closeAllImmediately(false)
            executor.shutdownNow()
        }
    }

    @Test
    fun `wrong PIN rejects handshake cleanly`() {
        val hostRegistry = SocketRegistry()
        val clientRegistry = SocketRegistry()
        val hostCoord = HandshakeCoordinator(hostRegistry)
        val clientCoord = HandshakeCoordinator(clientRegistry)

        val listeners = hostCoord.bindListeners("127.0.0.1", preferredControlPort = 0)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val hostFuture = executor.submit<Throwable?> {
                try {
                    hostCoord.awaitHostPairing(
                        listeners = listeners,
                        expectedPin = "111111",
                        hostTransferRole = TransferRole.SENDER,
                        localDeviceName = "Sender",
                        chunkBytes = 65_536,
                    )
                    null
                } catch (t: Throwable) {
                    t
                }
            }

            var clientFailure: Throwable? = null
            try {
                clientCoord.connectAsClient(
                    target = QrPairingPayload("127.0.0.1", listeners.controlPort, "999999", TransferRole.SENDER),
                    localTransferRole = TransferRole.RECEIVER,
                    localDeviceName = "Receiver",
                )
            } catch (t: Throwable) {
                clientFailure = t
            }

            val hostFailure = hostFuture.get(5, TimeUnit.SECONDS)
            assertTrue(clientFailure is HandshakeException)
            assertTrue(hostFailure is HandshakeException)
        } finally {
            hostRegistry.closeAllImmediately(false)
            clientRegistry.closeAllImmediately(false)
            executor.shutdownNow()
        }
    }
}
