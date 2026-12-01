package com.landropx.app.core.storage

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.landropx.app.core.transfer.Crc32Calculator
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

interface TargetFileHandle : Closeable {
    val displayName: String
    val uriString: String?
    val directFilePath: String?
    val resumeOffset: Long
    val currentBytesWritten: Long

    fun updatePrefixCrc32(offset: Long, crc: java.util.zip.CRC32)
    fun writeFully(buffer: ByteBuffer)
    fun flushProgress()
    fun finalizeSuccess()
    fun closePreservingPartial()
    fun abortAndDelete()
}

interface TargetFileFactory {
    fun queryTrustedResumeOffset(
        fileName: String,
        category: PayloadCategory,
        expectedSizeBytes: Long,
    ): Long

    fun createOrResumeTarget(
        fileId: Int,
        fileName: String,
        mimeType: String,
        category: PayloadCategory,
        expectedSizeBytes: Long,
        resumeOffset: Long,
    ): TargetFileHandle

    fun deletePartialForKey(
        fileName: String,
        category: PayloadCategory,
        expectedSizeBytes: Long,
    )
}

class AndroidTargetFileFactory(
    context: Context,
    private val resumeJournal: ResumeJournal,
) : TargetFileFactory {
    private val appContext = context.applicationContext
    private val contentResolver = appContext.contentResolver

    override fun queryTrustedResumeOffset(
        fileName: String,
        category: PayloadCategory,
        expectedSizeBytes: Long,
    ): Long {
        if (expectedSizeBytes <= 0L) return 0L
        val cleanName = PayloadCategoryClassifier.sanitizeFileName(fileName)
        val key = ResumeKey(cleanName, expectedSizeBytes, category)
        val entry = resumeJournal.getEntry(key) ?: return 0L

        val actualLength = if (entry.isMediaStoreUri && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val uri = Uri.parse(entry.targetLocation)
                contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).channel.use { it.size() }
                } ?: -1L
            }.getOrDefault(-1L)
        } else if (!entry.isMediaStoreUri) {
            val file = File(entry.targetLocation)
            if (file.exists()) file.length() else -1L
        } else {
            -1L
        }

        if (actualLength <= 0L) {
            resumeJournal.remove(key)
            return 0L
        }
        return minOf(entry.receivedBytes, actualLength, expectedSizeBytes).coerceAtLeast(0L)
    }

    override fun createOrResumeTarget(
        fileId: Int,
        fileName: String,
        mimeType: String,
        category: PayloadCategory,
        expectedSizeBytes: Long,
        resumeOffset: Long,
    ): TargetFileHandle {
        val cleanName = PayloadCategoryClassifier.sanitizeFileName(fileName)
        val key = ResumeKey(cleanName, expectedSizeBytes, category)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            createOrResumeMediaStoreTarget(key, cleanName, mimeType, category, resumeOffset)
        } else {
            createOrResumeLegacyTarget(key, fileId, cleanName, category, resumeOffset)
        }
    }

    override fun deletePartialForKey(
        fileName: String,
        category: PayloadCategory,
        expectedSizeBytes: Long,
    ) {
        val cleanName = PayloadCategoryClassifier.sanitizeFileName(fileName)
        val key = ResumeKey(cleanName, expectedSizeBytes, category)
        val entry = resumeJournal.getEntry(key) ?: return
        if (entry.isMediaStoreUri) {
            runCatching { contentResolver.delete(Uri.parse(entry.targetLocation), null, null) }
        } else {
            runCatching { File(entry.targetLocation).delete() }
        }
        resumeJournal.remove(key)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun createOrResumeMediaStoreTarget(
        key: ResumeKey,
        cleanName: String,
        mimeType: String,
        category: PayloadCategory,
        requestedOffset: Long,
    ): TargetFileHandle {
        if (requestedOffset > 0L) {
            val existing = resumeJournal.getEntry(key)
            if (existing != null && existing.isMediaStoreUri) {
                val uri = Uri.parse(existing.targetLocation)
                val pfd = runCatching { contentResolver.openFileDescriptor(uri, "rw") }.getOrNull()
                if (pfd != null) {
                    return MediaStoreTargetHandle(
                        displayName = cleanName,
                        resumeKey = key,
                        uri = uri,
                        pfd = pfd,
                        contentResolver = contentResolver,
                        resumeJournal = resumeJournal,
                        resumeOffset = requestedOffset,
                    )
                }
            }
        }

        val (collection, relativeFolder) = when (category) {
            PayloadCategory.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                "${Environment.DIRECTORY_PICTURES}/LanDropX"

            PayloadCategory.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                "${Environment.DIRECTORY_MOVIES}/LanDropX"

            PayloadCategory.APK,
            PayloadCategory.DOCUMENT,
            PayloadCategory.ARCHIVE,
            PayloadCategory.OTHER,
            -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                "${Environment.DIRECTORY_DOWNLOADS}/LanDropX"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = contentResolver.insert(collection, values)
            ?: throw IOException("Failed to create MediaStore entry for $cleanName")

        val pfd = runCatching { contentResolver.openFileDescriptor(itemUri, "rw") }.getOrNull()
        if (pfd == null) {
            runCatching { contentResolver.delete(itemUri, null, null) }
            throw IOException("Failed to open writable descriptor for $cleanName")
        }

        resumeJournal.upsert(
            ResumeEntry(
                key = key,
                isMediaStoreUri = true,
                targetLocation = itemUri.toString(),
                receivedBytes = 0L,
            ),
        )

        return MediaStoreTargetHandle(
            displayName = cleanName,
            resumeKey = key,
            uri = itemUri,
            pfd = pfd,
            contentResolver = contentResolver,
            resumeJournal = resumeJournal,
            resumeOffset = 0L,
        )
    }

    @Suppress("DEPRECATION")
    private fun createOrResumeLegacyTarget(
        key: ResumeKey,
        fileId: Int,
        cleanName: String,
        category: PayloadCategory,
        requestedOffset: Long,
    ): TargetFileHandle {
        val existing = if (requestedOffset > 0L) resumeJournal.getEntry(key) else null
        if (existing != null && !existing.isMediaStoreUri) {
            val partFile = File(existing.targetLocation)
            if (partFile.exists()) {
                val finalFile = uniqueDestinationFile(partFile.parentFile ?: appContext.filesDir, cleanName)
                return FileTargetHandle(
                    displayName = finalFile.name,
                    partFile = partFile,
                    finalFile = finalFile,
                    resumeOffset = requestedOffset,
                    resumeKey = key,
                    resumeJournal = resumeJournal,
                )
            }
        }

        val hasLegacyWrite = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED

        val baseDir = if (hasLegacyWrite) {
            val publicType = when (category) {
                PayloadCategory.IMAGE -> Environment.DIRECTORY_PICTURES
                PayloadCategory.VIDEO -> Environment.DIRECTORY_MOVIES
                else -> Environment.DIRECTORY_DOWNLOADS
            }
            File(Environment.getExternalStoragePublicDirectory(publicType), "LanDropX")
        } else {
            File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "LanDropX")
        }

        if (!baseDir.exists() && !baseDir.mkdirs()) {
            throw IOException("Unable to create target directory: ${baseDir.absolutePath}")
        }

        val partFile = File(baseDir, ".${cleanName}.${fileId}.part")
        val finalFile = uniqueDestinationFile(baseDir, cleanName)
        resumeJournal.upsert(
            ResumeEntry(
                key = key,
                isMediaStoreUri = false,
                targetLocation = partFile.absolutePath,
                receivedBytes = 0L,
            ),
        )
        return FileTargetHandle(
            displayName = finalFile.name,
            partFile = partFile,
            finalFile = finalFile,
            resumeOffset = 0L,
            resumeKey = key,
            resumeJournal = resumeJournal,
        )
    }

    private fun uniqueDestinationFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (candidate.exists() && index < 10_000) {
            candidate = File(dir, "${stem}_($index)$ext")
            index++
        }
        return candidate
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
private class MediaStoreTargetHandle(
    override val displayName: String,
    private val resumeKey: ResumeKey,
    private val uri: Uri,
    private val pfd: ParcelFileDescriptor,
    private val contentResolver: android.content.ContentResolver,
    private val resumeJournal: ResumeJournal,
    override val resumeOffset: Long,
) : TargetFileHandle {
    private val fos = FileOutputStream(pfd.fileDescriptor)
    private val channel: FileChannel = fos.channel
    private var bytesWritten: Long = resumeOffset
    private var lastJournalBytes: Long = resumeOffset
    private var finalized = false

    init {
        if (resumeOffset > 0L) {
            channel.truncate(resumeOffset)
            channel.position(resumeOffset)
        }
    }

    override val uriString: String = uri.toString()
    override val directFilePath: String? = null
    override val currentBytesWritten: Long
        get() = bytesWritten

    override fun updatePrefixCrc32(offset: Long, crc: java.util.zip.CRC32) {
        if (offset <= 0L) return
        contentResolver.openFileDescriptor(uri, "r")?.use { readPfd ->
            FileInputStream(readPfd.fileDescriptor).channel.use { readChannel ->
                Crc32Calculator.updateFromChannelRange(crc, readChannel, 0L, offset)
            }
        } ?: throw IOException("Unable to read existing MediaStore partial prefix for CRC32")
    }

    override fun writeFully(buffer: ByteBuffer) {
        val count = buffer.remaining().toLong()
        while (buffer.hasRemaining()) {
            channel.write(buffer)
        }
        bytesWritten += count
        if (bytesWritten - lastJournalBytes >= JOURNAL_FLUSH_STEP_BYTES) {
            lastJournalBytes = bytesWritten
            resumeJournal.upsert(
                ResumeEntry(
                    key = resumeKey,
                    isMediaStoreUri = true,
                    targetLocation = uri.toString(),
                    receivedBytes = bytesWritten,
                ),
            )
        }
    }

    override fun flushProgress() {
        runCatching { channel.force(false) }
        if (!finalized && bytesWritten > 0L) {
            resumeJournal.upsert(
                ResumeEntry(
                    key = resumeKey,
                    isMediaStoreUri = true,
                    targetLocation = uri.toString(),
                    receivedBytes = bytesWritten,
                ),
            )
        }
    }

    override fun finalizeSuccess() {
        if (finalized) return
        runCatching { channel.force(false) }
        closeQuietly()
        val update = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        contentResolver.update(uri, update, null, null)
        resumeJournal.remove(resumeKey)
        finalized = true
    }

    override fun closePreservingPartial() {
        flushProgress()
        closeQuietly()
    }

    override fun abortAndDelete() {
        closeQuietly()
        if (!finalized) {
            runCatching { contentResolver.delete(uri, null, null) }
            resumeJournal.remove(resumeKey)
        }
    }

    override fun close() {
        closeQuietly()
    }

    private fun closeQuietly() {
        runCatching { channel.close() }
        runCatching { fos.close() }
        runCatching { pfd.close() }
    }

    companion object {
        private const val JOURNAL_FLUSH_STEP_BYTES = 1024L * 1024L
    }
}

class FileTargetHandle(
    override val displayName: String,
    private val partFile: File,
    private val finalFile: File,
    override val resumeOffset: Long = 0L,
    private val resumeKey: ResumeKey? = null,
    private val resumeJournal: ResumeJournal? = null,
) : TargetFileHandle {
    private val raf = RandomAccessFile(partFile, "rw")
    private val channel: FileChannel = raf.channel
    private var bytesWritten: Long = resumeOffset
    private var lastJournalBytes: Long = resumeOffset
    private var finalized = false

    init {
        if (resumeOffset > 0L) {
            channel.truncate(resumeOffset)
            channel.position(resumeOffset)
        } else {
            channel.truncate(0L)
            channel.position(0L)
        }
    }

    override val uriString: String? = null
    override val directFilePath: String
        get() = finalFile.absolutePath
    override val currentBytesWritten: Long
        get() = bytesWritten

    override fun updatePrefixCrc32(offset: Long, crc: java.util.zip.CRC32) {
        if (offset <= 0L) return
        Crc32Calculator.updateFromChannelRange(crc, channel, 0L, offset)
    }

    override fun writeFully(buffer: ByteBuffer) {
        val count = buffer.remaining().toLong()
        while (buffer.hasRemaining()) {
            channel.write(buffer)
        }
        bytesWritten += count
        if (resumeKey != null && resumeJournal != null && bytesWritten - lastJournalBytes >= JOURNAL_FLUSH_STEP_BYTES) {
            lastJournalBytes = bytesWritten
            resumeJournal.upsert(
                ResumeEntry(
                    key = resumeKey,
                    isMediaStoreUri = false,
                    targetLocation = partFile.absolutePath,
                    receivedBytes = bytesWritten,
                ),
            )
        }
    }

    override fun flushProgress() {
        runCatching { channel.force(false) }
        if (!finalized && bytesWritten > 0L && resumeKey != null && resumeJournal != null) {
            resumeJournal.upsert(
                ResumeEntry(
                    key = resumeKey,
                    isMediaStoreUri = false,
                    targetLocation = partFile.absolutePath,
                    receivedBytes = bytesWritten,
                ),
            )
        }
    }

    override fun finalizeSuccess() {
        if (finalized) return
        runCatching { channel.force(false) }
        closeQuietly()
        if (finalFile.exists()) {
            finalFile.delete()
        }
        if (!partFile.renameTo(finalFile)) {
            throw IOException("Failed to rename ${partFile.name} to ${finalFile.name}")
        }
        if (resumeKey != null) {
            resumeJournal?.remove(resumeKey)
        }
        finalized = true
    }

    override fun closePreservingPartial() {
        flushProgress()
        closeQuietly()
    }

    override fun abortAndDelete() {
        closeQuietly()
        if (!finalized) {
            runCatching { partFile.delete() }
            if (resumeKey != null) {
                resumeJournal?.remove(resumeKey)
            }
        }
    }

    override fun close() {
        closeQuietly()
    }

    private fun closeQuietly() {
        runCatching { channel.close() }
        runCatching { raf.close() }
    }

    companion object {
        private const val JOURNAL_FLUSH_STEP_BYTES = 1024L * 1024L
    }
}
