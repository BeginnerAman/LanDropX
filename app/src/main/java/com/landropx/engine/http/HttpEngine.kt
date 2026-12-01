package com.landropx.engine.http

import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder

class HttpParseException(message: String) : IOException(message)

data class HttpRequestHead(
    val method: String,
    val path: String,
    val queryParams: Map<String, String>,
    val headers: Map<String, String>
) {
    fun header(name: String): String? = headers[name.lowercase()]
}

sealed interface ByteRangeResult {
    data object Full : ByteRangeResult
    data class Partial(val start: Long, val endInclusive: Long) : ByteRangeResult
    data object Unsatisfiable : ByteRangeResult
}

object HttpEngine {
    const val MAX_HEADER_BYTES: Int = 16_384

    fun readRequestHead(inp: InputStream): HttpRequestHead? {
        val headerBytes = ArrayList<Byte>(1024)
        var state = 0 // 0: normal, 1: \r, 2: \r\n, 3: \r\n\r
        while (true) {
            val b = inp.read()
            if (b < 0) {
                return if (headerBytes.isEmpty()) null else throw HttpParseException("Incomplete HTTP request header")
            }
            if (headerBytes.size >= MAX_HEADER_BYTES) {
                throw HttpParseException("HTTP request header exceeds $MAX_HEADER_BYTES bytes")
            }
            headerBytes.add(b.toByte())
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (state == 4) break
        }

        val raw = String(headerBytes.toByteArray(), Charsets.ISO_8859_1)
        val lines = raw.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val requestParts = lines[0].split(' ')
        if (requestParts.size < 2) throw HttpParseException("Malformed HTTP request line")
        val method = requestParts[0].uppercase()
        val rawTarget = requestParts[1]
        val qIdx = rawTarget.indexOf('?')
        val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
        val query = if (qIdx >= 0) parseQueryString(rawTarget.substring(qIdx + 1)) else emptyMap()

        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val colon = lines[i].indexOf(':')
            if (colon > 0) {
                val key = lines[i].substring(0, colon).trim().lowercase()
                val value = lines[i].substring(colon + 1).trim()
                headers[key] = value
            }
        }
        return HttpRequestHead(method = method, path = path, queryParams = query, headers = headers)
    }

    fun parseByteRange(rangeHeader: String?, totalSize: Long): ByteRangeResult {
        if (rangeHeader.isNullOrBlank()) return ByteRangeResult.Full
        if (totalSize <= 0L) return ByteRangeResult.Unsatisfiable
        val trimmed = rangeHeader.trim()
        if (!trimmed.startsWith("bytes=", ignoreCase = true)) return ByteRangeResult.Unsatisfiable
        val spec = trimmed.substring(6).substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return ByteRangeResult.Unsatisfiable

        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()

        return try {
            if (startStr.isEmpty()) {
                val suffix = endStr.toLong()
                if (suffix <= 0L) return ByteRangeResult.Unsatisfiable
                val start = (totalSize - suffix).coerceAtLeast(0L)
                ByteRangeResult.Partial(start, totalSize - 1L)
            } else {
                val start = startStr.toLong()
                val end = if (endStr.isEmpty()) totalSize - 1L else endStr.toLong().coerceAtMost(totalSize - 1L)
                if (start < 0L || start >= totalSize || end < start) {
                    ByteRangeResult.Unsatisfiable
                } else {
                    ByteRangeResult.Partial(start, end)
                }
            }
        } catch (_: NumberFormatException) {
            ByteRangeResult.Unsatisfiable
        }
    }

    fun extractMultipartBoundary(contentTypeHeader: String?): String? {
        if (contentTypeHeader.isNullOrBlank()) return null
        if (!contentTypeHeader.contains("multipart/form-data", ignoreCase = true)) return null
        val parts = contentTypeHeader.split(';')
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.startsWith("boundary=", ignoreCase = true)) {
                return trimmed.substring(9).trim().trim('"').takeIf { it.isNotEmpty() && it.length <= 128 }
            }
        }
        return null
    }

    fun mimeForFileName(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "apk" -> "application/vnd.android.package-archive"
            "html" -> "text/html; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            "txt", "md" -> "text/plain; charset=utf-8"
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    private fun parseQueryString(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
            val rawVal = if (eq >= 0) pair.substring(eq + 1) else ""
            val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
            val value = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
            if (key.isNotEmpty()) result[key] = value
        }
        return result
    }
}
