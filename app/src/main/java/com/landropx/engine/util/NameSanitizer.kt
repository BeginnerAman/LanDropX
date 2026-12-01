package com.landropx.engine.util

/**
 * Pure Kotlin filename and URL-safe path sanitizer against directory traversal and control chars.
 */
object NameSanitizer {
    private val INVALID_FILE_CHARS = Regex("[:*?\"<>|\\x00-\\x1F\\x7F]")

    fun sanitizeFileName(rawName: String?, fallbackPrefix: String = "file"): String {
        val raw = rawName.orEmpty().trim()
        val base = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("..", "")
            .replace(INVALID_FILE_CHARS, "_")
            .trim()
            .trimStart('.')
            .trim()

        if (base.isEmpty() || base == "." || base == "..") {
            return "${fallbackPrefix}_${System.currentTimeMillis()}"
        }

        if (base.length <= 120) return base

        val dotIdx = base.lastIndexOf('.')
        return if (dotIdx in 1 until base.length - 1) {
            val ext = base.substring(dotIdx).take(16)
            val stemMax = (120 - ext.length).coerceAtLeast(1)
            base.substring(0, stemMax) + ext
        } else {
            base.take(120)
        }
    }
}
