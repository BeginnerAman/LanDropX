package com.landropx.app.core.storage

import androidx.compose.runtime.Immutable
import java.util.Locale

enum class TransferRole(val wireCode: Byte) {
    SENDER('S'.code.toByte()),
    RECEIVER('R'.code.toByte()),
    ;

    fun opposite(): TransferRole = if (this == SENDER) RECEIVER else SENDER

    companion object {
        fun fromWireCode(code: Byte): TransferRole? = when (code.toInt().toChar()) {
            'S' -> SENDER
            'R' -> RECEIVER
            else -> null
        }
    }
}

enum class PayloadCategory(val wireCode: Byte) {
    APK(1),
    IMAGE(2),
    VIDEO(3),
    DOCUMENT(4),
    ARCHIVE(5),
    OTHER(6),
    ;

    companion object {
        fun fromWireCode(code: Byte): PayloadCategory =
            entries.firstOrNull { it.wireCode == code } ?: OTHER
    }
}

@Immutable
data class OutgoingPayloadItem(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: PayloadCategory,
    val sourceUriString: String,
    val directFilePath: String? = null,
    val packageName: String? = null,
    val isSplitApk: Boolean = false,
)

@Immutable
data class InstalledAppEntry(
    val packageName: String,
    val appLabel: String,
    val versionName: String,
    val sourceApkPath: String,
    val apkSizeBytes: Long,
    val hasSplitApks: Boolean,
) {
    fun toOutgoingPayloadItem(): OutgoingPayloadItem {
        val safeBase = PayloadCategoryClassifier.sanitizeFileName("${appLabel}_${versionName}").ifBlank { packageName }
        return OutgoingPayloadItem(
            id = "apk:$packageName",
            name = "$safeBase.apk",
            sizeBytes = apkSizeBytes,
            mimeType = MIME_APK,
            category = PayloadCategory.APK,
            sourceUriString = "file://$sourceApkPath",
            directFilePath = sourceApkPath,
            packageName = packageName,
            isSplitApk = hasSplitApks,
        )
    }

    companion object {
        const val MIME_APK = "application/vnd.android.package-archive"
    }
}

object PayloadCategoryClassifier {

    fun classify(fileName: String, mimeType: String?): PayloadCategory {
        val lowerName = fileName.lowercase(Locale.US)
        val lowerMime = mimeType.orEmpty().lowercase(Locale.US)
        return when {
            lowerName.endsWith(".apk") || lowerMime == InstalledAppEntry.MIME_APK -> PayloadCategory.APK
            lowerMime.startsWith("image/") || lowerName.hasAnyExtension(IMAGE_EXTS) -> PayloadCategory.IMAGE
            lowerMime.startsWith("video/") || lowerName.hasAnyExtension(VIDEO_EXTS) -> PayloadCategory.VIDEO
            lowerMime.contains("zip") || lowerMime.contains("compressed") ||
                lowerMime.contains("archive") || lowerName.hasAnyExtension(ARCHIVE_EXTS) -> PayloadCategory.ARCHIVE
            lowerMime.startsWith("text/") || lowerMime.contains("pdf") ||
                lowerMime.contains("document") || lowerName.hasAnyExtension(DOC_EXTS) -> PayloadCategory.DOCUMENT
            else -> PayloadCategory.OTHER
        }
    }

    fun sanitizeFileName(rawName: String, fallback: String = "landropx_file"): String {
        val cleaned = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001F<>:\"|?*]"), "_")
            .trim()
            .trimStart('.')
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") {
            return fallback
        }
        return cleaned.take(180)
    }

    private fun String.hasAnyExtension(exts: Set<String>): Boolean {
        val dot = lastIndexOf('.')
        if (dot < 0 || dot == length - 1) return false
        return substring(dot + 1) in exts
    }

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "bmp")
    private val VIDEO_EXTS = setOf("mp4", "mkv", "mov", "webm", "avi", "3gp", "m4v")
    private val ARCHIVE_EXTS = setOf("zip", "7z", "rar", "tar", "gz", "bz2", "xz")
    private val DOC_EXTS = setOf("pdf", "txt", "md", "csv", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "json")
}
