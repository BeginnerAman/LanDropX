package com.landropx.app.core.transfer

import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.protocol.ControlFrame
import com.landropx.app.core.protocol.DataFileHeader
import com.landropx.app.core.protocol.DataFileTrailer
import com.landropx.app.core.protocol.ManifestFileEntry
import com.landropx.app.core.protocol.PairedSession
import com.landropx.app.core.protocol.WireProtocol
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.StorageSpaceChecker
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.storage.TargetFileHandle
import com.landropx.app.core.storage.TransferRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Multi-stream pipelined transfer coordinator supporting:
 * - Pre-transfer & incremental StatFs storage space checks
 * - Byte-level pause & resume (.part / MediaStore IS_PENDING + ResumeJournal)
 * - Fast CRC32 integrity verification prior to finalization
 * - 2-4 persistent TCP sockets pipelining small & large files without handshake stalls
 * - Live QUEUE_ADD & QUEUE_SKIP without dropping the session
 * - Instant working Cancel (cancels Job + closes sockets + deletes incomplete files)
 */
class TransferEngine(
    private val dispatchers: DispatcherProvider,
    private val socketRegistry: SocketRegistry,
    private val storageSpaceChecker: StorageSpaceChecker,
    private val fileTransfer: ZeroCopyFileTransfer = ZeroCopyFileTransfer(),
    private val onRemoteTextReceived: ((text: String, senderName: String) -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val _state = MutableStateFlow<TransferSessionState>(TransferSessionState.Idle)
    val state: StateFlow<TransferSessionState> = _state.asStateFlow()

    private val controlWriteMutex = Mutex()
    private val activeControlSocket = AtomicReference<Socket?>(null)
    private val activeRole = AtomicReference(TransferRole.SENDER)
    private val cancelTriggered = AtomicBoolean(false)
    private val isPaused = MutableStateFlow(false)

    private val skippedFileIds = ConcurrentHashMap.newKeySet<Int>()
    private val activeStreamByFileId = ConcurrentHashMap<Int, SocketChannel>()
    private val activeTargetByFileId = ConcurrentHashMap<Int, TargetFileHandle>()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var senderRuntime: SenderSessionRuntime? = null

    fun resetToIdle() {
        cancelTriggered.set(false)
        isPaused.value = false
        activeControlSocket.set(null)
        senderRuntime = null
        skippedFileIds.clear()
        activeStreamByFileId.clear()
        activeTargetByFileId.clear()
        _state.value = TransferSessionState.Idle
    }

    fun startSendSession(
        session: PairedSession,
        items: List<OutgoingPayloadItem>,
        sourceOpener: (OutgoingPayloadItem) -> SourceFileHandle,
    ) {
        startSessionInternal(TransferRole.SENDER, session) {
            runSenderSession(session, items, sourceOpener)
        }
    }

    fun startReceiveSession(
        session: PairedSession,
        targetFactory: TargetFileFactory,
    ) {
        startSessionInternal(TransferRole.RECEIVER, session) {
            runReceiverSession(session, targetFactory)
        }
    }

    fun togglePauseResume() {
        val control = activeControlSocket.get() ?: return
        val nextPaused = !isPaused.value
        isPaused.value = nextPaused
        scope.launch {
            sendControlFrameSafe(
                control,
                if (nextPaused) ControlFrame.TransferPause else ControlFrame.TransferResume,
            )
        }
        val current = _state.value
        if (current is TransferSessionState.Transferring) {
            _state.value = current.copy(isPaused = nextPaused)
        }
    }

    fun skipQueuedFile(fileId: Int) {
        if (!skippedFileIds.add(fileId)) return
        val control = activeControlSocket.get()
        scope.launch {
            if (control != null) {
                sendControlFrameSafe(control, ControlFrame.QueueSkip(fileId))
            }
            handleLocalSkipEffects(fileId)
        }
    }

    suspend fun addFilesToActiveQueue(newItems: List<OutgoingPayloadItem>): Boolean =
        withContext(dispatchers.io) {
            val runtime = senderRuntime ?: return@withContext false
            if (newItems.isEmpty() || cancelTriggered.get()) return@withContext false
            try {
                runtime.enqueueFiles(newItems)
            } catch (_: Throwable) {
                false
            }
        }

    /**
     * Sends an offline Smart Text note over the active Phone-to-Phone TCP control channel
     * (additive 0x50 TEXT_SYNC frame) without interrupting ongoing transfers.
     */
    fun sendTextOverActiveSession(text: String, senderName: String): Boolean {
        val control = activeControlSocket.get() ?: return false
        if (control.isClosed || cancelTriggered.get()) return false
        if (text.toByteArray(Charsets.UTF_8).size > WireProtocol.MAX_TEXT_SYNC_BYTES) return false
        scope.launch {
            sendControlFrameSafe(control, ControlFrame.TextSync(text = text, senderName = senderName))
        }
        return true
    }

    /**
     * Instant working cancel:
     * 1. Marks session cancelled and releases pause gate.
     * 2. Closes data channels & deletes incomplete targets immediately (< 5ms).
     * 3. Sends best-effort non-blocking TRANSFER_CANCEL control frame.
     * 4. Cancels coroutine Job and updates UI state immediately.
     */
    fun cancelTransfer(reason: String = "Cancelled by user") {
        if (!cancelTriggered.compareAndSet(false, true)) return
        val role = activeRole.get()
        val control = activeControlSocket.get()
        isPaused.value = false
        socketRegistry.markCancelled()
        activeJob?.cancel()

        scope.launch {
            socketRegistry.closeAllExcept(keep = control, deleteIncompleteTargets = true)
            _state.value = TransferSessionState.Cancelled(role = role, reason = reason)
            if (control != null && !control.isClosed) {
                val notifyJob = launch {
                    runCatching {
                        WireProtocol.writeControlFrame(
                            control.getOutputStream(),
                            ControlFrame.TransferCancel(reason),
                        )
                    }
                }
                delay(50L)
                notifyJob.cancel()
            }
            socketRegistry.closeQuietly(control)
        }
    }

    private fun startSessionInternal(
        role: TransferRole,
        session: PairedSession,
        block: suspend () -> Unit,
    ) {
        activeJob?.cancel()
        cancelTriggered.set(false)
        isPaused.value = false
        skippedFileIds.clear()
        activeStreamByFileId.clear()
        activeTargetByFileId.clear()
        senderRuntime = null
        activeRole.set(role)
        activeControlSocket.set(session.controlSocket)

        activeJob = scope.launch {
            try {
                block()
            } catch (_: CancellationException) {
                val userCancelled = cancelTriggered.get()
                socketRegistry.closeAllImmediately(deleteIncompleteTargets = userCancelled)
                if (userCancelled && _state.value !is TransferSessionState.Cancelled) {
                    _state.value = TransferSessionState.Cancelled(role, "Transfer cancelled")
                }
            } catch (ex: Throwable) {
                val userCancelled = cancelTriggered.get()
                // Preserve partial .part / MediaStore files on unexpected Wi-Fi drop or pause for resume!
                socketRegistry.closeAllImmediately(deleteIncompleteTargets = userCancelled)
                if (userCancelled) {
                    if (_state.value !is TransferSessionState.Cancelled) {
                        _state.value = TransferSessionState.Cancelled(role, "Cancelled")
                    }
                } else if (_state.value !is TransferSessionState.InsufficientStorage) {
                    _state.value = TransferSessionState.Failed(
                        role = role,
                        message = ex.message?.ifBlank { null } ?: "Transfer connection lost",
                    )
                }
            } finally {
                senderRuntime = null
                activeControlSocket.set(null)
            }
        }
    }

    private suspend fun runSenderSession(
        session: PairedSession,
        initialItems: List<OutgoingPayloadItem>,
        sourceOpener: (OutgoingPayloadItem) -> SourceFileHandle,
    ) = coroutineScope {
        val nextFileId = AtomicInteger(0)
        val initialEntries = initialItems.map { item ->
            val id = nextFileId.incrementAndGet()
            ManifestFileEntry(
                fileId = id,
                name = item.name,
                mimeType = item.mimeType,
                sizeBytes = item.sizeBytes,
                category = item.category,
            ) to item
        }

        sendControlFrameOrThrow(
            session.controlSocket,
            ControlFrame.ManifestOffer(initialEntries.map { it.first }),
        )

        val response = WireProtocol.readControlFrame(session.controlSocket.getInputStream())
        if (response is ControlFrame.TransferCancel) {
            cancelTriggered.set(true)
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
            _state.value = TransferSessionState.Cancelled(TransferRole.SENDER, response.reason)
            return@coroutineScope
        }
        if (response !is ControlFrame.ManifestResponse) {
            throw IOException("Unexpected response to manifest offer")
        }
        if (!response.accepted) {
            if (response.errorCode == ERROR_INSUFFICIENT_STORAGE) {
                socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
                _state.value = TransferSessionState.InsufficientStorage(
                    role = TransferRole.SENDER,
                    requiredBytes = response.requiredBytes,
                    availableBytes = response.availableBytes,
                )
                return@coroutineScope
            }
            throw IOException(response.errorCode.ifBlank { "Peer declined transfer" })
        }

        val queueLock = Any()
        val queueItems = ArrayList<TransferQueueItemState>()
        val dispatchChannel = Channel<QueuedSendTask>(Channel.UNLIMITED)
        val remainingTasks = AtomicInteger(0)
        val totalBatchBytes = AtomicLong(0L)
        val preResumedBytes = AtomicLong(0L)
        val sessionTransferredBytes = AtomicLong(0L)
        val lastActiveMode = AtomicReference<TransferPathMode?>(null)
        val inlineAlert = AtomicReference<String?>(null)
        val completedOrDoneCount = AtomicInteger(0)

        synchronized(queueLock) {
            for ((entry, item) in initialEntries) {
                val resumeOffset = (response.resumeOffsets[entry.fileId] ?: 0L).coerceIn(0L, item.sizeBytes)
                preResumedBytes.addAndGet(resumeOffset)
                totalBatchBytes.addAndGet(item.sizeBytes)
                queueItems.add(
                    TransferQueueItemState(
                        fileId = entry.fileId,
                        name = item.name,
                        sizeBytes = item.sizeBytes,
                        category = item.category,
                        status = QueueItemStatus.PENDING,
                        bytesTransferred = resumeOffset,
                    ),
                )
                remainingTasks.incrementAndGet()
                dispatchChannel.trySend(QueuedSendTask(entry.fileId, item, resumeOffset))
            }
        }

        val pendingQueueAddAck = AtomicReference<CompletableDeferred<ControlFrame.QueueAddAck>?>(null)
        val pausedDurationMs = AtomicLong(0L)
        val pauseStartedAtMs = AtomicLong(0L)
        val startTimeMs = System.currentTimeMillis()
        val lastEmitMs = AtomicLong(0L)

        fun updateQueueItem(fileId: Int, transform: (TransferQueueItemState) -> TransferQueueItemState) {
            synchronized(queueLock) {
                val idx = queueItems.indexOfFirst { it.fileId == fileId }
                if (idx >= 0) {
                    queueItems[idx] = transform(queueItems[idx])
                }
            }
        }

        fun emitProgress(force: Boolean) {
            val now = System.currentTimeMillis()
            val prev = lastEmitMs.get()
            if (!force && now - prev < PROGRESS_THROTTLE_MS) return
            if (!force && !lastEmitMs.compareAndSet(prev, now)) return
            if (force) lastEmitMs.set(now)

            val pausedExtra = if (isPaused.value && pauseStartedAtMs.get() > 0L) {
                now - pauseStartedAtMs.get()
            } else {
                0L
            }
            val activeElapsedMs = (now - startTimeMs - pausedDurationMs.get() - pausedExtra).coerceAtLeast(1L)
            val sentNow = sessionTransferredBytes.get()
            val totalDone = preResumedBytes.get() + sentNow
            val batchTotal = totalBatchBytes.get()
            val speed = (sentNow * 1000L) / activeElapsedMs
            val remainingBytes = (batchTotal - totalDone).coerceAtLeast(0L)
            val eta = if (speed > 0L && !isPaused.value) remainingBytes / speed else null

            val (snapshot, totalCount) = synchronized(queueLock) {
                queueItems.toList() to queueItems.size
            }
            val primaryItem = selectPrimaryDisplayItem(snapshot)
            val currentIdx = (completedOrDoneCount.get() + 1).coerceAtMost(totalCount.coerceAtLeast(1))

            _state.value = TransferSessionState.Transferring(
                role = TransferRole.SENDER,
                peerName = session.peerDeviceName,
                currentIndex = currentIdx,
                totalFiles = totalCount,
                currentFileName = primaryItem?.name.orEmpty(),
                currentFileCategory = primaryItem?.category ?: com.landropx.app.core.storage.PayloadCategory.OTHER,
                currentFileBytesTransferred = primaryItem?.bytesTransferred ?: 0L,
                currentFileTotalBytes = primaryItem?.sizeBytes ?: 0L,
                totalBytesTransferred = totalDone,
                totalBatchBytes = batchTotal,
                speedBytesPerSec = if (isPaused.value) 0L else speed,
                etaSeconds = eta,
                queueItems = snapshot,
                activeTransferMode = lastActiveMode.get(),
                isPaused = isPaused.value,
                activeStreams = session.dataChannels.size,
                inlineAlertMessage = inlineAlert.get(),
            )
        }

        val pauseMonitorJob = launch {
            isPaused.collect { paused ->
                val now = System.currentTimeMillis()
                if (paused) {
                    pauseStartedAtMs.compareAndSet(0L, now)
                } else {
                    val started = pauseStartedAtMs.getAndSet(0L)
                    if (started > 0L) {
                        pausedDurationMs.addAndGet((now - started).coerceAtLeast(0L))
                    }
                }
                emitProgress(true)
            }
        }

        senderRuntime = object : SenderSessionRuntime {
            override suspend fun enqueueFiles(newItems: List<OutgoingPayloadItem>): Boolean {
                val ackDeferred = CompletableDeferred<ControlFrame.QueueAddAck>()
                if (!pendingQueueAddAck.compareAndSet(null, ackDeferred)) {
                    return false
                }
                val alreadyClosed = synchronized(queueLock) { dispatchChannel.isClosedForSend }
                if (alreadyClosed) {
                    pendingQueueAddAck.set(null)
                    inlineAlert.set("Transfer is already finishing.")
                    emitProgress(true)
                    return false
                }

                val entries = newItems.map { item ->
                    val id = nextFileId.incrementAndGet()
                    ManifestFileEntry(
                        fileId = id,
                        name = item.name,
                        mimeType = item.mimeType,
                        sizeBytes = item.sizeBytes,
                        category = item.category,
                    ) to item
                }
                try {
                    sendControlFrameOrThrow(
                        session.controlSocket,
                        ControlFrame.QueueAdd(entries.map { it.first }),
                    )
                    val ack = ackDeferred.await()
                    if (!ack.accepted) {
                        inlineAlert.set(
                            when (ack.errorCode) {
                                ERROR_INSUFFICIENT_STORAGE ->
                                    "Not enough space on receiver for added files."
                                ERROR_SESSION_ENDED ->
                                    "Unable to add files; connection ended."
                                else ->
                                    ack.errorCode.ifBlank { "Unable to add files to queue." }
                            },
                        )
                        emitProgress(true)
                        return false
                    }
                    synchronized(queueLock) {
                        if (dispatchChannel.isClosedForSend) {
                            inlineAlert.set("Transfer is already finishing.")
                            return false
                        }
                        for ((entry, item) in entries) {
                            val offset = (ack.resumeOffsets[entry.fileId] ?: 0L).coerceIn(0L, item.sizeBytes)
                            preResumedBytes.addAndGet(offset)
                            totalBatchBytes.addAndGet(item.sizeBytes)
                            queueItems.add(
                                TransferQueueItemState(
                                    fileId = entry.fileId,
                                    name = item.name,
                                    sizeBytes = item.sizeBytes,
                                    category = item.category,
                                    status = QueueItemStatus.PENDING,
                                    bytesTransferred = offset,
                                ),
                            )
                            remainingTasks.incrementAndGet()
                            dispatchChannel.trySend(QueuedSendTask(entry.fileId, item, offset))
                        }
                    }
                    inlineAlert.set(null)
                    emitProgress(true)
                    return true
                } catch (_: Throwable) {
                    inlineAlert.set("Unable to add files right now.")
                    emitProgress(true)
                    return false
                } finally {
                    synchronized(queueLock) {
                        pendingQueueAddAck.set(null)
                        if (remainingTasks.get() == 0 && !dispatchChannel.isClosedForSend) {
                            dispatchChannel.close()
                        }
                    }
                }
            }
        }

        val controlReaderJob = launch {
            try {
                while (!socketRegistry.isCancelled) {
                    when (val frame = WireProtocol.readControlFrame(session.controlSocket.getInputStream())) {
                        is ControlFrame.TransferPause -> isPaused.value = true
                        is ControlFrame.TransferResume -> isPaused.value = false
                        is ControlFrame.TransferCancel -> {
                            cancelTriggered.set(true)
                            isPaused.value = false
                            socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
                            _state.value = TransferSessionState.Cancelled(TransferRole.SENDER, frame.reason)
                            break
                        }

                        is ControlFrame.QueueSkip -> {
                            skippedFileIds.add(frame.fileId)
                            updateQueueItem(frame.fileId) { it.copy(status = QueueItemStatus.SKIPPED) }
                            handleLocalSkipEffects(frame.fileId)
                            emitProgress(true)
                        }

                        is ControlFrame.QueueAddAck -> {
                            pendingQueueAddAck.get()?.complete(frame)
                        }

                        is ControlFrame.FileAck -> {
                            if (!frame.success) {
                                updateQueueItem(frame.fileId) {
                                    it.copy(
                                        status = if (frame.errorCode == ERROR_CORRUPT_CHECKSUM) {
                                            QueueItemStatus.CORRUPT_CHECKSUM
                                        } else {
                                            QueueItemStatus.SKIPPED
                                        },
                                    )
                                }
                            }
                        }

                        is ControlFrame.TextSync -> {
                            onRemoteTextReceived?.invoke(frame.text, frame.senderName)
                        }

                        else -> Unit
                    }
                }
            } catch (_: Throwable) {
                pendingQueueAddAck.get()?.complete(
                    ControlFrame.QueueAddAck(accepted = false, errorCode = ERROR_SESSION_ENDED),
                )
            }
        }

        emitProgress(true)

        val workerJobs = session.dataChannels.map { channel ->
            launch {
                try {
                    for (task in dispatchChannel) {
                        val fileId = task.fileId
                        if (fileId in skippedFileIds) {
                            updateQueueItem(fileId) { it.copy(status = QueueItemStatus.SKIPPED) }
                            completedOrDoneCount.incrementAndGet()
                            synchronized(queueLock) {
                                if (remainingTasks.decrementAndGet() == 0 && pendingQueueAddAck.get() == null) {
                                    dispatchChannel.close()
                                }
                            }
                            emitProgress(true)
                            continue
                        }

                        activeStreamByFileId[fileId] = channel
                        var perFileSentBytes = task.resumeOffset
                        updateQueueItem(fileId) {
                            it.copy(
                                status = QueueItemStatus.ACTIVE,
                                bytesTransferred = perFileSentBytes,
                            )
                        }
                        emitProgress(true)

                        val remainingPayload = (task.item.sizeBytes - task.resumeOffset).coerceAtLeast(0L)
                        try {
                            val headerBuf = WireProtocol.encodeDataHeader(
                                DataFileHeader(
                                    fileId = fileId,
                                    offset = task.resumeOffset,
                                    payloadLength = remainingPayload,
                                ),
                            )
                            fileTransfer.writeFully(channel, headerBuf, socketRegistry)

                            val sendResult = sourceOpener(task.item).use { handle ->
                                fileTransfer.sendFile(
                                    fileId = fileId,
                                    sourceHandle = handle,
                                    totalBytes = task.item.sizeBytes,
                                    startOffset = task.resumeOffset,
                                    socketChannel = channel,
                                    chunkBytes = session.chunkBytes,
                                    socketRegistry = socketRegistry,
                                    pauseGate = isPaused,
                                    isFileSkipped = { fileId in skippedFileIds },
                                    onModeSelected = { mode -> lastActiveMode.set(mode) },
                                    onBytesSent = { delta ->
                                        sessionTransferredBytes.addAndGet(delta)
                                        perFileSentBytes = (perFileSentBytes + delta).coerceAtMost(task.item.sizeBytes)
                                        updateQueueItem(fileId) { it.copy(bytesTransferred = perFileSentBytes) }
                                        emitProgress(false)
                                    },
                                )
                            }

                            val trailerBuf = WireProtocol.encodeDataTrailer(
                                DataFileTrailer(crc32 = sendResult.crc32),
                            )
                            fileTransfer.writeFully(channel, trailerBuf, socketRegistry)

                            updateQueueItem(fileId) {
                                it.copy(
                                    status = QueueItemStatus.COMPLETED,
                                    bytesTransferred = task.item.sizeBytes,
                                )
                            }
                        } catch (_: FileSkippedException) {
                            updateQueueItem(fileId) { it.copy(status = QueueItemStatus.SKIPPED) }
                        } catch (ex: Throwable) {
                            if (fileId in skippedFileIds && session.dataChannels.size > 1) {
                                // Only this stream was closed to abort the active skipped file; keep remaining streams alive.
                                updateQueueItem(fileId) { it.copy(status = QueueItemStatus.SKIPPED) }
                                break
                            }
                            throw ex
                        } finally {
                            activeStreamByFileId.remove(fileId)
                            completedOrDoneCount.incrementAndGet()
                            synchronized(queueLock) {
                                if (remainingTasks.decrementAndGet() == 0 && pendingQueueAddAck.get() == null) {
                                    dispatchChannel.close()
                                }
                            }
                            emitProgress(true)
                        }
                    }

                    // Signal clean stream EOF if channel is still open.
                    if (channel.isOpen && !socketRegistry.isCancelled) {
                        val eofBuf = WireProtocol.encodeDataHeader(
                            DataFileHeader(WireProtocol.STREAM_EOF_FILE_ID, 0L, 0L),
                        )
                        runCatching { fileTransfer.writeFully(channel, eofBuf, socketRegistry) }
                    }
                } finally {
                    socketRegistry.closeQuietly(channel)
                }
            }
        }

        try {
            workerJobs.joinAll()
            val (finalSnapshot, totalCount) = synchronized(queueLock) {
                queueItems.toList() to queueItems.size
            }
            val completedCount = finalSnapshot.count { it.status == QueueItemStatus.COMPLETED }
            val skippedCount = finalSnapshot.count { it.status == QueueItemStatus.SKIPPED }
            val corruptCount = finalSnapshot.count { it.status == QueueItemStatus.CORRUPT_CHECKSUM }
            val totalDoneBytes = preResumedBytes.get() + sessionTransferredBytes.get()

            sendControlFrameSafe(
                session.controlSocket,
                ControlFrame.SessionComplete(completedCount = completedCount, totalBytes = totalDoneBytes),
            )
            controlReaderJob.cancel()
            pauseMonitorJob.cancel()

            val activeElapsedMs = (System.currentTimeMillis() - startTimeMs - pausedDurationMs.get()).coerceAtLeast(1L)
            val avgSpeed = (sessionTransferredBytes.get() * 1000L) / activeElapsedMs
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)

            _state.value = TransferSessionState.Completed(
                role = TransferRole.SENDER,
                completedFiles = completedCount,
                totalFiles = totalCount,
                totalBytes = totalDoneBytes,
                averageSpeedBytesPerSec = avgSpeed,
                elapsedMillis = activeElapsedMs,
                skippedFiles = skippedCount,
                corruptFiles = corruptCount,
            )
        } finally {
            controlReaderJob.cancel()
            pauseMonitorJob.cancel()
        }
    }

    private suspend fun runReceiverSession(
        session: PairedSession,
        targetFactory: TargetFileFactory,
    ) = coroutineScope {
        val offerFrame = WireProtocol.readControlFrame(session.controlSocket.getInputStream())
        if (offerFrame is ControlFrame.TransferCancel) {
            cancelTriggered.set(true)
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = true)
            _state.value = TransferSessionState.Cancelled(TransferRole.RECEIVER, offerFrame.reason)
            return@coroutineScope
        }
        if (offerFrame !is ControlFrame.ManifestOffer) {
            throw IOException("Expected MANIFEST_OFFER from sender")
        }

        val entries = offerFrame.files
        val resumeOffsets = LinkedHashMap<Int, Long>(entries.size)
        var remainingBytesNeeded = 0L
        for (entry in entries) {
            val trustedOffset = targetFactory.queryTrustedResumeOffset(
                fileName = entry.name,
                category = entry.category,
                expectedSizeBytes = entry.sizeBytes,
            )
            if (trustedOffset > 0L) {
                resumeOffsets[entry.fileId] = trustedOffset
            }
            remainingBytesNeeded += (entry.sizeBytes - trustedOffset).coerceAtLeast(0L)
        }

        val storageCheck = storageSpaceChecker.checkSpace(remainingBytesNeeded)
        if (!storageCheck.hasEnoughSpace) {
            sendControlFrameSafe(
                session.controlSocket,
                ControlFrame.ManifestResponse(
                    accepted = false,
                    errorCode = ERROR_INSUFFICIENT_STORAGE,
                    requiredBytes = storageCheck.totalNeededBytes,
                    availableBytes = storageCheck.availableBytes,
                ),
            )
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
            _state.value = TransferSessionState.InsufficientStorage(
                role = TransferRole.RECEIVER,
                requiredBytes = storageCheck.totalNeededBytes,
                availableBytes = storageCheck.availableBytes,
            )
            return@coroutineScope
        }

        sendControlFrameOrThrow(
            session.controlSocket,
            ControlFrame.ManifestResponse(
                accepted = true,
                errorCode = "",
                requiredBytes = storageCheck.totalNeededBytes,
                availableBytes = storageCheck.availableBytes,
                resumeOffsets = resumeOffsets,
            ),
        )

        val queueLock = Any()
        val manifestMap = ConcurrentHashMap<Int, ManifestFileEntry>()
        val resumeOffsetMap = ConcurrentHashMap<Int, Long>()
        val queueItems = ArrayList<TransferQueueItemState>()
        val totalBatchBytes = AtomicLong(0L)
        val preResumedBytes = AtomicLong(0L)
        val sessionReceivedBytes = AtomicLong(0L)
        val inlineAlert = AtomicReference<String?>(null)
        val completedOrDoneCount = AtomicInteger(0)
        val results = Collections.synchronizedList(ArrayList<ReceivedFileResult>(entries.size))

        synchronized(queueLock) {
            for (entry in entries) {
                val offset = resumeOffsets[entry.fileId] ?: 0L
                manifestMap[entry.fileId] = entry
                resumeOffsetMap[entry.fileId] = offset
                preResumedBytes.addAndGet(offset)
                totalBatchBytes.addAndGet(entry.sizeBytes)
                queueItems.add(
                    TransferQueueItemState(
                        fileId = entry.fileId,
                        name = entry.name,
                        sizeBytes = entry.sizeBytes,
                        category = entry.category,
                        status = QueueItemStatus.PENDING,
                        bytesTransferred = offset,
                    ),
                )
            }
        }

        val pausedDurationMs = AtomicLong(0L)
        val pauseStartedAtMs = AtomicLong(0L)
        val startTimeMs = System.currentTimeMillis()
        val lastEmitMs = AtomicLong(0L)

        fun updateQueueItem(fileId: Int, transform: (TransferQueueItemState) -> TransferQueueItemState) {
            synchronized(queueLock) {
                val idx = queueItems.indexOfFirst { it.fileId == fileId }
                if (idx >= 0) {
                    queueItems[idx] = transform(queueItems[idx])
                }
            }
        }

        fun emitProgress(force: Boolean) {
            val now = System.currentTimeMillis()
            val prev = lastEmitMs.get()
            if (!force && now - prev < PROGRESS_THROTTLE_MS) return
            if (!force && !lastEmitMs.compareAndSet(prev, now)) return
            if (force) lastEmitMs.set(now)

            val pausedExtra = if (isPaused.value && pauseStartedAtMs.get() > 0L) {
                now - pauseStartedAtMs.get()
            } else {
                0L
            }
            val activeElapsedMs = (now - startTimeMs - pausedDurationMs.get() - pausedExtra).coerceAtLeast(1L)
            val recNow = sessionReceivedBytes.get()
            val totalDone = preResumedBytes.get() + recNow
            val batchTotal = totalBatchBytes.get()
            val speed = (recNow * 1000L) / activeElapsedMs
            val remainingBytes = (batchTotal - totalDone).coerceAtLeast(0L)
            val eta = if (speed > 0L && !isPaused.value) remainingBytes / speed else null

            val (snapshot, totalCount) = synchronized(queueLock) {
                queueItems.toList() to queueItems.size
            }
            val primaryItem = selectPrimaryDisplayItem(snapshot)
            val currentIdx = (completedOrDoneCount.get() + 1).coerceAtMost(totalCount.coerceAtLeast(1))

            _state.value = TransferSessionState.Transferring(
                role = TransferRole.RECEIVER,
                peerName = session.peerDeviceName,
                currentIndex = currentIdx,
                totalFiles = totalCount,
                currentFileName = primaryItem?.name.orEmpty(),
                currentFileCategory = primaryItem?.category ?: com.landropx.app.core.storage.PayloadCategory.OTHER,
                currentFileBytesTransferred = primaryItem?.bytesTransferred ?: 0L,
                currentFileTotalBytes = primaryItem?.sizeBytes ?: 0L,
                totalBytesTransferred = totalDone,
                totalBatchBytes = batchTotal,
                speedBytesPerSec = if (isPaused.value) 0L else speed,
                etaSeconds = eta,
                queueItems = snapshot,
                isPaused = isPaused.value,
                activeStreams = session.dataChannels.size,
                inlineAlertMessage = inlineAlert.get(),
            )
        }

        val pauseMonitorJob = launch {
            isPaused.collect { paused ->
                val now = System.currentTimeMillis()
                if (paused) {
                    pauseStartedAtMs.compareAndSet(0L, now)
                } else {
                    val started = pauseStartedAtMs.getAndSet(0L)
                    if (started > 0L) {
                        pausedDurationMs.addAndGet((now - started).coerceAtLeast(0L))
                    }
                }
                emitProgress(true)
            }
        }

        val controlReaderJob = launch {
            try {
                while (!socketRegistry.isCancelled) {
                    when (val frame = WireProtocol.readControlFrame(session.controlSocket.getInputStream())) {
                        is ControlFrame.TransferPause -> isPaused.value = true
                        is ControlFrame.TransferResume -> isPaused.value = false
                        is ControlFrame.TransferCancel -> {
                            cancelTriggered.set(true)
                            isPaused.value = false
                            socketRegistry.closeAllImmediately(deleteIncompleteTargets = true)
                            _state.value = TransferSessionState.Cancelled(TransferRole.RECEIVER, frame.reason)
                            break
                        }

                        is ControlFrame.QueueSkip -> {
                            skippedFileIds.add(frame.fileId)
                            updateQueueItem(frame.fileId) { it.copy(status = QueueItemStatus.SKIPPED) }
                            manifestMap[frame.fileId]?.let { entry ->
                                targetFactory.deletePartialForKey(entry.name, entry.category, entry.sizeBytes)
                            }
                            handleLocalSkipEffects(frame.fileId)
                            emitProgress(true)
                        }

                        is ControlFrame.QueueAdd -> {
                            val newOffsets = LinkedHashMap<Int, Long>()
                            var newBytesNeeded = 0L
                            for (added in frame.files) {
                                val off = targetFactory.queryTrustedResumeOffset(
                                    added.name,
                                    added.category,
                                    added.sizeBytes,
                                )
                                if (off > 0L) newOffsets[added.fileId] = off
                                newBytesNeeded += (added.sizeBytes - off).coerceAtLeast(0L)
                            }
                            val currentRemaining = (totalBatchBytes.get() - (preResumedBytes.get() + sessionReceivedBytes.get()))
                                .coerceAtLeast(0L)
                            val check = storageSpaceChecker.checkSpace(currentRemaining + newBytesNeeded)
                            if (!check.hasEnoughSpace) {
                                sendControlFrameSafe(
                                    session.controlSocket,
                                    ControlFrame.QueueAddAck(
                                        accepted = false,
                                        errorCode = ERROR_INSUFFICIENT_STORAGE,
                                        requiredBytes = check.totalNeededBytes,
                                        availableBytes = check.availableBytes,
                                    ),
                                )
                                inlineAlert.set("Not enough storage for newly added files.")
                                emitProgress(true)
                            } else {
                                synchronized(queueLock) {
                                    for (added in frame.files) {
                                        val off = newOffsets[added.fileId] ?: 0L
                                        manifestMap[added.fileId] = added
                                        resumeOffsetMap[added.fileId] = off
                                        preResumedBytes.addAndGet(off)
                                        totalBatchBytes.addAndGet(added.sizeBytes)
                                        queueItems.add(
                                            TransferQueueItemState(
                                                fileId = added.fileId,
                                                name = added.name,
                                                sizeBytes = added.sizeBytes,
                                                category = added.category,
                                                status = QueueItemStatus.PENDING,
                                                bytesTransferred = off,
                                            ),
                                        )
                                    }
                                }
                                sendControlFrameSafe(
                                    session.controlSocket,
                                    ControlFrame.QueueAddAck(
                                        accepted = true,
                                        requiredBytes = check.totalNeededBytes,
                                        availableBytes = check.availableBytes,
                                        resumeOffsets = newOffsets,
                                    ),
                                )
                                emitProgress(true)
                            }
                        }

                        is ControlFrame.SessionComplete -> break
                        is ControlFrame.TextSync -> {
                            onRemoteTextReceived?.invoke(frame.text, frame.senderName)
                        }
                        else -> Unit
                    }
                }
            } catch (_: Throwable) {
                // Normal teardown or disconnect.
            }
        }

        emitProgress(true)

        val workerJobs = session.dataChannels.map { channel ->
            launch {
                val headerBuf = ByteBuffer.allocate(WireProtocol.DATA_HEADER_SIZE_BYTES)
                val trailerBuf = ByteBuffer.allocate(WireProtocol.DATA_TRAILER_SIZE_BYTES)
                try {
                    while (!socketRegistry.isCancelled) {
                        headerBuf.clear()
                        try {
                            fileTransfer.readFully(channel, headerBuf, socketRegistry)
                        } catch (ex: Throwable) {
                            // If this single stream was intentionally closed for an active skip, exit only this stream.
                            if (session.dataChannels.size > 1 && skippedFileIds.isNotEmpty() && !channel.isOpen) {
                                break
                            }
                            throw ex
                        }
                        val header = WireProtocol.decodeDataHeader(headerBuf)
                        if (header.fileId == WireProtocol.STREAM_EOF_FILE_ID) {
                            break
                        }

                        val entry = manifestMap[header.fileId]
                            ?: throw IOException("Unknown fileId ${header.fileId} in data stream")
                        val trustedResume = resumeOffsetMap[entry.fileId] ?: 0L

                        if (entry.fileId in skippedFileIds) {
                            updateQueueItem(entry.fileId) { it.copy(status = QueueItemStatus.SKIPPED) }
                            targetFactory.deletePartialForKey(entry.name, entry.category, entry.sizeBytes)
                            completedOrDoneCount.incrementAndGet()
                            emitProgress(true)
                            if (session.dataChannels.size > 1) {
                                break
                            }
                        }

                        activeStreamByFileId[entry.fileId] = channel
                        var perFileReceivedBytes = trustedResume
                        updateQueueItem(entry.fileId) {
                            it.copy(
                                status = QueueItemStatus.ACTIVE,
                                bytesTransferred = perFileReceivedBytes,
                            )
                        }
                        emitProgress(true)

                        val target = targetFactory.createOrResumeTarget(
                            fileId = entry.fileId,
                            fileName = entry.name,
                            mimeType = entry.mimeType,
                            category = entry.category,
                            expectedSizeBytes = entry.sizeBytes,
                            resumeOffset = trustedResume,
                        )
                        socketRegistry.registerIncompleteTarget(target)
                        activeTargetByFileId[entry.fileId] = target

                        try {
                            val computedCrc = fileTransfer.receiveFile(
                                fileId = entry.fileId,
                                socketChannel = channel,
                                targetHandle = target,
                                payloadLength = header.payloadLength,
                                chunkBytes = session.chunkBytes,
                                socketRegistry = socketRegistry,
                                pauseGate = isPaused,
                                isFileSkipped = { entry.fileId in skippedFileIds },
                                onBytesReceived = { delta ->
                                    sessionReceivedBytes.addAndGet(delta)
                                    perFileReceivedBytes = (perFileReceivedBytes + delta).coerceAtMost(entry.sizeBytes)
                                    updateQueueItem(entry.fileId) { it.copy(bytesTransferred = perFileReceivedBytes) }
                                    emitProgress(false)
                                },
                            )

                            trailerBuf.clear()
                            fileTransfer.readFully(channel, trailerBuf, socketRegistry)
                            val trailer = WireProtocol.decodeDataTrailer(trailerBuf)

                            if (trailer.crc32 != computedCrc) {
                                socketRegistry.unregisterTarget(target)
                                target.abortAndDelete()
                                updateQueueItem(entry.fileId) { it.copy(status = QueueItemStatus.CORRUPT_CHECKSUM) }
                                sendControlFrameSafe(
                                    session.controlSocket,
                                    ControlFrame.FileAck(
                                        fileId = entry.fileId,
                                        success = false,
                                        errorCode = ERROR_CORRUPT_CHECKSUM,
                                    ),
                                )
                                inlineAlert.set("Checksum mismatch for ${entry.name}; removed corrupt file.")
                                emitProgress(true)
                                continue
                            }

                            target.finalizeSuccess()
                            socketRegistry.unregisterTarget(target)
                            results.add(
                                ReceivedFileResult(
                                    fileId = entry.fileId,
                                    name = target.displayName,
                                    sizeBytes = entry.sizeBytes,
                                    mimeType = entry.mimeType,
                                    category = entry.category,
                                    uriString = target.uriString,
                                    directFilePath = target.directFilePath,
                                ),
                            )
                            updateQueueItem(entry.fileId) {
                                it.copy(
                                    status = QueueItemStatus.COMPLETED,
                                    bytesTransferred = entry.sizeBytes,
                                )
                            }
                            sendControlFrameSafe(
                                session.controlSocket,
                                ControlFrame.FileAck(fileId = entry.fileId, success = true),
                            )
                        } catch (_: FileSkippedException) {
                            socketRegistry.unregisterTarget(target)
                            runCatching { target.abortAndDelete() }
                            updateQueueItem(entry.fileId) { it.copy(status = QueueItemStatus.SKIPPED) }
                            if (session.dataChannels.size > 1) {
                                break
                            }
                        } catch (ex: Throwable) {
                            socketRegistry.unregisterTarget(target)
                            if (entry.fileId in skippedFileIds && session.dataChannels.size > 1) {
                                runCatching { target.abortAndDelete() }
                                updateQueueItem(entry.fileId) { it.copy(status = QueueItemStatus.SKIPPED) }
                                break
                            } else if (cancelTriggered.get()) {
                                runCatching { target.abortAndDelete() }
                            } else {
                                // Unexpected Wi-Fi drop or pause: preserve partial .part / MediaStore bytes!
                                runCatching { target.closePreservingPartial() }
                            }
                            throw ex
                        } finally {
                            activeStreamByFileId.remove(entry.fileId)
                            activeTargetByFileId.remove(entry.fileId)
                            completedOrDoneCount.incrementAndGet()
                            emitProgress(true)
                        }
                    }
                } finally {
                    socketRegistry.closeQuietly(channel)
                }
            }
        }

        try {
            workerJobs.joinAll()
            controlReaderJob.cancel()
            pauseMonitorJob.cancel()

            val (finalSnapshot, totalCount) = synchronized(queueLock) {
                queueItems.toList() to queueItems.size
            }
            val skippedCount = finalSnapshot.count { it.status == QueueItemStatus.SKIPPED }
            val corruptCount = finalSnapshot.count { it.status == QueueItemStatus.CORRUPT_CHECKSUM }
            val totalDoneBytes = preResumedBytes.get() + sessionReceivedBytes.get()

            val activeElapsedMs = (System.currentTimeMillis() - startTimeMs - pausedDurationMs.get()).coerceAtLeast(1L)
            val avgSpeed = (sessionReceivedBytes.get() * 1000L) / activeElapsedMs
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)

            _state.value = TransferSessionState.Completed(
                role = TransferRole.RECEIVER,
                completedFiles = results.size,
                totalFiles = totalCount,
                totalBytes = totalDoneBytes,
                averageSpeedBytesPerSec = avgSpeed,
                elapsedMillis = activeElapsedMs,
                receivedItems = results.toList(),
                skippedFiles = skippedCount,
                corruptFiles = corruptCount,
            )
        } finally {
            controlReaderJob.cancel()
            pauseMonitorJob.cancel()
        }
    }

    private fun handleLocalSkipEffects(fileId: Int) {
        activeTargetByFileId.remove(fileId)?.let { target ->
            socketRegistry.unregisterTarget(target)
            runCatching { target.abortAndDelete() }
        }
        // If multi-stream is active and fileId is mid-stream, close ONLY that stream channel.
        if (activeStreamByFileId.size > 1 || (activeStreamByFileId.containsKey(fileId) && _state.value.let {
                it is TransferSessionState.Transferring && it.activeStreams > 1
            })
        ) {
            activeStreamByFileId.remove(fileId)?.let { ch ->
                socketRegistry.closeQuietly(ch)
            }
        }
    }

    private suspend fun sendControlFrameOrThrow(socket: Socket, frame: ControlFrame) {
        withContext(dispatchers.io) {
            controlWriteMutex.withLock {
                WireProtocol.writeControlFrame(socket.getOutputStream(), frame)
            }
        }
    }

    private suspend fun sendControlFrameSafe(socket: Socket, frame: ControlFrame) {
        withContext(dispatchers.io) {
            runCatching {
                controlWriteMutex.withLock {
                    if (!socket.isClosed) {
                        WireProtocol.writeControlFrame(socket.getOutputStream(), frame)
                    }
                }
            }
        }
    }

    private interface SenderSessionRuntime {
        suspend fun enqueueFiles(newItems: List<OutgoingPayloadItem>): Boolean
    }

    private data class QueuedSendTask(
        val fileId: Int,
        val item: OutgoingPayloadItem,
        val resumeOffset: Long,
    )

    companion object {
        const val ERROR_INSUFFICIENT_STORAGE = "INSUFFICIENT_STORAGE"
        const val ERROR_CORRUPT_CHECKSUM = "CORRUPT_CHECKSUM"
        const val ERROR_SESSION_ENDED = "SESSION_ENDED"
        private const val PROGRESS_THROTTLE_MS = 100L

        fun selectPrimaryDisplayItem(items: List<TransferQueueItemState>): TransferQueueItemState? {
            return items.firstOrNull { it.status == QueueItemStatus.ACTIVE }
                ?: items.firstOrNull { it.status == QueueItemStatus.PENDING }
                ?: items.lastOrNull { it.status == QueueItemStatus.COMPLETED }
                ?: items.lastOrNull()
        }
    }
}
