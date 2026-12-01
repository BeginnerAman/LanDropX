package com.landropx.app.core.http

import com.landropx.app.core.storage.PayloadCategoryClassifier
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Zero-RAM-buffering streaming multipart/form-data parser for LAN HTTP uploads.
 * Reads uploaded file bytes sequentially via a fixed 64 KB sliding window directly into
 * a sink [PartConsumer], never calling readBytes() or buffering files in memory.
 */
object MultipartStreamParser {

    private const val CHUNK_SIZE_BYTES = 64 * 1024
    private const val MAX_HEADER_BLOCK_BYTES = 16 * 1024
    private const val MAX_FORM_FIELD_BYTES = 64 * 1024

    interface PartSink {
        fun onPartStart(fieldName: String, fileName: String, contentType: String)
        fun onPartBytes(buffer: ByteBuffer)
        fun onPartComplete()
        fun onPartAbort()
    }

    fun extractBoundary(contentType: String?): String? {
        if (contentType.isNullOrBlank()) return null
        if (!contentType.contains("multipart/form-data", ignoreCase = true)) return null
        for (segment in contentType.split(';')) {
            val trimmed = segment.trim()
            if (trimmed.startsWith("boundary=", ignoreCase = true)) {
                var value = trimmed.substring(9).trim()
                if (value.startsWith('"') && value.endsWith('"') && value.length >= 2) {
                    value = value.substring(1, value.length - 1)
                }
                if (value.isNotEmpty() && value.length <= 128) {
                    return value
                }
            }
        }
        return null
    }

    fun parseStream(
        input: InputStream,
        boundary: String,
        sinkFactory: (fieldName: String, fileName: String, contentType: String) -> PartSink?,
    ): Int {
        val stream = LookaheadStream(input)
        val firstDelimiter = "--$boundary".toByteArray(Charsets.ISO_8859_1)
        val bodyNeedle = "\r\n--$boundary".toByteArray(Charsets.ISO_8859_1)

        // Skip optional preamble until the opening "--<boundary>"
        skipUntilFirstBoundary(stream, firstDelimiter)

        var uploadedFiles = 0
        val streamBuf = ByteArray(CHUNK_SIZE_BYTES + bodyNeedle.size)

        while (true) {
            val nextTwo = ByteArray(2)
            stream.readFully(nextTwo, 0, 2)
            if (nextTwo[0] == '-'.code.toByte() && nextTwo[1] == '-'.code.toByte()) {
                // Closing "--<boundary>--" reached cleanly.
                break
            }
            if (nextTwo[0] != '\r'.code.toByte() || nextTwo[1] != '\n'.code.toByte()) {
                throw IOException("Malformed multipart boundary terminator")
            }

            val headers = readPartHeaders(stream)
            val disposition = headers["content-disposition"]
                ?: throw IOException("Multipart part missing Content-Disposition header")
            val fieldName = extractQuotedParam(disposition, "name") ?: "file"
            val rawFileName = extractQuotedParam(disposition, "filename")
            val contentType = headers["content-type"] ?: "application/octet-stream"

            if (rawFileName != null) {
                val cleanFileName = PayloadCategoryClassifier.sanitizeFileName(rawFileName)
                val sink = sinkFactory(fieldName, cleanFileName, contentType)
                var aborted = false
                try {
                    sink?.onPartStart(fieldName, cleanFileName, contentType)
                    val foundBoundary = streamUntilNeedle(stream, bodyNeedle, streamBuf) { slice, off, len ->
                        if (len > 0 && sink != null) {
                            sink.onPartBytes(ByteBuffer.wrap(slice, off, len))
                        }
                    }
                    if (!foundBoundary) {
                        throw EOFException("Unexpected EOF before closing multipart boundary")
                    }
                    sink?.onPartComplete()
                    if (sink != null) uploadedFiles++
                } catch (ex: Throwable) {
                    aborted = true
                    sink?.onPartAbort()
                    throw ex
                } finally {
                    if (aborted) {
                        // Already aborted cleanly above.
                    }
                }
            } else {
                var fieldBytes = 0
                val foundBoundary = streamUntilNeedle(stream, bodyNeedle, streamBuf) { _, _, len ->
                    fieldBytes += len
                    if (fieldBytes > MAX_FORM_FIELD_BYTES) {
                        throw IOException("Multipart text field exceeds max allowed size")
                    }
                }
                if (!foundBoundary) {
                    throw EOFException("Unexpected EOF inside form field")
                }
            }
        }
        return uploadedFiles
    }

    private fun skipUntilFirstBoundary(stream: LookaheadStream, delimiter: ByteArray) {
        val dummyBuf = ByteArray(CHUNK_SIZE_BYTES + delimiter.size)
        val found = streamUntilNeedle(stream, delimiter, dummyBuf) { _, _, _ -> }
        if (!found) {
            throw EOFException("Opening multipart boundary not found")
        }
    }

