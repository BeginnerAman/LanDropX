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
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

interface TargetFileHandle : Closeable {
    val displayName: String
    val uriString: String?
    val directFilePath: String?
    fun writeFully(buffer: ByteBuffer)
    fun finalizeSuccess()
    fun abortAndDelete()
}

interface TargetFileFactory {
    fun createTarget(
        fileId: Int,
        fileName: String,
        mimeType: String,
        category: PayloadCategory,
    ): TargetFileHandle
}

class AndroidTargetFileFactory(
    context: Context,
) : TargetFileFactory {
    private val appContext = context.applicationContext
    private val contentResolver = appContext.contentResolver

    override fun createTarget(
        fileId: Int,
        fileName: String,
        mimeType: String,
        category: PayloadCategory,
    ): TargetFileHandle {
        val cleanName = PayloadCategoryClassifier.sanitizeFileName(fileName)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            createMediaStoreTarget(cleanName, mimeType, category)
        } else {
            createLegacyTarget(fileId, cleanName, category)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun createMediaStoreTarget(
        cleanName: String,
        mimeType: String,
        category: PayloadCategory,
    ): TargetFileHandle {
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

        return MediaStoreTargetHandle(
            displayName = cleanName,
            uri = itemUri,
            pfd = pfd,
            contentResolver = contentResolver,
        )
    }

    @Suppress("DEPRECATION")
    private fun createLegacyTarget(
        fileId: Int,
        cleanName: String,
        category: PayloadCategory,
    ): TargetFileHandle {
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
        return FileTargetHandle(
            displayName = finalFile.name,
            partFile = partFile,
            finalFile = finalFile,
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
    private val uri: Uri,
    private val pfd: ParcelFileDescriptor,
    private val contentResolver: android.content.ContentResolver,
) : TargetFileHandle {
    private val fos = FileOutputStream(pfd.fileDescriptor)
    private val channel: FileChannel = fos.channel
    private var finalized = false

    override val uriString: String = uri.toString()
    override val directFilePath: String? = null

    override fun writeFully(buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            channel.write(buffer)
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
        finalized = true
    }

    override fun abortAndDelete() {
        closeQuietly()
        if (!finalized) {
            runCatching { contentResolver.delete(uri, null, null) }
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
}

class FileTargetHandle(
    override val displayName: String,
    private val partFile: File,
    private val finalFile: File,
) : TargetFileHandle {
    private val fos = FileOutputStream(partFile)
    private val channel: FileChannel = fos.channel
    private var finalized = false

    override val uriString: String? = null
    override val directFilePath: String
        get() = finalFile.absolutePath

    override fun writeFully(buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            channel.write(buffer)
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
        finalized = true
    }

    override fun abortAndDelete() {
        closeQuietly()
        if (!finalized) {
            runCatching { partFile.delete() }
        }
    }

    override fun close() {
        closeQuietly()
    }

    private fun closeQuietly() {
        runCatching { channel.close() }
        runCatching { fos.close() }
    }
}
