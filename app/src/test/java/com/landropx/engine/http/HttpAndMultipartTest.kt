package com.landropx.engine.http

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream

class HttpAndMultipartTest {

    @Test
    fun `http head parser extracts method path query and headers`() {
        val raw = "GET /api/download/42?pin=4829 HTTP/1.1\r\nHost: 192.168.1.5:8080\r\nRange: bytes=10-99\r\n\r\n"
        val head = HttpEngine.readRequestHead(ByteArrayInputStream(raw.toByteArray(Charsets.ISO_8859_1)))
        assertNotNull(head)
        assertEquals("GET", head!!.method)
        assertEquals("/api/download/42", head.path)
        assertEquals("4829", head.queryParams["pin"])
        assertEquals("bytes=10-99", head.header("Range"))
    }

    @Test
    fun `byte range parser handles closed open suffix and invalid ranges`() {
        assertEquals(ByteRangeResult.Full, HttpEngine.parseByteRange(null, 1000L))
        assertEquals(ByteRangeResult.Partial(0L, 99L), HttpEngine.parseByteRange("bytes=0-99", 1000L))
        assertEquals(ByteRangeResult.Partial(900L, 999L), HttpEngine.parseByteRange("bytes=900-", 1000L))
        assertEquals(ByteRangeResult.Partial(950L, 999L), HttpEngine.parseByteRange("bytes=-50", 1000L))
        assertEquals(ByteRangeResult.Unsatisfiable, HttpEngine.parseByteRange("bytes=1200-1500", 1000L))
        assertEquals(ByteRangeResult.Unsatisfiable, HttpEngine.parseByteRange("bytes=50-10", 1000L))
    }

    @Test
    fun `multipart parser streams files across tiny chunk splits and sanitizes paths`() {
        val boundary = "----LanDropXTestBoundary"
        val binaryA = ByteArray(1500) { i -> ((i * 17) and 0xFF).toByte() }
        // Embed literal CRLF sequences inside payload to verify only full boundary ends part
        binaryA[100] = '\r'.code.toByte()
        binaryA[101] = '\n'.code.toByte()
        binaryA[102] = '-'.code.toByte()
        binaryA[103] = '-'.code.toByte()

        val bodyOut = ByteArrayOutputStream()
        bodyOut.write("--$boundary\r\n".toByteArray())
        bodyOut.write("Content-Disposition: form-data; name=\"file\"; filename=\"../../evil/demo.apk\"\r\n".toByteArray())
        bodyOut.write("Content-Type: application/vnd.android.package-archive\r\n\r\n".toByteArray())
        bodyOut.write(binaryA)
        bodyOut.write("\r\n--$boundary\r\n".toByteArray())
        bodyOut.write("Content-Disposition: form-data; name=\"file\"; filename=\"empty.txt\"\r\n".toByteArray())
        bodyOut.write("Content-Type: text/plain\r\n\r\n".toByteArray())
        bodyOut.write("\r\n--$boundary--\r\n".toByteArray())

        val bodyBytes = bodyOut.toByteArray()
        val saved = LinkedHashMap<String, ByteArray>()
        var committed = 0

        // Force tiny 7-byte reads so boundaries always split across chunks
        val tinyStream = TrickleInputStream(ByteArrayInputStream(bodyBytes), maxReadPerCall = 7)

        val parts = MultipartStreamParser.parse(
            input = tinyStream,
            boundary = boundary,
            contentLength = bodyBytes.size.toLong(),
            sinkFactory = { name, _ ->
                val out = ByteArrayOutputStream()
                object : UploadPartSink {
                    override fun write(buffer: ByteArray, offset: Int, length: Int) {
                        out.write(buffer, offset, length)
                    }
                    override fun commit() {
                        committed++
                        saved[name] = out.toByteArray()
                    }
                    override fun abort() {
                        saved.remove(name)
                    }
                }
            }
        )

        assertEquals(2, parts.size)
        assertEquals(2, committed)
        assertEquals("demo.apk", parts[0].fileName)
        assertArrayEquals(binaryA, saved["demo.apk"])
        assertEquals(0L, parts[1].bytesWritten)
        assertArrayEquals(ByteArray(0), saved["empty.txt"])
    }

    @Test
    fun `truncated multipart stream invokes sink abort and cleans up`() {
        val boundary = "----Truncated"
        val partialBody = (
            "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"broken.apk\"\r\n\r\n" +
                "partial-payload-without-closing-boundary"
            ).toByteArray()

        var aborted = false
        var failed = false
        try {
            MultipartStreamParser.parse(
                input = ByteArrayInputStream(partialBody),
                boundary = boundary,
                contentLength = partialBody.size.toLong(),
                sinkFactory = { _, _ ->
                    object : UploadPartSink {
                        override fun write(buffer: ByteArray, offset: Int, length: Int) {}
                        override fun commit() {}
                        override fun abort() {
                            aborted = true
                        }
                    }
                }
            )
        } catch (_: HttpParseException) {
            failed = true
        }

        assertTrue(failed)
        assertTrue(aborted)
    }

    @Test
    fun `cancelling multipart upload mid-stream aborts sink and discards partial bytes`() {
        val boundary = "----CancelBoundary"
        val payload = ByteArray(128 * 1024) { 0x41 }
        val bodyOut = ByteArrayOutputStream()
        bodyOut.write("--$boundary\r\n".toByteArray())
        bodyOut.write("Content-Disposition: form-data; name=\"file\"; filename=\"large_video.mp4\"\r\n\r\n".toByteArray())
        bodyOut.write(payload)
        bodyOut.write("\r\n--$boundary--\r\n".toByteArray())

        var aborted = false
        var committed = false
        var cancelRequested = false
        var thrown = false

        try {
            MultipartStreamParser.parse(
                input = TrickleInputStream(ByteArrayInputStream(bodyOut.toByteArray()), maxReadPerCall = 1024),
                boundary = boundary,
                contentLength = bodyOut.size().toLong(),
                sinkFactory = { _, _ ->
                    object : UploadPartSink {
                        override fun write(buffer: ByteArray, offset: Int, length: Int) {}
                        override fun commit() {
                            committed = true
                        }
                        override fun abort() {
                            aborted = true
                        }
                    }
                },
                onBytesProgress = { bytes ->
                    if (bytes >= 8_192L) {
                        cancelRequested = true
                    }
                },
                shouldCancel = { cancelRequested }
            )
        } catch (_: HttpParseException) {
            thrown = true
        }

        assertTrue(thrown)
        assertTrue(aborted)
        assertTrue(!committed)
    }

    private class TrickleInputStream(
        inp: InputStream,
        private val maxReadPerCall: Int
    ) : FilterInputStream(inp) {
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            return super.read(b, off, minOf(len, maxReadPerCall))
        }
    }
}
