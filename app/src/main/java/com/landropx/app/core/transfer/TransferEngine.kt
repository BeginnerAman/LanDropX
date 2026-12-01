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
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.storage.TransferRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Orchestrates single/batch active transfers over a PairedSession and guarantees
 * instant working Cancel (cancels coroutine Job + closes sockets + deletes incomplete targets).
 */
class TransferEngine(
    private val dispatchers: DispatcherProvider,
    private val socketRegistry: SocketRegistry,
    private val fileTransfer: ZeroCopyFileTransfer = ZeroCopyFileTransfer(),
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val _state = MutableStateFlow<TransferSessionState>(TransferSessionState.Idle)
    val state: StateFlow<TransferSessionState> = _state.asStateFlow()

    private val activeControlSocket = AtomicReference<java.net.Socket?>(null)
    private val activeRole = AtomicReference(TransferRole.SENDER)
    private val cancelTriggered = AtomicBoolean(false)
    @Volatile
    private var activeJob: Job? = null

    fun resetToIdle() {
        cancelTriggered.set(false)
        activeControlSocket.set(null)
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

    /**
     * Instant working cancel:
     * 1. Marks session cancelled.
     * 2. Sends best-effort non-blocking TRANSFER_CANCEL control frame.
     * 3. Cancels active coroutine Job.
     * 4. Closes every socket/channel/FD immediately so blocking I/O unblocks in <50ms.
     * 5. Deletes incomplete target files and updates UI state immediately.
     */
    fun cancelTransfer(reason: String = "Cancelled by user") {
        if (!cancelTriggered.compareAndSet(false, true)) return
        val role = activeRole.get()
        val control = activeControlSocket.get()
        activeJob?.cancel()

        scope.launch {
            // Unblock active data channels and delete incomplete targets immediately,
            // while giving control socket a brief non-blocking window to notify peer.
            socketRegistry.closeAllExcept(keep = control, deleteIncompleteTargets = true)
            if (control != null && !control.isClosed) {
                val notifyJob = launch {
                    runCatching {
                        WireProtocol.writeControlFrame(
                            control.getOutputStream(),
                            ControlFrame.TransferCancel(reason),
                        )
                    }
                }
                kotlinx.coroutines.delay(50L)
                notifyJob.cancel()
            }
            socketRegistry.closeQuietly(control)
        }

        _state.value = TransferSessionState.Cancelled(role = role, reason = reason)
    }

    private fun startSessionInternal(
        role: TransferRole,
        session: PairedSession,
        block: suspend () -> Unit,
    ) {
        activeJob?.cancel()
        cancelTriggered.set(false)
        activeRole.set(role)
        activeControlSocket.set(session.controlSocket)

        activeJob = scope.launch {
            try {
                block()
            } catch (_: CancellationException) {
                if (!cancelTriggered.get()) {
                    socketRegistry.closeAllImmediately(deleteIncompleteTargets = true)
                    _state.value = TransferSessionState.Cancelled(role, "Transfer cancelled")
                }
            } catch (ex: Throwable) {
                val cancelled = cancelTriggered.get() || socketRegistry.isCancelled
                socketRegistry.closeAllImmediately(deleteIncompleteTargets = true)
                if (cancelled) {
                    if (_state.value !is TransferSessionState.Cancelled) {
                        _state.value = TransferSessionState.Cancelled(role, "Cancelled")
                    }
                } else {
                    _state.value = TransferSessionState.Failed(
                        role = role,
                        message = ex.message?.ifBlank { null } ?: "Transfer connection lost",
                    )
                }
            } finally {
                activeControlSocket.set(null)
            }
        }
    }

    private suspend fun runSenderSession(
        session: PairedSession,
        items: List<OutgoingPayloadItem>,
        sourceOpener: (OutgoingPayloadItem) -> SourceFileHandle,
    ) {
        val manifest = items.mapIndexed { idx, item ->
            ManifestFileEntry(
                fileId = idx + 1,
                name = item.name,
                mimeType = item.mimeType,
                sizeBytes = item.sizeBytes,
                category = item.category,
            )
        }

        WireProtocol.writeControlFrame(
            session.controlSocket.getOutputStream(),
            ControlFrame.ManifestOffer(manifest),
        )

        val response = WireProtocol.readControlFrame(session.controlSocket.getInputStream())
        if (response is ControlFrame.TransferCancel) {
            cancelTriggered.set(true)
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
            _state.value = TransferSessionState.Cancelled(TransferRole.SENDER, response.reason)
            return
        }
        if (response !is ControlFrame.ManifestResponse || !response.accepted) {
            val msg = (response as? ControlFrame.ManifestResponse)?.errorCode ?: "Peer declined transfer"
            throw IOException(msg)
        }

        val remoteCancelWatcher = launchRemoteCancelWatcher(session, TransferRole.SENDER)
        val totalBatchBytes = items.sumOf { it.sizeBytes }
        val queue = items.mapIndexed { idx, item ->
            TransferQueueItemState(
                fileId = idx + 1,
                name = item.name,
                sizeBytes = item.sizeBytes,
                category = item.category,
                status = QueueItemStatus.PENDING,
            )
        }.toMutableList()

        val startTimeMs = System.currentTimeMillis()
        var totalSent = 0L
        var lastEmitMs = 0L
        var activeMode: TransferPathMode? = null

        try {
            for (index in items.indices) {
                val item = items[index]
                val fileId = index + 1
                queue[index] = queue[index].copy(status = QueueItemStatus.ACTIVE)

                var fileSent = 0L
                val emitProgress: (Boolean) -> Unit = { force ->
                    val now = System.currentTimeMillis()
                    if (force || now - lastEmitMs >= PROGRESS_THROTTLE_MS) {
                        lastEmitMs = now
                        val elapsedMs = (now - startTimeMs).coerceAtLeast(1L)
                        val speed = (totalSent * 1000L) / elapsedMs
                        val remainingBytes = (totalBatchBytes - totalSent).coerceAtLeast(0L)
                        val eta = if (speed > 0L) remainingBytes / speed else null
                        _state.value = TransferSessionState.Transferring(
                            role = TransferRole.SENDER,
                            peerName = session.peerDeviceName,
                            currentIndex = index + 1,
                            totalFiles = items.size,
                            currentFileName = item.name,
                            currentFileCategory = item.category,
                            currentFileBytesTransferred = fileSent,
                            currentFileTotalBytes = item.sizeBytes,
                            totalBytesTransferred = totalSent,
                            totalBatchBytes = totalBatchBytes,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            queueItems = queue.toList(),
                            activeTransferMode = activeMode,
                        )
                    }
                }

                emitProgress(true)
                val headerBuf = WireProtocol.encodeDataHeader(
                    DataFileHeader(fileId = fileId, offset = 0L, payloadLength = item.sizeBytes),
                )
                fileTransfer.writeFully(session.dataChannel, headerBuf, socketRegistry)

                sourceOpener(item).use { handle ->
                    activeMode = fileTransfer.sendFile(
                        sourceHandle = handle,
                        totalBytes = item.sizeBytes,
                        startOffset = 0L,
                        socketChannel = session.dataChannel,
                        chunkBytes = session.chunkBytes,
                        socketRegistry = socketRegistry,
                        onModeSelected = { mode -> activeMode = mode },
                        onBytesSent = { delta ->
                            fileSent += delta
                            totalSent += delta
                            emitProgress(false)
                        },
                    )
                }

                val trailerBuf = WireProtocol.encodeDataTrailer(DataFileTrailer(crc32 = 0L))
                fileTransfer.writeFully(session.dataChannel, trailerBuf, socketRegistry)

                queue[index] = queue[index].copy(status = QueueItemStatus.COMPLETED)
                emitProgress(true)
            }

            WireProtocol.writeControlFrame(
                session.controlSocket.getOutputStream(),
                ControlFrame.SessionComplete(completedCount = items.size, totalBytes = totalSent),
            )
            remoteCancelWatcher.cancel()
            val elapsedMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)
            val avgSpeed = (totalSent * 1000L) / elapsedMs
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
            _state.value = TransferSessionState.Completed(
                role = TransferRole.SENDER,
                completedFiles = items.size,
                totalFiles = items.size,
                totalBytes = totalSent,
                averageSpeedBytesPerSec = avgSpeed,
                elapsedMillis = elapsedMs,
            )
        } finally {
            remoteCancelWatcher.cancel()
        }
    }

    private suspend fun runReceiverSession(
        session: PairedSession,
        targetFactory: TargetFileFactory,
    ) {
        val offerFrame = WireProtocol.readControlFrame(session.controlSocket.getInputStream())
        if (offerFrame is ControlFrame.TransferCancel) {
            cancelTriggered.set(true)
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = true)
            _state.value = TransferSessionState.Cancelled(TransferRole.RECEIVER, offerFrame.reason)
            return
        }
        if (offerFrame !is ControlFrame.ManifestOffer) {
            throw IOException("Expected MANIFEST_OFFER from sender")
        }

        val entries = offerFrame.files
        WireProtocol.writeControlFrame(
            session.controlSocket.getOutputStream(),
            ControlFrame.ManifestResponse(
                accepted = true,
                errorCode = "",
                requiredBytes = entries.sumOf { it.sizeBytes },
                availableBytes = Long.MAX_VALUE,
            ),
        )

        val remoteCancelWatcher = launchRemoteCancelWatcher(session, TransferRole.RECEIVER)
        val totalBatchBytes = entries.sumOf { it.sizeBytes }
        val queue = entries.map {
            TransferQueueItemState(
                fileId = it.fileId,
                name = it.name,
                sizeBytes = it.sizeBytes,
                category = it.category,
                status = QueueItemStatus.PENDING,
            )
        }.toMutableList()
        val results = ArrayList<ReceivedFileResult>(entries.size)

        val headerBuf = ByteBuffer.allocate(WireProtocol.DATA_HEADER_SIZE_BYTES)
        val trailerBuf = ByteBuffer.allocate(WireProtocol.DATA_TRAILER_SIZE_BYTES)
        val startTimeMs = System.currentTimeMillis()
        var totalReceived = 0L
        var lastEmitMs = 0L

        try {
            for (index in entries.indices) {
                val entry = entries[index]
                queue[index] = queue[index].copy(status = QueueItemStatus.ACTIVE)

                headerBuf.clear()
                fileTransfer.readFully(session.dataChannel, headerBuf, socketRegistry)
                val header = WireProtocol.decodeDataHeader(headerBuf)
                if (header.fileId != entry.fileId || header.payloadLength != entry.sizeBytes) {
                    throw IOException("File stream mismatch for ${entry.name}")
                }

                val target = targetFactory.createTarget(
                    fileId = entry.fileId,
                    fileName = entry.name,
                    mimeType = entry.mimeType,
                    category = entry.category,
                )
                socketRegistry.registerIncompleteTarget(target)

                var fileReceived = 0L
                val emitProgress: (Boolean) -> Unit = { force ->
                    val now = System.currentTimeMillis()
                    if (force || now - lastEmitMs >= PROGRESS_THROTTLE_MS) {
                        lastEmitMs = now
                        val elapsedMs = (now - startTimeMs).coerceAtLeast(1L)
                        val speed = (totalReceived * 1000L) / elapsedMs
                        val remainingBytes = (totalBatchBytes - totalReceived).coerceAtLeast(0L)
                        val eta = if (speed > 0L) remainingBytes / speed else null
                        _state.value = TransferSessionState.Transferring(
                            role = TransferRole.RECEIVER,
                            peerName = session.peerDeviceName,
                            currentIndex = index + 1,
                            totalFiles = entries.size,
                            currentFileName = entry.name,
                            currentFileCategory = entry.category,
                            currentFileBytesTransferred = fileReceived,
                            currentFileTotalBytes = entry.sizeBytes,
                            totalBytesTransferred = totalReceived,
                            totalBatchBytes = totalBatchBytes,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            queueItems = queue.toList(),
                        )
                    }
                }

                try {
                    emitProgress(true)
                    fileTransfer.receiveFile(
                        socketChannel = session.dataChannel,
                        targetHandle = target,
                        payloadLength = header.payloadLength,
                        chunkBytes = session.chunkBytes,
                        socketRegistry = socketRegistry,
                        onBytesReceived = { delta ->
                            fileReceived += delta
                            totalReceived += delta
                            emitProgress(false)
                        },
                    )
                    trailerBuf.clear()
                    fileTransfer.readFully(session.dataChannel, trailerBuf, socketRegistry)
                    WireProtocol.decodeDataTrailer(trailerBuf)

                    target.finalizeSuccess()
                    socketRegistry.unregisterTarget(target)
                } catch (t: Throwable) {
                    socketRegistry.unregisterTarget(target)
                    runCatching { target.abortAndDelete() }
                    throw t
                }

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
                queue[index] = queue[index].copy(status = QueueItemStatus.COMPLETED)
                emitProgress(true)
            }

            remoteCancelWatcher.cancel()
            val elapsedMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)
            val avgSpeed = (totalReceived * 1000L) / elapsedMs
            socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
            _state.value = TransferSessionState.Completed(
                role = TransferRole.RECEIVER,
                completedFiles = results.size,
                totalFiles = entries.size,
                totalBytes = totalReceived,
                averageSpeedBytesPerSec = avgSpeed,
                elapsedMillis = elapsedMs,
                receivedItems = results,
            )
        } finally {
            remoteCancelWatcher.cancel()
        }
    }

    private fun launchRemoteCancelWatcher(
        session: PairedSession,
        role: TransferRole,
    ): Job = scope.launch {
        try {
            while (!socketRegistry.isCancelled) {
                val frame = WireProtocol.readControlFrame(session.controlSocket.getInputStream())
                if (frame is ControlFrame.TransferCancel) {
                    cancelTriggered.set(true)
                    socketRegistry.closeAllImmediately(deleteIncompleteTargets = role == TransferRole.RECEIVER)
                    _state.value = TransferSessionState.Cancelled(role = role, reason = frame.reason)
                    break
                } else if (frame is ControlFrame.SessionComplete) {
                    break
                }
            }
        } catch (_: Throwable) {
            // Normal socket close at session completion or local cancel.
        }
    }

    companion object {
        private const val PROGRESS_THROTTLE_MS = 100L
    }
}
