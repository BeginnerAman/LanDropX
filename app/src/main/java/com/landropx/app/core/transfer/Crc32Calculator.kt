package com.landropx.app.core.transfer

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.CRC32

/**
 * Streaming CRC32 helper that operates with bounded buffers (zero whole-file RAM buffering).
 */
object Crc32Calculator {
    private const val HASH_BUFFER_SIZE = 256 * 1024

    fun computeFileChannelPrefix(
        channel: FileChannel,
        endOffset: Long,
    ): Long {
        val crc = CRC32()
        updateFromChannelRange(crc, channel, startOffset = 0L, endOffset = endOffset)
        return crc.value
    }

    fun updateFromChannelRange(
        crc: CRC32,
        channel: FileChannel,
        startOffset: Long = 0L,
        endOffset: Long,
    ) {
        if (endOffset <= startOffset) return
        val buffer = ByteBuffer.allocate(HASH_BUFFER_SIZE)
        val array = buffer.array()
        var pos = startOffset
        while (pos < endOffset) {
            buffer.clear()
            val remaining = endOffset - pos
            if (remaining < buffer.capacity()) {
                buffer.limit(remaining.toInt())
            }
            val read = channel.read(buffer, pos)
            if (read <= 0) break
            crc.update(array, 0, read)
            pos += read
        }
    }

    fun updateFromBuffer(crc: CRC32, buffer: ByteBuffer) {
        val dup = buffer.slice()
        if (dup.hasArray()) {
            crc.update(dup.array(), dup.arrayOffset() + dup.position(), dup.remaining())
        } else {
            val temp = ByteArray(minOf(dup.remaining(), HASH_BUFFER_SIZE))
            while (dup.hasRemaining()) {
                val count = minOf(dup.remaining(), temp.size)
                dup.get(temp, 0, count)
                crc.update(temp, 0, count)
            }
        }
    }

    fun computeStreamCrc32(
        input: InputStream,
        maxBytes: Long = Long.MAX_VALUE,
    ): Long {
        val crc = CRC32()
        val buf = ByteArray(64 * 1024)
        var remaining = maxBytes
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = input.read(buf, 0, toRead)
            if (read <= 0) break
            crc.update(buf, 0, read)
            remaining -= read
        }
        return crc.value
    }
}
