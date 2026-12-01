package com.landropx.engine.protocol

import com.landropx.engine.util.MiniJson
import com.landropx.engine.util.NameSanitizer
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class ProtocolException(message: String, cause: Throwable? = null) : IOException(message, cause)

data class ProtocolManifestItem(
    val id: String,
    val name: String,
    val size: Long,
    val mime: String
)

sealed interface ControlMessage {
    data class Hello(
        val deviceId: String,
        val deviceName: String,
        val protocolVersion: Int = 1,
        val authProof: String = "",
        val requestedPairToken: String = ""
    ) : ControlMessage
    data class Manifest(val items: List<ProtocolManifestItem>) : ControlMessage
    data class Accept(
        val accepted: Boolean,
        val reason: String = "",
        val trustedReconnect: Boolean = false,
        val issuedPairToken: String = "",
        val resumeOffsets: Map<String, Long> = emptyMap()
    ) : ControlMessage
    data class FileAck(val index: Int, val success: Boolean) : ControlMessage
    data class TextNote(val senderName: String, val body: String) : ControlMessage
    data class Cancel(val reason: String = "Cancelled") : ControlMessage
    data object Done : ControlMessage
}

/**
 * Pure-Kotlin length-prefixed framing + bounded-buffer streaming I/O for Phone-to-Phone TCP.
 */
object TransferProtocol {
    const val MAGIC: Int = 0x4C445831 // "LDX1"
    const val DEFAULT_TCP_PORT: Int = 47822
    const val DEFAULT_UDP_PORT: Int = 47821
    const val MAX_CONTROL_FRAME_BYTES: Int = 65_536
    const val MIN_CHUNK_BYTES: Int = 16 * 1024
    const val MAX_CHUNK_BYTES: Int = 1024 * 1024

    private const val FRAME_CONTROL_JSON: Byte = 0x01
    private const val FRAME_FILE_DATA: Byte = 0x02

    fun writeControlMessage(out: OutputStream, msg: ControlMessage) {
        val json = encodeControl(msg)
        val payload = json.toByteArray(Charsets.UTF_8)
        if (payload.size > MAX_CONTROL_FRAME_BYTES) {
            throw ProtocolException("Control frame too large: ${payload.size}")
        }
        val dos = DataOutputStream(out)
        dos.writeInt(MAGIC)
        dos.writeByte(FRAME_CONTROL_JSON.toInt())
        dos.writeInt(payload.size)
        dos.write(payload)
        dos.flush()
    }

    fun readControlMessage(inp: InputStream): ControlMessage {
        val dis = DataInputStream(inp)
        val magic = try {
            dis.readInt()
        } catch (e: EOFException) {
            throw ProtocolException("Peer disconnected while reading frame header", e)
        }
        if (magic != MAGIC) {
            throw ProtocolException("Invalid frame magic: 0x${magic.toString(16)}")
        }
        val type = dis.readByte()
        if (type != FRAME_CONTROL_JSON) {
            throw ProtocolException("Expected control frame, got type=$type")
        }
        val len = dis.readInt()
        if (len <= 0 || len > MAX_CONTROL_FRAME_BYTES) {
            throw ProtocolException("Invalid control length: $len")
        }
        val buf = ByteArray(len)
        dis.readFully(buf)
        return decodeControl(String(buf, Charsets.UTF_8))
    }

    fun writeFileStream(
        out: OutputStream,
        fileStream: InputStream,
        totalBytes: Long,
        chunkSize: Int,
        shouldCancel: () -> Boolean = { false },
        onChunkCopied: (deltaBytes: Long) -> Unit = {}
    ): Long {
        val dos = DataOutputStream(out)
        dos.writeInt(MAGIC)
        dos.writeByte(FRAME_FILE_DATA.toInt())
        dos.writeLong(totalBytes)
        dos.flush()

        return streamCopyBounded(
            inp = fileStream,
            out = out,
            expectedBytes = totalBytes,
            chunkSize = chunkSize,
            shouldCancel = shouldCancel,
            onChunkCopied = onChunkCopied
        )
    }

    fun readFileStream(
        inp: InputStream,
        dest: OutputStream,
        chunkSize: Int,
        shouldCancel: () -> Boolean = { false },
        onChunkCopied: (deltaBytes: Long) -> Unit = {}
    ): Long {
        val dis = DataInputStream(inp)
        val magic = dis.readInt()
        if (magic != MAGIC) {
            throw ProtocolException("Invalid file frame magic: 0x${magic.toString(16)}")
        }
        val type = dis.readByte()
        if (type != FRAME_FILE_DATA) {
            throw ProtocolException("Expected file frame, got type=$type")
        }
        val totalBytes = dis.readLong()
        if (totalBytes < 0L) {
            throw ProtocolException("Negative file length: $totalBytes")
        }
        return streamCopyBounded(
            inp = inp,
            out = dest,
            expectedBytes = totalBytes,
            chunkSize = chunkSize,
            shouldCancel = shouldCancel,
            onChunkCopied = onChunkCopied
        )
    }

