package com.landropx.app.core.transfer

import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.TargetFileHandle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.AsynchronousCloseException
import java.nio.channels.ClosedChannelException
import java.nio.channels.FileChannel
import java.nio.channels.NonReadableChannelException
import java.nio.channels.ReadableByteChannel
import java.nio.channels.SocketChannel
import java.nio.channels.WritableByteChannel
import java.util.zip.CRC32

data class SendFileResult(
    val mode: TransferPathMode,
    val crc32: Long,
)

class FileSkippedException(val fileId: Int) : IOException("Skipped file $fileId")

/**
 * Transfers file payloads using kernel zero-copy FileChannel.transferTo() in bounded slices
 * whenever a seekable FileChannel is available, automatically falling back to reusable direct
 * ByteBuffer adaptive chunked streaming for virtual/SAF streams.
 * Supports byte-level pause/resume gates, per-file live skip, and CRC32 verification.
 */
class ZeroCopyFileTransfer {

    suspend fun sendFile(
        fileId: Int,
        sourceHandle: SourceFileHandle,
        totalBytes: Long,
        startOffset: Long,
        socketChannel: SocketChannel,
        chunkBytes: Int,
        socketRegistry: SocketRegistry,
        pauseGate: StateFlow<Boolean>,
        isFileSkipped: () -> Boolean,
        onModeSelected: (TransferPathMode) -> Unit,
        onBytesSent: (deltaBytes: Long) -> Unit,
    ): SendFileResult {
        var sentTotal = startOffset.coerceIn(0L, totalBytes.coerceAtLeast(0L))
        val fileChannel = sourceHandle.openChannel()

        if (fileChannel != null) {
            try {
                socketRegistry.register(fileChannel)
                onModeSelected(TransferPathMode.ZERO_COPY_CHANNEL)
                var position = sentTotal
                var zeroWriteCount = 0
                var usedFallback = false

                while (position < totalBytes) {
                    currentCoroutineContext().ensureActive()
                    if (socketRegistry.isCancelled) throw CancellationAbortException()
                    if (isFileSkipped()) throw FileSkippedException(fileId)
                    if (pauseGate.value) {
                        pauseGate.first { !it || socketRegistry.isCancelled || isFileSkipped() }
                        if (socketRegistry.isCancelled) throw CancellationAbortException()
                        if (isFileSkipped()) throw FileSkippedException(fileId)
                    }

                    val remaining = totalBytes - position
                    val sliceSize = minOf(remaining, ZERO_COPY_SLICE_BYTES)
                    val transferred = try {
                        fileChannel.transferTo(position, sliceSize, socketChannel)
                    } catch (ex: Throwable) {
                        if (isSocketOrCancelAbort(ex, socketChannel, socketRegistry)) {
                            throw ex
                        }
                        sentTotal = position
                        usedFallback = true
                        break
                    }

                    if (transferred > 0L) {
                        position += transferred
                        sentTotal = position
                        zeroWriteCount = 0
                        onBytesSent(transferred)
                    } else {
                        zeroWriteCount++
                        if (zeroWriteCount >= 2) {
                            sentTotal = position
                            usedFallback = true
                            break
                        }
                    }
                }

                if (!usedFallback && sentTotal >= totalBytes) {
                    val crc = Crc32Calculator.computeFileChannelPrefix(fileChannel, totalBytes)
                    return SendFileResult(
                        mode = TransferPathMode.ZERO_COPY_CHANNEL,
                        crc32 = crc,
                    )
                }
            } finally {
                socketRegistry.closeQuietly(fileChannel)
            }
        }

        // Automatic fallback to reusable direct ByteBuffer streaming with single-pass CRC32.
        onModeSelected(TransferPathMode.DIRECT_BUFFER_FALLBACK)
        val crc = CRC32()
        val inputStream = sourceHandle.openFallbackStream()
        socketRegistry.register(inputStream)
        try {
            hashAndSkipPrefix(inputStream, sentTotal, crc)
            val directBuffer = ByteBuffer.allocateDirect(chunkBytes)
            val scratch = ByteArray(chunkBytes)
            var remaining = totalBytes - sentTotal

            while (remaining > 0L) {
                currentCoroutineContext().ensureActive()
                if (socketRegistry.isCancelled) throw CancellationAbortException()
                if (isFileSkipped()) throw FileSkippedException(fileId)
                if (pauseGate.value) {
                    pauseGate.first { !it || socketRegistry.isCancelled || isFileSkipped() }
                    if (socketRegistry.isCancelled) throw CancellationAbortException()
                    if (isFileSkipped()) throw FileSkippedException(fileId)
                }

                val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                val read = inputStream.read(scratch, 0, toRead)
                if (read < 0) {
                    throw EOFException("Unexpected EOF from source stream with $remaining bytes left")
                }
                if (read == 0) continue

                crc.update(scratch, 0, read)
                directBuffer.clear()
                directBuffer.put(scratch, 0, read)
                directBuffer.flip()
                writeFully(socketChannel, directBuffer, socketRegistry)

                remaining -= read
                onBytesSent(read.toLong())
            }
        } finally {
            socketRegistry.closeQuietly(inputStream)
        }
        return SendFileResult(
            mode = TransferPathMode.DIRECT_BUFFER_FALLBACK,
            crc32 = crc.value,
        )
    }

