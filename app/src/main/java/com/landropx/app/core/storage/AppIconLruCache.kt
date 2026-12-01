package com.landropx.app.core.storage

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.landropx.app.core.common.DispatcherProvider
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-JVM helpers for deterministic downsampling and cache key/memory sizing.
 */
object IconDownsampler {

    const val DEFAULT_MAX_CACHE_KB: Int = 6 * 1024 // 6 MB budget (~120–160 48dp ARGB_8888 icons)

    fun appCacheKey(packageName: String, targetPx: Int): String =
        "apk:$packageName@${targetPx.coerceAtLeast(1)}"

    fun mediaCacheKey(sourceKey: String, targetPx: Int): String =
        "media:$sourceKey@${targetPx.coerceAtLeast(1)}"

    fun computeInSampleSize(srcWidth: Int, srcHeight: Int, targetPx: Int): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || targetPx <= 0) return 1
        var inSampleSize = 1
        val halfWidth = srcWidth / 2
        val halfHeight = srcHeight / 2
        while ((halfWidth / inSampleSize) >= targetPx && (halfHeight / inSampleSize) >= targetPx) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    fun computeFitDimensions(srcWidth: Int, srcHeight: Int, maxTargetPx: Int): Pair<Int, Int> {
        val safeTarget = maxTargetPx.coerceAtLeast(1)
        if (srcWidth <= 0 || srcHeight <= 0) return safeTarget to safeTarget
        val largest = max(srcWidth, srcHeight)
        if (largest <= safeTarget) return srcWidth to srcHeight
        val scale = safeTarget.toFloat() / largest.toFloat()
        return max(1, (srcWidth * scale).roundToInt()) to max(1, (srcHeight * scale).roundToInt())
    }

    fun estimateBitmapKb(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return 1
        val bytes = width.toLong() * height.toLong() * 4L
        return max(1, ((bytes + 1023L) / 1024L).toInt())
    }
}

/**
 * Thread-safe bounded LruCache storing exact display-sized icons and media thumbnails.
 * Never decodes on Main thread; synchronous lookups return immediately on cache hits.
 */
