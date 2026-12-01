package com.landropx.app.core.transfer

import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.TransferRole

enum class TransferPathMode {
    ZERO_COPY_CHANNEL,
    DIRECT_BUFFER_FALLBACK,
}

enum class QueueItemStatus {
    PENDING,
    ACTIVE,
    COMPLETED,
    SKIPPED,
}

data class TransferQueueItemState(
    val fileId: Int,
    val name: String,
    val sizeBytes: Long,
    val category: PayloadCategory,
    val status: QueueItemStatus,
)

data class ReceivedFileResult(
    val fileId: Int,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: PayloadCategory,
    val uriString: String?,
    val directFilePath: String?,
)

sealed interface TransferSessionState {
    data object Idle : TransferSessionState

    data class Transferring(
        val role: TransferRole,
        val peerName: String,
        val currentIndex: Int,
        val totalFiles: Int,
        val currentFileName: String,
        val currentFileCategory: PayloadCategory,
        val currentFileBytesTransferred: Long,
        val currentFileTotalBytes: Long,
        val totalBytesTransferred: Long,
        val totalBatchBytes: Long,
        val speedBytesPerSec: Long,
        val etaSeconds: Long?,
        val queueItems: List<TransferQueueItemState>,
        val activeTransferMode: TransferPathMode? = null,
    ) : TransferSessionState

    data class Completed(
        val role: TransferRole,
        val completedFiles: Int,
        val totalFiles: Int,
        val totalBytes: Long,
        val averageSpeedBytesPerSec: Long,
        val elapsedMillis: Long,
        val receivedItems: List<ReceivedFileResult> = emptyList(),
    ) : TransferSessionState

    data class Cancelled(
        val role: TransferRole,
        val reason: String,
    ) : TransferSessionState

    data class Failed(
        val role: TransferRole,
        val message: String,
    ) : TransferSessionState
}
