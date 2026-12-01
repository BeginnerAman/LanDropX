package com.landropx.app.ui.screens.laptop

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.app.core.http.LaptopServerState
import com.landropx.app.core.http.LocalHttpServer
import com.landropx.app.core.http.WebPairingQrCodec
import com.landropx.app.core.network.LocalNetworkState
import com.landropx.app.core.storage.UriPayloadResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class LaptopModeUiState(
    val serverState: LaptopServerState = LaptopServerState(),
    val networkState: LocalNetworkState = LocalNetworkState.Off,
    val isScanningLaptopQr: Boolean = false,
    val feedbackMessage: String? = null,
    val isErrorFeedback: Boolean = false,
)

class LaptopModeViewModel(
    private val httpServer: LocalHttpServer,
    private val networkStateFlow: StateFlow<LocalNetworkState>,
    private val uriPayloadResolver: UriPayloadResolver,
) : ViewModel() {

    private val _localState = MutableStateFlow(LocalInteractionState())
    private val _uiState = MutableStateFlow(
        LaptopModeUiState(
            serverState = httpServer.state.value,
            networkState = networkStateFlow.value,
        ),
    )
    val uiState: StateFlow<LaptopModeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                httpServer.state,
                networkStateFlow,
                _localState,
            ) { server, network, local ->
                LaptopModeUiState(
                    serverState = server,
                    networkState = network,
                    isScanningLaptopQr = local.isScanningQr,
                    feedbackMessage = local.feedback,
                    isErrorFeedback = local.isError,
                )
            }.collect { combined ->
                _uiState.value = combined
            }
        }
    }

    fun ensureServerStarted() {
        val ready = networkStateFlow.value as? LocalNetworkState.Ready
        val ip = ready?.ipAddress ?: return
        runCatching {
            if (!httpServer.state.value.isRunning) {
                httpServer.start(ip)
            } else {
                httpServer.updateLocalIp(ip)
            }
        }.onFailure { ex ->
            _localState.update {
                it.copy(feedback = ex.message ?: "Unable to start local HTTP server.", isError = true)
            }
        }
    }

    fun stopServer() {
        httpServer.stop()
        _localState.update { it.copy(isScanningQr = false) }
    }

    fun togglePairingRequired(required: Boolean) {
        httpServer.setPairingRequired(required)
    }

    fun approvePendingBrowsers() {
        httpServer.approveAllPendingTokens()
        _localState.update {
            it.copy(feedback = "Browser session paired and approved.", isError = false)
        }
    }

    fun openQrScanner() {
        _localState.update { it.copy(isScanningQr = true, feedback = null, isError = false) }
    }

    fun closeQrScanner() {
        _localState.update { it.copy(isScanningQr = false) }
    }

    fun onLaptopQrScanned(
        rawQr: String,
        approvedMsg: String,
        invalidMsg: String,
    ) {
        val token = WebPairingQrCodec.parseToken(rawQr)
        if (token != null && httpServer.approvePairingToken(token)) {
            _localState.update {
                it.copy(isScanningQr = false, feedback = approvedMsg, isError = false)
            }
        } else {
            _localState.update {
                it.copy(isScanningQr = false, feedback = invalidMsg, isError = true)
            }
        }
    }

    fun addSharedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val resolved = uriPayloadResolver.resolveOutgoingUris(uris)
            httpServer.addOfferedFiles(resolved)
        }
    }

    fun clearSharedFiles() {
        httpServer.clearOfferedFiles()
    }

    fun cancelActiveHttpTransfer() {
        httpServer.cancelActiveTransfers()
    }

    fun showFeedback(message: String, isError: Boolean = false) {
        _localState.update { it.copy(feedback = message, isError = isError) }
    }

    fun clearFeedback() {
        _localState.update { it.copy(feedback = null, isError = false) }
    }

    override fun onCleared() {
        httpServer.stop()
        super.onCleared()
    }

    private data class LocalInteractionState(
        val isScanningQr: Boolean = false,
        val feedback: String? = null,
        val isError: Boolean = false,
    )

    companion object {
        fun factory(
            httpServer: LocalHttpServer,
            networkStateFlow: StateFlow<LocalNetworkState>,
            uriPayloadResolver: UriPayloadResolver,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LaptopModeViewModel(httpServer, networkStateFlow, uriPayloadResolver) as T
            }
        }
    }
}
