package com.landropx.app.core.protocol

import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.SocketRegistry
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

enum class ConnectionTopology {
    HOST_LISTENER,
    CLIENT_CONNECTOR,
}

data class PairedSession(
    val sessionId: String,
    val controlSocket: Socket,
    val dataChannels: List<SocketChannel>,
    val localTransferRole: TransferRole,
    val topology: ConnectionTopology,
    val peerDeviceName: String,
    val negotiatedStreams: Int,
    val chunkBytes: Int,
) {
    val primaryDataChannel: SocketChannel
        get() = dataChannels.first()
}

class HandshakeException(message: String) : IOException(message)

/**
 * Role-decoupled TCP pairing coordinator.
 * Negotiates persistent control + N parallel data SocketChannels (1..4) identically
 * across default QR and broken-camera role-swap topologies.
 */
class HandshakeCoordinator(
    private val socketRegistry: SocketRegistry,
) {
    data class BoundListeners(
        val controlServer: ServerSocket,
        val dataServerChannel: ServerSocketChannel,
        val controlPort: Int,
        val dataPort: Int,
    )

    fun bindListeners(
        bindIpv4: String,
        preferredControlPort: Int = QrPairingCodec.DEFAULT_CONTROL_PORT,
    ): BoundListeners {
        val bindAddress = InetAddress.getByName(bindIpv4)
        val controlServer = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(bindAddress, preferredControlPort))
            }
        } catch (_: IOException) {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(bindAddress, 0))
            }
        }
        socketRegistry.register(controlServer)

        val dataChannel = ServerSocketChannel.open().apply {
            socket().reuseAddress = true
            bind(InetSocketAddress(bindAddress, 0))
        }
        socketRegistry.register(dataChannel)

        return BoundListeners(
            controlServer = controlServer,
            dataServerChannel = dataChannel,
            controlPort = controlServer.localPort,
            dataPort = dataChannel.socket().localPort,
        )
    }

    fun awaitHostPairing(
        listeners: BoundListeners,
        expectedPin: String,
        hostTransferRole: TransferRole,
        localDeviceName: String,
        chunkBytes: Int,
        maxStreams: Int = 4,
    ): PairedSession {
        try {
            val controlSocket = listeners.controlServer.accept().apply {
                tcpNoDelay = true
                soTimeout = HANDSHAKE_TIMEOUT_MS
            }
            socketRegistry.register(controlSocket)

            val frame = WireProtocol.readControlFrame(controlSocket.getInputStream())
            if (frame !is ControlFrame.Hello) {
                sendAuthErrorQuietly(controlSocket, "BAD_FRAME", "Expected HELLO handshake frame")
                throw HandshakeException("Expected HELLO frame")
            }

            if (frame.protocolVersion != WireProtocol.PROTOCOL_VERSION) {
                sendAuthErrorQuietly(controlSocket, "BAD_VERSION", "Unsupported protocol version")
                throw HandshakeException("Unsupported protocol version: ${frame.protocolVersion}")
            }

            if (!constantTimeEquals(frame.pin, expectedPin)) {
                sendAuthErrorQuietly(controlSocket, "BAD_PIN", "Incorrect pairing PIN")
                throw HandshakeException("Pairing PIN mismatch")
            }

            if (frame.connectorTransferRole == hostTransferRole) {
                sendAuthErrorQuietly(
                    controlSocket,
                    "ROLE_CONFLICT",
                    "Both devices are set to ${hostTransferRole.name}",
                )
                throw HandshakeException("Both devices selected ${hostTransferRole.name}")
            }

            val sessionId = UUID.randomUUID().toString()
            val negotiatedStreams = minOf(maxStreams.coerceIn(1, 4), frame.maxStreams.coerceIn(1, 4))

            WireProtocol.writeControlFrame(
                controlSocket.getOutputStream(),
                ControlFrame.HelloAck(
                    accepted = true,
                    sessionId = sessionId,
                    dataPort = listeners.dataPort,
                    negotiatedStreams = negotiatedStreams,
                    chunkBytes = chunkBytes,
                    peerDeviceName = localDeviceName,
                ),
            )

            val dataChannels = ArrayList<SocketChannel>(negotiatedStreams)
            repeat(negotiatedStreams) {
                val dataChannel = listeners.dataServerChannel.accept().apply {
                    configureBlocking(true)
                    socket().tcpNoDelay = true
                }
                socketRegistry.register(dataChannel)
                dataChannels.add(dataChannel)
            }

            socketRegistry.closeQuietly(listeners.controlServer)
            socketRegistry.closeQuietly(listeners.dataServerChannel)
            controlSocket.soTimeout = TRANSFER_CONTROL_TIMEOUT_MS

            return PairedSession(
                sessionId = sessionId,
                controlSocket = controlSocket,
                dataChannels = dataChannels,
                localTransferRole = hostTransferRole,
                topology = ConnectionTopology.HOST_LISTENER,
                peerDeviceName = frame.deviceName.ifBlank { "Peer Device" },
                negotiatedStreams = negotiatedStreams,
                chunkBytes = chunkBytes,
            )
        } catch (t: Throwable) {
            socketRegistry.closeQuietly(listeners.controlServer)
            socketRegistry.closeQuietly(listeners.dataServerChannel)
            throw t
        }
    }

    fun connectAsClient(
        target: QrPairingPayload,
        localTransferRole: TransferRole,
        localDeviceName: String,
        maxStreams: Int = 4,
    ): PairedSession {
        if (target.hostRole == localTransferRole) {
            throw HandshakeException(
                "Both devices are configured as ${localTransferRole.name}. Switch one device role.",
            )
        }

        val controlSocket = Socket()
        socketRegistry.register(controlSocket)
        controlSocket.tcpNoDelay = true
        controlSocket.soTimeout = HANDSHAKE_TIMEOUT_MS
        controlSocket.connect(InetSocketAddress(target.ipv4, target.port), CONNECT_TIMEOUT_MS)

        WireProtocol.writeControlFrame(
            controlSocket.getOutputStream(),
            ControlFrame.Hello(
                protocolVersion = WireProtocol.PROTOCOL_VERSION,
                pin = target.pin,
                connectorTransferRole = localTransferRole,
                maxStreams = maxStreams.coerceIn(1, 4),
                deviceName = localDeviceName,
            ),
        )

        return when (val ack = WireProtocol.readControlFrame(controlSocket.getInputStream())) {
            is ControlFrame.HelloAck -> {
                if (!ack.accepted) {
                    throw HandshakeException("Peer rejected session")
                }
                val streamCount = ack.negotiatedStreams.coerceIn(1, 4)
                val dataChannels = ArrayList<SocketChannel>(streamCount)
                repeat(streamCount) {
                    val dataChannel = SocketChannel.open()
                    socketRegistry.register(dataChannel)
                    dataChannel.configureBlocking(true)
                    dataChannel.socket().tcpNoDelay = true
                    dataChannel.socket().connect(InetSocketAddress(target.ipv4, ack.dataPort), CONNECT_TIMEOUT_MS)
                    dataChannels.add(dataChannel)
                }
                controlSocket.soTimeout = TRANSFER_CONTROL_TIMEOUT_MS

                PairedSession(
                    sessionId = ack.sessionId,
                    controlSocket = controlSocket,
                    dataChannels = dataChannels,
                    localTransferRole = localTransferRole,
                    topology = ConnectionTopology.CLIENT_CONNECTOR,
                    peerDeviceName = ack.peerDeviceName.ifBlank { "Peer Device" },
                    negotiatedStreams = streamCount,
                    chunkBytes = ack.chunkBytes,
                )
            }

            is ControlFrame.AuthError -> throw HandshakeException(ack.message)
            else -> throw HandshakeException("Unexpected handshake response")
        }
    }

    private fun sendAuthErrorQuietly(socket: Socket, code: String, message: String) {
        runCatching {
            WireProtocol.writeControlFrame(
                socket.getOutputStream(),
                ControlFrame.AuthError(code = code, message = message),
            )
            socket.close()
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(StandardCharsets.UTF_8),
            b.toByteArray(StandardCharsets.UTF_8),
        )
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val HANDSHAKE_TIMEOUT_MS = 15_000
        private const val TRANSFER_CONTROL_TIMEOUT_MS = 0
    }
}
