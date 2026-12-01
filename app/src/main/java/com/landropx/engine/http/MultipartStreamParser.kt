package com.landropx.engine.http

import com.landropx.engine.util.NameSanitizer
import java.io.ByteArrayOutputStream
import java.io.InputStream

interface UploadPartSink {
    fun write(buffer: ByteArray, offset: Int, length: Int)
    fun commit()
    fun abort()
}

data class UploadedPartInfo(
    val fileName: String,
    val contentType: String,
    val bytesWritten: Long
)

/**
 * Streaming multipart/form-data parser with bounded rolling overlap buffer.
 * Writes uploaded file bytes directly to disk sink without buffering files in RAM.
 */
object MultipartStreamParser {
    private const val MAX_PART_HEADER_BYTES = 8_192
    private const val READ_CHUNK_SIZE = 256 * 1024

    fun parse(
        input: InputStream,
        boundary: String,
        contentLength: Long?,
        sinkFactory: (sanitizedFileName: String, contentType: String) -> UploadPartSink,
        onBytesProgress: (totalBytesRead: Long) -> Unit = {},
        shouldCancel: () -> Boolean = { false }
    ): List<UploadedPartInfo> {
        val startBoundary = "--$boundary".toByteArray(Charsets.ISO_8859_1)
        val partDelimiter = "\r\n--$boundary".toByteArray(Charsets.ISO_8859_1)
        val headerEndMarker = "\r\n\r\n".toByteArray(Charsets.ISO_8859_1)

        val reader = BoundedStreamReader(input, contentLength, onBytesProgress)
        val buf = ByteArray(READ_CHUNK_SIZE + partDelimiter.size + 4)
        var validLen = 0
        val uploaded = ArrayList<UploadedPartInfo>()

        fun checkCancelled() {
            if (shouldCancel()) {
                throw HttpParseException("Transfer cancelled by user")
            }
        }

        fun fillBuffer(): Int {
            checkCancelled()
            if (validLen >= buf.size) return 0
            val n = reader.read(buf, validLen, buf.size - validLen)
            checkCancelled()
            if (n > 0) validLen += n
            return n
        }

        fun consume(count: Int) {
            if (count <= 0) return
            val remaining = validLen - count
            if (remaining > 0) {
                System.arraycopy(buf, count, buf, 0, remaining)
            }
            validLen = remaining
        }

        // 1. Seek initial "--$boundary"
        while (true) {
            checkCancelled()
            val idx = indexOfBytes(buf, validLen, startBoundary)
            if (idx >= 0) {
                consume(idx + startBoundary.size)
                break
            }
            if (validLen > startBoundary.size) {
                consume(validLen - startBoundary.size)
            }
            if (fillBuffer() <= 0) {
                throw HttpParseException("Multipart start boundary not found")
            }
        }

        // 2. Process parts sequentially
        while (true) {
            while (validLen < 2) {
                if (fillBuffer() <= 0) throw HttpParseException("Unexpected EOF after boundary")
            }
            if (buf[0] == '-'.code.toByte() && buf[1] == '-'.code.toByte()) {
                return uploaded
            }
            if (buf[0] == '\r'.code.toByte() && buf[1] == '\n'.code.toByte()) {
                consume(2)
            } else if (buf[0] == '\n'.code.toByte()) {
                consume(1)
            } else {
                throw HttpParseException("Invalid character after multipart boundary")
            }

            // Read part headers until "\r\n\r\n"
            var headerEnd = -1
            while (true) {
                headerEnd = indexOfBytes(buf, validLen, headerEndMarker)
                if (headerEnd >= 0) break
                if (validLen > MAX_PART_HEADER_BYTES) {
                    throw HttpParseException("Multipart part headers exceed $MAX_PART_HEADER_BYTES bytes")
                }
                if (fillBuffer() <= 0) throw HttpParseException("Unexpected EOF inside part headers")
            }

            val rawHeaders = String(buf, 0, headerEnd, Charsets.UTF_8)
            consume(headerEnd + headerEndMarker.size)

            val partMeta = parsePartHeaders(rawHeaders)
            val fileName = partMeta.rawFileName
                ?.takeIf { it.isNotBlank() }
                ?.let { NameSanitizer.sanitizeFileName(it, "upload") }

            if (fileName == null) {
                // Non-file form field: discard/drain safely up to next delimiter (max 64KB)
                val discard = ByteArrayOutputStream()
                var drained = 0
                while (true) {
                    val bIdx = indexOfBytes(buf, validLen, partDelimiter)
                    if (bIdx >= 0) {
                        consume(bIdx + partDelimiter.size)
                        break
                    }
                    val keepTail = partDelimiter.size - 1
                    val emitCount = (validLen - keepTail).coerceAtLeast(0)
                    if (emitCount > 0) {
                        drained += emitCount
                        if (drained > 65_536) throw HttpParseException("Form field exceeds 64 KB")
                        discard.write(buf, 0, emitCount)
                        consume(emitCount)
                    }
                    if (fillBuffer() <= 0) throw HttpParseException("Unexpected EOF in form field")
                }
                continue
            }

            val sink = sinkFactory(fileName, partMeta.contentType)
            var partBytes = 0L
            var committed = false
            try {
                while (true) {
                    checkCancelled()
                    val bIdx = indexOfBytes(buf, validLen, partDelimiter)
                    if (bIdx >= 0) {
                        if (bIdx > 0) {
                            sink.write(buf, 0, bIdx)
                            partBytes += bIdx
                        }
                        consume(bIdx + partDelimiter.size)
                        sink.commit()
                        committed = true
                        uploaded.add(UploadedPartInfo(fileName, partMeta.contentType, partBytes))
                        break
                    }
                    val keepTail = partDelimiter.size - 1
                    val emitCount = (validLen - keepTail).coerceAtLeast(0)
                    if (emitCount > 0) {
                        sink.write(buf, 0, emitCount)
                        partBytes += emitCount
                        consume(emitCount)
                    }
                    if (fillBuffer() <= 0) {
                        throw HttpParseException("Unexpected EOF while streaming part '$fileName'")
                    }
                }
            } finally {
                if (!committed) {
                    runCatching { sink.abort() }
                }
            }
        }
    }

