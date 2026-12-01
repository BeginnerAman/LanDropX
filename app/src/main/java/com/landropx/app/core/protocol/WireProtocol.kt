package com.landropx.app.core.protocol

import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.TransferRole
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer

data class ManifestFileEntry(
    val fileId: Int,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val category: PayloadCategory,
)

sealed interface ControlFrame {
    data class Hello(
        val protocolVersion: Int = WireProtocol.PROTOCOL_VERSION,
        val pin: String,
        val connectorTransferRole: TransferRole,
        val maxStreams: Int,
        val deviceName: String,
    ) : ControlFrame

    data class HelloAck(
        val accepted: Boolean,
        val sessionId: String,
        val dataPort: Int,
        val negotiatedStreams: Int,
        val chunkBytes: Int,
        val peerDeviceName: String,
    ) : ControlFrame

    data class AuthError(
        val code: String,
        val message: String,
    ) : ControlFrame

    data class ManifestOffer(
        val files: List<ManifestFileEntry>,
    ) : ControlFrame

    data class ManifestResponse(
        val accepted: Boolean,
        val errorCode: String,
        val requiredBytes: Long,
        val availableBytes: Long,
        val resumeOffsets: Map<Int, Long> = emptyMap(),
    ) : ControlFrame

    data class TransferCancel(
        val reason: String,
    ) : ControlFrame

    data class SessionComplete(
        val completedCount: Int,
        val totalBytes: Long,
    ) : ControlFrame
}

data class DataFileHeader(
    val fileId: Int,
    val offset: Long,
    val payloadLength: Long,
)

data class DataFileTrailer(
    val crc32: Long,
)

object WireProtocol {
    const val PROTOCOL_VERSION = 2
    private const val MAX_FRAME_PAYLOAD_BYTES = 4 * 1024 * 1024

    private const val TYPE_HELLO: Byte = 0x01
    private const val TYPE_HELLO_ACK: Byte = 0x02
    private const val TYPE_AUTH_ERROR: Byte = 0x03
    private const val TYPE_MANIFEST_OFFER: Byte = 0x10
    private const val TYPE_MANIFEST_RESPONSE: Byte = 0x11
    private const val TYPE_TRANSFER_CANCEL: Byte = 0x42
    private const val TYPE_SESSION_COMPLETE: Byte = 0x43

    const val DATA_FILE_MAGIC: Int = 0x4C445832 // "LDX2"
    const val DATA_END_MAGIC: Int = 0x454E4432  // "END2"
    const val DATA_HEADER_SIZE_BYTES: Int = 4 + 4 + 8 + 8 // 24 bytes
    const val DATA_TRAILER_SIZE_BYTES: Int = 8 + 4 // 12 bytes

    fun writeControlFrame(output: OutputStream, frame: ControlFrame) {
        val body = ByteArrayOutputStream()
        val dataOut = DataOutputStream(body)
        val type: Byte

        when (frame) {
            is ControlFrame.Hello -> {
                type = TYPE_HELLO
                dataOut.writeInt(frame.protocolVersion)
                dataOut.writeUTF(frame.pin)
                dataOut.writeByte(frame.connectorTransferRole.wireCode.toInt())
                dataOut.writeInt(frame.maxStreams)
                dataOut.writeUTF(frame.deviceName)
            }

            is ControlFrame.HelloAck -> {
                type = TYPE_HELLO_ACK
                dataOut.writeBoolean(frame.accepted)
                dataOut.writeUTF(frame.sessionId)
                dataOut.writeInt(frame.dataPort)
                dataOut.writeInt(frame.negotiatedStreams)
                dataOut.writeInt(frame.chunkBytes)
                dataOut.writeUTF(frame.peerDeviceName)
            }

            is ControlFrame.AuthError -> {
                type = TYPE_AUTH_ERROR
                dataOut.writeUTF(frame.code)
                dataOut.writeUTF(frame.message)
            }

            is ControlFrame.ManifestOffer -> {
                type = TYPE_MANIFEST_OFFER
                dataOut.writeInt(frame.files.size)
                for (entry in frame.files) {
                    dataOut.writeInt(entry.fileId)
                    dataOut.writeUTF(entry.name)
                    dataOut.writeUTF(entry.mimeType)
                    dataOut.writeLong(entry.sizeBytes)
                    dataOut.writeByte(entry.category.wireCode.toInt())
                }
            }

            is ControlFrame.ManifestResponse -> {
                type = TYPE_MANIFEST_RESPONSE
                dataOut.writeBoolean(frame.accepted)
                dataOut.writeUTF(frame.errorCode)
                dataOut.writeLong(frame.requiredBytes)
                dataOut.writeLong(frame.availableBytes)
                dataOut.writeInt(frame.resumeOffsets.size)
                for ((fileId, offset) in frame.resumeOffsets) {
                    dataOut.writeInt(fileId)
                    dataOut.writeLong(offset)
                }
            }

            is ControlFrame.TransferCancel -> {
                type = TYPE_TRANSFER_CANCEL
                dataOut.writeUTF(frame.reason)
            }

            is ControlFrame.SessionComplete -> {
                type = TYPE_SESSION_COMPLETE
                dataOut.writeInt(frame.completedCount)
                dataOut.writeLong(frame.totalBytes)
            }
        }

        dataOut.flush()
        val payload = body.toByteArray()
        require(payload.size <= MAX_FRAME_PAYLOAD_BYTES) {
            "Control frame exceeds limit: ${payload.size}"
        }

        val frameOut = DataOutputStream(output)
        frameOut.writeInt(payload.size)
        frameOut.writeByte(type.toInt())
        frameOut.write(payload)
        frameOut.flush()
    }

