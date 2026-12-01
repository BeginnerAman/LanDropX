package com.landropx.app.core.smarttext

import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.protocol.QrPairingCodec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTextPeerSessionTest {

    private val dispatchers = object : DispatcherProvider {
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `two phones connect over Smart Text QR and send notes bidirectionally without file transfer`() = runBlocking {
        val hostSync = SmartTextSyncManager()
        val guestSync = SmartTextSyncManager()

        val hostPeer = SmartTextPeerSession(
            dispatchers = dispatchers,
            localDeviceName = "PhoneA",
            syncManager = hostSync,
            preferredPort = 0,
        )
        val guestPeer = SmartTextPeerSession(
            dispatchers = dispatchers,
            localDeviceName = "PhoneB",
            syncManager = guestSync,
            preferredPort = 0,
        )

        try {
            hostPeer.startHost("127.0.0.1")
            val waiting = withTimeout(5_000) {
                hostPeer.state.first { it is SmartTextPeerState.WaitingForPeer }
                    as SmartTextPeerState.WaitingForPeer
            }

            val scannedPayload = QrPairingCodec.decode(waiting.qrContent)!!
            guestPeer.connectToPeer(scannedPayload)

            val hostConnected = withTimeout(5_000) {
                hostPeer.state.first { it is SmartTextPeerState.Connected }
            } as SmartTextPeerState.Connected
            val guestConnected = withTimeout(5_000) {
                guestPeer.state.first { it is SmartTextPeerState.Connected }
            } as SmartTextPeerState.Connected

            assertEquals("PhoneB", hostConnected.peerName)
            assertEquals("PhoneA", guestConnected.peerName)

            // Phone A -> Phone B
            assertTrue(hostPeer.sendText("Your OTP is 884422"))
            val receivedOnGuest = withTimeout(5_000) {
                guestSync.entries.first { it.isNotEmpty() }
            }
            assertEquals("Your OTP is 884422", receivedOnGuest.first().text)
            assertTrue(receivedOnGuest.first().entities.contains(SmartTextEntity.Otp("884422")))

            // Phone B -> Phone A (bidirectional on the exact same session!)
            assertTrue(guestPeer.sendText("Download https://example.org/file.apk"))
            val receivedOnHost = withTimeout(5_000) {
                hostSync.entries.first { it.isNotEmpty() }
            }
            assertEquals("Download https://example.org/file.apk", receivedOnHost.first().text)
            assertTrue(
                receivedOnHost.first().entities.contains(
                    SmartTextEntity.WebUrl("https://example.org/file.apk"),
                ),
            )
        } finally {
            guestPeer.disconnect()
            hostPeer.disconnect()
        }
    }
}
