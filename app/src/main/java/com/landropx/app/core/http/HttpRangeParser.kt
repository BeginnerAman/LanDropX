package com.landropx.app.core.http

/**
 * Parses HTTP `Range: bytes=<start>-<end>` headers for 206 Partial Content streaming.
 */
sealed interface ByteRangeResult {
    data object NoRange : ByteRangeResult
    data class Satisfiable(
        val start: Long,
        val endInclusive: Long,
        val totalSize: Long,
    ) : ByteRangeResult {
        val contentLength: Long = (endInclusive - start + 1L).coerceAtLeast(0L)
        fun contentRangeHeader(): String = "bytes $start-$endInclusive/$totalSize"
    }

    data class Unsatisfiable(val totalSize: Long) : ByteRangeResult {
        fun contentRangeHeader(): String = "bytes */$totalSize"
    }
}

object HttpRangeParser {

    fun parse(rangeHeader: String?, totalSize: Long): ByteRangeResult {
        if (rangeHeader.isNullOrBlank()) return ByteRangeResult.NoRange
        if (totalSize <= 0L) return ByteRangeResult.Unsatisfiable(totalSize)

        val trimmed = rangeHeader.trim()
        if (!trimmed.startsWith("bytes=", ignoreCase = true)) {
            return ByteRangeResult.NoRange
        }
        val spec = trimmed.substring(6).trim()
        if (spec.isEmpty() || ',' in spec) {
            return ByteRangeResult.Unsatisfiable(totalSize)
        }

        val dashIdx = spec.indexOf('-')
        if (dashIdx < 0) return ByteRangeResult.Unsatisfiable(totalSize)

        val startPart = spec.substring(0, dashIdx).trim()
        val endPart = spec.substring(dashIdx + 1).trim()

        if (startPart.isEmpty()) {
            // Suffix-byte-range-spec: "-500"
            val suffixLen = endPart.toLongOrNull() ?: return ByteRangeResult.Unsatisfiable(totalSize)
            if (suffixLen <= 0L) return ByteRangeResult.Unsatisfiable(totalSize)
            val start = (totalSize - suffixLen).coerceAtLeast(0L)
            return ByteRangeResult.Satisfiable(
                start = start,
                endInclusive = totalSize - 1L,
                totalSize = totalSize,
            )
        }

        val start = startPart.toLongOrNull() ?: return ByteRangeResult.Unsatisfiable(totalSize)
        if (start < 0L || start >= totalSize) {
            return ByteRangeResult.Unsatisfiable(totalSize)
        }

        val end = if (endPart.isEmpty()) {
            totalSize - 1L
        } else {
            val parsedEnd = endPart.toLongOrNull() ?: return ByteRangeResult.Unsatisfiable(totalSize)
            if (parsedEnd < start) return ByteRangeResult.Unsatisfiable(totalSize)
            parsedEnd.coerceAtMost(totalSize - 1L)
        }

        return ByteRangeResult.Satisfiable(
            start = start,
            endInclusive = end,
            totalSize = totalSize,
        )
    }
}
