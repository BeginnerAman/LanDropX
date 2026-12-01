package com.landropx.app.core.protocol

import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class WireProtocolTest {

    @Test
    fun `control frames including Phase 3 queue and pause frames serialize and deserialize accurately`() {
        val frames = listOf(
            ControlFrame.Hello(
                protocolVersion = WireProtocol.PROTOCOL_VERSION,
                pin = "123456",
                connectorTransferRole = TransferRole.SENDER,
                maxStreams = 4,
                deviceName = "Pixel Tablet",
            ),
            ControlFrame.HelloAck(
                accepted = true,
                sessionId = "sess-1",
                dataPort = 54321,
                negotiatedStreams = 3,
                chunkBytes = 131072,
                peerDeviceName = "Phone",
            ),
            ControlFrame.AuthError("BAD_PIN", "Incorrect pairing PIN"),
            ControlFrame.ManifestOffer(
                listOf(
                    ManifestFileEntry(1, "app.apk", "application/vnd.android.package-archive", 12_345_678L, PayloadCategory.APK),
                    ManifestFileEntry(2, "photo.jpg", "image/jpeg", 450_000L, PayloadCategory.IMAGE),
                ),
            ),
            ControlFrame.ManifestResponse(
                accepted = true,
                errorCode = "",
                requiredBytes = 12_795_678L,
                availableBytes = 900_000_000L,
                resumeOffsets = mapOf(1 to 4096L),
            ),
            ControlFrame.FileAck(fileId = 1, success = true, errorCode = ""),
            ControlFrame.QueueAdd(
                listOf(
                    ManifestFileEntry(3, "archive.zip", "application/zip", 888_000L, PayloadCategory.ARCHIVE),
                ),
            ),
            ControlFrame.QueueAddAck(
                accepted = true,
                errorCode = "",
                requiredBytes = 888_000L,
                availableBytes = 500_000_000L,
                resumeOffsets = mapOf(3 to 1024L),
            ),
            ControlFrame.QueueSkip(fileId = 2),
            ControlFrame.TransferPause,
            ControlFrame.TransferResume,
            ControlFrame.TransferCancel("Cancelled by user"),
            ControlFrame.SessionComplete(2, 12_795_678L),
        )

        val out = ByteArrayOutputStream()
        frames.forEach { WireProtocol.writeControlFrame(out, it) }

        val input = ByteArrayInputStream(out.toByteArray())
        frames.forEach { expected ->
            val actual = WireProtocol.readControlFrame(input)
            assertEquals(expected, actual)
        }
    }

    @Test
    fun `data header and trailer round-trip cleanly`() {
        val header = DataFileHeader(fileId = 7, offset = 1024L, payloadLength = 999_999L)
        val headerBuf = WireProtocol.encodeDataHeader(header)
        assertEquals(header, WireProtocol.decodeDataHeader(headerBuf))

        val trailer = DataFileTrailer(crc32 = 0xDEADBEEFL)
        val trailerBuf = WireProtocol.encodeDataTrailer(trailer)
        assertEquals(trailer, WireProtocol.decodeDataTrailer(trailerBuf))
    }
}
