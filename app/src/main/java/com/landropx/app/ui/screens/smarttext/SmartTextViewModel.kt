package com.landropx.app.ui.screens.smarttext

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.app.core.http.LaptopServerState
import com.landropx.app.core.smarttext.SmartTextEntityDetector
import com.landropx.app.core.smarttext.SmartTextEntry
import com.landropx.app.core.smarttext.SmartTextSyncManager
import com.landropx.app.core.smarttext.TextPublishOutcome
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
    val statusNotice: String? = null,
    val isErrorNotice: Boolean = false,
)

class SmartTextViewModel(
    private val syncManager: SmartTextSyncManager,
    transferStateFlow: StateFlow<TransferSessionState>,
    laptopStateFlow: StateFlow<LaptopServerState>,
) : ViewModel() {

    private val _composer = MutableStateFlow(ComposerState())
    private val _uiState = MutableStateFlow(SmartTextUiState(entries = syncManager.entries.value))
    val uiState: StateFlow<SmartTextUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                syncManager.entries,
                transferStateFlow,
                laptopStateFlow,
                _composer,
            ) { entries, transfer, laptop, comp ->
                val status = when {
                    transfer is TransferSessionState.Transferring -> SmartTextConnectionStatus.PEER_TCP
                    laptop.isRunning -> SmartTextConnectionStatus.LAPTOP_HTTP
                    else -> SmartTextConnectionStatus.LOCAL_ONLY
                }
                SmartTextUiState(
                    composerText = comp.text,
                    byteCount = comp.byteCount,
                    entries = entries,
                    connectionStatus = status,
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
                _composer.value = ComposerState(
                    text = "",
                    byteCount = 0,
                    notice = if (sentTcp) syncedTcpMessage else savedLocalMessage,
                    isError = false,
                )
            }

            TextPublishOutcome.PayloadTooLarge -> {
                _composer.update { it.copy(notice = tooLargeMessage, isError = true) }
            }

            TextPublishOutcome.EmptyText -> Unit
        }
    }

    fun showTransientNotice(message: String, isError: Boolean = false) {
        _composer.update { it.copy(notice = message, isError = isError) }
    }

    private data class ComposerState(
        val text: String = "",
        val byteCount: Int = 0,
        val notice: String? = null,
        val isError: Boolean = false,
    )

    companion object {
        fun factory(
            syncManager: SmartTextSyncManager,
            transferStateFlow: StateFlow<TransferSessionState>,
            laptopStateFlow: StateFlow<LaptopServerState>,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SmartTextViewModel(syncManager, transferStateFlow, laptopStateFlow) as T
            }
        }
    }
}