    fun streamCopyBounded(
        inp: InputStream,
        out: OutputStream,
        expectedBytes: Long,
        chunkSize: Int,
        shouldCancel: () -> Boolean = { false },
        onChunkCopied: (deltaBytes: Long) -> Unit = {}
    ): Long {
        val safeChunk = chunkSize.coerceIn(MIN_CHUNK_BYTES, MAX_CHUNK_BYTES)
        val buffer = ByteArray(safeChunk)
        var remaining = expectedBytes
        var copied = 0L

        while (remaining > 0L) {
            if (shouldCancel()) {
                throw ProtocolException("Transfer cancelled by user")
            }
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = inp.read(buffer, 0, toRead)
            if (read < 0) {
                throw ProtocolException("Unexpected EOF after $copied of $expectedBytes bytes")
            }
            if (read > 0) {
                out.write(buffer, 0, read)
                remaining -= read
                copied += read
                onChunkCopied(read.toLong())
            }
        }
        out.flush()
        return copied
    }

    fun encodeControl(msg: ControlMessage): String {
        val map: Map<String, Any?> = when (msg) {
            is ControlMessage.Hello -> mapOf(
                "type" to "hello",
                "deviceId" to msg.deviceId,
                "deviceName" to msg.deviceName,
                "protocolVersion" to msg.protocolVersion,
                "authProof" to msg.authProof,
                "requestedPairToken" to msg.requestedPairToken
            )
            is ControlMessage.Manifest -> mapOf(
                "type" to "manifest",
                "items" to msg.items.map { item ->
                    mapOf(
                        "id" to item.id,
                        "name" to item.name,
                        "size" to item.size,
                        "mime" to item.mime
                    )
                }
            )
            is ControlMessage.Accept -> mapOf(
                "type" to "accept",
                "accepted" to msg.accepted,
                "reason" to msg.reason,
                "trustedReconnect" to msg.trustedReconnect,
                "issuedPairToken" to msg.issuedPairToken,
                "resumeOffsets" to msg.resumeOffsets
            )
            is ControlMessage.FileAck -> mapOf(
                "type" to "file_ack",
                "index" to msg.index,
                "success" to msg.success
            )
            is ControlMessage.TextNote -> mapOf(
                "type" to "text_note",
                "senderName" to msg.senderName,
                "body" to msg.body.take(16_384)
            )
            is ControlMessage.Cancel -> mapOf(
                "type" to "cancel",
                "reason" to msg.reason
            )
            ControlMessage.Done -> mapOf("type" to "done")
        }
        return MiniJson.stringify(map)
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeControl(json: String): ControlMessage {
        val obj = try {
            MiniJson.parseObject(json, MAX_CONTROL_FRAME_BYTES)
        } catch (e: IllegalArgumentException) {
            throw ProtocolException("Malformed control JSON", e)
        }
        return when (obj["type"] as? String) {
            "hello" -> ControlMessage.Hello(
                deviceId = (obj["deviceId"] as? String).orEmpty().take(64),
                deviceName = (obj["deviceName"] as? String).orEmpty().ifBlank { "LanDropX Peer" }.take(64),
                protocolVersion = (obj["protocolVersion"] as? Number)?.toInt() ?: 1,
                authProof = (obj["authProof"] as? String).orEmpty().take(128),
                requestedPairToken = (obj["requestedPairToken"] as? String).orEmpty().take(128)
            )
            "manifest" -> {
                val rawItems = obj["items"] as? List<*> ?: throw ProtocolException("Missing manifest items")
                val items = rawItems.mapNotNull { entry ->
                    val map = entry as? Map<*, *> ?: return@mapNotNull null
                    val id = (map["id"] as? String).orEmpty()
                    val safeName = NameSanitizer.sanitizeFileName(map["name"] as? String)
                    val size = ((map["size"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
                    val mime = (map["mime"] as? String).orEmpty().ifBlank { "application/octet-stream" }
                    ProtocolManifestItem(id = id, name = safeName, size = size, mime = mime)
                }
                ControlMessage.Manifest(items)
            }
            "accept" -> {
                val rawResume = obj["resumeOffsets"] as? Map<*, *>
                val resumeOffsets = rawResume?.entries
                    ?.mapNotNull { (k, v) ->
                        val key = k as? String ?: return@mapNotNull null
                        val off = (v as? Number)?.toLong()?.coerceAtLeast(0L) ?: return@mapNotNull null
                        key to off
                    }
                    ?.toMap()
                    .orEmpty()
                ControlMessage.Accept(
                    accepted = (obj["accepted"] as? Boolean) ?: false,
                    reason = (obj["reason"] as? String).orEmpty(),
                    trustedReconnect = (obj["trustedReconnect"] as? Boolean) ?: false,
                    issuedPairToken = (obj["issuedPairToken"] as? String).orEmpty().take(128),
                    resumeOffsets = resumeOffsets
                )
            }
            "file_ack" -> ControlMessage.FileAck(
                index = (obj["index"] as? Number)?.toInt() ?: 0,
                success = (obj["success"] as? Boolean) ?: false
            )
            "text_note" -> ControlMessage.TextNote(
                senderName = (obj["senderName"] as? String).orEmpty().ifBlank { "Peer" }.take(64),
                body = (obj["body"] as? String).orEmpty().take(16_384)
            )
            "cancel" -> ControlMessage.Cancel(
                reason = (obj["reason"] as? String).orEmpty()
            )
            "done" -> ControlMessage.Done
            else -> throw ProtocolException("Unknown control message type: ${obj["type"]}")
        }
    }
}
