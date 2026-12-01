package com.landropx.app.core.protocol

import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.StorageSpaceChecker
import com.landropx.app.core.storage.StorageSpaceProvider
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.storage.TargetFileHandle
import com.landropx.app.core.storage.TransferRole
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
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.Collections
import java.util.zip.CRC32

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

        var pairedReceiver: PairedSession? = null
        val acceptThread = Thread {
            pairedReceiver = senderCoord.acceptIncoming(
                listeners = listeners,
                expectedPin = pin,
                localRole = TransferRole.SENDER,
                localDeviceName = "SenderPhone",
                maxStreams = 1,
                chunkBytes = 32 * 1024,
            )
        }
        acceptThread.start()
        val senderSession = Unit.run {
            pairedReceiver // initialized by thread below
            receiverCoord.connectToPeer(
                hostIp = "127.0.0.1",
                controlPort = listeners.controlPort,
                pin = pin,
                localRole = TransferRole.RECEIVER,
                localDeviceName = "ReceiverPhone",
                maxStreams = 1,
            )
        }
        acceptThread.join(5_000)
        val hostSession = pairedReceiver!!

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
            session = senderSession,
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
            val fos = FileOutputStream(part)
            val ch = fos.channel
            return object : TargetFileHandle {
                override val displayName: String = finalFile.name
                override val uriString: String? = null
                override val directFilePath: String = finalFile.absolutePath
                override val resumeOffset: Long = 0L
                override var currentBytesWritten: Long = 0L
                    private set

                override fun updatePrefixCrc32(offset: Long, crc: CRC32) = Unit
                override fun writeFully(buffer: ByteBuffer) {
                    val c = buffer.remaining().toLong()
                    while (buffer.hasRemaining()) ch.write(buffer)
                    currentBytesWritten += c
                }

                override fun flushProgress() = Unit
                override fun finalizeSuccess() {
                    runCatching { ch.close() }
                    runCatching { fos.close() }
                    part.renameTo(finalFile)
                }

                override fun closePreservingPartial() {
                    runCatching { ch.close() }
                    runCatching { fos.close() }
                }

                override fun abortAndDelete() {
                    closePreservingPartial()
                    part.delete()
                }

                override fun close() = closePreservingPartial()
            }
        }

        override fun deletePartialForKey(fileName: String, category: PayloadCategory, expectedSizeBytes: Long) = Unit
    }
}
