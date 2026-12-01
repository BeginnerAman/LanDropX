package com.landropx.app.ui.screens.connect

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.network.LocalNetworkState
import com.landropx.app.core.protocol.HandshakeCoordinator
import com.landropx.app.core.protocol.PairedSession
import com.landropx.app.core.protocol.QrBitmapGenerator
import com.landropx.app.core.protocol.QrPairingCodec
import com.landropx.app.core.protocol.QrPairingPayload
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.AdaptiveChunkSizer
import com.landropx.app.core.transfer.SocketRegistry
import com.landropx.app.core.transfer.TransferEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ConnectViewMode {
    SHOW_QR,
    SCAN_QR,
}

data class ConnectUiState(
    val transferRole: TransferRole = TransferRole.SENDER,
    val viewMode: ConnectViewMode = ConnectViewMode.SHOW_QR,
    val localIpv4: String? = null,
    val qrPayload: QrPairingPayload? = null,
    val qrBitmap: ImageBitmap? = null,
    val isListening: Boolean = false,
    val isConnecting: Boolean = false,
    val showManualModal: Boolean = false,
    val cameraUnavailableMessage: String? = null,
    val errorMessage: String? = null,
    val outgoingCount: Int = 0,
    val outgoingTotalBytes: Long = 0L,
)

