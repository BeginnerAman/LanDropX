package com.landropx.app.core.transfer

import com.landropx.app.core.storage.SourceFileHandle
import com.landropx.app.core.storage.TargetFileHandle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

/**
 * Transfers file payloads using kernel zero-copy FileChannel.transferTo() in bounded slices
 * whenever a seekable FileChannel is available, automatically falling back to reusable direct
 * ByteBuffer adaptive chunked streaming for virtual/SAF streams.
 *
 * Hard rule: zero whole-file RAM buffering.
 */
class ZeroCopyFileTransfer {

    suspend fun sendFile(
        sourceHandle: SourceFileHandle,
        totalBytes: Long,
        startOffset: Long,
        socketChannel: SocketChannel,
        chunkBytes: Int,
        socketRegistry: SocketRegistry,
        onModeSelected: (TransferPathMode) -> Unit,
        onBytesSent: (deltaBytes: Long) -> Unit,
    ): TransferPathMode {
        var sentTotal = startOffset.coerceAtLeast(0L)
        if (sentTotal >= totalBytes) return TransferPathMode.ZERO_COPY_CHANNEL

        val fileChannel = sourceHandle.openChannel()
        if (fileChannel != null) {
            try {
                socketRegistry.register(fileChannel)
                onModeSelected(TransferPathMode.ZERO_COPY_CHANNEL)
                var position = sentTotal
                var zeroWriteCount = 0

                while (position < totalBytes) {
                    currentCoroutineContext().ensureActive()
                    if (socketRegistry.isCancelled) {
                        throw CancellationAbortException()
                    }
                    val remaining = totalBytes - position
                    val sliceSize = minOf(remaining, ZERO_COPY_SLICE_BYTES)
                    val transferred = try {
                        fileChannel.transferTo(position, sliceSize, socketChannel)
                    } catch (ex: Throwable) {
                        if (isSocketOrCancelAbort(ex, socketChannel, socketRegistry)) {
                            throw ex
                        }
                        // Source FD does not support sendfile/transferTo (e.g., virtual/pipe SAF FD).
                        sentTotal = position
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
                            break
                        }
                    }
                }

                if (sentTotal >= totalBytes) {
                    return TransferPathMode.ZERO_COPY_CHANNEL
                }
            } finally {
                socketRegistry.closeQuietly(fileChannel)
            }
        }

        // Automatic fallback to reusable direct ByteBuffer chunked streaming.
        onModeSelected(TransferPathMode.DIRECT_BUFFER_FALLBACK)
        val inputStream = sourceHandle.openFallbackStream()
        socketRegistry.register(inputStream)
        try {
            skipFully(inputStream, sentTotal)
            val directBuffer = ByteBuffer.allocateDirect(chunkBytes)
            val scratch = ByteArray(chunkBytes)
            var remaining = totalBytes - sentTotal

            while (remaining > 0L) {
                currentCoroutineContext().ensureActive()
                if (socketRegistry.isCancelled) {
                    throw CancellationAbortException()
                }
                val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                val read = inputStream.read(scratch, 0, toRead)
                if (read < 0) {
                    throw EOFException("Unexpected EOF from source stream with $remaining bytes left")
                }
                if (read == 0) continue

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
        return TransferPathMode.DIRECT_BUFFER_FALLBACK
    }

    suspend fun receiveFile(
        socketChannel: ReadableByteChannel,
        targetHandle: TargetFileHandle,
        payloadLength: Long,
        chunkBytes: Int,
        socketRegistry: SocketRegistry,
        onBytesReceived: (deltaBytes: Long) -> Unit,
    ) {
        if (payloadLength <= 0L) return
        val buffer = ByteBuffer.allocateDirect(chunkBytes)
        var remaining = payloadLength

        while (remaining > 0L) {
            currentCoroutineContext().ensureActive()
            if (socketRegistry.isCancelled) {
                throw CancellationAbortException()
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
            targetHandle.writeFully(buffer)
            remaining -= read
            onBytesReceived(read.toLong())
        }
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

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val discard = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = input.read(discard, 0, minOf(remaining, discard.size.toLong()).toInt())
                if (read < 0) throw EOFException("Source stream ended before offset $bytesToSkip")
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
