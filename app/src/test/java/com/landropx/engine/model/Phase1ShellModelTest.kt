package com.landropx.engine.model

import org.junit.Assert.assertEquals
import org.junit.Test

class Phase1ShellModelTest {

    @Test
    fun `file type detection maps apk and media extensions accurately`() {
        assertEquals(TransferFileType.APK, TransferFileType.fromFileName("LanDropX-release.apk"))
        assertEquals(TransferFileType.IMAGE, TransferFileType.fromFileName("photo.WEBP"))
        assertEquals(TransferFileType.VIDEO, TransferFileType.fromFileName("clip.mp4"))
        assertEquals(TransferFileType.ARCHIVE, TransferFileType.fromFileName("bundle.7z"))
        assertEquals(TransferFileType.DOCUMENT, TransferFileType.fromFileName("spec.pdf"))
        assertEquals(TransferFileType.OTHER, TransferFileType.fromFileName("unknown.bin"))
    }

    @Test
    fun `formatters output predictable tabular strings`() {
        assertEquals("0 B", Formatters.formatBytes(-10L))
        assertEquals("512 B", Formatters.formatBytes(512L))
        assertEquals("1.5 MB", Formatters.formatBytes(1_572_864L))
        assertEquals("10.0 MB/s", Formatters.formatSpeed(10L * 1024L * 1024L))
        assertEquals("01:05", Formatters.formatDuration(65L))
    }

    @Test
    fun `active transfer progress clamps safely between zero and one`() {
        val empty = ActiveTransferState(
            peerName = "Peer",
            modeLabel = "Wi-Fi",
            fileName = "empty.bin",
            fileType = TransferFileType.OTHER,
            currentFileIndex = 1,
            totalFiles = 1,
            bytesTransferred = 100L,
            totalBytes = 0L,
            speedBytesPerSec = 0L,
            remainingSeconds = 0L
        )
        assertEquals(0f, empty.progressFraction, 0.0001f)
    }
}
