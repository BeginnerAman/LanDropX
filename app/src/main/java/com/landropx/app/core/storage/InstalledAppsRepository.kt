package com.landropx.app.core.storage

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.pm.PackageInfoCompat
import com.landropx.app.core.common.DispatcherProvider
import kotlinx.coroutines.withContext
import java.io.File

fun interface LaunchableAppsProvider {
    suspend fun loadLaunchableApps(): List<InstalledAppEntry>
}

/**
 * Discovers launchable user apps via Play-Store-safe <queries> launcher intent
 * (zero QUERY_ALL_PACKAGES usage) and delegates icon decoding/caching to [AppIconLruCache].
 */
class InstalledAppsRepository(
    context: Context,
    private val dispatchers: DispatcherProvider,
    private val iconCache: AppIconLruCache = AppIconLruCache(context, dispatchers),
) : LaunchableAppsProvider {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager

    override suspend fun loadLaunchableApps(): List<InstalledAppEntry> = withContext(dispatchers.io) {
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

    fun getCachedAppIcon(packageName: String, targetPx: Int): ImageBitmap? =
        iconCache.getCachedAppIcon(packageName, targetPx)

    suspend fun loadAppIcon(packageName: String, targetPx: Int = 128): ImageBitmap? =
        iconCache.loadAppIcon(packageName, targetPx)
}
