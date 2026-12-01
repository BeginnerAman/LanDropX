package com.landropx.engine.model

enum class TransferFileType {
    APK,
    IMAGE,
    VIDEO,
    ARCHIVE,
    DOCUMENT,
    OTHER;

    companion object {
        fun fromFileName(fileName: String): TransferFileType {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "apk" -> APK
                "jpg", "jpeg", "png", "webp", "heic", "gif" -> IMAGE
                "mp4", "mkv", "mov", "webm", "avi" -> VIDEO
                "zip", "rar", "7z", "tar", "gz" -> ARCHIVE
                "pdf", "doc", "docx", "txt", "md", "csv", "xls", "xlsx", "ppt", "pptx" -> DOCUMENT
                else -> OTHER
            }
        }
    }
}

enum class LinkBand {
    WIFI_6,
    WIFI_5_GHZ,
    WIFI_2_4_GHZ,
    HOTSPOT,
    OFFLINE
}

data class LocalLinkStatus(
    val band: LinkBand,
    val label: String,
    val localIp: String?,
    val isReady: Boolean
)

data class PeerDevice(
    val deviceId: String,
    val name: String,
    val isTrusted: Boolean,
    val isOnline: Boolean,
    val ipAddress: String? = null,
    val p2pAddress: String? = null
)

data class ActiveTransferState(
    val peerName: String,
    val modeLabel: String,
    val fileName: String,
    val fileType: TransferFileType,
    val currentFileIndex: Int,
    val totalFiles: Int,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val remainingSeconds: Long
) {
    val progressFraction: Float
        get() = if (totalBytes <= 0L) 0f else (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

data class TransferSummary(
    val peerName: String,
    val totalFiles: Int,
    val totalBytes: Long,
    val elapsedSeconds: Long,
    val averageSpeedBytesPerSec: Long,
    val wasPartial: Boolean = false,
    val containsSingleApk: Boolean = false
)

data class BrowserServerState(
    val isRunning: Boolean,
    val url: String,
    val pin: String,
    val connectedClients: Int
)

enum class SmartTextActionType {
    OTP,
    PHONE,
    URL
}

data class SmartTextAction(
    val type: SmartTextActionType,
    val label: String,
    val value: String
)

data class SmartTextNote(
    val id: String,
    val senderName: String,
    val body: String,
    val timestampLabel: String,
    val actions: List<SmartTextAction> = emptyList()
)
