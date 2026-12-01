package com.landropx.platform.server

import android.content.Context
import android.os.Build
import com.landropx.engine.http.ByteRangeResult
import com.landropx.engine.http.HttpEngine
import com.landropx.engine.http.HttpRequestHead
import com.landropx.engine.http.LaptopPairingManager
import com.landropx.engine.http.MultipartStreamParser
import com.landropx.engine.http.UploadPartSink
import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.SmartTextNote
import com.landropx.engine.model.TransferFileType
import com.landropx.engine.model.TransferSummary
import com.landropx.engine.protocol.ProgressThrottler
import com.landropx.engine.util.MiniJson
import com.landropx.platform.network.LocalNetworkManager
import com.landropx.platform.storage.OutboundFile
import com.landropx.platform.storage.StorageManager
import com.landropx.platform.transfer.TransferSessionCallbacks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

interface BrowserServerDelegate : TransferSessionCallbacks {
    fun sharedFiles(): List<OutboundFile>
    fun recentTexts(): List<SmartTextNote>
    fun onBrowserTextPosted(body: String)
    fun onClientCountChanged(activeClients: Int)
}

/**
 * Lightweight embedded coroutine HTTP/1.1 server for Zero-Install Laptop Browser Mode.
 * Binds to local Wi-Fi/Hotspot IPv4 on ports 8080..8099 and streams uploads/downloads with bounded RAM.
 */
