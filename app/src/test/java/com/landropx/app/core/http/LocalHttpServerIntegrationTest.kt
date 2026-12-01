package com.landropx.app.core.http

import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.smarttext.SmartTextSyncManager
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.storage.TargetFileHandle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.CRC32

class LocalHttpServerIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val dispatchers = object : DispatcherProvider {
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private lateinit var destDir: File
    private lateinit var smartTextManager: SmartTextSyncManager
    private lateinit var offeredBytes: ByteArray
    private lateinit var server: LocalHttpServer
    private var busyBlocker: ServerSocket? = null

    @Before
    fun setUp() {
        destDir = tempFolder.newFolder("http_dest")
        smartTextManager = SmartTextSyncManager()
        offeredBytes = ByteArray(65_536) { (it * 7 + 3).toByte() }
        val offeredItem = OutgoingPayloadItem(
            id = "file-0",
            name = "sample_payload.bin",
            sizeBytes = offeredBytes.size.toLong(),
            mimeType = "application/octet-stream",
            category = PayloadCategory.OTHER,
            sourceUriString = "mem://sample",
        )

        // Hold one port busy to prove deterministic port auto-stepping works.
        val blocker = ServerSocket(0)
        busyBlocker = blocker
        val occupiedPort = blocker.localPort

        server = LocalHttpServer(
            dispatchers = dispatchers,
            deviceName = "PixelTest",
            webUiHtmlProvider = { "<html><body>LanDropX Test Web UI</body></html>".toByteArray() },
            targetFactory = tempTargetFactory(destDir),
            sourceOpener = { _ ->
                object : SourceFileHandle {
                    override val sizeBytes: Long = offeredBytes.size.toLong()
                    override fun openChannel(): FileChannel? = null
                    override fun openFallbackStream(): InputStream = ByteArrayInputStream(offeredBytes)
                    override fun close() = Unit
                }
            },
            smartTextManager = smartTextManager,
            preferredPort = occupiedPort,
            portRange = occupiedPort..(occupiedPort + 10),
        )
        server.setOfferedFiles(listOf(offeredItem))
    }

    @After
    fun tearDown() {
        server.stop()
        runCatching { busyBlocker?.close() }
    }

    @Test
    fun `auto-steps busy port, serves web UI, syncs Smart Text, and enforces 16 KB limit`() {
        val port = server.start("127.0.0.1")
        assertTrue(port > busyBlocker!!.localPort)

        val rootHtml = httpGet("http://127.0.0.1:$port/")
        assertEquals(200, rootHtml.first)
        assertTrue(String(rootHtml.second).contains("LanDropX Test Web UI"))

        val postOk = httpPostJson(
            "http://127.0.0.1:$port/api/text",
            """{"text":"Your verification code is 774120."}""",
        )
        assertEquals(200, postOk.first)
        assertEquals("Your verification code is 774120.", smartTextManager.latestEntry()?.text)

        val getText = httpGet("http://127.0.0.1:$port/api/text")
        assertEquals(200, getText.first)
        assertTrue(String(getText.second).contains("Copy OTP"))

        val oversized = """{"text":"${"x".repeat(16 * 1024 + 32)}"}"""
        val postTooBig = httpPostJson("http://127.0.0.1:$port/api/text", oversized)
        assertEquals(413, postTooBig.first)
    }

    @Test
    fun `supports phone-scan QR pairing gate, streaming upload, and Range 206 download`() {
        val port = server.start("127.0.0.1")
        server.setPairingRequired(true)

        val unauthFiles = httpGet("http://127.0.0.1:$port/api/files")
        assertEquals(401, unauthFiles.first)

        val challengeResp = httpPostJson("http://127.0.0.1:$port/api/pair/challenge", "")
        assertEquals(200, challengeResp.first)
        val token = LocalHttpServer.extractJsonStringField(String(challengeResp.second), "token")!!
        val qrUri = LocalHttpServer.extractJsonStringField(String(challengeResp.second), "qrUri")!!
        assertEquals(token, WebPairingQrCodec.parseToken(qrUri))

        // Phone camera scans laptop QR and approves token:
        assertTrue(server.approvePairingToken(token))

        val authFiles = httpGet("http://127.0.0.1:$port/api/files", mapOf("X-LanDropX-Token" to token))
        assertEquals(200, authFiles.first)
        assertTrue(String(authFiles.second).contains("sample_payload.bin"))

        // Range 206 partial download
        val rangeDownload = httpGet(
            "http://127.0.0.1:$port/api/download/0",
            mapOf(
                "X-LanDropX-Token" to token,
                "Range" to "bytes=1024-4095",
            ),
        )
        assertEquals(206, rangeDownload.first)
        assertArrayEquals(offeredBytes.copyOfRange(1024, 4096), rangeDownload.second)

        // Streaming multipart upload
        val uploadPayload = ByteArray(256_000) { (it * 13 + 5).toByte() }
        val boundary = "----TestUploadBoundary77"
        val conn = (URL("http://127.0.0.1:$port/api/upload").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("X-LanDropX-Token", token)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        conn.outputStream.use { out ->
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"from_laptop.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
            out.write(uploadPayload)
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }
        assertEquals(200, conn.responseCode)
        val saved = File(destDir, "from_laptop.bin")
        assertTrue(saved.exists())
        assertArrayEquals(uploadPayload, saved.readBytes())
        assertFalse(destDir.listFiles().orEmpty().any { it.name.endsWith(".part") })
    }

    @Test
    fun `cancelActiveTransfers aborts mid-upload socket and cleans incomplete part file`() {
        val port = server.start("127.0.0.1")
        val boundary = "----CancelBoundary88"
        val header = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"aborted_video.mp4\"\r\nContent-Type: video/mp4\r\n\r\n"

        val socket = java.net.Socket("127.0.0.1", port)
        val out = socket.getOutputStream()
        val reqHead = "POST /api/upload HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: multipart/form-data; boundary=$boundary\r\nContent-Length: 5000000\r\n\r\n$header"
        out.write(reqHead.toByteArray(Charsets.ISO_8859_1))
        out.write(ByteArray(32_768) { 1 })
        out.flush()

        val deadline = System.currentTimeMillis() + 3000L
        while (server.state.value.activeTransfer == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(15)
        }
        assertTrue(server.state.value.activeTransfer != null)

        server.cancelActiveTransfers()
        Thread.sleep(80)
        runCatching { socket.close() }

        assertEquals(null, server.state.value.activeTransfer)
        assertFalse(File(destDir, "aborted_video.mp4").exists())
        assertFalse(destDir.listFiles().orEmpty().any { it.name.endsWith(".part") })
    }

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, ByteArray> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            for ((k, v) in headers) setRequestProperty(k, v)
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: ByteArrayInputStream(ByteArray(0)))
        val body = stream.use { it.readBytes() }
        return code to body
    }

    private fun httpPostJson(url: String, json: String): Pair<Int, ByteArray> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: ByteArrayInputStream(ByteArray(0)))
        val body = stream.use { it.readBytes() }
        return code to body
    }

    private fun tempTargetFactory(destDir: File): TargetFileFactory = object : TargetFileFactory {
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
                    val count = buffer.remaining().toLong()
                    while (buffer.hasRemaining()) ch.write(buffer)
                    currentBytesWritten += count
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
