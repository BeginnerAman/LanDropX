package com.landropx.app.core.protocol

import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.storage.FileTargetHandle
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.StorageSpaceChecker
import com.landropx.app.core.storage.StorageSpaceProvider
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.storage.TargetFileHandle
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.AdaptiveChunkSizer
import com.landropx.app.core.transfer.SocketRegistry
import com.landropx.app.core.transfer.TransferEngine
import com.landropx.app.core.transfer.TransferSessionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.channels.FileChannel
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class WireProtocolTextSyncTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `WireProtocol encodes and decodes TextSync 0x50 frame within 16 KB`() {
        val baos = ByteArrayOutputStream()
        val frame = ControlFrame.TextSync(text = "OTP: 948201", senderName = "Pixel 9")
        WireProtocol.writeControlFrame(baos, frame)

        val decoded = WireProtocol.readControlFrame(ByteArrayInputStream(baos.toByteArray()))
        assertEquals(frame, decoded)
    }

    @Test
    fun `TransferEngine delivers TextSync over active TCP transfer session without regressing file transfer`() = runBlocking {
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = Dispatchers.IO
            override val default: CoroutineDispatcher = Dispatchers.Default
            override val main: CoroutineDispatcher = Dispatchers.Unconfined
        }
        val destDir = tempFolder.newFolder("tcp_text_dest")
        val fileBytes = ByteArray(180_000) { (it * 19).toByte() }
        val receivedTexts = Collections.synchronizedList(mutableListOf<Pair<String, String>>())

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val senderCoord = HandshakeCoordinator(senderRegistry)
        val receiverCoord = HandshakeCoordinator(receiverRegistry)
        val listeners = senderCoord.bindListeners("127.0.0.1", preferredControlPort = 0)
        val pin = "889900"

        val executor = Executors.newSingleThreadExecutor()
        val (hostSession, guestSession) = try {
            val senderFuture = executor.submit<PairedSession> {
                senderCoord.awaitHostPairing(
                    listeners = listeners,
                    expectedPin = pin,
                    hostTransferRole = TransferRole.SENDER,
                    localDeviceName = "SenderPhone",
                    chunkBytes = AdaptiveChunkSizer.CHUNK_64_KB,
                    maxStreams = 1,
                )
            }
            val receiverSession = receiverCoord.connectAsClient(
                target = QrPairingPayload("127.0.0.1", listeners.controlPort, pin, TransferRole.SENDER),
                localTransferRole = TransferRole.RECEIVER,
                localDeviceName = "ReceiverPhone",
                maxStreams = 1,
            )
            senderFuture.get(5, TimeUnit.SECONDS) to receiverSession
        } finally {
            executor.shutdownNow()
        }

        val storageChecker = StorageSpaceChecker(object : StorageSpaceProvider {
            override fun queryAvailableBytes(): Long = 10L * 1024L * 1024L * 1024L
        })
        val hostEngine = TransferEngine(dispatchers, senderRegistry, storageChecker)
        val guestEngine = TransferEngine(
            dispatchers = dispatchers,
            socketRegistry = receiverRegistry,
            storageSpaceChecker = storageChecker,
            onRemoteTextReceived = { txt, who -> receivedTexts.add(txt to who) },
        )

        guestEngine.startReceiveSession(
            session = guestSession,
            targetFactory = simpleTargetFactory(destDir),
        )
        hostEngine.startSendSession(
            session = hostSession,
            items = listOf(
                OutgoingPayloadItem(
                    id = "1",
                    name = "payload.bin",
                    sizeBytes = fileBytes.size.toLong(),
                    mimeType = "application/octet-stream",
                    category = PayloadCategory.OTHER,
                    sourceUriString = "mem://1",
                ),
            ),
            sourceOpener = {
                object : SourceFileHandle {
                    override val sizeBytes: Long = fileBytes.size.toLong()
                    override fun openChannel(): FileChannel? = null
                    override fun openFallbackStream(): InputStream = ByteArrayInputStream(fileBytes)
                    override fun close() = Unit
                }
            },
        )

        withTimeout(5_000) {
            hostEngine.state.first { it is TransferSessionState.Transferring }
        }
        assertTrue(hostEngine.sendTextOverActiveSession("Code is 654321", "SenderPhone"))

        val done = withTimeout(10_000) {
            guestEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        }
        assertTrue(done is TransferSessionState.Completed)
        assertArrayEquals(fileBytes, File(destDir, "payload.bin").readBytes())
        assertTrue(receivedTexts.any { it.first == "Code is 654321" && it.second == "SenderPhone" })
    }

    private fun simpleTargetFactory(destDir: File): TargetFileFactory = object : TargetFileFactory {
        override fun queryTrustedResumeOffset(fileName: String, category: PayloadCategory, expectedSizeBytes: Long): Long = 0L

        override fun createOrResumeTarget(
            fileId: Int,
            fileName: String,
            mimeType: String,
            category: PayloadCategory,
            expectedSizeBytes: Long,
            resumeOffset: Long,
        ): TargetFileHandle {
            val part = File(destDir, ".$fileName.$fileId.part")
            val finalFile = File(destDir, fileName)
            return FileTargetHandle(fileName, part, finalFile)
        }

        override fun deletePartialForKey(fileName: String, category: PayloadCategory, expectedSizeBytes: Long) = Unit
    }
}