class AppIconLruCache(
    context: Context,
    private val dispatchers: DispatcherProvider,
    maxCacheKb: Int = IconDownsampler.DEFAULT_MAX_CACHE_KB,
) {
    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager
    private val contentResolver: ContentResolver = appContext.contentResolver

    private val memoryCache = object : LruCache<String, ImageBitmap>(maxCacheKb.coerceAtLeast(512)) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            IconDownsampler.estimateBitmapKb(value.width, value.height)
    }

    fun getCachedAppIcon(packageName: String, targetPx: Int): ImageBitmap? {
        val safePx = targetPx.coerceIn(24, 256)
        return memoryCache.get(IconDownsampler.appCacheKey(packageName, safePx))
    }

    fun getCachedMediaThumbnail(sourceKey: String, targetPx: Int): ImageBitmap? {
        val safePx = targetPx.coerceIn(24, 256)
        return memoryCache.get(IconDownsampler.mediaCacheKey(sourceKey, safePx))
    }

    suspend fun loadAppIcon(packageName: String, targetPx: Int): ImageBitmap? {
        val safePx = targetPx.coerceIn(24, 256)
        val cacheKey = IconDownsampler.appCacheKey(packageName, safePx)
        memoryCache.get(cacheKey)?.let { return it }

        return withContext(dispatchers.io) {
            coroutineContext.ensureActive()
            memoryCache.get(cacheKey)?.let { return@withContext it }

            val drawable = runCatching {
                packageManager.getApplicationIcon(packageName)
            }.getOrNull() ?: return@withContext null

            coroutineContext.ensureActive()
            val decoded = runCatching {
                drawableToDownsampledImageBitmap(drawable, safePx)
            }.getOrNull() ?: return@withContext null

            memoryCache.put(cacheKey, decoded)
            decoded
        }
    }

    suspend fun loadMediaThumbnail(
        sourceUriString: String?,
        directFilePath: String?,
        category: PayloadCategory,
        targetPx: Int,
    ): ImageBitmap? {
        val sourceKey = directFilePath ?: sourceUriString ?: return null
        if (category != PayloadCategory.IMAGE &&
            category != PayloadCategory.VIDEO &&
            category != PayloadCategory.APK
        ) {
            return null
        }

        val safePx = targetPx.coerceIn(24, 256)
        val cacheKey = IconDownsampler.mediaCacheKey(sourceKey, safePx)
        memoryCache.get(cacheKey)?.let { return it }

        return withContext(dispatchers.io) {
            coroutineContext.ensureActive()
            memoryCache.get(cacheKey)?.let { return@withContext it }

            val decoded = runCatching {
                when (category) {
                    PayloadCategory.APK -> decodeApkFileIcon(directFilePath, safePx)
                    PayloadCategory.IMAGE -> decodeImageThumbnail(sourceUriString, directFilePath, safePx)
                    PayloadCategory.VIDEO -> decodeVideoThumbnail(sourceUriString, directFilePath, safePx)
                    else -> null
                }
            }.getOrNull()?.let { centerCropOrFitBitmap(it, safePx).asImageBitmap() }
                ?: return@withContext null

            memoryCache.put(cacheKey, decoded)
            decoded
        }
    }

    fun clear() {
        memoryCache.evictAll()
    }

    private fun drawableToDownsampledImageBitmap(drawable: Drawable, targetPx: Int): ImageBitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            val src = drawable.bitmap
            val (w, h) = IconDownsampler.computeFitDimensions(src.width, src.height, targetPx)
            val scaled = if (src.width != w || src.height != h) {
                Bitmap.createScaledBitmap(src, w, h, true)
            } else {
                src
            }
            return scaled.asImageBitmap()
        }

        val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 } ?: targetPx
        val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 } ?: targetPx
        val (outW, outH) = IconDownsampler.computeFitDimensions(intrinsicW, intrinsicH, targetPx)
        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap.asImageBitmap()
    }

    private fun decodeApkFileIcon(directFilePath: String?, targetPx: Int): Bitmap? {
        val path = directFilePath ?: return null
        val file = File(path)
        if (!file.exists() || !file.canRead()) return null
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageArchiveInfo(path, 0)
        } ?: return null
        val appInfo = pkgInfo.applicationInfo ?: return null
        appInfo.sourceDir = path
        appInfo.publicSourceDir = path
        val drawable = appInfo.loadIcon(packageManager) ?: return null
        val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 } ?: targetPx
        val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 } ?: targetPx
        val (outW, outH) = IconDownsampler.computeFitDimensions(intrinsicW, intrinsicH, targetPx)
        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bmp
    }

    private fun decodeImageThumbnail(
        sourceUriString: String?,
        directFilePath: String?,
        targetPx: Int,
    ): Bitmap? {
        if (directFilePath != null) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(directFilePath, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = IconDownsampler.computeInSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(directFilePath, opts)?.let { return it }
            }
        }

        val uri = sourceUriString?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == ContentResolver.SCHEME_CONTENT) {
            runCatching {
                return contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = IconDownsampler.computeInSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }

    private fun decodeVideoThumbnail(
        sourceUriString: String?,
        directFilePath: String?,
        targetPx: Int,
    ): Bitmap? {
        val uri = sourceUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            uri != null &&
            uri.scheme == ContentResolver.SCHEME_CONTENT
        ) {
            runCatching {
                return contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }
        }

        val retriever = MediaMetadataRetriever()
        return try {
            if (directFilePath != null) {
                retriever.setDataSource(directFilePath)
            } else if (uri != null) {
                retriever.setDataSource(appContext, uri)
            } else {
                return null
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetPx, targetPx)
            } else {
                @Suppress("DEPRECATION")
                retriever.getFrameAtTime(-1L)
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun centerCropOrFitBitmap(src: Bitmap, targetPx: Int): Bitmap {
        val side = min(src.width, src.height)
        if (side <= 0) return src
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val cropped = if (src.width != src.height) {
            Bitmap.createBitmap(src, x, y, side, side)
        } else {
            src
        }
        val finalBitmap = if (cropped.width != targetPx || cropped.height != targetPx) {
            Bitmap.createScaledBitmap(cropped, targetPx, targetPx, true)
        } else {
            cropped
        }
        if (cropped !== src && finalBitmap !== cropped && !cropped.isRecycled) {
            cropped.recycle()
        }
        if (finalBitmap !== src && !src.isRecycled) {
            src.recycle()
        }
        return finalBitmap
    }
}
