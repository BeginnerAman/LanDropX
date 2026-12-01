package com.landropx.platform.transfer

import com.landropx.data.TrustedDeviceRepository
import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.TransferFileType
import com.landropx.engine.model.TransferSummary
import com.landropx.engine.protocol.ControlMessage
import com.landropx.engine.protocol.ProgressThrottler
import com.landropx.engine.protocol.ProtocolManifestItem
import com.landropx.engine.protocol.TransferProtocol
import com.landropx.engine.trust.TrustedDeviceCodec
import com.landropx.engine.trust.TrustedDeviceRecord
import com.landropx.platform.network.LocalNetworkManager
import com.landropx.platform.storage.InboundFileTarget
import com.landropx.platform.storage.OutboundFile
import com.landropx.platform.storage.ResumablePartHandle
import com.landropx.platform.storage.StorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

interface TransferSessionCallbacks {
    fun onTransferStarted(initial: ActiveTransferState)
    fun onTransferProgress(state: ActiveTransferState)
    fun onTransferFinished(summary: TransferSummary)
    fun onTransferFailed(message: String)
    fun onIncomingTextReceived(senderName: String, body: String)
    fun onTransferInterrupted(
        peerId: String,
        peerName: String,
        remainingFiles: List<OutboundFile>,
        reason: String
    ) {}
}

/**
 * Coroutine TCP engine for Phone-to-Phone file & text transfer using bounded chunk streams.
 */
