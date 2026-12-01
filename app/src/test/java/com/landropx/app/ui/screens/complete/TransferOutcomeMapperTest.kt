package com.landropx.app.ui.screens.complete

import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.transfer.QueueItemStatus
import com.landropx.app.core.transfer.ReceivedFileResult
import com.landropx.app.core.transfer.TransferQueueItemState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferOutcomeMapperTest {

    @Test
    fun `toUiItems handles 500 items with unique keys and pre-formatted sizes`() {
        val raw = (1..500).map { idx ->
            val isApk = idx % 10 == 0
            ReceivedFileResult(
                fileId = idx,
                name = if (isApk) "app_$idx.apk" else "photo_$idx.jpg",
                sizeBytes = idx * 1024L,
                mimeType = if (isApk) "application/vnd.android.package-archive" else "image/jpeg",
                category = if (isApk) PayloadCategory.APK else PayloadCategory.IMAGE,
                uriString = "content://downloads/$idx",
                directFilePath = null,
            )
        }

        val mapped = TransferOutcomeMapper.toUiItems(raw)
        assertEquals(500, mapped.size)
        assertEquals(500, mapped.map { it.key }.distinct().size)
        assertEquals("1.0 KB", mapped[0].formattedSize)
        assertFalse(mapped[0].isApk)
        assertTrue(mapped[9].isApk)
        assertEquals("10.0 KB", mapped[9].formattedSize)
    }

    @Test
    fun `queue item pre-formats size once upon instantiation`() {
        val queueItem = TransferQueueItemState(
            fileId = 7,
            name = "archive.zip",
            sizeBytes = 3L * 1024L * 1024L,
            category = PayloadCategory.ARCHIVE,
            status = QueueItemStatus.PENDING,
        )
        assertEquals("3.0 MB", queueItem.formattedSize)
    }
}
