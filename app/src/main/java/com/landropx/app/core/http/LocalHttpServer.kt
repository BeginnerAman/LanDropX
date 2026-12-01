package com.landropx.app.core.http

import androidx.compose.runtime.Immutable
import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.smarttext.SmartTextEntity
import com.landropx.app.core.smarttext.SmartTextEntityDetector
import com.landropx.app.core.smarttext.SmartTextSyncManager
import com.landropx.app.core.smarttext.TextPublishOutcome
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.PayloadCategoryClassifier
import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.storage.TargetFileHandle
import com.landropx.app.core.transfer.ReceivedFileResult
import com.landropx.app.core.transfer.TransferFormatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.BindException
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

@Immutable
data class LaptopActiveTransfer(
    val fileName: String,
    val isUploadToPhone: Boolean,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val formattedProgress: String,
    val formattedSpeed: String,
)

@Immutable
data class LaptopServerState(
    val isRunning: Boolean = false,
    val boundIp: String = "",
    val boundPort: Int = 0,
    val serverUrl: String = "",
    val pairingRequired: Boolean = false,
    val pendingPairingTokens: List<String> = emptyList(),
    val approvedSessionCount: Int = 0,
    val offeredFiles: List<OutgoingPayloadItem> = emptyList(),
    val receivedUploads: List<ReceivedFileResult> = emptyList(),
    val activeTransfer: LaptopActiveTransfer? = null,
    val lastError: String? = null,
)

/**
 * Custom lightweight coroutine HTTP/1.1 LAN server for Zero-Install Laptop Browser Mode.
 * Zero Ktor/Netty bloat; supports port auto-stepping (8080..8099), streaming multipart uploads
 * directly to storage (.part / MediaStore), Range 206 downloads, and offline Smart Text (/api/text).
 */
