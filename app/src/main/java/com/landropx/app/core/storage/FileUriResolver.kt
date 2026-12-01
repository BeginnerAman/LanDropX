package com.landropx.app.core.storage

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.landropx.app.core.common.DispatcherProvider
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.util.UUID

interface SourceFileHandle : Closeable {
    val sizeBytes: Long
    fun openChannel(): FileChannel?
    fun openFallbackStream(): InputStream
}

fun interface UriPayloadResolver {
    suspend fun resolveOutgoingUris(uris: List<Uri>): List<OutgoingPayloadItem>
}

class FileUriResolver(
    context: Context,
    private val dispatchers: DispatcherProvider,
) : UriPayloadResolver {
    private val contentResolver = context.applicationContext.contentResolver

    override suspend fun resolveOutgoingUris(uris: List<Uri>): List<OutgoingPayloadItem> = withContext(dispatchers.io) {
        uris.mapNotNull { uri -> resolveSingleUri(uri) }
    }

    private fun resolveSingleUri(uri: Uri): OutgoingPayloadItem? {
        return runCatching {
            var displayName: String? = null
            var sizeBytes = -1L

            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

            if (sizeBytes < 0L) {
                contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length >= 0L) {
                        sizeBytes = afd.length
                    }
                }
            }
            if (sizeBytes < 0L) {
                sizeBytes = 0L
            }

            val rawName = displayName ?: uri.lastPathSegment ?: "file_${System.currentTimeMillis()}"
            val cleanName = PayloadCategoryClassifier.sanitizeFileName(rawName)
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            val category = PayloadCategoryClassifier.classify(cleanName, mime)

            OutgoingPayloadItem(
                id = "uri:${UUID.randomUUID()}",
                name = cleanName,
                sizeBytes = sizeBytes,
                mimeType = mime,
                category = category,
                sourceUriString = uri.toString(),
                directFilePath = null,
            )
        }.getOrNull()
    }

    fun openSourceHandle(item: OutgoingPayloadItem): SourceFileHandle {
        val directPath = item.directFilePath
        if (directPath != null) {
            val file = File(directPath)
            if (file.exists() && file.canRead()) {
                return DirectFileSourceHandle(file, item.sizeBytes.coerceAtLeast(file.length()))
            }
        }
        val uri = Uri.parse(item.sourceUriString)
        return ContentUriSourceHandle(contentResolver, uri, item.sizeBytes)
    }

    private class DirectFileSourceHandle(
        private val file: File,
        override val sizeBytes: Long,
    ) : SourceFileHandle {
        private var inputStream: FileInputStream? = null

        override fun openChannel(): FileChannel {
            val stream = FileInputStream(file)
            inputStream = stream
            return stream.channel
        }

        override fun openFallbackStream(): InputStream {
            return FileInputStream(file).also { inputStream = it }
        }

        override fun close() {
            runCatching { inputStream?.close() }
        }
    }

    private class ContentUriSourceHandle(
        private val contentResolver: android.content.ContentResolver,
        private val uri: Uri,
        override val sizeBytes: Long,
    ) : SourceFileHandle {
        private var pfd: ParcelFileDescriptor? = null
        private var pfdStream: FileInputStream? = null
        private var fallbackStream: InputStream? = null

        override fun openChannel(): FileChannel? {
            return runCatching {
                val descriptor = contentResolver.openFileDescriptor(uri, "r") ?: return null
                pfd = descriptor
                val fis = FileInputStream(descriptor.fileDescriptor)
                pfdStream = fis
                val channel = fis.channel
                // Ensure the underlying descriptor supports seeking/size queries before attempting zero-copy.
                if (channel.size() < 0L) {
                    closeChannelHandles()
                    return null
                }
                channel
            }.getOrNull()
        }

        override fun openFallbackStream(): InputStream {
            closeChannelHandles()
            val stream = contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open input stream for $uri")
            fallbackStream = stream
            return stream
        }

        private fun closeChannelHandles() {
            runCatching { pfdStream?.close() }
            pfdStream = null
            runCatching { pfd?.close() }
            pfd = null
        }

        override fun close() {
            closeChannelHandles()
            runCatching { fallbackStream?.close() }
            fallbackStream = null
        }
    }
}
