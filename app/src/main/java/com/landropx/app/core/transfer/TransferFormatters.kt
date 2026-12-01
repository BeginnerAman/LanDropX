package com.landropx.app.core.transfer

import java.util.Locale

object TransferFormatters {
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> String.format(Locale.US, "%d B", safe)
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        val safe = bytesPerSec.coerceAtLeast(0L)
        return when {
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB/s", safe / 1024.0)
            else -> String.format(Locale.US, "%.1f MB/s", safe / (1024.0 * 1024.0))
        }
    }

    fun formatEta(seconds: Long?): String {
        if (seconds == null || seconds < 0L) return "--"
        return when {
            seconds < 60L -> String.format(Locale.US, "%ds left", seconds)
            seconds < 3600L -> {
                val mins = seconds / 60L
                val secs = seconds % 60L
                String.format(Locale.US, "%dm %02ds left", mins, secs)
            }
            else -> {
                val hrs = seconds / 3600L
                val mins = (seconds % 3600L) / 60L
                String.format(Locale.US, "%dh %02dm left", hrs, mins)
            }
        }
    }

    fun formatDuration(millis: Long): String {
        val totalSecs = (millis / 1000L).coerceAtLeast(0L)
        return when {
            totalSecs < 60L -> String.format(Locale.US, "%ds", totalSecs)
            totalSecs < 3600L -> String.format(Locale.US, "%dm %02ds", totalSecs / 60L, totalSecs % 60L)
            else -> String.format(Locale.US, "%dh %02dm", totalSecs / 3600L, (totalSecs % 3600L) / 60L)
        }
    }
}
