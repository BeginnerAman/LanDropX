package com.landropx.app.core.transfer

import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.protocol.HandshakeCoordinator
import com.landropx.app.core.protocol.PairedSession
import com.landropx.app.core.protocol.QrPairingPayload
import com.landropx.app.core.storage.FileTargetHandle
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.ResumeEntry
import com.landropx.app.core.storage.ResumeJournal
import com.landropx.app.core.storage.ResumeKey
import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.StorageSpaceChecker
import com.landropx.app.core.storage.StorageSpaceProvider
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.storage.TargetFileHandle
import com.landropx.app.core.storage.TransferRole
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

class TransferEnginePhase3Test {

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
    fun `byte-level resume transfers only remaining bytes and verifies full CRC32`() = runBlocking {
        val fullBytes = ByteArray(1_000_000) { ((it * 17) + 3).toByte() }
        val resumeOffset = 350_000L
        val srcFile = tempFolder.newFile("resume_test.bin").apply { writeBytes(fullBytes) }
        val destDir = tempFolder.newFolder("dest_resume")
        val journalFile = tempFolder.newFile("resume_journal.bin").apply { delete() }
        val journal = ResumeJournal(journalFile)

        val partFile = File(destDir, ".resume_test.bin.1.part").apply {
            writeBytes(fullBytes.copyOfRange(0, resumeOffset.toInt()))
        }
        val key = ResumeKey("resume_test.bin", fullBytes.size.toLong(), PayloadCategory.OTHER)
        journal.upsert(
            ResumeEntry(
                key = key,
                isMediaStoreUri = false,
                targetLocation = partFile.absolutePath,
                receivedBytes = resumeOffset,
            ),
        )

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry, streams = 1)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

        val item = OutgoingPayloadItem(
            id = "1",
            name = "resume_test.bin",
            sizeBytes = fullBytes.size.toLong(),
            mimeType = "application/octet-stream",
            category = PayloadCategory.OTHER,
            sourceUriString = srcFile.toURI().toString(),
            directFilePath = srcFile.absolutePath,
        )

        receiverEngine.startReceiveSession(receiverSession, journalTargetFactory(destDir, journal))
        senderEngine.startSendSession(senderSession, listOf(item)) { directFileOpener(srcFile) }

        val receiverDone = withTimeout(10_000) {
            receiverEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        } as TransferSessionState.Completed

