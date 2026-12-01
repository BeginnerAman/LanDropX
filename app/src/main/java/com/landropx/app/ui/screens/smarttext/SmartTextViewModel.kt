package com.landropx.app.ui.screens.smarttext

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.app.core.http.LaptopServerState
import com.landropx.app.core.network.LocalNetworkState
import com.landropx.app.core.protocol.QrPairingCodec
import com.landropx.app.core.smarttext.SmartTextEntityDetector
import com.landropx.app.core.smarttext.SmartTextEntry
import com.landropx.app.core.smarttext.SmartTextPeerSession
import com.landropx.app.core.smarttext.SmartTextPeerState
import com.landropx.app.core.smarttext.SmartTextSyncManager
import com.landropx.app.core.smarttext.TextPublishOutcome
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.TransferSessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SmartTextConnectionStatus {
    PEER_TCP,
    LAPTOP_HTTP,
    LOCAL_ONLY,
}

@Immutable
data class SmartTextUiState(
    val composerText: String = "",
    val byteCount: Int = 0,
    val maxBytes: Int = SmartTextEntityDetector.MAX_TEXT_BYTES,
    val entries: List<SmartTextEntry> = emptyList(),
    val connectionStatus: SmartTextConnectionStatus = SmartTextConnectionStatus.LOCAL_ONLY,
    val peerState: SmartTextPeerState = SmartTextPeerState.Disconnected,
    val networkState: LocalNetworkState = LocalNetworkState.Off,
    val isScanningPhone: Boolean = false,
    val showManualModal: Boolean = false,
    val statusNotice: String? = null,
    val isErrorNotice: Boolean = false,
)