    fun readControlFrame(input: InputStream): ControlFrame {
        val frameIn = DataInputStream(input)
        val payloadLength = frameIn.readInt()
        if (payloadLength < 0 || payloadLength > MAX_FRAME_PAYLOAD_BYTES) {
            throw IOException("Invalid control frame payload length: $payloadLength")
        }
        val type = frameIn.readByte()
        val payload = ByteArray(payloadLength)
        frameIn.readFully(payload)

        val bodyIn = DataInputStream(ByteArrayInputStream(payload))
        return when (type) {
            TYPE_HELLO -> {
                val version = bodyIn.readInt()
                val pin = bodyIn.readUTF()
                val roleByte = bodyIn.readByte()
                val role = TransferRole.fromWireCode(roleByte)
                    ?: throw IOException("Unknown transfer role code: $roleByte")
                val maxStreams = bodyIn.readInt()
                val deviceName = bodyIn.readUTF()
                ControlFrame.Hello(
                    protocolVersion = version,
                    pin = pin,
                    connectorTransferRole = role,
                    maxStreams = maxStreams,
                    deviceName = deviceName,
                )
            }

            TYPE_HELLO_ACK -> ControlFrame.HelloAck(
                accepted = bodyIn.readBoolean(),
                sessionId = bodyIn.readUTF(),
                dataPort = bodyIn.readInt(),
                negotiatedStreams = bodyIn.readInt(),
                chunkBytes = bodyIn.readInt(),
                peerDeviceName = bodyIn.readUTF(),
            )

            TYPE_AUTH_ERROR -> ControlFrame.AuthError(
                code = bodyIn.readUTF(),
                message = bodyIn.readUTF(),
            )

            TYPE_MANIFEST_OFFER -> {
                val count = bodyIn.readInt()
                if (count < 0 || count > 100_000) {
                    throw IOException("Invalid manifest count: $count")
                }
                val files = ArrayList<ManifestFileEntry>(count)
                repeat(count) {
                    files.add(
                        ManifestFileEntry(
                            fileId = bodyIn.readInt(),
                            name = bodyIn.readUTF(),
                            mimeType = bodyIn.readUTF(),
                            sizeBytes = bodyIn.readLong(),
                            category = PayloadCategory.fromWireCode(bodyIn.readByte()),
                        ),
                    )
                }
                ControlFrame.ManifestOffer(files)
            }

            TYPE_MANIFEST_RESPONSE -> {
                val accepted = bodyIn.readBoolean()
                val errorCode = bodyIn.readUTF()
                val required = bodyIn.readLong()
                val available = bodyIn.readLong()
                val resumeCount = bodyIn.readInt()
                if (resumeCount < 0 || resumeCount > 100_000) {
                    throw IOException("Invalid resume offset count: $resumeCount")
                }
                val offsets = LinkedHashMap<Int, Long>(resumeCount)
                repeat(resumeCount) {
                    offsets[bodyIn.readInt()] = bodyIn.readLong()
                }
                ControlFrame.ManifestResponse(
                    accepted = accepted,
                    errorCode = errorCode,
                    requiredBytes = required,
                    availableBytes = available,
                    resumeOffsets = offsets,
                )
            }

            TYPE_TRANSFER_CANCEL -> ControlFrame.TransferCancel(reason = bodyIn.readUTF())

            TYPE_SESSION_COMPLETE -> ControlFrame.SessionComplete(
                completedCount = bodyIn.readInt(),
                totalBytes = bodyIn.readLong(),
            )

            else -> throw IOException("Unsupported control frame type: $type")
        }
    }

    fun encodeDataHeader(header: DataFileHeader): ByteBuffer {
        return ByteBuffer.allocate(DATA_HEADER_SIZE_BYTES).apply {
            putInt(DATA_FILE_MAGIC)
            putInt(header.fileId)
            putLong(header.offset)
            putLong(header.payloadLength)
            flip()
        }
    }

    fun decodeDataHeader(buffer: ByteBuffer): DataFileHeader {
        if (buffer.remaining() < DATA_HEADER_SIZE_BYTES) {
            throw EOFException("Incomplete data header")
        }
        val magic = buffer.int
        if (magic != DATA_FILE_MAGIC) {
            throw IOException("Invalid data stream magic: $magic")
        }
        return DataFileHeader(
            fileId = buffer.int,
            offset = buffer.long,
            payloadLength = buffer.long,
        )
    }

    fun encodeDataTrailer(trailer: DataFileTrailer): ByteBuffer {
        return ByteBuffer.allocate(DATA_TRAILER_SIZE_BYTES).apply {
            putLong(trailer.crc32)
            putInt(DATA_END_MAGIC)
            flip()
        }
    }

    fun decodeDataTrailer(buffer: ByteBuffer): DataFileTrailer {
        if (buffer.remaining() < DATA_TRAILER_SIZE_BYTES) {
            throw EOFException("Incomplete data trailer")
        }
        val crc = buffer.long
        val magic = buffer.int
        if (magic != DATA_END_MAGIC) {
            throw IOException("Invalid data stream trailer magic: $magic")
        }
        return DataFileTrailer(crc32 = crc)
    }
}
