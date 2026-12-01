package com.landropx.app.core.transfer

import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.protocol.HandshakeCoordinator
import com.landropx.app.core.protocol.PairedSession
import com.landropx.app.core.protocol.QrPairingPayload
import com.landropx.app.core.storage.FileTargetHandle
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.StorageSpaceChecker
import com.landropx.app.core.storage.StorageSpaceProvider
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.storage.TargetFileHandle
import com.landropx.app.core.storage.TransferRole
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TransferEngineLoopbackTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatchers = object : DispatcherProvider {
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.IO
    }

    private val ampleStorageChecker = StorageSpaceChecker(object : StorageSpaceProvider {
        override fun queryAvailableBytes(): Long = 50L * 1024L * 1024L * 1024L
    })

    @Test
    fun `loopback zero-copy transfer delivers exact bytes and completes`() = runBlocking {
        val payloadBytes = ByteArray(1_500_000) { (it * 31).toByte() }
        val srcFile = tempFolder.newFile("sample.apk").apply { writeBytes(payloadBytes) }
        val destDir = tempFolder.newFolder("dest_zero_copy")

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

        val item = OutgoingPayloadItem(
            id = "1",
            name = "sample.apk",
            sizeBytes = payloadBytes.size.toLong(),
            mimeType = "application/vnd.android.package-archive",
            category = PayloadCategory.APK,
            sourceUriString = srcFile.toURI().toString(),
            directFilePath = srcFile.absolutePath,
        )

        receiverEngine.startReceiveSession(
            session = receiverSession,
            targetFactory = testTargetFactory(destDir),
        )
        senderEngine.startSendSession(
            session = senderSession,
            items = listOf(item),
            sourceOpener = { directFileOpener(srcFile) },
        )

        val senderDone = withTimeout(10_000) {
            senderEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        }
        val receiverDone = withTimeout(10_000) {
            receiverEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        }

        assertTrue(senderDone is TransferSessionState.Completed)
        assertTrue(receiverDone is TransferSessionState.Completed)

        val receivedFile = File(destDir, "sample.apk")
        assertTrue(receivedFile.exists())
        assertArrayEquals(payloadBytes, receivedFile.readBytes())
    }

    @Test
    fun `loopback automatic fallback transfers virtual stream when FileChannel is unavailable`() = runBlocking {
        val payloadBytes = ByteArray(700_000) { (it xor 0x5A).toByte() }
        val destDir = tempFolder.newFolder("dest_fallback")

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

        val item = OutgoingPayloadItem(
            id = "2",
            name = "virtual_doc.pdf",
            sizeBytes = payloadBytes.size.toLong(),
            mimeType = "application/pdf",
            category = PayloadCategory.DOCUMENT,
            sourceUriString = "content://virtual/doc",
        )

        receiverEngine.startReceiveSession(
            session = receiverSession,
            targetFactory = testTargetFactory(destDir),
        )
        senderEngine.startSendSession(
            session = senderSession,
            items = listOf(item),
            sourceOpener = {
                object : SourceFileHandle {
                    override val sizeBytes: Long = payloadBytes.size.toLong()
                    override fun openChannel(): FileChannel? = null
                    override fun openFallbackStream(): InputStream = ByteArrayInputStream(payloadBytes)
                    override fun close() = Unit
                }
            },
        )

        val receiverDone = withTimeout(10_000) {
            receiverEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        }
        assertTrue(receiverDone is TransferSessionState.Completed)
        assertArrayEquals(payloadBytes, File(destDir, "virtual_doc.pdf").readBytes())
    }

    @Test
    fun `instant cancel closes blocking sockets and cleans incomplete part file`() = runBlocking {
        val totalSize = 50L * 1024L * 1024L
        val destDir = tempFolder.newFolder("dest_cancel")

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

        val item = OutgoingPayloadItem(
            id = "3",
            name = "large_video.mp4",
            sizeBytes = totalSize,
            mimeType = "video/mp4",
            category = PayloadCategory.VIDEO,
            sourceUriString = "content://slow/video",
        )

        receiverEngine.startReceiveSession(
            session = receiverSession,
            targetFactory = testTargetFactory(destDir),
        )
        senderEngine.startSendSession(
            session = senderSession,
            items = listOf(item),
            sourceOpener = {
                object : SourceFileHandle {
                    override val sizeBytes: Long = totalSize
                    override fun openChannel(): FileChannel? = null
                    override fun openFallbackStream(): InputStream = object : InputStream() {
                        private var emitted = 0L
                        override fun read(): Int = 1
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (emitted >= totalSize) return -1
                            if (emitted > 128_000L) {
                                Thread.sleep(20)
                            }
                            val chunk = minOf(len.toLong(), totalSize - emitted, 16_384L).toInt()
                            emitted += chunk
                            return chunk
                        }
                    }

                    override fun close() = Unit
                }
            },
        )

        withTimeout(5_000) {
            receiverEngine.state.first {
                it is TransferSessionState.Transferring && it.totalBytesTransferred > 0L
            }
        }

        val cancelStartNs = System.nanoTime()
        receiverEngine.cancelTransfer("User tapped Cancel")

        val receiverState = withTimeout(2_000) {
            receiverEngine.state.first { it is TransferSessionState.Cancelled }
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - cancelStartNs)

        assertTrue(receiverState is TransferSessionState.Cancelled)
        assertTrue("Expected instant cancel under 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
        assertTrue(receiverRegistry.isCancelled)

        val leftoverFiles = destDir.listFiles().orEmpty()
        assertFalse(leftoverFiles.any { it.name.endsWith(".part") || it.name == "large_video.mp4" })

        senderEngine.cancelTransfer("Cleanup")
    }

    private fun createPairedLoopbackSessions(
        senderRegistry: SocketRegistry,
        receiverRegistry: SocketRegistry,
    ): Pair<PairedSession, PairedSession> {
        val senderCoord = HandshakeCoordinator(senderRegistry)
        val receiverCoord = HandshakeCoordinator(receiverRegistry)
        val listeners = senderCoord.bindListeners("127.0.0.1", preferredControlPort = 0)
        val pin = "556677"

        val executor = Executors.newSingleThreadExecutor()
        try {
            val senderFuture = executor.submit<PairedSession> {
                senderCoord.awaitHostPairing(
                    listeners = listeners,
                    expectedPin = pin,
                    hostTransferRole = TransferRole.SENDER,
                    localDeviceName = "Sender",
                    chunkBytes = AdaptiveChunkSizer.CHUNK_64_KB,
                    maxStreams = 1,
                )
            }
            val receiverSession = receiverCoord.connectAsClient(
                target = QrPairingPayload("127.0.0.1", listeners.controlPort, pin, TransferRole.SENDER),
                localTransferRole = TransferRole.RECEIVER,
                localDeviceName = "Receiver",
                maxStreams = 1,
            )
            val senderSession = senderFuture.get(5, TimeUnit.SECONDS)
            return senderSession to receiverSession
        } finally {
            executor.shutdownNow()
        }
    }

    private fun directFileOpener(file: File): SourceFileHandle = object : SourceFileHandle {
        private var fis: FileInputStream? = null
        override val sizeBytes: Long = file.length()
        override fun openChannel(): FileChannel = FileInputStream(file).also { fis = it }.channel
        override fun openFallbackStream(): InputStream = FileInputStream(file).also { fis = it }
        override fun close() {
            runCatching { fis?.close() }
        }
    }

    private fun testTargetFactory(destDir: File): TargetFileFactory = object : TargetFileFactory {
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