    private data class PartHeaderMeta(val rawFileName: String?, val contentType: String)

    private fun parsePartHeaders(raw: String): PartHeaderMeta {
        var fileName: String? = null
        var contentType = "application/octet-stream"
        for (line in raw.split("\r\n")) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            if (key == "content-disposition") {
                fileName = extractDispositionParam(value, "filename")
            } else if (key == "content-type") {
                contentType = value.ifBlank { contentType }
            }
        }
        return PartHeaderMeta(fileName, contentType)
    }

    private fun extractDispositionParam(header: String, paramName: String): String? {
        for (segment in header.split(';')) {
            val trimmed = segment.trim()
            if (trimmed.startsWith("$paramName=", ignoreCase = true)) {
                return trimmed.substring(paramName.length + 1).trim().trim('"')
            }
        }
        return null
    }

    private fun indexOfBytes(haystack: ByteArray, haystackLen: Int, needle: ByteArray): Int {
        if (needle.isEmpty() || haystackLen < needle.size) return -1
        val limit = haystackLen - needle.size
        outer@ for (i in 0..limit) {
            if (haystack[i] != needle[0]) continue
            for (j in 1 until needle.size) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private class BoundedStreamReader(
        private val input: InputStream,
        private val contentLength: Long?,
        private val onProgress: (Long) -> Unit
    ) {
        private var totalRead = 0L

        fun read(dest: ByteArray, offset: Int, length: Int): Int {
            val allowed = if (contentLength != null) {
                val rem = contentLength - totalRead
                if (rem <= 0L) return -1
                minOf(length.toLong(), rem).toInt()
            } else {
                length
            }
            val n = input.read(dest, offset, allowed)
            if (n > 0) {
                totalRead += n
                onProgress(totalRead)
            }
            return n
        }
    }
}
