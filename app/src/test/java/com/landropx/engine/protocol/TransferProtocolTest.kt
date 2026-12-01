package com.landropx.engine.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

class TransferProtocolTest {

    @Test
    fun `control messages round trip cleanly and sanitize manifest filenames`() {
        val wire = ByteArrayOutputStream()
        val messages = listOf(
            ControlMessage.Hello("dev-123", "Pixel Test", 1),
            ControlMessage.Manifest(
                listOf(
                    ProtocolManifestItem("1", "../../evil/app.apk", 4096L, "application/vnd.android.package-archive")
                )
            ),
            ControlMessage.Accept(true),
            ControlMessage.FileAck(0, true),
            ControlMessage.TextNote("Laptop", "OTP is 123456"),
            ControlMessage.Cancel("User stopped"),
            ControlMessage.Done
        )

        messages.forEach { TransferProtocol.writeControlMessage(wire, it) }

        val inp = ByteArrayInputStream(wire.toByteArray())
        val hello = TransferProtocol.readControlMessage(inp) as ControlMessage.Hello
        assertEquals("dev-123", hello.deviceId)
        assertEquals("Pixel Test", hello.deviceName)

        val manifest = TransferProtocol.readControlMessage(inp) as ControlMessage.Manifest
        assertEquals("app.apk", manifest.items.first().name)

        assertTrue((TransferProtocol.readControlMessage(inp) as ControlMessage.Accept).accepted)
        assertTrue((TransferProtocol.readControlMessage(inp) as ControlMessage.FileAck).success)
        assertEquals("OTP is 123456", (TransferProtocol.readControlMessage(inp) as ControlMessage.TextNote).body)
        assertEquals("User stopped", (TransferProtocol.readControlMessage(inp) as ControlMessage.Cancel).reason)
        assertEquals(ControlMessage.Done, TransferProtocol.readControlMessage(inp))
    }

    @Test(expected = ProtocolException::class)
    fun `invalid frame magic throws ProtocolException`() {
        val bad = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x01, 0x00, 0x00, 0x00, 0x02, '{'.code.toByte(), '}'.code.toByte())
        TransferProtocol.readControlMessage(ByteArrayInputStream(bad))
    }

    @Test
    fun `bounded file streaming copies large binary payload across multiple chunks`() {
        val payload = ByteArray(300 * 1024 + 137) { idx -> ((idx * 31) and 0xFF).toByte() }
        val wire = ByteArrayOutputStream()

        val written = TransferProtocol.writeFileStream(
            out = wire,
            fileStream = ByteArrayInputStream(payload),
            totalBytes = payload.size.toLong(),
            chunkSize = 32 * 1024
        )
        assertEquals(payload.size.toLong(), written)

        val received = ByteArrayOutputStream()
        val read = TransferProtocol.readFileStream(
            inp = ByteArrayInputStream(wire.toByteArray()),
            dest = received,
            chunkSize = 16 * 1024
        )
        assertEquals(payload.size.toLong(), read)
        assertArrayEquals(payload, received.toByteArray())
    }

    @Test
    fun `mid-stream cancellation aborts promptly`() {
        val payload = ByteArray(128 * 1024) { 0x5A }
        val wire = ByteArrayOutputStream()
        val chunks = AtomicInteger(0)

        var threw = false
        try {
            TransferProtocol.writeFileStream(
                out = wire,
                fileStream = ByteArrayInputStream(payload),
                totalBytes = payload.size.toLong(),
                chunkSize = 16 * 1024,
                shouldCancel = { chunks.get() >= 2 },
                onChunkCopied = { chunks.incrementAndGet() }
            )
        } catch (e: ProtocolException) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(chunks.get() < 8)
    }

    @Test
    fun `progress throttler enforces interval and delta thresholds`() {
        var now = 1000L
        val throttler = ProgressThrottler(
            totalBytes = 2_000_000L,
            minIntervalMs = 150L,
            minDeltaBytes = 512L * 1024L,
            clockMs = { now }
        )

        now = 1050L
        assertNull(throttler.onProgress(64_000L))

        now = 1200L
        val emit1 = throttler.onProgress(128_000L)
        assertNotNull(emit1)

        // Small delta within interval is suppressed
        now = 1250L
        assertNull(throttler.onProgress(200_000L))

        // Final completion always emits
        now = 1260L
        val done = throttler.onProgress(2_000_000L)
        assertNotNull(done)
        assertEquals(2_000_000L, done!!.bytesTransferred)
    }

    @Test
    fun `accept control message preserves per-file resume byte offsets`() {
        val wire = ByteArrayOutputStream()
        val offsets = mapOf("file-1" to 52_428_800L, "file-2" to 1_048_576L)
        TransferProtocol.writeControlMessage(
            wire,
            ControlMessage.Accept(
                accepted = true,
                trustedReconnect = true,
                resumeOffsets = offsets
            )
        )
        val decoded = TransferProtocol.readControlMessage(ByteArrayInputStream(wire.toByteArray())) as ControlMessage.Accept
        assertTrue(decoded.accepted)
        assertTrue(decoded.trustedReconnect)
        assertEquals(offsets, decoded.resumeOffsets)
    }
}
