package com.landropx.app.core.storage

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.pm.PackageInfoCompat
import com.landropx.app.core.common.DispatcherProvider
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Discovers launchable user apps via Play-Store-safe <queries> launcher intent
 * (zero QUERY_ALL_PACKAGES usage).
 */
class InstalledAppsRepository(
    context: Context,
    private val dispatchers: DispatcherProvider,
) {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager
    private val iconCache = LruCache<String, ImageBitmap>(64)

    suspend fun loadLaunchableApps(): List<InstalledAppEntry> = withContext(dispatchers.io) {
        runCatching {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    launcherIntent,
                    PackageManager.ResolveInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(launcherIntent, 0)
            }

            val seenPackages = HashSet<String>()
            val entries = ArrayList<InstalledAppEntry>(resolved.size)
            for (info in resolved) {
                val activityInfo = info.activityInfo ?: continue
                val appInfo = activityInfo.applicationInfo ?: continue
                val pkg = appInfo.packageName ?: continue
                if (pkg == appContext.packageName || !seenPackages.add(pkg)) continue

                val isSystemOnly = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                if (isSystemOnly) continue

                val sourcePath = appInfo.sourceDir ?: continue
                val apkFile = File(sourcePath)
                if (!apkFile.exists() || !apkFile.canRead()) continue

                val label = runCatching {
                    info.loadLabel(packageManager).toString().trim()
                }.getOrDefault(pkg).ifBlank { pkg }

                val versionName = runCatching {
                    val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        packageManager.getPackageInfo(pkg, 0)
                    }
                    pkgInfo.versionName ?: PackageInfoCompat.getLongVersionCode(pkgInfo).toString()
                }.getOrDefault("1.0")

                val hasSplit = appInfo.splitSourceDirs?.isNotEmpty() == true
                entries.add(
                    InstalledAppEntry(
                        packageName = pkg,
                        appLabel = label,
                        versionName = versionName,
                        sourceApkPath = sourcePath,
                        apkSizeBytes = apkFile.length(),
                        hasSplitApks = hasSplit,
                    ),
                )
            }
            entries.sortedBy { it.appLabel.lowercase() }
        }.getOrDefault(emptyList())
    }

    suspend fun loadAppIcon(packageName: String): ImageBitmap? {
        iconCache.get(packageName)?.let { return it }
        return withContext(dispatchers.io) {
            runCatching {
                val drawable = packageManager.getApplicationIcon(packageName)
                val bitmap = drawableToBitmap(drawable)
                val imageBitmap = bitmap.asImageBitmap()
                iconCache.put(packageName, imageBitmap)
                imageBitmap
            }.getOrNull()
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val width = drawable.intrinsicWidth.coerceIn(48, 128)
        val height = drawable.intrinsicHeight.coerceIn(48, 128)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