class SmartTextViewModel(
    private val syncManager: SmartTextSyncManager,
    private val peerSession: SmartTextPeerSession,
    private val networkStateFlow: StateFlow<LocalNetworkState>,
    transferStateFlow: StateFlow<TransferSessionState>,
    laptopStateFlow: StateFlow<LaptopServerState>,
) : ViewModel() {

    private val _composer = MutableStateFlow(ComposerState())
    private val _uiState = MutableStateFlow(
        SmartTextUiState(
            entries = syncManager.entries.value,
            peerState = peerSession.state.value,
            networkState = networkStateFlow.value,
        ),
    )
    val uiState: StateFlow<SmartTextUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                syncManager.entries,
                peerSession.state,
                networkStateFlow,
                transferStateFlow,
                laptopStateFlow,
                _composer,
            ) { values ->
                @Suppress("UNCHECKED_CAST")
                val entries = values[0] as List<SmartTextEntry>
                val peer = values[1] as SmartTextPeerState
                val network = values[2] as LocalNetworkState
                val transfer = values[3] as TransferSessionState
                val laptop = values[4] as LaptopServerState
                val comp = values[5] as ComposerState

                val status = when {
                    peer is SmartTextPeerState.Connected || transfer is TransferSessionState.Transferring ->
                        SmartTextConnectionStatus.PEER_TCP
                    laptop.isRunning -> SmartTextConnectionStatus.LAPTOP_HTTP
                    else -> SmartTextConnectionStatus.LOCAL_ONLY
                }
                SmartTextUiState(
                    composerText = comp.text,
                    byteCount = comp.byteCount,
                    entries = entries,
                    connectionStatus = status,
                    peerState = peer,
                    networkState = network,
                    isScanningPhone = comp.isScanningPhone,
                    showManualModal = comp.showManualModal,
                    statusNotice = comp.notice,
                    isErrorNotice = comp.isError,
                )
            }.collect { combined ->
                _uiState.value = combined
            }
        }
    }

    fun updateComposerText(nextText: String) {
        val bytes = nextText.toByteArray(Charsets.UTF_8).size
        _composer.update {
            it.copy(text = nextText, byteCount = bytes, notice = null, isError = false)
        }
    }

    fun sendNote(tooLargeMessage: String, syncedTcpMessage: String, savedLocalMessage: String) {
        val text = _composer.value.text
        val (outcome, sentTcp) = syncManager.publishLocalText(text)
        when (outcome) {
            is TextPublishOutcome.Published -> {
                _composer.update {
                    it.copy(
                        text = "",
                        byteCount = 0,
                        notice = if (sentTcp) syncedTcpMessage else savedLocalMessage,
                        isError = false,
                    )
                }
            }

            TextPublishOutcome.PayloadTooLarge -> {
                _composer.update { it.copy(notice = tooLargeMessage, isError = true) }
            }

            TextPublishOutcome.EmptyText -> Unit
        }
    }

    fun startQrHost(wifiRequiredMsg: String) {
        val ready = networkStateFlow.value as? LocalNetworkState.Ready
        if (ready == null) {
            _composer.update { it.copy(notice = wifiRequiredMsg, isError = true) }
            return
        }
        _composer.update { it.copy(isScanningPhone = false, showManualModal = false, notice = null, isError = false) }
        peerSession.startHost(ready.ipv4)
    }

    fun openScanner(wifiRequiredMsg: String) {
        if (networkStateFlow.value !is LocalNetworkState.Ready) {
            _composer.update { it.copy(notice = wifiRequiredMsg, isError = true) }
            return
        }
        _composer.update { it.copy(isScanningPhone = true, showManualModal = false, notice = null, isError = false) }
    }

    fun closeScanner() {
        _composer.update { it.copy(isScanningPhone = false) }
    }

    fun onPeerQrScanned(rawUri: String, invalidQrMsg: String) {
        val payload = QrPairingCodec.decode(rawUri)
        if (payload == null) {
            _composer.update { it.copy(isScanningPhone = false, notice = invalidQrMsg, isError = true) }
            return
        }
        _composer.update { it.copy(isScanningPhone = false, notice = null, isError = false) }
        peerSession.connectToPeer(payload)
    }

    fun openManualModal(wifiRequiredMsg: String) {
        if (networkStateFlow.value !is LocalNetworkState.Ready) {
            _composer.update { it.copy(notice = wifiRequiredMsg, isError = true) }
            return
        }
        _composer.update { it.copy(showManualModal = true, isScanningPhone = false, notice = null, isError = false) }
    }

    fun closeManualModal() {
        _composer.update { it.copy(showManualModal = false) }
    }

    fun submitManualConnect(ipAndPort: String, pin: String, invalidManualMsg: String) {
        val normalizedEndpoint = if (':' in ipAndPort.trim()) {
            ipAndPort.trim()
        } else {
            "${ipAndPort.trim()}:${SmartTextPeerSession.DEFAULT_TEXT_PORT}"
        }
        val payload = QrPairingCodec.parseManualInput(
            ipAndOptionalPort = normalizedEndpoint,
            pin = pin,
            localTransferRole = TransferRole.RECEIVER,
        )
        if (payload == null) {
            _composer.update { it.copy(notice = invalidManualMsg, isError = true) }
            return
        }
        _composer.update { it.copy(showManualModal = false, isScanningPhone = false, notice = null, isError = false) }
        peerSession.connectToPeer(payload)
    }

    fun disconnectPeer() {
        peerSession.disconnect()
        _composer.update { it.copy(isScanningPhone = false, showManualModal = false) }
    }

    fun showTransientNotice(message: String, isError: Boolean = false) {
        _composer.update { it.copy(notice = message, isError = isError) }
    }

    private data class ComposerState(
        val text: String = "",
        val byteCount: Int = 0,
        val isScanningPhone: Boolean = false,
        val showManualModal: Boolean = false,
        val notice: String? = null,
        val isError: Boolean = false,
    )

    companion object {
        fun factory(
            syncManager: SmartTextSyncManager,
            peerSession: SmartTextPeerSession,
            networkStateFlow: StateFlow<LocalNetworkState>,
            transferStateFlow: StateFlow<TransferSessionState>,
            laptopStateFlow: StateFlow<LaptopServerState>,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SmartTextViewModel(
                    syncManager = syncManager,
                    peerSession = peerSession,
                    networkStateFlow = networkStateFlow,
                    transferStateFlow = transferStateFlow,
                    laptopStateFlow = laptopStateFlow,
                ) as T
            }
        }
    }
}
