package com.landropx.app.core.http

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

class HttpRangeAndQrTest {

    @Test
    fun `HttpRangeParser handles open-ended, closed, suffix, and invalid ranges`() {
        assertEquals(ByteRangeResult.NoRange, HttpRangeParser.parse(null, 1000L))
        assertEquals(
            ByteRangeResult.Satisfiable(100L, 999L, 1000L),
            HttpRangeParser.parse("bytes=100-", 1000L),
        )
        assertEquals(
            ByteRangeResult.Satisfiable(0L, 499L, 1000L),
            HttpRangeParser.parse("bytes=0-499", 1000L),
        )
        assertEquals(
            ByteRangeResult.Satisfiable(750L, 999L, 1000L),
            HttpRangeParser.parse("bytes=-250", 1000L),
        )
        assertEquals(
            ByteRangeResult.Unsatisfiable(1000L),
            HttpRangeParser.parse("bytes=1000-", 1000L),
        )
        assertEquals(
            ByteRangeResult.Unsatisfiable(1000L),
            HttpRangeParser.parse("bytes=200-100", 1000L),
        )
    }

    @Test
    fun `WebPairingQrCodec encodes and decodes valid tokens while rejecting unrelated payloads`() {
        val encoded = WebPairingQrCodec.buildPayload("ABCD1234EFGH")
        assertEquals("landropx-web://pair?token=ABCD1234EFGH", encoded)
        assertEquals("ABCD1234EFGH", WebPairingQrCodec.parseToken(encoded))
        assertNull(WebPairingQrCodec.parseToken("https://example.com/pair?token=ABCD1234EFGH"))
        assertNull(WebPairingQrCodec.parseToken("landropx-web://pair?token=12"))
    }

    @Test
    fun `MultipartStreamParser streams split packets cleanly and invokes abort on premature EOF`() {
        val boundary = "----LanDropTestBoundary99"
        val fileBytes1 = ByteArray(150_000) { (it * 31).toByte() }
        val fileBytes2 = "hello-laptop-zero-copy".toByteArray(Charsets.UTF_8)

        val requestBody = ByteArrayOutputStream().apply {
            write("--$boundary\r\n".toByteArray())
            write("Content-Disposition: form-data; name=\"file\"; filename=\"large.bin\"\r\n".toByteArray())
            write("Content-Type: application/octet-stream\r\n\r\n".toByteArray())
            write(fileBytes1)
            write("\r\n--$boundary\r\n".toByteArray())
            write("Content-Disposition: form-data; name=\"file\"; filename=\"note.txt\"\r\n".toByteArray())
            write("Content-Type: text/plain\r\n\r\n".toByteArray())
            write(fileBytes2)
            write("\r\n--$boundary--\r\n".toByteArray())
        }.toByteArray()

        // Force hostile 13-byte read chunks so boundary spans packets cleanly.
        val choppyStream = object : InputStream() {
            private val backing = ByteArrayInputStream(requestBody)
            override fun read(): Int = backing.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                backing.read(b, off, minOf(len, 13))
        }

        val collected = LinkedHashMap<String, ByteArrayOutputStream>()
        val completed = HashSet<String>()
        val count = MultipartStreamParser.parseStream(choppyStream, boundary) { _, fileName, _ ->
            val out = ByteArrayOutputStream()
            collected[fileName] = out
            object : MultipartStreamParser.PartSink {
                override fun onPartStart(fieldName: String, fileName: String, contentType: String) = Unit
                override fun onPartBytes(buffer: ByteBuffer) {
                    val tmp = ByteArray(buffer.remaining())
                    buffer.get(tmp)
                    out.write(tmp)
                }

                override fun onPartComplete() {
                    completed.add(fileName)
                }

                override fun onPartAbort() = Unit
            }
        }

        assertEquals(2, count)
        assertEquals(setOf("large.bin", "note.txt"), completed)
        assertArrayEquals(fileBytes1, collected["large.bin"]!!.toByteArray())
        assertArrayEquals(fileBytes2, collected["note.txt"]!!.toByteArray())

        // Premature EOF triggers onPartAbort()
        var abortedCalled = false
        val truncated = requestBody.copyOfRange(0, 1024)
        val threw = runCatching {
            MultipartStreamParser.parseStream(ByteArrayInputStream(truncated), boundary) { _, _, _ ->
                object : MultipartStreamParser.PartSink {
                    override fun onPartStart(fieldName: String, fileName: String, contentType: String) = Unit
                    override fun onPartBytes(buffer: ByteBuffer) = Unit
                    override fun onPartComplete() = Unit
                    override fun onPartAbort() {
                        abortedCalled = true
                    }
                }
            }
        }.isFailure
        assertTrue(threw)
        assertTrue(abortedCalled)
    }
}