class ConnectViewModel(
    private val dispatchers: DispatcherProvider,
    private val networkStateFlow: StateFlow<LocalNetworkState>,
    private val socketRegistry: SocketRegistry,
    private val handshakeCoordinator: HandshakeCoordinator,
    private val transferEngine: TransferEngine,
    private val deviceTotalRamBytes: Long,
    private val isLowRamDevice: Boolean,
    private val onStartTransfer: (PairedSession, TransferRole, List<OutgoingPayloadItem>) -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConnectUiState())
    val uiState: StateFlow<ConnectUiState> = _uiState.asStateFlow()

    private var outgoingPayloads: List<OutgoingPayloadItem> = emptyList()
    private var pairingJob: Job? = null

    fun startSession(
        role: TransferRole,
        payloads: List<OutgoingPayloadItem> = emptyList(),
    ) {
        stopPairingInternal()
        socketRegistry.resetForNewSession()
        transferEngine.resetToIdle()
        outgoingPayloads = payloads

        val defaultMode = if (role == TransferRole.SENDER) {
            ConnectViewMode.SHOW_QR
        } else {
            ConnectViewMode.SCAN_QR
        }

        val ready = networkStateFlow.value as? LocalNetworkState.Ready
        _uiState.value = ConnectUiState(
            transferRole = role,
            viewMode = defaultMode,
            localIpv4 = ready?.ipv4,
            outgoingCount = payloads.size,
            outgoingTotalBytes = payloads.sumOf { it.sizeBytes },
        )

        if (defaultMode == ConnectViewMode.SHOW_QR) {
            startHostQrListener()
        }
    }

    /**
     * Mandatory broken-camera role swap:
     * Switches QR <-> Scan view while keeping transferRole (Sender / Receiver) immutable.
     */
    fun toggleCameraRoleSwap() {
        val current = _uiState.value
        val nextMode = if (current.viewMode == ConnectViewMode.SCAN_QR) {
            ConnectViewMode.SHOW_QR
        } else {
            ConnectViewMode.SCAN_QR
        }
        stopPairingInternal()
        socketRegistry.resetForNewSession()

        _uiState.update {
            it.copy(
                viewMode = nextMode,
                qrPayload = null,
                qrBitmap = null,
                isListening = false,
                isConnecting = false,
                cameraUnavailableMessage = null,
                errorMessage = null,
            )
        }

        if (nextMode == ConnectViewMode.SHOW_QR) {
            startHostQrListener()
        }
    }

    fun onQrScanned(rawQr: String) {
        if (_uiState.value.isConnecting) return
        val decoded = QrPairingCodec.decode(rawQr)
        if (decoded == null) {
            _uiState.update { it.copy(errorMessage = "Invalid LanDropX QR code.") }
            return
        }
        connectToHost(decoded)
    }

    fun openManualModal() {
        _uiState.update { it.copy(showManualModal = true, errorMessage = null) }
    }

    fun closeManualModal() {
        _uiState.update { it.copy(showManualModal = false) }
    }

    fun submitManualConnect(endpointInput: String, pinInput: String) {
        val role = _uiState.value.transferRole
        val parsed = QrPairingCodec.parseManualInput(
            ipAndOptionalPort = endpointInput,
            pin = pinInput,
            localTransferRole = role,
        )
        if (parsed == null) {
            _uiState.update {
                it.copy(errorMessage = "Enter a valid local IPv4 address and 4-8 character PIN.")
            }
            return
        }
        _uiState.update { it.copy(showManualModal = false, errorMessage = null) }
        connectToHost(parsed)
    }

    fun onCameraUnavailable(reason: String) {
        _uiState.update { it.copy(cameraUnavailableMessage = reason) }
    }

    fun clearErrorAndRetry() {
        _uiState.update { it.copy(errorMessage = null, isConnecting = false) }
        if (_uiState.value.viewMode == ConnectViewMode.SHOW_QR && !_uiState.value.isListening) {
            startHostQrListener()
        }
    }

    fun cancelConnecting() {
        stopPairingInternal()
        socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
    }

    override fun onCleared() {
        stopPairingInternal()
        super.onCleared()
    }

    private fun startHostQrListener() {
        val ready = networkStateFlow.value as? LocalNetworkState.Ready
        val hostIp = ready?.ipv4
        if (hostIp == null) {
            _uiState.update {
                it.copy(errorMessage = "Connect to Wi-Fi or hotspot first to host QR pairing.")
            }
            return
        }

        val role = _uiState.value.transferRole
        val pin = QrPairingCodec.generatePin()
        val chunkBytes = AdaptiveChunkSizer.selectChunkBytes(
            isLowRamDevice = isLowRamDevice,
            totalRamBytes = deviceTotalRamBytes,
            frequencyMhz = ready.frequencyMhz,
        )
        val maxStreams = if (role == TransferRole.SENDER) {
            AdaptiveChunkSizer.selectStreamCount(
                totalFiles = outgoingPayloads.size,
                isLowRamDevice = isLowRamDevice,
                totalRamBytes = deviceTotalRamBytes,
                frequencyMhz = ready.frequencyMhz,
            )
        } else {
            AdaptiveChunkSizer.selectMaxSupportedStreams(
                isLowRamDevice = isLowRamDevice,
                totalRamBytes = deviceTotalRamBytes,
                frequencyMhz = ready.frequencyMhz,
            )
        }

        pairingJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    localIpv4 = hostIp,
                    isListening = true,
                    errorMessage = null,
                )
            }
            try {
                val (listeners, payload, qrBitmap) = withContext(dispatchers.io) {
                    val bound = handshakeCoordinator.bindListeners(hostIp)
                    val qrPayload = QrPairingPayload(
                        ipv4 = hostIp,
                        port = bound.controlPort,
                        pin = pin,
                        hostRole = role,
                    )
                    val encoded = QrPairingCodec.encode(qrPayload)
                    val bitmap: Bitmap = QrBitmapGenerator.generate(encoded)
                    Triple(bound, qrPayload, bitmap.asImageBitmap())
                }

                _uiState.update {
                    it.copy(
                        qrPayload = payload,
                        qrBitmap = qrBitmap,
                        isListening = true,
                    )
                }

                val session = withContext(dispatchers.io) {
                    handshakeCoordinator.awaitHostPairing(
                        listeners = listeners,
                        expectedPin = pin,
                        hostTransferRole = role,
                        localDeviceName = localDeviceLabel(),
                        chunkBytes = chunkBytes,
                        maxStreams = maxStreams,
                    )
                }
                _uiState.update { it.copy(isListening = false, isConnecting = false) }
                onStartTransfer(session, role, outgoingPayloads)
            } catch (ex: Throwable) {
                if (!socketRegistry.isCancelled) {
                    _uiState.update {
                        it.copy(
                            isListening = false,
                            errorMessage = ex.message ?: "Unable to open pairing listener.",
                        )
                    }
                }
            }
        }
    }

    private fun connectToHost(target: QrPairingPayload) {
        val role = _uiState.value.transferRole
        stopPairingInternal()
        socketRegistry.resetForNewSession()

        val ready = networkStateFlow.value as? LocalNetworkState.Ready
        val maxStreams = if (role == TransferRole.SENDER) {
            AdaptiveChunkSizer.selectStreamCount(
                totalFiles = outgoingPayloads.size,
                isLowRamDevice = isLowRamDevice,
                totalRamBytes = deviceTotalRamBytes,
                frequencyMhz = ready?.frequencyMhz,
            )
        } else {
            AdaptiveChunkSizer.selectMaxSupportedStreams(
                isLowRamDevice = isLowRamDevice,
                totalRamBytes = deviceTotalRamBytes,
                frequencyMhz = ready?.frequencyMhz,
            )
        }

        pairingJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isConnecting = true,
                    isListening = false,
                    errorMessage = null,
                )
            }
            try {
                val session = withContext(dispatchers.io) {
                    handshakeCoordinator.connectAsClient(
                        target = target,
                        localTransferRole = role,
                        localDeviceName = localDeviceLabel(),
                        maxStreams = maxStreams,
                    )
                }
                _uiState.update { it.copy(isConnecting = false) }
                onStartTransfer(session, role, outgoingPayloads)
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        errorMessage = ex.message ?: "Failed to connect to peer.",
                    )
                }
            }
        }
    }

    private fun stopPairingInternal() {
        pairingJob?.cancel()
        pairingJob = null
        socketRegistry.closeAllImmediately(deleteIncompleteTargets = false)
    }

    private fun localDeviceLabel(): String {
        val model = Build.MODEL?.trim().orEmpty()
        return model.ifBlank { "Android Device" }
    }

    companion object {
        fun factory(
            dispatchers: DispatcherProvider,
            networkStateFlow: StateFlow<LocalNetworkState>,
            socketRegistry: SocketRegistry,
            handshakeCoordinator: HandshakeCoordinator,
            transferEngine: TransferEngine,
            deviceTotalRamBytes: Long,
            isLowRamDevice: Boolean,
            onStartTransfer: (PairedSession, TransferRole, List<OutgoingPayloadItem>) -> Unit,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ConnectViewModel(
                    dispatchers = dispatchers,
                    networkStateFlow = networkStateFlow,
                    socketRegistry = socketRegistry,
                    handshakeCoordinator = handshakeCoordinator,
                    transferEngine = transferEngine,
                    deviceTotalRamBytes = deviceTotalRamBytes,
                    isLowRamDevice = isLowRamDevice,
                    onStartTransfer = onStartTransfer,
                ) as T
            }
        }
    }
}