    suspend fun receiveFile(
        fileId: Int,
        socketChannel: ReadableByteChannel,
        targetHandle: TargetFileHandle,
        payloadLength: Long,
        chunkBytes: Int,
        socketRegistry: SocketRegistry,
        pauseGate: StateFlow<Boolean>,
        isFileSkipped: () -> Boolean,
        onBytesReceived: (deltaBytes: Long) -> Unit,
    ): Long {
        val crc = CRC32()
        if (targetHandle.resumeOffset > 0L) {
            targetHandle.updatePrefixCrc32(targetHandle.resumeOffset, crc)
        }
        if (payloadLength <= 0L) {
            return crc.value
        }

        val buffer = ByteBuffer.allocateDirect(chunkBytes)
        var remaining = payloadLength

        while (remaining > 0L) {
            currentCoroutineContext().ensureActive()
            if (socketRegistry.isCancelled) throw CancellationAbortException()
            if (isFileSkipped()) throw FileSkippedException(fileId)
            if (pauseGate.value) {
                targetHandle.flushProgress()
                pauseGate.first { !it || socketRegistry.isCancelled || isFileSkipped() }
                if (socketRegistry.isCancelled) throw CancellationAbortException()
                if (isFileSkipped()) throw FileSkippedException(fileId)
            }

            buffer.clear()
            if (remaining < buffer.capacity()) {
                buffer.limit(remaining.toInt())
            }
            val read = socketChannel.read(buffer)
            if (read < 0) {
                throw EOFException("Peer closed data stream with $remaining bytes remaining")
            }
            if (read == 0) continue

            buffer.flip()
            Crc32Calculator.updateFromBuffer(crc, buffer)
            targetHandle.writeFully(buffer)
            remaining -= read
            onBytesReceived(read.toLong())
        }
        return crc.value
    }

    suspend fun writeFully(
        channel: WritableByteChannel,
        buffer: ByteBuffer,
        socketRegistry: SocketRegistry,
    ) {
        while (buffer.hasRemaining()) {
            currentCoroutineContext().ensureActive()
            if (socketRegistry.isCancelled) {
                throw CancellationAbortException()
            }
            channel.write(buffer)
        }
    }

    fun readFully(
        channel: ReadableByteChannel,
        buffer: ByteBuffer,
        socketRegistry: SocketRegistry,
    ) {
        while (buffer.hasRemaining()) {
            if (socketRegistry.isCancelled) {
                throw CancellationAbortException()
            }
            val read = channel.read(buffer)
            if (read < 0) {
                throw EOFException("Stream ended before reading ${buffer.remaining()} expected bytes")
            }
        }
        buffer.flip()
    }

    private fun hashAndSkipPrefix(input: InputStream, bytesToHash: Long, crc: CRC32) {
        if (bytesToHash <= 0L) return
        val buf = ByteArray(64 * 1024)
        var remaining = bytesToHash
        while (remaining > 0L) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val read = input.read(buf, 0, toRead)
            if (read < 0) throw EOFException("Source stream ended before offset $bytesToHash")
            if (read > 0) {
                crc.update(buf, 0, read)
                remaining -= read
            }
        }
    }

    private fun isSocketOrCancelAbort(
        ex: Throwable,
        socketChannel: SocketChannel,
        socketRegistry: SocketRegistry,
    ): Boolean {
        if (socketRegistry.isCancelled || !socketChannel.isOpen) return true
        if (ex is ClosedChannelException || ex is AsynchronousCloseException) return true
        if (ex is NonReadableChannelException || ex is IllegalArgumentException) return false
        val msg = ex.message.orEmpty().lowercase()
        return msg.contains("broken pipe") ||
            msg.contains("connection reset") ||
            msg.contains("socket closed") ||
            msg.contains("bad file descriptor")
    }

    class CancellationAbortException : IOException("Transfer cancelled")

    companion object {
        private const val ZERO_COPY_SLICE_BYTES = 1024L * 1024L
    }
}