        assertEquals(1, receiverDone.completedFiles)
        assertEquals(0, receiverDone.corruptFiles)
        assertEquals(fullBytes.size.toLong(), receiverDone.totalBytes)
        val outFile = File(destDir, "resume_test.bin")
        assertTrue(outFile.exists())
        assertArrayEquals(fullBytes, outFile.readBytes())
        assertFalse(partFile.exists())
        assertNull(journal.getEntry(key))
    }

    @Test
    fun `corrupt partial prefix triggers CRC32 mismatch and removes invalid file`() = runBlocking {
        val fullBytes = ByteArray(400_000) { (it % 251).toByte() }
        val resumeOffset = 150_000L
        val srcFile = tempFolder.newFile("corrupt_test.apk").apply { writeBytes(fullBytes) }
        val destDir = tempFolder.newFolder("dest_corrupt")
        val journalFile = tempFolder.newFile("corrupt_journal.bin").apply { delete() }
        val journal = ResumeJournal(journalFile)

        // Corrupt byte 10 inside existing .part prefix so full CRC32 will mismatch sender's CRC32.
        val corruptedPrefix = fullBytes.copyOfRange(0, resumeOffset.toInt())
        corruptedPrefix[10] = (corruptedPrefix[10].toInt() xor 0xFF).toByte()
        val partFile = File(destDir, ".corrupt_test.apk.1.part").apply { writeBytes(corruptedPrefix) }
        val key = ResumeKey("corrupt_test.apk", fullBytes.size.toLong(), PayloadCategory.APK)
        journal.upsert(ResumeEntry(key, false, partFile.absolutePath, resumeOffset))

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry, streams = 1)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

        val item = OutgoingPayloadItem(
            id = "1",
            name = "corrupt_test.apk",
            sizeBytes = fullBytes.size.toLong(),
            mimeType = "application/vnd.android.package-archive",
            category = PayloadCategory.APK,
            sourceUriString = srcFile.toURI().toString(),
            directFilePath = srcFile.absolutePath,
        )

        receiverEngine.startReceiveSession(receiverSession, journalTargetFactory(destDir, journal))
        senderEngine.startSendSession(senderSession, listOf(item)) { directFileOpener(srcFile) }

        val receiverDone = withTimeout(10_000) {
            receiverEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        } as TransferSessionState.Completed

        assertEquals(0, receiverDone.completedFiles)
        assertEquals(1, receiverDone.corruptFiles)
        assertFalse(File(destDir, "corrupt_test.apk").exists())
        assertFalse(partFile.exists())
        assertNull(journal.getEntry(key))
    }

    @Test
    fun `pre-transfer storage check rejects batch upfront when space is insufficient`() = runBlocking {
        val lowSpaceChecker = StorageSpaceChecker(object : StorageSpaceProvider {
            override fun queryAvailableBytes(): Long = 500_000L
        })
        val srcFile = tempFolder.newFile("big.zip").apply { writeBytes(ByteArray(1_000_000)) }
        val destDir = tempFolder.newFolder("dest_low_space")

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry, streams = 1)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, lowSpaceChecker)

        val item = OutgoingPayloadItem(
            id = "1",
            name = "big.zip",
            sizeBytes = 1_000_000L,
            mimeType = "application/zip",
            category = PayloadCategory.ARCHIVE,
            sourceUriString = srcFile.toURI().toString(),
            directFilePath = srcFile.absolutePath,
        )

        receiverEngine.startReceiveSession(receiverSession, simpleTargetFactory(destDir))
        senderEngine.startSendSession(senderSession, listOf(item)) { directFileOpener(srcFile) }

        val senderState = withTimeout(5_000) {
            senderEngine.state.first { it is TransferSessionState.InsufficientStorage || it is TransferSessionState.Failed }
        }
        val receiverState = withTimeout(5_000) {
            receiverEngine.state.first { it is TransferSessionState.InsufficientStorage || it is TransferSessionState.Failed }
        }

        assertTrue(senderState is TransferSessionState.InsufficientStorage)
        assertTrue(receiverState is TransferSessionState.InsufficientStorage)
        assertFalse(File(destDir, "big.zip").exists())
    }

    @Test
    fun `multi-stream pipelining transfers 12 files across 3 persistent TCP sockets`() = runBlocking {
        val destDir = tempFolder.newFolder("dest_pipeline")
        val itemsWithBytes = (1..12).map { idx ->
            val data = ByteArray(45_000 + idx * 7_000) { ((it + idx) % 256).toByte() }
            val file = tempFolder.newFile("photo_$idx.jpg").apply { writeBytes(data) }
            val item = OutgoingPayloadItem(
                id = "$idx",
                name = "photo_$idx.jpg",
                sizeBytes = data.size.toLong(),
                mimeType = "image/jpeg",
                category = PayloadCategory.IMAGE,
                sourceUriString = file.toURI().toString(),
                directFilePath = file.absolutePath,
            )
            Triple(item, file, data)
        }

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry, streams = 3)
        assertEquals(3, senderSession.dataChannels.size)
        assertEquals(3, receiverSession.dataChannels.size)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

        val fileMap = itemsWithBytes.associate { (item, file, _) -> item.id to file }
        receiverEngine.startReceiveSession(receiverSession, simpleTargetFactory(destDir))
        senderEngine.startSendSession(
            senderSession,
            itemsWithBytes.map { it.first },
        ) { item -> directFileOpener(fileMap.getValue(item.id)) }

        val receiverDone = withTimeout(15_000) {
            receiverEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        } as TransferSessionState.Completed

        assertEquals(12, receiverDone.completedFiles)
        assertEquals(0, receiverDone.corruptFiles)
        for ((item, _, expectedBytes) in itemsWithBytes) {
            val outFile = File(destDir, item.name)
            assertTrue(outFile.exists())
            assertArrayEquals(expectedBytes, outFile.readBytes())
        }
    }

    @Test
    fun `live queue add, skip, and pause-resume execute without dropping session`() = runBlocking {
        val destDir = tempFolder.newFolder("dest_queue")
        val bytes1 = ByteArray(300_000) { 1 }
        val bytes2 = ByteArray(250_000) { 2 }
        val bytes3 = ByteArray(200_000) { 3 }
        val bytes4 = ByteArray(180_000) { 4 }

        val item1 = OutgoingPayloadItem("1", "one.bin", bytes1.size.toLong(), "application/octet-stream", PayloadCategory.OTHER, "mem://1")
        val item2 = OutgoingPayloadItem("2", "skip_me.bin", bytes2.size.toLong(), "application/octet-stream", PayloadCategory.OTHER, "mem://2")
        val item3 = OutgoingPayloadItem("3", "three.bin", bytes3.size.toLong(), "application/octet-stream", PayloadCategory.OTHER, "mem://3")
        val item4 = OutgoingPayloadItem("4", "added_live.bin", bytes4.size.toLong(), "application/octet-stream", PayloadCategory.OTHER, "mem://4")

        val dataMap = mapOf(
            "1" to bytes1,
            "2" to bytes2,
            "3" to bytes3,
            "4" to bytes4,
        )

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry, streams = 1)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

        receiverEngine.startReceiveSession(receiverSession, simpleTargetFactory(destDir))
        senderEngine.startSendSession(senderSession, listOf(item1, item2, item3)) { item ->
            val payload = dataMap.getValue(item.id)
            object : SourceFileHandle {
                override val sizeBytes: Long = payload.size.toLong()
                override fun openChannel(): FileChannel? = null
                override fun openFallbackStream(): InputStream = object : InputStream() {
                    private var offset = 0
                    override fun read(): Int = if (offset >= payload.size) -1 else payload[offset++].toInt() and 0xFF
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (offset >= payload.size) return -1
                        if (item.id == "1" && offset > 32_000) {
                            Thread.sleep(10)
                        }
                        val count = minOf(len, payload.size - offset, 16_384)
                        System.arraycopy(payload, offset, b, off, count)
                        offset += count
                        return count
                    }
                }

                override fun close() = Unit
            }
        }

        // Wait for File 1 to start transferring, then pause, skip File 2, add File 4, and resume!
        withTimeout(5_000) {
            senderEngine.state.first { it is TransferSessionState.Transferring && it.totalBytesTransferred > 0L }
        }
        senderEngine.togglePauseResume()
        withTimeout(2_000) {
            senderEngine.state.first { it is TransferSessionState.Transferring && it.isPaused }
        }
        senderEngine.skipQueuedFile(2)
        val added = senderEngine.addFilesToActiveQueue(listOf(item4))
        assertTrue(added)

        senderEngine.togglePauseResume()

        val receiverDone = withTimeout(15_000) {
            receiverEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        } as TransferSessionState.Completed

        assertEquals(3, receiverDone.completedFiles)
        assertEquals(1, receiverDone.skippedFiles)
        assertArrayEquals(bytes1, File(destDir, "one.bin").readBytes())
        assertFalse(File(destDir, "skip_me.bin").exists())
        assertArrayEquals(bytes3, File(destDir, "three.bin").readBytes())
        assertArrayEquals(bytes4, File(destDir, "added_live.bin").readBytes())
    }

    @Test
    fun `selectPrimaryDisplayItem tracks remaining active file instead of finished 100 percent file`() {
        val activeLarge = TransferQueueItemState(
            fileId = 1,
            name = "1000354760.mp4",
            sizeBytes = 617_100_000L,
            category = PayloadCategory.VIDEO,
            status = QueueItemStatus.ACTIVE,
            bytesTransferred = 259_000_000L,
        )
        val doneSmall = TransferQueueItemState(
            fileId = 2,
            name = "1000357433.mp4",
            sizeBytes = 142_100_000L,
            category = PayloadCategory.VIDEO,
            status = QueueItemStatus.COMPLETED,
            bytesTransferred = 142_100_000L,
        )

        val pickedWhenSecondFinished = TransferEngine.selectPrimaryDisplayItem(listOf(activeLarge, doneSmall))
        assertEquals("1000354760.mp4", pickedWhenSecondFinished?.name)
        assertEquals(259_000_000L, pickedWhenSecondFinished?.bytesTransferred)

        val doneFirst = doneSmall.copy(fileId = 1)
        val activeSecond = activeLarge.copy(fileId = 2, bytesTransferred = 12_000_000L)
        val pickedWhenFirstFinished = TransferEngine.selectPrimaryDisplayItem(listOf(doneFirst, activeSecond))
        assertEquals("1000354760.mp4", pickedWhenFirstFinished?.name)
        assertEquals(12_000_000L, pickedWhenFirstFinished?.bytesTransferred)
    }

    @Test
    fun `two-stream parallel transfer keeps per-file progress below 100 percent on remaining active file`() = runBlocking {
        val destDir = tempFolder.newFolder("dest_parallel_progress")
        val largeBytes = ByteArray(400_000) { 7 }
        val smallBytes = ByteArray(32_000) { 9 }

        val largeItem = OutgoingPayloadItem("1", "large.mp4", largeBytes.size.toLong(), "video/mp4", PayloadCategory.VIDEO, "mem://large")
        val smallItem = OutgoingPayloadItem("2", "small.mp4", smallBytes.size.toLong(), "video/mp4", PayloadCategory.VIDEO, "mem://small")
        val dataMap = mapOf("1" to largeBytes, "2" to smallBytes)

        val senderRegistry = SocketRegistry()
        val receiverRegistry = SocketRegistry()
        val (senderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry, streams = 2)

        val senderEngine = TransferEngine(testDispatchers, senderRegistry, ampleStorageChecker)
        val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

        receiverEngine.startReceiveSession(receiverSession, simpleTargetFactory(destDir))
        senderEngine.startSendSession(senderSession, listOf(largeItem, smallItem)) { item ->
            val payload = dataMap.getValue(item.id)
            object : SourceFileHandle {
                override val sizeBytes: Long = payload.size.toLong()
                override fun openChannel(): FileChannel? = null
                override fun openFallbackStream(): InputStream = object : InputStream() {
                    private var offset = 0
                    override fun read(): Int = if (offset >= payload.size) -1 else payload[offset++].toInt() and 0xFF
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (offset >= payload.size) return -1
                        if (item.id == "1" && offset > 0) {
                            Thread.sleep(12)
                        }
                        val count = minOf(len, payload.size - offset, 32_768)
                        System.arraycopy(payload, offset, b, off, count)
                        offset += count
                        return count
                    }
                }

                override fun close() = Unit
            }
        }

        val snapshotAfterSmallDone = withTimeout(10_000) {
            senderEngine.state.first { state ->
                state is TransferSessionState.Transferring &&
                    state.queueItems.any { it.name == "small.mp4" && it.status == QueueItemStatus.COMPLETED } &&
                    state.queueItems.any { it.name == "large.mp4" && it.status == QueueItemStatus.ACTIVE }
            }
        } as TransferSessionState.Transferring

        assertEquals("large.mp4", snapshotAfterSmallDone.currentFileName)
        assertTrue(
            "Expected active file progress < totalBytes, was ${snapshotAfterSmallDone.currentFileBytesTransferred}/${snapshotAfterSmallDone.currentFileTotalBytes}",
            snapshotAfterSmallDone.currentFileBytesTransferred < snapshotAfterSmallDone.currentFileTotalBytes,
        )

        val receiverDone = withTimeout(15_000) {
            receiverEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
        } as TransferSessionState.Completed
        assertEquals(2, receiverDone.completedFiles)
    }

    @Test
    fun `addFilesToActiveQueue dispatches socket write onto io dispatcher instead of caller thread`() = runBlocking {
        val ioExecutor = Executors.newFixedThreadPool(6) { r -> Thread(r, "ldx-io-thread") }
        val callerExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "ldx-main-like-thread") }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        val callerDispatcher = callerExecutor.asCoroutineDispatcher()
        try {
            val strictDispatchers = object : DispatcherProvider {
                override val io: CoroutineDispatcher = ioDispatcher
                override val default: CoroutineDispatcher = Dispatchers.Default
                override val main: CoroutineDispatcher = callerDispatcher
            }

            val destDir = tempFolder.newFolder("dest_add_io")
            val bytes1 = ByteArray(320_000) { 11 }
            val bytes2 = ByteArray(128_000) { 22 }
            val item1 = OutgoingPayloadItem("1", "first.bin", bytes1.size.toLong(), "application/octet-stream", PayloadCategory.OTHER, "mem://1")
            val item2 = OutgoingPayloadItem("2", "second_added.bin", bytes2.size.toLong(), "application/octet-stream", PayloadCategory.OTHER, "mem://2")
            val dataMap = mapOf("1" to bytes1, "2" to bytes2)

            val senderRegistry = SocketRegistry()
            val receiverRegistry = SocketRegistry()
            val (rawSenderSession, receiverSession) = createPairedLoopbackSessions(senderRegistry, receiverRegistry, streams = 1)
            val rawControlSocket = rawSenderSession.controlSocket
            val writeThreads = java.util.Collections.synchronizedList(ArrayList<String>())
            val threadCheckingSocket = object : java.net.Socket() {
                override fun getInputStream() = rawControlSocket.getInputStream()
                override fun getOutputStream(): java.io.OutputStream {
                    writeThreads.add(Thread.currentThread().name)
                    return rawControlSocket.getOutputStream()
                }
                override fun isClosed(): Boolean = rawControlSocket.isClosed
                override fun close() = rawControlSocket.close()
            }
            val senderSession = rawSenderSession.copy(controlSocket = threadCheckingSocket)

            val senderEngine = TransferEngine(strictDispatchers, senderRegistry, ampleStorageChecker)
            val receiverEngine = TransferEngine(testDispatchers, receiverRegistry, ampleStorageChecker)

            receiverEngine.startReceiveSession(receiverSession, simpleTargetFactory(destDir))
            senderEngine.startSendSession(senderSession, listOf(item1)) { item ->
                val payload = dataMap.getValue(item.id)
                object : SourceFileHandle {
                    override val sizeBytes: Long = payload.size.toLong()
                    override fun openChannel(): FileChannel? = null
                    override fun openFallbackStream(): InputStream = object : InputStream() {
                        private var offset = 0
                        override fun read(): Int = if (offset >= payload.size) -1 else payload[offset++].toInt() and 0xFF
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (offset >= payload.size) return -1
                            if (item.id == "1" && offset > 16_384) Thread.sleep(20)
                            val count = minOf(len, payload.size - offset, 16_384)
                            System.arraycopy(payload, offset, b, off, count)
                            offset += count
                            return count
                        }
                    }
                    override fun close() = Unit
                }
            }

            withTimeout(5_000) {
                senderEngine.state.first { it is TransferSessionState.Transferring && it.totalBytesTransferred > 0L }
            }
            senderEngine.togglePauseResume()
            withTimeout(2_000) {
                senderEngine.state.first { it is TransferSessionState.Transferring && it.isPaused }
            }
            val writesBeforeAdd = writeThreads.size

            // Invoke addFilesToActiveQueue from the simulated UI/main thread.
            val added = withContext(callerDispatcher) {
                senderEngine.addFilesToActiveQueue(listOf(item2))
            }
            assertTrue("Expected addFilesToActiveQueue to return true while paused", added)
            val addWriteThreads = writeThreads.drop(writesBeforeAdd)
            assertTrue("Expected control socket write during queue add", addWriteThreads.isNotEmpty())
            assertTrue(
                "Expected all queue-add socket writes on ldx-io-thread, got $addWriteThreads",
                addWriteThreads.all { it.startsWith("ldx-io-thread") },
            )
            senderEngine.togglePauseResume()

            val receiverDone = withTimeout(15_000) {
                receiverEngine.state.first { it is TransferSessionState.Completed || it is TransferSessionState.Failed }
            } as TransferSessionState.Completed
            assertEquals(2, receiverDone.completedFiles)
            assertArrayEquals(bytes2, File(destDir, "second_added.bin").readBytes())
        } finally {
            ioExecutor.shutdownNow()
            callerExecutor.shutdownNow()
        }
    }

    @Test
    fun `addFilesToActiveQueue returns false safely when no session is active`() = runBlocking {
        val engine = TransferEngine(testDispatchers, SocketRegistry(), ampleStorageChecker)
        val item = OutgoingPayloadItem("9", "idle.bin", 100L, "application/octet-stream", PayloadCategory.OTHER, "mem://9")
        assertFalse(engine.addFilesToActiveQueue(listOf(item)))
        assertFalse(engine.addFilesToActiveQueue(emptyList()))
    }

    private fun createPairedLoopbackSessions(
        senderRegistry: SocketRegistry,
        receiverRegistry: SocketRegistry,
        streams: Int,
    ): Pair<PairedSession, PairedSession> {
        val senderCoord = HandshakeCoordinator(senderRegistry)
        val receiverCoord = HandshakeCoordinator(receiverRegistry)
        val listeners = senderCoord.bindListeners("127.0.0.1", preferredControlPort = 0)
        val pin = "889900"

        val executor = Executors.newSingleThreadExecutor()
        try {
            val senderFuture = executor.submit<PairedSession> {
                senderCoord.awaitHostPairing(
                    listeners = listeners,
                    expectedPin = pin,
                    hostTransferRole = TransferRole.SENDER,
                    localDeviceName = "Sender",
                    chunkBytes = AdaptiveChunkSizer.CHUNK_64_KB,
                    maxStreams = streams,
                )
            }
            val receiverSession = receiverCoord.connectAsClient(
                target = QrPairingPayload("127.0.0.1", listeners.controlPort, pin, TransferRole.SENDER),
                localTransferRole = TransferRole.RECEIVER,
                localDeviceName = "Receiver",
                maxStreams = streams,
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

    private fun journalTargetFactory(destDir: File, journal: ResumeJournal): TargetFileFactory = object : TargetFileFactory {
        override fun queryTrustedResumeOffset(fileName: String, category: PayloadCategory, expectedSizeBytes: Long): Long {
            val key = ResumeKey(fileName, expectedSizeBytes, category)
            val entry = journal.getEntry(key) ?: return 0L
            val f = File(entry.targetLocation)
            return if (f.exists()) minOf(entry.receivedBytes, f.length()) else 0L
        }

        override fun createOrResumeTarget(
            fileId: Int,
            fileName: String,
            mimeType: String,
            category: PayloadCategory,
            expectedSizeBytes: Long,
            resumeOffset: Long,
        ): TargetFileHandle {
            val key = ResumeKey(fileName, expectedSizeBytes, category)
            val existing = if (resumeOffset > 0L) journal.getEntry(key) else null
            val part = if (existing != null) File(existing.targetLocation) else File(destDir, ".$fileName.$fileId.part")
            val finalFile = File(destDir, fileName)
            return FileTargetHandle(
                displayName = fileName,
                partFile = part,
                finalFile = finalFile,
                resumeOffset = resumeOffset,
                resumeKey = key,
                resumeJournal = journal,
            )
        }

        override fun deletePartialForKey(fileName: String, category: PayloadCategory, expectedSizeBytes: Long) {
            val key = ResumeKey(fileName, expectedSizeBytes, category)
            journal.getEntry(key)?.let { File(it.targetLocation).delete() }
            journal.remove(key)
        }
    }
}