    private fun readPartHeaders(stream: LookaheadStream): Map<String, String> {
        val headers = HashMap<String, String>()
        var totalBytes = 0
        while (true) {
            val line = stream.readCrlfLine(MAX_HEADER_BLOCK_BYTES - totalBytes)
                ?: throw EOFException("Unexpected EOF in multipart headers")
            totalBytes += line.length + 2
            if (totalBytes > MAX_HEADER_BLOCK_BYTES) {
                throw IOException("Multipart part headers too large")
            }
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val name = line.substring(0, colon).trim().lowercase(Locale.US)
                val value = line.substring(colon + 1).trim()
                headers[name] = value
            }
        }
        return headers
    }

    private fun extractQuotedParam(header: String, key: String): String? {
        val needle = "$key=\""
        val idx = header.indexOf(needle, ignoreCase = true)
        if (idx < 0) return null
        val start = idx + needle.length
        val end = header.indexOf('"', start)
        if (end < 0) return null
        return header.substring(start, end)
    }

    /**
     * Streams bytes from [stream] until [needle] is matched identically across packet splits.
     * Consumes [needle] from the stream and returns `true` when found, `false` on premature EOF.
     */
    private inline fun streamUntilNeedle(
        stream: LookaheadStream,
        needle: ByteArray,
        workBuf: ByteArray,
        onData: (ByteArray, Int, Int) -> Unit,
    ): Boolean {
        val needleLen = needle.size
        var tailLen = 0

        while (true) {
            val read = stream.read(workBuf, tailLen, workBuf.size - tailLen)
            if (read < 0) {
                if (tailLen > 0) {
                    onData(workBuf, 0, tailLen)
                }
                return false
            }
            val total = tailLen + read
            val matchIdx = indexOfBytes(workBuf, total, needle)
            if (matchIdx >= 0) {
                if (matchIdx > 0) {
                    onData(workBuf, 0, matchIdx)
                }
                val afterMatch = matchIdx + needleLen
                val extra = total - afterMatch
                if (extra > 0) {
                    stream.unread(workBuf, afterMatch, extra)
                }
                return true
            }

            // Compute longest suffix of workBuf[0..total) that matches a prefix of needle.
            val maxSuffix = minOf(needleLen - 1, total)
            var matchedTail = 0
            for (k in maxSuffix downTo 1) {
                if (matchesPrefix(workBuf, total - k, needle, k)) {
                    matchedTail = k
                    break
                }
            }
            val safeEmit = total - matchedTail
            if (safeEmit > 0) {
                onData(workBuf, 0, safeEmit)
            }
            if (matchedTail > 0) {
                System.arraycopy(workBuf, safeEmit, workBuf, 0, matchedTail)
            }
            tailLen = matchedTail
        }
    }

    private fun indexOfBytes(haystack: ByteArray, haystackLen: Int, needle: ByteArray): Int {
        val nLen = needle.size
        if (nLen == 0) return 0
        val limit = haystackLen - nLen
        val first = needle[0]
        var i = 0
        while (i <= limit) {
            if (haystack[i] == first) {
                var j = 1
                while (j < nLen && haystack[i + j] == needle[j]) {
                    j++
                }
                if (j == nLen) return i
            }
            i++
        }
        return -1
    }

    private fun matchesPrefix(buf: ByteArray, bufOffset: Int, needle: ByteArray, len: Int): Boolean {
        for (i in 0 until len) {
            if (buf[bufOffset + i] != needle[i]) return false
        }
        return true
    }

    /**
     * Lightweight pushback byte stream wrapper ensuring zero bytes are lost between header parsing
     * and boundary-delimited binary part streaming.
     */
    private class LookaheadStream(private val upstream: InputStream) {
        private var pushBuf = ByteArray(1024)
        private var pushPos = 0
        private var pushLen = 0

        fun unread(src: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            val unreadRemaining = pushLen - pushPos
            val needed = unreadRemaining + len
            if (needed > pushBuf.size) {
                val grown = ByteArray(maxOf(pushBuf.size * 2, needed))
                if (unreadRemaining > 0) {
                    System.arraycopy(pushBuf, pushPos, grown, len, unreadRemaining)
                }
                System.arraycopy(src, off, grown, 0, len)
                pushBuf = grown
            } else {
                if (unreadRemaining > 0) {
                    System.arraycopy(pushBuf, pushPos, pushBuf, len, unreadRemaining)
                }
                System.arraycopy(src, off, pushBuf, 0, len)
            }
            pushPos = 0
            pushLen = needed
        }

        fun read(dest: ByteArray, off: Int, len: Int): Int {
            val avail = pushLen - pushPos
            if (avail > 0) {
                val count = minOf(avail, len)
                System.arraycopy(pushBuf, pushPos, dest, off, count)
                pushPos += count
                if (pushPos == pushLen) {
                    pushPos = 0
                    pushLen = 0
                }
                return count
            }
            return upstream.read(dest, off, len)
        }

        fun readByte(): Int {
            if (pushPos < pushLen) {
                val b = pushBuf[pushPos++].toInt() and 0xFF
                if (pushPos == pushLen) {
                    pushPos = 0
                    pushLen = 0
                }
                return b
            }
            return upstream.read()
        }

        fun readFully(dest: ByteArray, off: Int, len: Int) {
            var remaining = len
            var cursor = off
            while (remaining > 0) {
                val n = read(dest, cursor, remaining)
                if (n < 0) throw EOFException("Unexpected end of stream")
                cursor += n
                remaining -= n
            }
        }

        fun readCrlfLine(maxBytes: Int): String? {
            val out = ByteArrayOutputStream(128)
            while (true) {
                val b = readByte()
                if (b < 0) {
                    return if (out.size() == 0) null else out.toString(Charsets.UTF_8.name())
                }
                if (b == '\n'.code) {
                    val raw = out.toByteArray()
                    val end = if (raw.isNotEmpty() && raw[raw.size - 1] == '\r'.code.toByte()) {
                        raw.size - 1
                    } else {
                        raw.size
                    }
                    return String(raw, 0, end, Charsets.UTF_8)
                }
                out.write(b)
                if (out.size() > maxBytes) {
                    throw IOException("Header line exceeds max length")
                }
            }
        }
    }
}