class LaptopHttpServer(
    private val context: Context,
    private val networkManager: LocalNetworkManager,
    private val storageManager: StorageManager,
    private val pairingManager: LaptopPairingManager = LaptopPairingManager()
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var serverScope: CoroutineScope? = null
    private val activeClients = AtomicInteger(0)
    private val isTransferActive = AtomicBoolean(false)
    private val transferCancelFlag = AtomicBoolean(false)
    @Volatile
    private var activeTransferSocket: Socket? = null
    @Volatile
    private var activeTransferJob: Job? = null

    var boundUrl: String = ""
        private set
    var sessionPin: String = ""
        private set

    fun approveScannedLaptopQr(rawQr: String): Boolean = pairingManager.approveFromScannedQr(rawQr)

    fun start(
        scope: CoroutineScope,
        pin: String,
        delegate: BrowserServerDelegate
    ): String {
        stop()
        serverScope = scope
        sessionPin = pin
        val snap = networkManager.snapshot()
        val bindHost = snap.localAddress
        val server = bindHttpSocket(bindHost)
        serverSocket = server

        val displayIp = bindHost?.hostAddress ?: snap.linkStatus.localIp ?: "127.0.0.1"
        boundUrl = "http://$displayIp:${server.localPort}"

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                launch(Dispatchers.IO) {
                    val clientJob = coroutineContext[Job]
                    activeClients.incrementAndGet()
                    delegate.onClientCountChanged(activeClients.get())
                    try {
                        handleClient(client, delegate, clientJob)
                    } finally {
                        val remaining = (activeClients.decrementAndGet()).coerceAtLeast(0)
                        delegate.onClientCountChanged(remaining)
                        runCatching { client.close() }
                    }
                }
            }
        }
        return boundUrl
    }

    fun stop() {
        cancelActiveTransfer()
        acceptJob?.cancel()
        acceptJob = null
        serverScope = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeClients.set(0)
        pairingManager.clearAll()
        boundUrl = ""
    }

    fun cancelActiveTransfer(): Boolean {
        val hadActive = isTransferActive.compareAndSet(true, false) ||
            activeTransferSocket != null ||
            activeTransferJob != null
        transferCancelFlag.set(true)
        val sock = activeTransferSocket
        activeTransferSocket = null
        val job = activeTransferJob
        activeTransferJob = null
        job?.cancel()
        if (sock != null) {
            val scopeRef = serverScope
            if (scopeRef != null) {
                scopeRef.launch(Dispatchers.IO) { runCatching { sock.close() } }
            } else {
                runCatching { sock.close() }
            }
        }
        return hadActive
    }

    private fun beginTransferSession(socket: Socket, job: Job?) {
        transferCancelFlag.set(false)
        activeTransferSocket = socket
        activeTransferJob = job
        isTransferActive.set(true)
    }

    private fun endTransferSession(job: Job?) {
        if (activeTransferJob === job || job == null) {
            activeTransferJob = null
            activeTransferSocket = null
            isTransferActive.set(false)
        }
    }

    private fun handleClient(socket: Socket, delegate: BrowserServerDelegate, clientJob: Job?) {
        val snap = networkManager.snapshot()
        val ioBufBytes = snap.recommendedChunkBytes.coerceIn(64 * 1024, 512 * 1024)
        socket.soTimeout = 30_000
        socket.setPerformancePreferences(0, 1, 2)
        runCatching { socket.trafficClass = 0x08 }
        runCatching {
            socket.receiveBufferSize = snap.socketBufferBytes
            socket.sendBufferSize = snap.socketBufferBytes
        }
        val inp = BufferedInputStream(socket.getInputStream(), ioBufBytes)
        val out = BufferedOutputStream(socket.getOutputStream(), ioBufBytes)

        val head = try {
            HttpEngine.readRequestHead(inp) ?: return
        } catch (t: Throwable) {
            writeJson(out, 400, "Bad Request", mapOf("error" to (t.message ?: "Malformed HTTP")))
            return
        }

        if (head.method == "GET" && head.path == "/") {
            serveAssetHtml(out)
            return
        }

        if (head.method == "GET" && head.path == "/api/status") {
            writeJson(
                out,
                200,
                "OK",
                mapOf(
                    "deviceName" to Build.MODEL.orEmpty().ifBlank { "Android Device" },
                    "pinRequired" to sessionPin.isNotEmpty(),
                    "paired" to isAuthorized(head),
                    "sharedCount" to delegate.sharedFiles().size
                )
            )
            return
        }

        if (head.method == "POST" && head.path == "/api/pair/request") {
            val challenge = pairingManager.createChallenge()
            writeJson(
                out,
                200,
                "OK",
                mapOf(
                    "token" to challenge.token,
                    "qrPayload" to challenge.qrPayload
                )
            )
            return
        }

        if (head.method == "GET" && head.path == "/api/pair/status") {
            val token = head.queryParams["token"]
            writeJson(
                out,
                200,
                "OK",
                mapOf("approved" to pairingManager.isChallengeApproved(token))
            )
            return
        }

        if (head.method == "POST" && head.path == "/api/pair/confirm") {
            val token = head.queryParams["token"]
            val pin = head.header("x-landropx-pin") ?: head.queryParams["pin"] ?: ""
            val approved = (sessionPin.isNotEmpty() && pin == sessionPin) ||
                pairingManager.isChallengeApproved(token)
            writeJson(out, if (approved) 200 else 401, if (approved) "OK" else "Unauthorized", mapOf("approved" to approved))
            return
        }

        if (!isAuthorized(head)) {
            writeJson(out, 401, "Unauthorized", mapOf("error" to "Scan laptop QR on phone or enter 4-digit PIN"))
            return
        }

        when {
            head.method == "GET" && head.path == "/api/files" -> {
                val files = delegate.sharedFiles().map { file ->
                    mapOf(
                        "id" to file.id,
                        "name" to file.name,
                        "size" to file.sizeBytes,
                        "type" to file.fileType.name
                    )
                }
                writeJson(out, 200, "OK", mapOf("files" to files))
            }

            head.method == "GET" && head.path.startsWith("/api/download/") -> {
                val rawId = head.path.removePrefix("/api/download/")
                val id = runCatching { URLDecoder.decode(rawId, "UTF-8") }.getOrDefault(rawId)
                val item = delegate.sharedFiles().firstOrNull { it.id == id }
                if (item == null) {
                    writeJson(out, 404, "Not Found", mapOf("error" to "File not found"))
                } else {
                    streamDownload(socket, clientJob, out, head, item, delegate)
                }
            }

            head.method == "POST" && head.path == "/api/upload" -> {
                handleMultipartUpload(socket, clientJob, inp, out, head, delegate)
            }

            head.method == "GET" && head.path == "/api/text" -> {
                val list = delegate.recentTexts().take(30).map { note ->
                    mapOf(
                        "id" to note.id,
                        "sender" to note.senderName,
                        "body" to note.body,
                        "time" to note.timestampLabel
                    )
                }
                writeJson(out, 200, "OK", mapOf("notes" to list))
            }

            head.method == "POST" && head.path == "/api/text" -> {
                handleTextPost(inp, out, head, delegate)
            }

            else -> {
                writeJson(out, 404, "Not Found", mapOf("error" to "Endpoint not found"))
            }
        }
    }

    private fun isAuthorized(head: HttpRequestHead): Boolean {
        val token = head.header("x-landropx-token") ?: head.queryParams["token"]
        if (pairingManager.isChallengeApproved(token)) return true
        if (sessionPin.isEmpty()) return true
        val provided = head.header("x-landropx-pin") ?: head.queryParams["pin"] ?: ""
        return provided == sessionPin
    }

    private fun serveAssetHtml(out: OutputStream) {
        val htmlBytes = runCatching {
            context.assets.open("web/index.html").use { it.readBytes() }
        }.getOrElse {
            "<html><body><h1>LanDropX Web UI Missing</h1></body></html>".toByteArray(Charsets.UTF_8)
        }
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${htmlBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        out.write(htmlBytes)
        out.flush()
    }

    private fun streamDownload(
        socket: Socket,
        clientJob: Job?,
        out: OutputStream,
        head: HttpRequestHead,
        item: OutboundFile,
        delegate: BrowserServerDelegate
    ) {
        val totalSize = item.sizeBytes
        val range = HttpEngine.parseByteRange(head.header("range"), totalSize)
        if (range is ByteRangeResult.Unsatisfiable) {
            val hdr = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$totalSize\r\nConnection: close\r\n\r\n"
            out.write(hdr.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            return
        }

        val stream = storageManager.openOutboundStream(item)
        if (stream == null) {
            writeJson(out, 404, "Not Found", mapOf("error" to "Unable to open file stream"))
            return
        }

        val (start, endInclusive, statusLine) = when (range) {
            ByteRangeResult.Full -> Triple(0L, (totalSize - 1L).coerceAtLeast(0L), "200 OK")
            is ByteRangeResult.Partial -> Triple(range.start, range.endInclusive, "206 Partial Content")
            ByteRangeResult.Unsatisfiable -> return
        }
        val lengthToSend = if (totalSize == 0L) 0L else (endInclusive - start + 1L)
        val safeHeaderName = item.name.replace('"', '_')

        val header = buildString {
            append("HTTP/1.1 $statusLine\r\n")
            append("Content-Type: ${item.mimeType}\r\n")
            append("Content-Disposition: attachment; filename=\"$safeHeaderName\"\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (range is ByteRangeResult.Partial) {
                append("Content-Range: bytes $start-$endInclusive/$totalSize\r\n")
            }
            append("Content-Length: $lengthToSend\r\n")
            append("Connection: close\r\n\r\n")
        }

        val chunkSize = networkManager.snapshot().recommendedChunkBytes
        val throttler = ProgressThrottler(lengthToSend)
        beginTransferSession(socket, clientJob)
        delegate.onTransferStarted(
            ActiveTransferState(
                peerName = "Laptop Browser",
                modeLabel = "Browser Mode",
                fileName = item.name,
                fileType = item.fileType,
                currentFileIndex = 1,
                totalFiles = 1,
                bytesTransferred = 0L,
                totalBytes = lengthToSend,
                speedBytesPerSec = 0L,
                remainingSeconds = 0L
            )
        )

        var sent = 0L
        try {
            stream.use { src ->
                if (start > 0L) skipFully(src, start)
                out.write(header.toByteArray(Charsets.ISO_8859_1))

                val buffer = ByteArray(chunkSize)
                var remaining = lengthToSend
                while (remaining > 0L) {
                    if (transferCancelFlag.get() || clientJob?.isCancelled == true) {
                        throw CancellationException("Download cancelled by user")
                    }
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = src.read(buffer, 0, toRead)
                    if (read <= 0) break
                    if (transferCancelFlag.get() || clientJob?.isCancelled == true) {
                        throw CancellationException("Download cancelled by user")
                    }
                    out.write(buffer, 0, read)
                    remaining -= read
                    sent += read
                    throttler.onProgress(sent)?.let { metrics ->
                        delegate.onTransferProgress(
                            ActiveTransferState(
                                peerName = "Laptop Browser",
                                modeLabel = "Browser Mode",
                                fileName = item.name,
                                fileType = item.fileType,
                                currentFileIndex = 1,
                                totalFiles = 1,
                                bytesTransferred = metrics.bytesTransferred,
                                totalBytes = lengthToSend,
                                speedBytesPerSec = metrics.speedBytesPerSec,
                                remainingSeconds = metrics.remainingSeconds
                            )
                        )
                    }
                }
                out.flush()
                val elapsed = throttler.elapsedSeconds()
                delegate.onTransferFinished(
                    TransferSummary(
                        peerName = "Laptop Browser",
                        totalFiles = 1,
                        totalBytes = sent,
                        elapsedSeconds = elapsed,
                        averageSpeedBytesPerSec = sent / elapsed,
                        wasPartial = sent < lengthToSend
                    )
                )
            }
        } catch (t: Throwable) {
            val cancelled = transferCancelFlag.get() || clientJob?.isCancelled == true || t is CancellationException
            if (cancelled) {
                val elapsed = throttler.elapsedSeconds()
                delegate.onTransferFinished(
                    TransferSummary(
                        peerName = "Laptop Browser",
                        totalFiles = 0,
                        totalBytes = sent,
                        elapsedSeconds = elapsed,
                        averageSpeedBytesPerSec = sent / elapsed,
                        wasPartial = true
                    )
                )
            } else {
                delegate.onTransferFailed(t.message ?: "Download interrupted")
            }
        } finally {
            endTransferSession(clientJob)
        }
    }

    private fun handleMultipartUpload(
        socket: Socket,
        clientJob: Job?,
        inp: InputStream,
        out: OutputStream,
        head: HttpRequestHead,
        delegate: BrowserServerDelegate
    ) {
        val boundary = HttpEngine.extractMultipartBoundary(head.header("content-type"))
        if (boundary == null) {
            writeJson(out, 400, "Bad Request", mapOf("error" to "Missing multipart boundary"))
            return
        }
        val contentLength = head.header("content-length")?.toLongOrNull()
        val throttler = ProgressThrottler(contentLength ?: 0L)
        var currentName = "Upload"
        var started = false
        var uploadedBytes = 0L
        var activeSink: UploadPartSink? = null
        beginTransferSession(socket, clientJob)

        try {
            val parts = MultipartStreamParser.parse(
                input = inp,
                boundary = boundary,
                contentLength = contentLength,
                sinkFactory = { fileName, mime ->
                    currentName = fileName
                    if (!started) {
                        started = true
                        delegate.onTransferStarted(
                            ActiveTransferState(
                                peerName = "Laptop Browser",
                                modeLabel = "Browser Upload",
                                fileName = fileName,
                                fileType = TransferFileType.fromFileName(fileName),
                                currentFileIndex = 1,
                                totalFiles = 1,
                                bytesTransferred = 0L,
                                totalBytes = contentLength ?: 0L,
                                speedBytesPerSec = 0L,
                                remainingSeconds = 0L
                            )
                        )
                    }
                    storageManager.openInboundTarget(fileName, mime).also { activeSink = it }
                },
                onBytesProgress = { bytesRead ->
                    uploadedBytes = bytesRead
                    throttler.onProgress(bytesRead)?.let { metrics ->
                        delegate.onTransferProgress(
                            ActiveTransferState(
                                peerName = "Laptop Browser",
                                modeLabel = "Browser Upload",
                                fileName = currentName,
                                fileType = TransferFileType.fromFileName(currentName),
                                currentFileIndex = 1,
                                totalFiles = 1,
                                bytesTransferred = metrics.bytesTransferred,
                                totalBytes = contentLength ?: metrics.bytesTransferred,
                                speedBytesPerSec = metrics.speedBytesPerSec,
                                remainingSeconds = metrics.remainingSeconds
                            )
                        )
                    }
                },
                shouldCancel = { transferCancelFlag.get() || clientJob?.isCancelled == true }
            )

            activeSink = null
            val totalUploaded = parts.sumOf { it.bytesWritten }
            val elapsed = throttler.elapsedSeconds()
            if (parts.isNotEmpty()) {
                delegate.onTransferFinished(
                    TransferSummary(
                        peerName = "Laptop Browser",
                        totalFiles = parts.size,
                        totalBytes = totalUploaded,
                        elapsedSeconds = elapsed,
                        averageSpeedBytesPerSec = totalUploaded / elapsed,
                        wasPartial = false,
                        containsSingleApk = parts.size == 1 &&
                            TransferFileType.fromFileName(parts.first().fileName) == TransferFileType.APK
                    )
                )
            }
            writeJson(
                out,
                200,
                "OK",
                mapOf(
                    "uploaded" to parts.map {
                        mapOf("name" to it.fileName, "bytes" to it.bytesWritten)
                    }
                )
            )
        } catch (t: Throwable) {
            runCatching { activeSink?.abort() }
            val cancelled = transferCancelFlag.get() || clientJob?.isCancelled == true || t is CancellationException
            if (cancelled) {
                val elapsed = throttler.elapsedSeconds()
                delegate.onTransferFinished(
                    TransferSummary(
                        peerName = "Laptop Browser",
                        totalFiles = 0,
                        totalBytes = uploadedBytes,
                        elapsedSeconds = elapsed,
                        averageSpeedBytesPerSec = uploadedBytes / elapsed,
                        wasPartial = true
                    )
                )
            } else {
                delegate.onTransferFailed(t.message ?: "Upload failed")
                runCatching {
                    writeJson(out, 400, "Bad Request", mapOf("error" to (t.message ?: "Upload failed")))
                }
            }
        } finally {
            runCatching { activeSink?.abort() }
            endTransferSession(clientJob)
        }
    }

    private fun handleTextPost(
        inp: InputStream,
        out: OutputStream,
        head: HttpRequestHead,
        delegate: BrowserServerDelegate
    ) {
        val len = head.header("content-length")?.toIntOrNull()
        if (len == null || len <= 0 || len > 16_384) {
            writeJson(out, 400, "Bad Request", mapOf("error" to "Text payload must be 1..16384 bytes"))
            return
        }
        val bodyBytes = ByteArray(len)
        var readTotal = 0
        while (readTotal < len) {
            val n = inp.read(bodyBytes, readTotal, len - readTotal)
            if (n < 0) break
            readTotal += n
        }
        val rawJson = String(bodyBytes, 0, readTotal, Charsets.UTF_8)
        val parsed = runCatching { MiniJson.parseObject(rawJson, 16_384) }.getOrNull()
        val text = (parsed?.get("body") as? String)?.trim().orEmpty()
        if (text.isEmpty()) {
            writeJson(out, 400, "Bad Request", mapOf("error" to "Empty text body"))
            return
        }
        delegate.onBrowserTextPosted(text.take(16_384))
        writeJson(out, 200, "OK", mapOf("saved" to true))
    }

    private fun writeJson(out: OutputStream, code: Int, reason: String, body: Map<String, Any?>) {
        val bytes = MiniJson.stringify(body).toByteArray(Charsets.UTF_8)
        val hdr = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        out.write(bytes)
        out.flush()
    }

    private fun skipFully(inp: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val scratch = ByteArray(16 * 1024)
        while (remaining > 0L) {
            val skipped = inp.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = inp.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (read <= 0) break
                remaining -= read
            }
        }
    }

    private fun bindHttpSocket(localAddress: InetAddress?): ServerSocket {
        for (port in 8080..8099) {
            if (localAddress != null) {
                val bound = runCatching {
                    ServerSocket().apply {
                        reuseAddress = true
                        receiveBufferSize = 2 * 1024 * 1024
                        bind(InetSocketAddress(localAddress, port))
                    }
                }.getOrNull()
                if (bound != null) return bound
            }
            val anyBound = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    receiveBufferSize = 2 * 1024 * 1024
                    bind(InetSocketAddress(port))
                }
            }.getOrNull()
            if (anyBound != null) return anyBound
        }
        return ServerSocket(0)
    }
}
