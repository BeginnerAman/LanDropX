package com.landropx.engine.model

import java.util.Locale

object Formatters {
    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        val clamped = bytesPerSec.coerceAtLeast(0L)
        val mbPerSec = clamped / (1024.0 * 1024.0)
        return if (mbPerSec >= 0.1) {
            String.format(Locale.US, "%.1f MB/s", mbPerSec)
        } else {
            val kbPerSec = clamped / 1024.0
            String.format(Locale.US, "%.0f KB/s", kbPerSec)
        }
    }

    fun formatDuration(seconds: Long): String {
        val clamped = seconds.coerceAtLeast(0L)
        val hours = clamped / 3600L
        val mins = (clamped % 3600L) / 60L
        val secs = clamped % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