class TcpTransferEngine(
    private val networkManager: LocalNetworkManager,
    private val storageManager: StorageManager,
    private val trustedRepo: TrustedDeviceRepository
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)
    @Volatile
    private var activeSocket: Socket? = null
    private val resumableReceiveMap = LinkedHashMap<String, ResumablePartHandle>()

    @Synchronized
    private fun putResumableHandle(key: String, handle: ResumablePartHandle) {
        resumableReceiveMap[key] = handle
        while (resumableReceiveMap.size > 16) {
            val eldestKey = resumableReceiveMap.entries.firstOrNull()?.key ?: break
            val removed = resumableReceiveMap.remove(eldestKey)
            if (removed != null) storageManager.discardResumableHandle(removed)
        }
    }

    @Synchronized
    private fun takeResumableHandle(key: String): ResumablePartHandle? = resumableReceiveMap.remove(key)

    @Synchronized
    fun clearResumableHandlesForPeer(peerId: String) {
        val prefix = "$peerId:"
        val iter = resumableReceiveMap.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.key.startsWith(prefix)) {
                storageManager.discardResumableHandle(entry.value)
                iter.remove()
            }
        }
    }

    var boundPort: Int = TransferProtocol.DEFAULT_TCP_PORT
        private set

    fun startListening(
        scope: CoroutineScope,
        localDeviceId: String,
        localDeviceName: String,
        callbacks: TransferSessionCallbacks
    ): Int {
        stopListening()
        val server = bindServerSocketWithFallback(TransferProtocol.DEFAULT_TCP_PORT..47835)
        serverSocket = server
        boundPort = server.localPort

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                launch(Dispatchers.IO) {
                    handleIncomingClient(client, localDeviceId, localDeviceName, callbacks)
                }
            }
        }
        return boundPort
    }

    fun stopListening() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun cancelActiveTransfer() {
        cancelFlag.set(true)
        runCatching { activeSocket?.close() }
    }

    suspend fun sendFiles(
        host: String,
        port: Int,
        localDeviceId: String,
        localDeviceName: String,
        files: List<OutboundFile>,
        callbacks: TransferSessionCallbacks,
        knownPeerId: String? = null,
        knownP2pAddress: String? = null
    ) = withContext(Dispatchers.IO) {
        if (files.isEmpty()) return@withContext
        cancelFlag.set(false)
        val snap = networkManager.snapshot()
        val chunkSize = snap.recommendedChunkBytes
        val baseModeLabel = snap.linkStatus.label.substringBefore(" ·")

        val socket = Socket()
        activeSocket = socket
        var completedBytes = 0L
        var completedFiles = 0
        var acksReceived = 0
        val totalBatchBytes = files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val throttler = ProgressThrottler(totalBatchBytes)
        var peerDisplayName = host
        var peerDeviceId = knownPeerId.orEmpty()
        val authProof = if (!knownPeerId.isNullOrBlank()) trustedRepo.computeProofForPeer(knownPeerId) else ""
        val requestedPairToken = if (authProof.isBlank()) TrustedDeviceCodec.generateRandomToken(16) else ""

        try {
            networkManager.bindToLocalWifi(socket, host)
            socket.soTimeout = 30_000
            socket.tcpNoDelay = true
            socket.setPerformancePreferences(0, 1, 2)
            runCatching { socket.trafficClass = 0x08 }
            socket.sendBufferSize = snap.socketBufferBytes
            socket.receiveBufferSize = snap.socketBufferBytes
            socket.connect(InetSocketAddress(host, port), 8_000)

            val inp = BufferedInputStream(socket.getInputStream(), chunkSize)
            val out = BufferedOutputStream(socket.getOutputStream(), chunkSize)

            TransferProtocol.writeControlMessage(
                out,
                ControlMessage.Hello(
                    deviceId = localDeviceId,
                    deviceName = localDeviceName,
                    authProof = authProof,
                    requestedPairToken = requestedPairToken
                )
            )
            val peerHello = TransferProtocol.readControlMessage(inp)
            if (peerHello is ControlMessage.Hello) {
                peerDisplayName = peerHello.deviceName
                if (peerHello.deviceId.isNotBlank()) peerDeviceId = peerHello.deviceId
            }

            val manifestItems = files.map {
                ProtocolManifestItem(it.id, it.name, it.sizeBytes, it.mimeType)
            }
            TransferProtocol.writeControlMessage(out, ControlMessage.Manifest(manifestItems))

            val accept = TransferProtocol.readControlMessage(inp)
            if (accept !is ControlMessage.Accept || !accept.accepted) {
                val reason = (accept as? ControlMessage.Accept)?.reason?.ifBlank { "Rejected by peer" }
                    ?: "Unexpected peer response"
                callbacks.onTransferFailed(reason)
                return@withContext
            }

            val modeLabel = if (accept.trustedReconnect || authProof.isNotBlank()) {
                "Trusted Reconnect"
            } else {
                baseModeLabel
            }

            val tokenToPersist = accept.issuedPairToken.ifBlank {
                trustedRepo.findById(peerDeviceId)?.authToken.orEmpty()
            }

            val perFileOffsets = files.map { file ->
                (accept.resumeOffsets[file.id] ?: 0L).coerceIn(0L, file.sizeBytes)
            }
            completedBytes = perFileOffsets.sum()

            files.forEachIndexed { index, file ->
                if (cancelFlag.get()) throw CancellationException("Cancelled")
                val resumeOffset = perFileOffsets[index]
                val remainingForFile = (file.sizeBytes - resumeOffset).coerceAtLeast(0L)
                val initial = ActiveTransferState(
                    peerName = peerDisplayName,
                    modeLabel = modeLabel,
                    fileName = file.name,
                    fileType = file.fileType,
                    currentFileIndex = index + 1,
                    totalFiles = files.size,
                    bytesTransferred = completedBytes,
                    totalBytes = totalBatchBytes,
                    speedBytesPerSec = 0L,
                    remainingSeconds = 0L
                )
                if (index == 0) {
                    callbacks.onTransferStarted(initial)
                } else {
                    callbacks.onTransferProgress(initial)
                }

                val stream = storageManager.openOutboundStream(file)
                    ?: throw IOException("Cannot open ${file.name}")

                stream.use { src ->
                    if (resumeOffset > 0L) {
                        seekOutboundStream(src, resumeOffset)
                    }
                    val written = TransferProtocol.writeFileStream(
                        out = out,
                        fileStream = src,
                        totalBytes = remainingForFile,
                        chunkSize = chunkSize,
                        shouldCancel = { cancelFlag.get() },
                        onChunkCopied = { delta ->
                            completedBytes += delta
                            throttler.onProgress(completedBytes)?.let { metrics ->
                                callbacks.onTransferProgress(
                                    ActiveTransferState(
                                        peerName = peerDisplayName,
                                        modeLabel = modeLabel,
                                        fileName = file.name,
                                        fileType = file.fileType,
                                        currentFileIndex = index + 1,
                                        totalFiles = files.size,
                                        bytesTransferred = metrics.bytesTransferred,
                                        totalBytes = totalBatchBytes,
                                        speedBytesPerSec = metrics.speedBytesPerSec,
                                        remainingSeconds = metrics.remainingSeconds
                                    )
                                )
                            }
                        }
                    )
                    if (written != remainingForFile) {
                        throw IOException("Incomplete write for ${file.name}")
                    }
                }

                // Drain any available pipelined file ACKs without stalling the stream
                while (acksReceived <= index && inp.available() > 0) {
                    val ack = TransferProtocol.readControlMessage(inp)
                    if (ack !is ControlMessage.FileAck || !ack.success) {
                        throw IOException("Peer failed to commit file #${acksReceived + 1}")
                    }
                    acksReceived++
                    completedFiles++
                }
            }

            while (acksReceived < files.size) {
                if (cancelFlag.get()) throw CancellationException("Cancelled")
                val ack = TransferProtocol.readControlMessage(inp)
                if (ack !is ControlMessage.FileAck || !ack.success) {
                    throw IOException("Peer failed to commit file #${acksReceived + 1}")
                }
                acksReceived++
                completedFiles++
            }

            TransferProtocol.writeControlMessage(out, ControlMessage.Done)
            if (peerDeviceId.isNotBlank() && tokenToPersist.isNotBlank()) {
                val prevP2p = trustedRepo.findById(peerDeviceId)?.p2pAddress
                trustedRepo.saveOrUpdateTrusted(
                    TrustedDeviceRecord(
                        deviceId = peerDeviceId,
                        name = peerDisplayName,
                        authToken = tokenToPersist,
                        lastIp = host,
                        lastPort = port,
                        lastSeenMs = System.currentTimeMillis(),
                        p2pAddress = knownP2pAddress ?: prevP2p
                    )
                )
            }
            val elapsed = throttler.elapsedSeconds()
            callbacks.onTransferFinished(
                TransferSummary(
                    peerName = peerDisplayName,
                    totalFiles = completedFiles,
                    totalBytes = completedBytes,
                    elapsedSeconds = elapsed,
                    averageSpeedBytesPerSec = completedBytes / elapsed,
                    wasPartial = false,
                    containsSingleApk = files.size == 1 && files.first().fileType == TransferFileType.APK
                )
            )
        } catch (t: Throwable) {
            if (cancelFlag.get() || t is CancellationException) {
                runCatching {
                    TransferProtocol.writeControlMessage(socket.getOutputStream(), ControlMessage.Cancel())
                }
                val elapsed = throttler.elapsedSeconds()
                callbacks.onTransferFinished(
                    TransferSummary(
                        peerName = peerDisplayName,
                        totalFiles = completedFiles,
                        totalBytes = completedBytes,
                        elapsedSeconds = elapsed,
                        averageSpeedBytesPerSec = completedBytes / elapsed,
                        wasPartial = true
                    )
                )
            } else {
                val reason = t.message ?: "Transfer failed"
                val remaining = files.drop(acksReceived.coerceIn(0, files.size))
                if (peerDeviceId.isNotBlank() && remaining.isNotEmpty()) {
                    callbacks.onTransferInterrupted(peerDeviceId, peerDisplayName, remaining, reason)
                }
                callbacks.onTransferFailed(reason)
            }
        } finally {
            activeSocket = null
            runCatching { socket.close() }
        }
    }

    suspend fun sendTextNote(
        host: String,
        port: Int,
        localDeviceId: String,
        localDeviceName: String,
        body: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val socket = Socket()
            socket.use { sock ->
                networkManager.bindToLocalWifi(sock)
                sock.soTimeout = 10_000
                sock.connect(InetSocketAddress(host, port), 5_000)
                val inp = BufferedInputStream(sock.getInputStream(), 8 * 1024)
                val out = BufferedOutputStream(sock.getOutputStream(), 8 * 1024)
                TransferProtocol.writeControlMessage(out, ControlMessage.Hello(localDeviceId, localDeviceName))
                TransferProtocol.readControlMessage(inp)
                TransferProtocol.writeControlMessage(out, ControlMessage.TextNote(localDeviceName, body))
                TransferProtocol.readControlMessage(inp)
                TransferProtocol.writeControlMessage(out, ControlMessage.Done)
            }
            Unit
        }
    }

    private fun handleIncomingClient(
        socket: Socket,
        localDeviceId: String,
        localDeviceName: String,
        callbacks: TransferSessionCallbacks
    ) {
        activeSocket = socket
        cancelFlag.set(false)
        val snap = networkManager.snapshot()
        val chunkSize = snap.recommendedChunkBytes
        val baseModeLabel = snap.linkStatus.label.substringBefore(" ·")

        var currentTarget: InboundFileTarget? = null
        var currentResumeKey: String? = null
        val preOpenedTargets = LinkedHashMap<Int, InboundFileTarget>()
        val peerIp = socket.inetAddress?.hostAddress
        var peerName = peerIp ?: "Peer"
        var totalBatchBytes = 0L
        var completedBytes = 0L
        var completedFiles = 0
        var throttler = ProgressThrottler(0L)

        try {
            socket.soTimeout = 30_000
            socket.tcpNoDelay = true
            socket.setPerformancePreferences(0, 1, 2)
            runCatching { socket.trafficClass = 0x08 }
            socket.receiveBufferSize = snap.socketBufferBytes
            socket.sendBufferSize = snap.socketBufferBytes
            val inp = BufferedInputStream(socket.getInputStream(), chunkSize)
            val out = BufferedOutputStream(socket.getOutputStream(), chunkSize)

            val first = TransferProtocol.readControlMessage(inp)
            if (first !is ControlMessage.Hello) return
            peerName = first.deviceName
            val peerId = first.deviceId
            val isTrustedReconnect = trustedRepo.verifyIncomingPeer(peerId, first.authProof)
            val modeLabel = if (isTrustedReconnect) "Trusted Reconnect" else baseModeLabel
            TransferProtocol.writeControlMessage(out, ControlMessage.Hello(localDeviceId, localDeviceName))

            val payloadMsg = TransferProtocol.readControlMessage(inp)
            when (payloadMsg) {
                is ControlMessage.TextNote -> {
                    callbacks.onIncomingTextReceived(payloadMsg.senderName, payloadMsg.body)
                    TransferProtocol.writeControlMessage(out, ControlMessage.FileAck(0, true))
                    if (isTrustedReconnect) {
                        trustedRepo.saveOrUpdateTrusted(
                            TrustedDeviceRecord(
                                deviceId = peerId,
                                name = peerName,
                                authToken = trustedRepo.findById(peerId)?.authToken.orEmpty(),
                                lastIp = peerIp,
                                lastPort = boundPort,
                                lastSeenMs = System.currentTimeMillis()
                            )
                        )
                    }
                    return
                }
                is ControlMessage.Manifest -> {
                    val items = payloadMsg.items
                    if (items.isEmpty()) {
                        TransferProtocol.writeControlMessage(out, ControlMessage.Accept(false, "Empty manifest"))
                        return
                    }
                    totalBatchBytes = items.sumOf { it.size.coerceAtLeast(0L) }
                    throttler = ProgressThrottler(totalBatchBytes)
                    val issuedToken = if (!isTrustedReconnect && first.requestedPairToken.isNotBlank()) {
                        first.requestedPairToken
                    } else {
                        ""
                    }
                    val resumeOffsets = LinkedHashMap<String, Long>()
                    if (peerId.isNotBlank()) {
                        items.forEachIndexed { idx, item ->
                            val key = "$peerId:${item.id}:${item.size}"
                            val existingHandle = takeResumableHandle(key)
                            if (existingHandle != null && item.id.isNotBlank()) {
                                val reopened = runCatching {
                                    storageManager.openInboundTarget(item.name, item.mime, existingHandle)
                                }.getOrNull()
                                val verified = reopened?.initialBytesWritten ?: 0L
                                if (reopened != null && verified > 0L && verified < item.size) {
                                    preOpenedTargets[idx] = reopened
                                    resumeOffsets[item.id] = verified
                                } else {
                                    runCatching { reopened?.abort() }
                                }
                            }
                        }
                    }
                    completedBytes = resumeOffsets.values.sum()

                    TransferProtocol.writeControlMessage(
                        out,
                        ControlMessage.Accept(
                            accepted = true,
                            trustedReconnect = isTrustedReconnect,
                            issuedPairToken = issuedToken,
                            resumeOffsets = resumeOffsets
                        )
                    )

                    items.forEachIndexed { index, item ->
                        if (cancelFlag.get()) throw CancellationException("Cancelled")
                        val fileType = TransferFileType.fromFileName(item.name)
                        val initial = ActiveTransferState(
                            peerName = peerName,
                            modeLabel = modeLabel,
                            fileName = item.name,
                            fileType = fileType,
                            currentFileIndex = index + 1,
                            totalFiles = items.size,
                            bytesTransferred = completedBytes,
                            totalBytes = totalBatchBytes,
                            speedBytesPerSec = 0L,
                            remainingSeconds = 0L
                        )
                        if (index == 0) {
                            callbacks.onTransferStarted(initial)
                        } else {
                            callbacks.onTransferProgress(initial)
                        }

                        val resumeKey = if (peerId.isNotBlank() && item.id.isNotBlank()) {
                            "$peerId:${item.id}:${item.size}"
                        } else {
                            null
                        }
                        val target = preOpenedTargets.remove(index)
                            ?: storageManager.openInboundTarget(item.name, item.mime)
                        currentTarget = target
                        currentResumeKey = resumeKey
                        TransferProtocol.readFileStream(
                            inp = inp,
                            dest = target.outputStream,
                            chunkSize = chunkSize,
                            shouldCancel = { cancelFlag.get() },
                            onChunkCopied = { delta ->
                                completedBytes += delta
                                throttler.onProgress(completedBytes)?.let { metrics ->
                                    callbacks.onTransferProgress(
                                        ActiveTransferState(
                                            peerName = peerName,
                                            modeLabel = modeLabel,
                                            fileName = item.name,
                                            fileType = fileType,
                                            currentFileIndex = index + 1,
                                            totalFiles = items.size,
                                            bytesTransferred = metrics.bytesTransferred,
                                            totalBytes = totalBatchBytes,
                                            speedBytesPerSec = metrics.speedBytesPerSec,
                                            remainingSeconds = metrics.remainingSeconds
                                        )
                                    )
                                }
                            }
                        )
                        target.commit()
                        currentTarget = null
                        currentResumeKey = null
                        completedFiles++
                        TransferProtocol.writeControlMessage(out, ControlMessage.FileAck(index, true))
                    }

                    val tokenToSave = if (isTrustedReconnect) {
                        trustedRepo.findById(peerId)?.authToken.orEmpty()
                    } else {
                        issuedToken
                    }
                    if (peerId.isNotBlank() && tokenToSave.isNotBlank()) {
                        trustedRepo.saveOrUpdateTrusted(
                            TrustedDeviceRecord(
                                deviceId = peerId,
                                name = peerName,
                                authToken = tokenToSave,
                                lastIp = peerIp,
                                lastPort = boundPort,
                                lastSeenMs = System.currentTimeMillis()
                            )
                        )
                    }

                    val elapsed = throttler.elapsedSeconds()
                    callbacks.onTransferFinished(
                        TransferSummary(
                            peerName = peerName,
                            totalFiles = completedFiles,
                            totalBytes = completedBytes,
                            elapsedSeconds = elapsed,
                            averageSpeedBytesPerSec = completedBytes / elapsed,
                            wasPartial = false,
                            containsSingleApk = items.size == 1 &&
                                TransferFileType.fromFileName(items.first().name) == TransferFileType.APK
                        )
                    )
                }
                else -> return
            }
        } catch (t: Throwable) {
            preOpenedTargets.values.forEach { runCatching { it.abort() } }
            preOpenedTargets.clear()
            val explicitCancel = cancelFlag.get() || t is CancellationException
            if (explicitCancel) {
                runCatching { currentTarget?.abort() }
            } else {
                val target = currentTarget
                val key = currentResumeKey
                if (target != null && !key.isNullOrBlank()) {
                    val saved = runCatching { target.pauseForResume() }.getOrNull()
                    if (saved != null) {
                        putResumableHandle(key, saved)
                    } else {
                        runCatching { target.abort() }
                    }
                } else {
                    runCatching { target?.abort() }
                }
            }
            if (totalBatchBytes > 0L && explicitCancel) {
                val elapsed = throttler.elapsedSeconds()
                callbacks.onTransferFinished(
                    TransferSummary(
                        peerName = peerName,
                        totalFiles = completedFiles,
                        totalBytes = completedBytes,
                        elapsedSeconds = elapsed,
                        averageSpeedBytesPerSec = completedBytes / elapsed,
                        wasPartial = true
                    )
                )
            } else if (totalBatchBytes > 0L) {
                callbacks.onTransferFailed(t.message ?: "Receive failed")
            }
        } finally {
            activeSocket = null
            runCatching { socket.close() }
        }
    }

    private fun seekOutboundStream(stream: InputStream, offset: Long) {
        if (offset <= 0L) return
        if (stream is FileInputStream) {
            stream.channel.position(offset)
            return
        }
        var remaining = offset
        val scratch = ByteArray(64 * 1024)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (n <= 0) break
                remaining -= n
            }
        }
    }

    private fun bindServerSocketWithFallback(range: IntRange): ServerSocket {
        for (port in range) {
            val attempt = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    receiveBufferSize = 2 * 1024 * 1024
                    bind(InetSocketAddress(port))
                }
            }.getOrNull()
            if (attempt != null) return attempt
        }
        return ServerSocket(0)
    }
}
