package com.landropx.platform.storage

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.landropx.engine.http.HttpEngine
import com.landropx.engine.http.UploadPartSink
import com.landropx.engine.model.TransferFileType
import com.landropx.engine.util.NameSanitizer
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

data class OutboundFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val fileType: TransferFileType,
    val uri: Uri? = null,
    val directFile: File? = null
)

data class InstalledAppEntry(
    val packageName: String,
    val label: String,
    val apkFile: File,
    val sizeBytes: Long
)

interface InboundFileTarget : UploadPartSink {
    val fileName: String
    val outputStream: OutputStream
    val locationLabel: String
}

/**
 * Play-Store-compliant storage layer:
 * - Outbound: SAF URIs + launcher-queried non-restricted APKs (no QUERY_ALL_PACKAGES)
 * - Inbound: MediaStore.Downloads IS_PENDING on API 29+, atomic .part rename on API 26–28
 */
class StorageManager(
    private val context: Context
) {
    fun fromPickedUris(uris: List<Uri>): List<OutboundFile> {
        val cr = context.contentResolver
        return uris.mapNotNull { uri ->
            var displayName: String? = null
            var size = -1L
            runCatching {
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
            }
            if (size < 0L) {
                size = runCatching {
                    cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
                }.getOrDefault(0L).coerceAtLeast(0L)
            }
            val safeName = NameSanitizer.sanitizeFileName(displayName, "shared")
            val mime = cr.getType(uri) ?: HttpEngine.mimeForFileName(safeName)
            OutboundFile(
                id = UUID.randomUUID().toString().take(12),
                name = safeName,
                sizeBytes = size,
                mimeType = mime,
                fileType = TransferFileType.fromFileName(safeName),
                uri = uri
            )
        }
    }

    @Suppress("DEPRECATION")
    fun listShareableInstalledApps(): List<InstalledAppEntry> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val seen = HashSet<String>()
        val result = ArrayList<InstalledAppEntry>()
        for (info in resolved) {
            val appInfo = info.activityInfo?.applicationInfo ?: continue
            val pkg = appInfo.packageName ?: continue
            if (!seen.add(pkg)) continue
            val isSystemOnly = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            if (isSystemOnly) continue

            val apkPath = appInfo.publicSourceDir ?: continue
            val file = File(apkPath)
            if (!file.exists() || !file.canRead()) continue
            val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
            result.add(
                InstalledAppEntry(
                    packageName = pkg,
                    label = label,
                    apkFile = file,
                    sizeBytes = file.length()
                )
            )
        }
        return result.sortedBy { it.label.lowercase() }
    }

    fun toOutboundApk(entry: InstalledAppEntry): OutboundFile {
        val safeName = NameSanitizer.sanitizeFileName("${entry.label}.apk", "app")
        return OutboundFile(
            id = UUID.randomUUID().toString().take(12),
            name = safeName,
            sizeBytes = entry.sizeBytes,
            mimeType = "application/vnd.android.package-archive",
            fileType = TransferFileType.APK,
            directFile = entry.apkFile
        )
    }

    fun openOutboundStream(item: OutboundFile): InputStream? {
        return when {
            item.directFile != null -> runCatching { FileInputStream(item.directFile) }.getOrNull()
            item.uri != null -> runCatching { context.contentResolver.openInputStream(item.uri) }.getOrNull()
            else -> null
        }
    }

    fun openInboundTarget(rawFileName: String, mimeType: String): InboundFileTarget {
        val safeName = NameSanitizer.sanitizeFileName(rawFileName, "received")
        val resolvedMime = mimeType.ifBlank { HttpEngine.mimeForFileName(safeName) }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            openMediaStoreTarget(safeName, resolvedMime)
        } else {
            openLegacyDownloadTarget(safeName)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun openMediaStoreTarget(safeName: String, mimeType: String): InboundFileTarget {
        val cr = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/LanDropX")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create MediaStore download entry for $safeName")
        val stream = cr.openOutputStream(uri)
            ?: run {
                cr.delete(uri, null, null)
                throw IOException("Unable to open MediaStore output stream for $safeName")
            }
        val buffered = BufferedOutputStream(stream, 64 * 1024)

        return object : InboundFileTarget {
            override val fileName: String = safeName
            override val outputStream: OutputStream = buffered
            override val locationLabel: String = "Downloads/LanDropX"
            private var finalized = false

            override fun write(buffer: ByteArray, offset: Int, length: Int) {
                buffered.write(buffer, offset, length)
            }

            override fun commit() {
                if (finalized) return
                finalized = true
                buffered.flush()
                buffered.close()
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                cr.update(uri, done, null, null)
            }

            override fun abort() {
                if (finalized) return
                finalized = true
                runCatching { buffered.close() }
                runCatching { cr.delete(uri, null, null) }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun openLegacyDownloadTarget(safeName: String): InboundFileTarget {
        val hasPublicWrite = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED

        val baseDir = if (hasPublicWrite) {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LanDropX")
        } else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "LanDropX")
        }
        if (!baseDir.exists() && !baseDir.mkdirs()) {
            throw IOException("Unable to create directory ${baseDir.absolutePath}")
        }

        val finalFile = uniqueFile(baseDir, safeName)
        val partFile = File(baseDir, ".${finalFile.name}.${UUID.randomUUID().toString().take(6)}.part")
        val buffered = BufferedOutputStream(FileOutputStream(partFile), 64 * 1024)
        val label = if (hasPublicWrite) "Downloads/LanDropX" else "App Downloads/LanDropX"

        return object : InboundFileTarget {
            override val fileName: String = finalFile.name
            override val outputStream: OutputStream = buffered
            override val locationLabel: String = label
            private var finalized = false

            override fun write(buffer: ByteArray, offset: Int, length: Int) {
                buffered.write(buffer, offset, length)
            }

            override fun commit() {
                if (finalized) return
                finalized = true
                buffered.flush()
                buffered.close()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
            }

            override fun abort() {
                if (finalized) return
                finalized = true
                runCatching { buffered.close() }
                runCatching { partFile.delete() }
            }
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var idx = 1
        while (candidate.exists() && idx < 1000) {
            candidate = File(dir, "$stem ($idx)$ext")
            idx++
        }
        return candidate
    }
}