class LocalHttpServer(
    private val dispatchers: DispatcherProvider,
    private val deviceName: String,
    private val webUiHtmlProvider: () -> ByteArray,
    private val targetFactory: TargetFileFactory,
    private val sourceOpener: (OutgoingPayloadItem) -> SourceFileHandle,
    private val smartTextManager: SmartTextSyncManager,
    private val preferredPort: Int = DEFAULT_PORT,
    private val portRange: IntRange = DEFAULT_PORT..MAX_PORT,
) {
    private val _state = MutableStateFlow(LaptopServerState())
    val state: StateFlow<LaptopServerState> = _state.asStateFlow()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptScope: CoroutineScope? = null

    @Volatile
    private var acceptJob: Job? = null

    private val clientSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val activeTransferSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val activeUploadTargets = ConcurrentHashMap.newKeySet<TargetFileHandle>()
    private val pendingTokens = ConcurrentHashMap.newKeySet<String>()
    private val approvedTokens = ConcurrentHashMap.newKeySet<String>()
    private val uploadIdCounter = AtomicInteger(10_000)

    private val cachedHtmlBytes: ByteArray by lazy { webUiHtmlProvider() }

    @Synchronized
    fun start(localIp: String): Int {
        val current = _state.value
        if (current.isRunning && serverSocket != null && serverSocket?.isClosed == false) {
            if (localIp != current.boundIp && localIp.isNotBlank()) {
                val updatedUrl = "http://$localIp:${current.boundPort}"
                _state.update { it.copy(boundIp = localIp, serverUrl = updatedUrl) }
            }
            return current.boundPort
        }

        stop()

        val socket = bindPortWithAutoStep(preferredPort, portRange)
        val actualPort = socket.localPort
        serverSocket = socket

        val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
        acceptScope = scope

        val hostDisplay = localIp.ifBlank { "127.0.0.1" }
        _state.update {
            it.copy(
                isRunning = true,
                boundIp = hostDisplay,
                boundPort = actualPort,
                serverUrl = "http://$hostDisplay:$actualPort",
                lastError = null,
            )
        }

        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    clientSockets.add(client)
                    scope.launch {
                        handleClientConnection(client)
                    }
                } catch (_: IOException) {
                    if (socket.isClosed || !isActive) break
                }
            }
        }
        return actualPort
    }

    fun updateLocalIp(localIp: String) {
        if (localIp.isBlank()) return
        _state.update { current ->
            if (!current.isRunning || current.boundPort <= 0) {
                current
            } else {
                current.copy(
                    boundIp = localIp,
                    serverUrl = "http://$localIp:${current.boundPort}",
                )
            }
        }
    }

    fun setPairingRequired(required: Boolean) {
        _state.update { it.copy(pairingRequired = required) }
    }

    fun approvePairingToken(rawToken: String): Boolean {
        val token = rawToken.trim()
        if (token.length !in 6..64) return false
        pendingTokens.remove(token)
        approvedTokens.add(token)
        _state.update {
            it.copy(
                pendingPairingTokens = pendingTokens.toList(),
                approvedSessionCount = approvedTokens.size,
            )
        }
        return true
    }

    fun approveAllPendingTokens() {
        val pendingSnapshot = pendingTokens.toList()
        if (pendingSnapshot.isEmpty()) return
        pendingTokens.clear()
        approvedTokens.addAll(pendingSnapshot)
        _state.update {
            it.copy(
                pendingPairingTokens = emptyList(),
                approvedSessionCount = approvedTokens.size,
            )
        }
    }

    fun setOfferedFiles(items: List<OutgoingPayloadItem>) {
        _state.update { it.copy(offeredFiles = items.toList()) }
    }

    fun addOfferedFiles(items: List<OutgoingPayloadItem>) {
        if (items.isEmpty()) return
        _state.update { current ->
            val existingIds = current.offeredFiles.mapTo(HashSet()) { it.id }
            val merged = current.offeredFiles + items.filter { it.id !in existingIds }
            current.copy(offeredFiles = merged)
        }
    }

    fun clearOfferedFiles() {
        _state.update { it.copy(offeredFiles = emptyList()) }
    }

    fun cancelActiveTransfers() {
        for (socket in activeTransferSockets.toList()) {
            activeTransferSockets.remove(socket)
            runCatching { socket.close() }
        }
        for (target in activeUploadTargets.toList()) {
            activeUploadTargets.remove(target)
            runCatching { target.abortAndDelete() }
        }
        _state.update { it.copy(activeTransfer = null) }
    }

    @Synchronized
    fun stop() {
        cancelActiveTransfers()
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        for (socket in clientSockets.toList()) {
            clientSockets.remove(socket)
            runCatching { socket.close() }
        }
        acceptScope?.cancel()
        acceptScope = null
        pendingTokens.clear()
        approvedTokens.clear()
        _state.update {
            it.copy(
                isRunning = false,
                boundPort = 0,
                serverUrl = "",
                pendingPairingTokens = emptyList(),
                approvedSessionCount = 0,
                activeTransfer = null,
            )
        }
    }

    private fun handleClientConnection(socket: Socket) {
        try {
            socket.soTimeout = SOCKET_READ_TIMEOUT_MS
            val input = socket.getInputStream()
            val output = BufferedOutputStream(socket.getOutputStream(), 16 * 1024)

            val request = parseRequestHeader(input) ?: return
            val path = request.path
            val headers = request.headers
            val queryParams = request.queryParams

            if (!isAuthorizedRequest(path, headers, queryParams)) {
                sendJson(output, 401, "Unauthorized", """{"error":"PAIRING_REQUIRED"}""")
                return
            }

            when {
                request.method == "GET" && (path == "/" || path == "/index.html") -> {
                    writeResponseHeader(
                        output = output,
                        status = 200,
                        reason = "OK",
                        contentType = "text/html; charset=utf-8",
                        contentLength = cachedHtmlBytes.size.toLong(),
                    )
                    output.write(cachedHtmlBytes)
                    output.flush()
                }

                request.method == "GET" && path == "/api/info" -> {
                    val token = extractPresentedToken(headers, queryParams)
                    val approved = !_state.value.pairingRequired || (token != null && token in approvedTokens)
                    val json = buildInfoJson(tokenApproved = approved)
                    sendJson(output, 200, "OK", json)
                }

                (request.method == "POST" || request.method == "GET") && path == "/api/pair/challenge" -> {
                    val token = generatePairingToken()
                    pendingTokens.add(token)
                    _state.update { it.copy(pendingPairingTokens = pendingTokens.toList()) }
                    val qrUri = WebPairingQrCodec.buildPayload(token)
                    val json = """{"token":"${jsonEscape(token)}","qrUri":"${jsonEscape(qrUri)}"}"""
                    sendJson(output, 200, "OK", json)
                }

                request.method == "GET" && path == "/api/pair/status" -> {
                    val token = queryParams["token"]?.trim().orEmpty()
                    val approved = !_state.value.pairingRequired || (token.isNotEmpty() && token in approvedTokens)
                    val extraHeaders = if (approved && token.isNotEmpty()) {
                        mapOf("Set-Cookie" to "ldx_token=$token; Path=/; SameSite=Lax")
                    } else {
                        emptyMap()
                    }
                    sendJson(
                        output = output,
                        status = 200,
                        reason = "OK",
                        json = """{"approved":$approved}""",
                        extraHeaders = extraHeaders,
                    )
                }

                request.method == "GET" && path == "/api/files" -> {
                    sendJson(output, 200, "OK", buildOfferedFilesJson(_state.value.offeredFiles))
                }

                request.method == "GET" && path == "/api/text" -> {
                    sendJson(output, 200, "OK", buildTextJson())
                }

                request.method == "POST" && path == "/api/text" -> {
                    handlePostText(input, output, headers)
                }

                request.method == "POST" && path == "/api/upload" -> {
                    activeTransferSockets.add(socket)
                    handlePostUpload(socket, input, output, headers, queryParams)
                }

                request.method == "GET" && path.startsWith("/api/download/") -> {
                    activeTransferSockets.add(socket)
                    val idEncoded = path.removePrefix("/api/download/")
                    val targetId = runCatching { URLDecoder.decode(idEncoded, "UTF-8") }.getOrDefault(idEncoded)
                    handleDownload(output, headers, targetId)
                }

                request.method == "POST" && path == "/api/cancel" -> {
                    cancelActiveTransfers()
                    sendJson(output, 200, "OK", """{"cancelled":true}""")
                }

                else -> {
                    sendJson(output, 404, "Not Found", """{"error":"NOT_FOUND"}""")
                }
            }
        } catch (_: Throwable) {
            // Connection closed cleanly or cancelled.
        } finally {
            activeTransferSockets.remove(socket)
            clientSockets.remove(socket)
            runCatching { socket.close() }
        }
    }

    private fun handlePostText(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
        val limitBytes = SmartTextEntityDetector.MAX_TEXT_BYTES.toLong()
        if (contentLength > limitBytes + 512L) {
            sendJson(output, 413, "Payload Too Large", """{"error":"TEXT_TOO_LARGE"}""")
            return
        }
        val bodyBytes = readFixedBodyCapped(input, contentLength, (limitBytes + 512L).toInt())
        if (bodyBytes == null) {
            sendJson(output, 413, "Payload Too Large", """{"error":"TEXT_TOO_LARGE"}""")
            return
        }

        val rawBody = String(bodyBytes, Charsets.UTF_8)
        val contentType = headers["content-type"].orEmpty()
        val textValue = if (contentType.contains("application/json", ignoreCase = true) ||
            rawBody.trimStart().startsWith("{")
        ) {
            extractJsonStringField(rawBody, "text") ?: rawBody
        } else {
            rawBody
        }

        when (smartTextManager.onRemoteTextReceived(textValue, sourceLabel = "Laptop Browser")) {
            is TextPublishOutcome.Published -> {
                sendJson(output, 200, "OK", buildTextJson())
            }
            TextPublishOutcome.PayloadTooLarge -> {
                sendJson(output, 413, "Payload Too Large", """{"error":"TEXT_TOO_LARGE"}""")
            }
            TextPublishOutcome.EmptyText -> {
                sendJson(output, 400, "Bad Request", """{"error":"EMPTY_TEXT"}""")
            }
        }
    }

    private fun handlePostUpload(
        socket: Socket,
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        queryParams: Map<String, String>,
    ) {
        // Increase read timeout during legitimate large transfers; Cancel closes socket directly.
        runCatching { socket.soTimeout = TRANSFER_READ_TIMEOUT_MS }

        val boundary = MultipartStreamParser.extractBoundary(headers["content-type"])
        if (boundary == null) {
            sendJson(output, 400, "Bad Request", """{"error":"MULTIPART_BOUNDARY_REQUIRED"}""")
            return
        }

        val hintedTotalSize = queryParams["size"]?.toLongOrNull()
            ?: headers["x-file-size"]?.toLongOrNull()
            ?: headers["content-length"]?.toLongOrNull()
            ?: 0L

        val receivedBatch = ArrayList<ReceivedFileResult>()

        try {
            val count = MultipartStreamParser.parseStream(input, boundary) { _, fileName, contentType ->
                val cleanName = PayloadCategoryClassifier.sanitizeFileName(fileName)
                val category = PayloadCategoryClassifier.classify(cleanName, contentType)
                val fileId = uploadIdCounter.incrementAndGet()
                val handle = targetFactory.createOrResumeTarget(
                    fileId = fileId,
                    fileName = cleanName,
                    mimeType = contentType,
                    category = category,
                    expectedSizeBytes = hintedTotalSize.coerceAtLeast(0L),
                    resumeOffset = 0L,
                )
                activeUploadTargets.add(handle)

                object : MultipartStreamParser.PartSink {
                    private val startMs = System.currentTimeMillis()
                    private var lastUiUpdateMs = 0L
                    private var written = 0L

                    override fun onPartStart(fieldName: String, fileName: String, contentType: String) {
                        updateUploadProgress(cleanName, 0L, hintedTotalSize, startMs, force = true)
                    }

                    override fun onPartBytes(buffer: ByteBuffer) {
                        val sliceBytes = buffer.remaining().toLong()
                        handle.writeFully(buffer)
                        written += sliceBytes
                        val now = System.currentTimeMillis()
                        if (now - lastUiUpdateMs >= 80L) {
                            lastUiUpdateMs = now
                            updateUploadProgress(cleanName, written, hintedTotalSize, startMs, force = false)
                        }
                    }

                    override fun onPartComplete() {
                        handle.finalizeSuccess()
                        activeUploadTargets.remove(handle)
                        receivedBatch.add(
                            ReceivedFileResult(
                                fileId = fileId,
                                name = handle.displayName,
                                sizeBytes = written,
                                mimeType = contentType,
                                category = category,
                                uriString = handle.uriString,
                                directFilePath = handle.directFilePath,
                            ),
                        )
                    }

                    override fun onPartAbort() {
                        activeUploadTargets.remove(handle)
                        runCatching { handle.abortAndDelete() }
                    }
                }
            }

            if (receivedBatch.isNotEmpty()) {
                _state.update { current ->
                    current.copy(
                        receivedUploads = receivedBatch + current.receivedUploads,
                        activeTransfer = null,
                    )
                }
            } else {
                _state.update { it.copy(activeTransfer = null) }
            }
            sendJson(output, 200, "OK", """{"uploaded":$count}""")
        } catch (_: Throwable) {
            _state.update { it.copy(activeTransfer = null) }
            runCatching {
                sendJson(output, 499, "Client Closed Request", """{"error":"UPLOAD_ABORTED"}""")
            }
        }
    }

    private fun handleDownload(
        output: OutputStream,
        headers: Map<String, String>,
        targetId: String,
    ) {
        val offered = _state.value.offeredFiles
        val item = offered.firstOrNull { it.id == targetId }
            ?: targetId.toIntOrNull()?.let { idx -> offered.getOrNull(idx) }
        if (item == null) {
            sendJson(output, 404, "Not Found", """{"error":"FILE_NOT_FOUND"}""")
            return
        }

        val handle = sourceOpener(item)
        try {
            val totalSize = item.sizeBytes.coerceAtLeast(handle.sizeBytes).coerceAtLeast(0L)
            val range = HttpRangeParser.parse(headers["range"], totalSize)

            if (range is ByteRangeResult.Unsatisfiable) {
                writeResponseHeader(
                    output = output,
                    status = 416,
                    reason = "Range Not Satisfiable",
                    contentType = "application/json; charset=utf-8",
                    contentLength = 0L,
                    extraHeaders = mapOf("Content-Range" to range.contentRangeHeader()),
                )
                output.flush()
                return
            }

            val startOffset: Long
            val bytesToSend: Long
            val status: Int
            val reason: String
            val extraHeaders = LinkedHashMap<String, String>()
            extraHeaders["Accept-Ranges"] = "bytes"
            extraHeaders["Content-Disposition"] = buildContentDisposition(item.name)

            when (range) {
                is ByteRangeResult.Satisfiable -> {
                    startOffset = range.start
                    bytesToSend = range.contentLength
                    status = 206
                    reason = "Partial Content"
                    extraHeaders["Content-Range"] = range.contentRangeHeader()
                }
                else -> {
                    startOffset = 0L
                    bytesToSend = totalSize
                    status = 200
                    reason = "OK"
                }
            }

            writeResponseHeader(
                output = output,
                status = status,
                reason = reason,
                contentType = item.mimeType.ifBlank { "application/octet-stream" },
                contentLength = bytesToSend,
                extraHeaders = extraHeaders,
            )

            val startMs = System.currentTimeMillis()
            var lastUiMs = 0L
            var sentTotal = 0L
            val channel = handle.openChannel()
            if (channel != null) {
                channel.position(startOffset)
                val byteBuffer = ByteBuffer.allocateDirect(STREAM_CHUNK_BYTES)
                val heapScratch = ByteArray(STREAM_CHUNK_BYTES)
                while (sentTotal < bytesToSend) {
                    byteBuffer.clear()
                    val toRead = minOf(STREAM_CHUNK_BYTES.toLong(), bytesToSend - sentTotal).toInt()
                    byteBuffer.limit(toRead)
                    val read = channel.read(byteBuffer)
                    if (read <= 0) break
                    byteBuffer.flip()
                    byteBuffer.get(heapScratch, 0, read)
                    output.write(heapScratch, 0, read)
                    sentTotal += read
                    val now = System.currentTimeMillis()
                    if (now - lastUiMs >= 80L) {
                        lastUiMs = now
                        updateDownloadProgress(item.name, sentTotal, bytesToSend, startMs)
                    }
                }
            } else {
                val stream = handle.openFallbackStream()
                skipExactly(stream, startOffset)
                val buf = ByteArray(STREAM_CHUNK_BYTES)
                while (sentTotal < bytesToSend) {
                    val toRead = minOf(buf.size.toLong(), bytesToSend - sentTotal).toInt()
                    val read = stream.read(buf, 0, toRead)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    sentTotal += read
                    val now = System.currentTimeMillis()
                    if (now - lastUiMs >= 80L) {
                        lastUiMs = now
                        updateDownloadProgress(item.name, sentTotal, bytesToSend, startMs)
                    }
                }
            }
            output.flush()
        } finally {
            runCatching { handle.close() }
            _state.update { it.copy(activeTransfer = null) }
        }
    }

    private fun updateUploadProgress(
        fileName: String,
        written: Long,
        totalHint: Long,
        startMs: Long,
        force: Boolean,
    ) {
        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val speed = (written * 1000L) / elapsedMs
        val progressLabel = if (totalHint > 0L) {
            "${TransferFormatters.formatBytes(written)} / ${TransferFormatters.formatBytes(totalHint)}"
        } else {
            TransferFormatters.formatBytes(written)
        }
        val active = LaptopActiveTransfer(
            fileName = fileName,
            isUploadToPhone = true,
            bytesTransferred = written,
            totalBytes = totalHint,
            speedBytesPerSec = speed,
            formattedProgress = progressLabel,
            formattedSpeed = TransferFormatters.formatSpeed(speed),
        )
        _state.update { it.copy(activeTransfer = active) }
    }

    private fun updateDownloadProgress(
        fileName: String,
        sent: Long,
        totalBytes: Long,
        startMs: Long,
    ) {
        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val speed = (sent * 1000L) / elapsedMs
        val active = LaptopActiveTransfer(
            fileName = fileName,
            isUploadToPhone = false,
            bytesTransferred = sent,
            totalBytes = totalBytes,
            speedBytesPerSec = speed,
            formattedProgress = "${TransferFormatters.formatBytes(sent)} / ${TransferFormatters.formatBytes(totalBytes)}",
            formattedSpeed = TransferFormatters.formatSpeed(speed),
        )
        _state.update { it.copy(activeTransfer = active) }
    }

    private fun isAuthorizedRequest(
        path: String,
        headers: Map<String, String>,
        queryParams: Map<String, String>,
    ): Boolean {
        if (!_state.value.pairingRequired) return true
        if (path == "/" || path == "/index.html" || path == "/api/info" ||
            path == "/api/pair/challenge" || path == "/api/pair/status"
        ) {
            return true
        }
        val token = extractPresentedToken(headers, queryParams) ?: return false
        return token in approvedTokens
    }

    private fun extractPresentedToken(
        headers: Map<String, String>,
        queryParams: Map<String, String>,
    ): String? {
        headers["x-landropx-token"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        queryParams["token"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val cookieHeader = headers["cookie"] ?: return null
        for (part in cookieHeader.split(';')) {
            val eq = part.indexOf('=')
            if (eq > 0 && part.substring(0, eq).trim() == "ldx_token") {
                return part.substring(eq + 1).trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private fun buildInfoJson(tokenApproved: Boolean): String {
        val current = _state.value
        val active = current.activeTransfer
        val activeJson = if (active == null) {
            "null"
        } else {
            """{"fileName":"${jsonEscape(active.fileName)}","isUploadToPhone":${active.isUploadToPhone},"bytesTransferred":${active.bytesTransferred},"totalBytes":${active.totalBytes},"speedBytesPerSec":${active.speedBytesPerSec}}"""
        }
        return """{"deviceName":"${jsonEscape(deviceName)}","pairingRequired":${current.pairingRequired},"tokenApproved":$tokenApproved,"serverUrl":"${jsonEscape(current.serverUrl)}","offeredCount":${current.offeredFiles.size},"activeTransfer":$activeJson,"latestText":${buildTextJson()}}"""
    }

    private fun buildOfferedFilesJson(files: List<OutgoingPayloadItem>): String {
        val sb = StringBuilder(256)
        sb.append("{\"files\":[")
        files.forEachIndexed { idx, file ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":\"$idx\",")
            sb.append("\"name\":\"${jsonEscape(file.name)}\",")
            sb.append("\"sizeBytes\":${file.sizeBytes},")
            sb.append("\"formattedSize\":\"${jsonEscape(TransferFormatters.formatBytes(file.sizeBytes))}\",")
            sb.append("\"category\":\"${file.category.name}\"")
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun buildTextJson(): String {
        val entry = smartTextManager.latestEntry()
            ?: return """{"id":"","text":"","sourceLabel":"","entities":[]}"""
        val entitiesJson = buildString {
            append('[')
            entry.entities.forEachIndexed { idx, entity ->
                if (idx > 0) append(',')
                when (entity) {
                    is SmartTextEntity.Otp ->
                        append("""{"type":"OTP","value":"${jsonEscape(entity.code)}","label":"Copy OTP"}""")
                    is SmartTextEntity.PhoneNumber ->
                        append("""{"type":"PHONE","value":"${jsonEscape(entity.dialUri)}","label":"${jsonEscape(entity.display)}"}""")
                    is SmartTextEntity.WebUrl ->
                        append("""{"type":"URL","value":"${jsonEscape(entity.url)}","label":"Open Link"}""")
                }
            }
            append(']')
        }
        return """{"id":"${jsonEscape(entry.id)}","text":"${jsonEscape(entry.text)}","sourceLabel":"${jsonEscape(entry.sourceLabel)}","entities":$entitiesJson}"""
    }

    private fun sendJson(
        output: OutputStream,
        status: Int,
        reason: String,
        json: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val payload = json.toByteArray(Charsets.UTF_8)
        writeResponseHeader(
            output = output,
            status = status,
            reason = reason,
            contentType = "application/json; charset=utf-8",
            contentLength = payload.size.toLong(),
            extraHeaders = extraHeaders,
        )
        if (payload.isNotEmpty()) {
            output.write(payload)
        }
        output.flush()
    }

    private fun writeResponseHeader(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        contentLength: Long,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val sb = StringBuilder(256)
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(max(0L, contentLength)).append("\r\n")
        sb.append("Connection: close\r\n")
        sb.append("Cache-Control: no-store\r\n")
        for ((k, v) in extraHeaders) {
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun parseRequestHeader(input: InputStream): ParsedHttpRequest? {
        val requestLine = readAsciiLine(input, 8192) ?: return null
        val firstSpace = requestLine.indexOf(' ')
        val secondSpace = requestLine.lastIndexOf(' ')
        if (firstSpace <= 0 || secondSpace <= firstSpace) return null

        val method = requestLine.substring(0, firstSpace).uppercase(Locale.US)
        val rawTarget = requestLine.substring(firstSpace + 1, secondSpace)
        val qIdx = rawTarget.indexOf('?')
        val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
        val queryString = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""

        val headers = HashMap<String, String>()
        var headerBytes = 0
        while (true) {
            val line = readAsciiLine(input, 8192) ?: return null
            if (line.isEmpty()) break
            headerBytes += line.length + 2
            if (headerBytes > 32 * 1024) throw IOException("HTTP request headers too large")
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                    line.substring(colon + 1).trim()
            }
        }

        val queryParams = HashMap<String, String>()
        if (queryString.isNotBlank()) {
            for (pair in queryString.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault("")
                    val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault("")
                    if (k.isNotEmpty()) queryParams[k] = v
                }
            }
        }
        return ParsedHttpRequest(method, path, headers, queryParams)
    }

    private fun readAsciiLine(input: InputStream, maxLen: Int): String? {
        val baos = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b < 0) return if (baos.size() == 0) null else String(baos.toByteArray(), Charsets.ISO_8859_1)
            if (b == '\n'.code) {
                val raw = baos.toByteArray()
                val end = if (raw.isNotEmpty() && raw[raw.size - 1] == '\r'.code.toByte()) {
                    raw.size - 1
                } else {
                    raw.size
                }
                return String(raw, 0, end, Charsets.ISO_8859_1)
            }
            baos.write(b)
            if (baos.size() > maxLen) throw IOException("HTTP line too long")
        }
    }

    private fun readFixedBodyCapped(input: InputStream, contentLength: Long, maxBytes: Int): ByteArray? {
        if (contentLength > maxBytes) return null
        val targetLen = if (contentLength >= 0L) contentLength.toInt() else maxBytes
        val baos = ByteArrayOutputStream(targetLen.coerceIn(64, maxBytes))
        val buf = ByteArray(2048)
        var total = 0
        while (total < targetLen) {
            val toRead = minOf(buf.size, targetLen - total)
            val n = input.read(buf, 0, toRead)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            baos.write(buf, 0, n)
        }
        return baos.toByteArray()
    }

    private fun skipExactly(input: InputStream, offset: Long) {
        var remaining = offset
        val skipScratch = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = input.read(skipScratch, 0, minOf(skipScratch.size.toLong(), remaining).toInt())
                if (n < 0) throw EOFException("Unexpected EOF while seeking download offset")
                remaining -= n
            }
        }
    }

    private fun generatePairingToken(): String =
        UUID.randomUUID().toString().replace("-", "").take(12).uppercase(Locale.US)

    private fun buildContentDisposition(fileName: String): String {
        val safeAscii = fileName.replace(Regex("[^A-Za-z0-9._\\- ]"), "_")
        return """attachment; filename="$safeAscii""""
    }

    private data class ParsedHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val queryParams: Map<String, String>,
    )

    companion object {
        const val DEFAULT_PORT = 8080
        const val MAX_PORT = 8099
        private const val STREAM_CHUNK_BYTES = 64 * 1024
        private const val SOCKET_READ_TIMEOUT_MS = 15_000
        private const val TRANSFER_READ_TIMEOUT_MS = 120_000

        fun bindPortWithAutoStep(
            preferredPort: Int = DEFAULT_PORT,
            range: IntRange = DEFAULT_PORT..MAX_PORT,
        ): ServerSocket {
            val candidates = LinkedHashSet<Int>().apply {
                if (preferredPort in range) add(preferredPort)
                for (p in range) add(p)
            }
            var lastEx: BindException? = null
            for (port in candidates) {
                try {
                    return ServerSocket(port)
                } catch (ex: BindException) {
                    lastEx = ex
                }
            }
            throw lastEx ?: BindException("No available ports in range $range")
        }

        internal fun jsonEscape(value: String): String {
            val sb = StringBuilder(value.length + 8)
            for (ch in value) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (ch.code < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
            return sb.toString()
        }

        internal fun extractJsonStringField(json: String, field: String): String? {
            val keyIdx = json.indexOf("\"$field\"")
            if (keyIdx < 0) return null
            val colonIdx = json.indexOf(':', keyIdx + field.length + 2)
            if (colonIdx < 0) return null
            var i = colonIdx + 1
            while (i < json.length && json[i].isWhitespace()) i++
            if (i >= json.length || json[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < json.length) {
                val ch = json[i++]
                if (ch == '\\' && i < json.length) {
                    when (val esc = json[i++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> if (i + 4 <= json.length) {
                            json.substring(i, i + 4).toIntOrNull(16)?.let { sb.append(it.toChar()) }
                            i += 4
                        }
                        else -> sb.append(esc)
                    }
                } else if (ch == '"') {
                    return sb.toString()
                } else {
                    sb.append(ch)
                }
            }
            return null
        }
    }
}
