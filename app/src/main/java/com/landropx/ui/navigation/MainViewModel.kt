package com.landropx.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.data.ShellStateRepository
import com.landropx.di.AppContainer
import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.BrowserServerState
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.model.PeerDevice
import com.landropx.engine.model.SmartTextNote
import com.landropx.engine.model.TransferSummary
import com.landropx.platform.AdSlotProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AppDestination {
    HOME,
    ACTIVE_TRANSFER,
    TRANSFER_COMPLETE,
    SMART_TEXT
}

class MainViewModel(
    private val repository: ShellStateRepository,
    val adSlotProvider: AdSlotProvider
) : ViewModel() {

    val linkStatus: StateFlow<LocalLinkStatus> = repository.linkStatus
    val trustedDevices: StateFlow<List<PeerDevice>> = repository.trustedDevices
    val browserServer: StateFlow<BrowserServerState> = repository.browserServer
    val activeTransfer: StateFlow<ActiveTransferState> = repository.activeTransfer
    val lastSummary: StateFlow<TransferSummary> = repository.lastSummary
    val smartTextNotes: StateFlow<List<SmartTextNote>> = repository.smartTextNotes

    private val _destination = MutableStateFlow(AppDestination.HOME)
    val destination: StateFlow<AppDestination> = _destination.asStateFlow()

    private val _isBrowserSheetOpen = MutableStateFlow(false)
    val isBrowserSheetOpen: StateFlow<Boolean> = _isBrowserSheetOpen.asStateFlow()

    private var previewJob: Job? = null

    fun refreshNetwork() {
        repository.refreshLinkStatus()
    }

    fun openBrowserSheet() {
        repository.refreshLinkStatus()
        _isBrowserSheetOpen.value = true
    }

    fun closeBrowserSheet() {
        _isBrowserSheetOpen.value = false
    }

    fun toggleBrowserServer(enable: Boolean) {
        repository.toggleBrowserServer(enable)
    }

    fun startSendShell() {
        launchShellTransfer(peerName = "Select Peer (Phase 2)", modeLabel = "Local Wi-Fi")
    }

    fun startReceiveShell() {
        launchShellTransfer(peerName = "Incoming Peer", modeLabel = "Listening")
    }

    fun connectTrustedDevice(device: PeerDevice) {
        launchShellTransfer(peerName = device.name, modeLabel = "Trusted Reconnect")
    }

    fun cancelActiveTransfer() {
        previewJob?.cancel()
        previewJob = null
        repository.finishShellTransferPreview(wasCancelled = true)
        _destination.value = AppDestination.TRANSFER_COMPLETE
    }

    fun openSmartText() {
        _destination.value = AppDestination.SMART_TEXT
    }

    fun sendSmartText(text: String) {
        repository.addShellSmartText(text)
    }

    fun navigateHome() {
        _destination.value = AppDestination.HOME
    }

    fun handleBack(): Boolean {
        if (_isBrowserSheetOpen.value) {
            _isBrowserSheetOpen.value = false
            return true
        }
        return when (_destination.value) {
            AppDestination.HOME -> false
            AppDestination.ACTIVE_TRANSFER -> {
                cancelActiveTransfer()
                true
            }
            AppDestination.TRANSFER_COMPLETE,
            AppDestination.SMART_TEXT -> {
                _destination.value = AppDestination.HOME
                true
            }
        }
    }

    private fun launchShellTransfer(peerName: String, modeLabel: String) {
        previewJob?.cancel()
        repository.startShellTransferPreview(peerName = peerName, modeLabel = modeLabel)
        _destination.value = AppDestination.ACTIVE_TRANSFER
        previewJob = viewModelScope.launch {
            delay(1800L)
            repository.finishShellTransferPreview(wasCancelled = false)
            _destination.value = AppDestination.TRANSFER_COMPLETE
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MainViewModel(
                        repository = container.shellRepository,
                        adSlotProvider = container.adSlotProvider
                    ) as T
                }
            }
        }
    }
}
