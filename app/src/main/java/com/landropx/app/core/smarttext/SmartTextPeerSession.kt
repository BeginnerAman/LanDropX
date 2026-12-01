package com.landropx.app.core.smarttext

import androidx.compose.runtime.Immutable
import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.protocol.ControlFrame
import com.landropx.app.core.protocol.HandshakeCoordinator
import com.landropx.app.core.protocol.QrPairingCodec
import com.landropx.app.core.protocol.QrPairingPayload
import com.landropx.app.core.protocol.WireProtocol
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.AdaptiveChunkSizer
import com.landropx.app.core.transfer.SocketRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference

@Immutable
sealed interface SmartTextPeerState {
    data object Disconnected : SmartTextPeerState

    @Immutable
    data class WaitingForPeer(
        val payload: QrPairingPayload,
        val qrContent: String,
    ) : SmartTextPeerState

    @Immutable
    data class Connecting(val endpointHint: String) : SmartTextPeerState

    @Immutable
    data class Connected(val peerName: String) : SmartTextPeerState

    @Immutable
    data class Error(val message: String) : SmartTextPeerState
}

/**
 * Bidirectional Phone-to-Phone TCP session specifically for standalone Smart Text sync.
 * Reuses [QrPairingCodec] + [HandshakeCoordinator] + [WireProtocol.ControlFrame.TextSync] (0x50)
 * over an isolated [SocketRegistry] so file-transfer sockets remain completely unaffected.
 */
class SmartTextPeerSession(
    private val dispatchers: DispatcherProvider,
    private val localDeviceName: String,
    private val syncManager: SmartTextSyncManager,
    private val preferredPort: Int = DEFAULT_TEXT_PORT,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val socketRegistry = SocketRegistry()
    private val coordinator = HandshakeCoordinator(socketRegistry)
    private val writeMutex = Mutex()
    private val activeControlSocket = AtomicReference<Socket?>(null)

    @Volatile
    private var sessionJob: Job? = null

    private val _state = MutableStateFlow<SmartTextPeerState>(SmartTextPeerState.Disconnected)
    val state: StateFlow<SmartTextPeerState> = _state.asStateFlow()

    val isConnected: Boolean
        get() = activeControlSocket.get()?.let { !it.isClosed && it.isConnected } == true

    fun startHost(ipv4: String) {
        disconnect()
        socketRegistry.resetForNewSession()

        sessionJob = scope.launch {
            try {
                val listeners = coordinator.bindListeners(ipv4, preferredControlPort = preferredPort)
                val pin = QrPairingCodec.generatePin()
                val payload = QrPairingPayload(
                    ipv4 = ipv4,
                    port = listeners.controlPort,
                    pin = pin,
                    hostRole = TransferRole.SENDER,
                )
                _state.value = SmartTextPeerState.WaitingForPeer(
                    payload = payload,
                    qrContent = QrPairingCodec.encode(payload),
                )

                val paired = coordinator.awaitHostPairing(
                    listeners = listeners,
                    expectedPin = pin,
                    hostTransferRole = TransferRole.SENDER,
                    localDeviceName = localDeviceName,
                    chunkBytes = AdaptiveChunkSizer.CHUNK_64_KB,
                    maxStreams = 1,
                )
                paired.dataChannels.forEach { socketRegistry.closeQuietly(it) }
                activeControlSocket.set(paired.controlSocket)
                _state.value = SmartTextPeerState.Connected(paired.peerDeviceName)

                runBidirectionalReadLoop(paired.controlSocket, paired.peerDeviceName)
            } catch (_: CancellationException) {
                if (_state.value !is SmartTextPeerState.Disconnected) {
                    _state.value = SmartTextPeerState.Disconnected
                }
            } catch (ex: Throwable) {
                socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
                activeControlSocket.set(null)
                _state.value = SmartTextPeerState.Error(
                    ex.message?.ifBlank { null } ?: "Unable to connect for Smart Text.",
                )
            }
        }
    }

    fun connectToPeer(payload: QrPairingPayload) {
        disconnect()
        socketRegistry.resetForNewSession()
        _state.value = SmartTextPeerState.Connecting("${payload.ipv4}:${payload.port}")

        sessionJob = scope.launch {
            try {
                val paired = coordinator.connectAsClient(
                    target = payload,
                    localTransferRole = payload.expectedConnectorRole(),
                    localDeviceName = localDeviceName,
                    maxStreams = 1,
                )
                paired.dataChannels.forEach { socketRegistry.closeQuietly(it) }
                activeControlSocket.set(paired.controlSocket)
                _state.value = SmartTextPeerState.Connected(paired.peerDeviceName)

                runBidirectionalReadLoop(paired.controlSocket, paired.peerDeviceName)
            } catch (_: CancellationException) {
                if (_state.value !is SmartTextPeerState.Disconnected) {
                    _state.value = SmartTextPeerState.Disconnected
                }
            } catch (ex: Throwable) {
                socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
                activeControlSocket.set(null)
                _state.value = SmartTextPeerState.Error(
                    ex.message?.ifBlank { null } ?: "Failed to connect to peer phone.",
                )
            }
        }
    }

    fun sendText(text: String): Boolean {
        val control = activeControlSocket.get() ?: return false
        if (control.isClosed || socketRegistry.isCancelled) return false
        if (text.toByteArray(Charsets.UTF_8).size > WireProtocol.MAX_TEXT_SYNC_BYTES) return false

        scope.launch {
            val sent = runCatching {
                writeMutex.withLock {
                    WireProtocol.writeControlFrame(
                        control.getOutputStream(),
                        ControlFrame.TextSync(text = text, senderName = localDeviceName),
                    )
                }
            }.isSuccess
            if (!sent) {
                disconnect()
            }
        }
        return true
    }

    fun disconnect() {
        val oldJob = sessionJob
        sessionJob = null
        activeControlSocket.getAndSet(null)
        socketRegistry.markCancelled()
        oldJob?.cancel()
        socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
        _state.value = SmartTextPeerState.Disconnected
    }

    private fun runBidirectionalReadLoop(controlSocket: Socket, peerName: String) {
        val input = controlSocket.getInputStream()
        while (!socketRegistry.isCancelled && !controlSocket.isClosed) {
            when (val frame = WireProtocol.readControlFrame(input)) {
                is ControlFrame.TextSync -> {
                    syncManager.onRemoteTextReceived(
                        rawText = frame.text,
                        sourceLabel = frame.senderName.ifBlank { peerName },
                    )
                }
                is ControlFrame.TransferCancel -> break
                else -> Unit
            }
        }
        activeControlSocket.set(null)
        socketRegistry.closeQuietly(controlSocket)
        _state.value = SmartTextPeerState.Disconnected
    }

    companion object {
        const val DEFAULT_TEXT_PORT = 49210
    }
}
