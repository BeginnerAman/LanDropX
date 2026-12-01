package com.landropx.platform.transfer

import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.TransferFileType
import com.landropx.engine.model.TransferSummary
import com.landropx.engine.protocol.ControlMessage
import com.landropx.engine.protocol.ProgressThrottler
import com.landropx.engine.protocol.ProtocolManifestItem
import com.landropx.engine.protocol.TransferProtocol
import com.landropx.platform.network.LocalNetworkManager
import com.landropx.platform.storage.InboundFileTarget
import com.landropx.platform.storage.OutboundFile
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
import java.io.IOException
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
}

/**
 * Coroutine TCP engine for Phone-to-Phone file & text transfer using bounded chunk streams.
 */
class TcpTransferEngine(
    private val networkManager: LocalNetworkManager,
    private val storageManager: StorageManager
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)
    @Volatile
    private var activeSocket: Socket? = null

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
        callbacks: TransferSessionCallbacks
    ) = withContext(Dispatchers.IO) {
        if (files.isEmpty()) return@withContext
        cancelFlag.set(false)
        val snap = networkManager.snapshot()
        val chunkSize = snap.recommendedChunkBytes
        val modeLabel = snap.linkStatus.label.substringBefore(" ·")

        val socket = Socket()
        activeSocket = socket
        var completedBytes = 0L
        var completedFiles = 0
        val totalBatchBytes = files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val throttler = ProgressThrottler(totalBatchBytes)
        var peerDisplayName = host

        try {
            networkManager.bindToLocalWifi(socket)
            socket.soTimeout = 30_000
            socket.sendBufferSize = chunkSize * 2
            socket.connect(InetSocketAddress(host, port), 8_000)

            val inp = BufferedInputStream(socket.getInputStream(), chunkSize)
            val out = BufferedOutputStream(socket.getOutputStream(), chunkSize)

            TransferProtocol.writeControlMessage(
                out,
                ControlMessage.Hello(localDeviceId, localDeviceName)
            )
            val peerHello = TransferProtocol.readControlMessage(inp)
            if (peerHello is ControlMessage.Hello) {
                peerDisplayName = peerHello.deviceName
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

            files.forEachIndexed { index, file ->
                if (cancelFlag.get()) throw CancellationException("Cancelled")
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
                    val written = TransferProtocol.writeFileStream(
                        out = out,
                        fileStream = src,
                        totalBytes = file.sizeBytes,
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
                    if (written != file.sizeBytes) {
                        throw IOException("Incomplete write for ${file.name}")
                    }
                }

                val ack = TransferProtocol.readControlMessage(inp)
                if (ack !is ControlMessage.FileAck || !ack.success) {
                    throw IOException("Peer failed to commit ${file.name}")
                }
                completedFiles++
            }

            TransferProtocol.writeControlMessage(out, ControlMessage.Done)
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
                callbacks.onTransferFailed(t.message ?: "Transfer failed")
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
        val modeLabel = snap.linkStatus.label.substringBefore(" ·")

        var currentTarget: InboundFileTarget? = null
        var peerName = socket.inetAddress?.hostAddress ?: "Peer"
        var totalBatchBytes = 0L
        var completedBytes = 0L
        var completedFiles = 0
        var throttler = ProgressThrottler(0L)

        try {
            socket.soTimeout = 30_000
            socket.receiveBufferSize = chunkSize * 2
            val inp = BufferedInputStream(socket.getInputStream(), chunkSize)
            val out = BufferedOutputStream(socket.getOutputStream(), chunkSize)

            val first = TransferProtocol.readControlMessage(inp)
            if (first !is ControlMessage.Hello) return
            peerName = first.deviceName
            TransferProtocol.writeControlMessage(out, ControlMessage.Hello(localDeviceId, localDeviceName))

            val payloadMsg = TransferProtocol.readControlMessage(inp)
            when (payloadMsg) {
                is ControlMessage.TextNote -> {
                    callbacks.onIncomingTextReceived(payloadMsg.senderName, payloadMsg.body)
                    TransferProtocol.writeControlMessage(out, ControlMessage.FileAck(0, true))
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
                    TransferProtocol.writeControlMessage(out, ControlMessage.Accept(true))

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

                        val target = storageManager.openInboundTarget(item.name, item.mime)
                        currentTarget = target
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
                        completedFiles++
                        TransferProtocol.writeControlMessage(out, ControlMessage.FileAck(index, true))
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
            runCatching { currentTarget?.abort() }
            if (totalBatchBytes > 0L && (cancelFlag.get() || t is CancellationException)) {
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

    private fun bindServerSocketWithFallback(range: IntRange): ServerSocket {
        for (port in range) {
            val attempt = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
            }.getOrNull()
            if (attempt != null) return attempt
        }
        return ServerSocket(0)
    }
}
