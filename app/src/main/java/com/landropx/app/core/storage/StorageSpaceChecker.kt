package com.landropx.app.core.storage

import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.io.File

data class StorageCheckResult(
    val hasEnoughSpace: Boolean,
    val requiredBytes: Long,
    val safetyMarginBytes: Long,
    val availableBytes: Long,
) {
    val totalNeededBytes: Long
        get() = requiredBytes + safetyMarginBytes
}

interface StorageSpaceProvider {
    fun queryAvailableBytes(): Long
}

class AndroidStorageSpaceProvider(
    context: Context,
) : StorageSpaceProvider {
    private val appContext = context.applicationContext

    override fun queryAvailableBytes(): Long {
        val candidateDirs = listOfNotNull(
            runCatching { Environment.getExternalStorageDirectory() }.getOrNull(),
            appContext.getExternalFilesDir(null),
            appContext.filesDir,
        )
        for (dir in candidateDirs) {
            val bytes = readStatFsAvailable(dir)
            if (bytes >= 0L) return bytes
        }
        return 0L
    }

    private fun readStatFsAvailable(dir: File): Long {
        return runCatching {
            if (!dir.exists()) return -1L
            StatFs(dir.absolutePath).availableBytes
        }.getOrDefault(-1L)
    }
}

class StorageSpaceChecker(
    private val spaceProvider: StorageSpaceProvider,
) {
    fun checkSpace(remainingTransferBytes: Long): StorageCheckResult {
        val required = remainingTransferBytes.coerceAtLeast(0L)
        val margin = computeSafetyMargin(required)
        val available = spaceProvider.queryAvailableBytes().coerceAtLeast(0L)
        return StorageCheckResult(
            hasEnoughSpace = available >= required + margin,
            requiredBytes = required,
            safetyMarginBytes = margin,
            availableBytes = available,
        )
    }

    companion object {
        const val MIN_SAFETY_MARGIN_BYTES = 16L * 1024L * 1024L

        fun computeSafetyMargin(remainingBytes: Long): Long {
            val onePercent = (remainingBytes.coerceAtLeast(0L) / 100L)
            return maxOf(MIN_SAFETY_MARGIN_BYTES, onePercent)
        }
    }
}
