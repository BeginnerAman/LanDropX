package com.landropx.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.app.core.network.LocalNetworkMonitor
import com.landropx.app.core.network.LocalNetworkState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TransferEntryRole {
    SEND,
    RECEIVE,
    LAPTOP,
}

sealed interface HomeModalState {
    data object EnableWifi : HomeModalState
    data object ConnectNetwork : HomeModalState
    data class ReadyProceed(
        val role: TransferEntryRole,
        val ready: LocalNetworkState.Ready,
    ) : HomeModalState
}

data class HomeUiState(
    val networkState: LocalNetworkState = LocalNetworkState.Off,
    val modalState: HomeModalState? = null,
    val pendingAction: TransferEntryRole? = null,
)

class HomeViewModel(
    private val networkStateFlow: StateFlow<LocalNetworkState>,
    private val triggerReprobe: () -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(networkState = networkStateFlow.value))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            networkStateFlow.collect { latestNetwork ->
                _uiState.update { current ->
                    resolveStateAfterNetworkUpdate(current, latestNetwork)
                }
            }
        }
    }

    fun onSendTapped() = handleActionTap(TransferEntryRole.SEND)

    fun onReceiveTapped() = handleActionTap(TransferEntryRole.RECEIVE)

    fun onLaptopTapped() = handleActionTap(TransferEntryRole.LAPTOP)

    fun onStatusPillTapped() {
        when (networkStateFlow.value) {
            LocalNetworkState.Off -> _uiState.update { it.copy(modalState = HomeModalState.EnableWifi) }
            is LocalNetworkState.WifiOnNoNetwork -> _uiState.update { it.copy(modalState = HomeModalState.ConnectNetwork) }
            is LocalNetworkState.Ready -> Unit
        }
    }

    fun onDismissModal() {
        _uiState.update { it.copy(modalState = null, pendingAction = null) }
    }

    fun onResumeLifecycle() {
        triggerReprobe()
    }

    private fun handleActionTap(role: TransferEntryRole) {
        when (val network = networkStateFlow.value) {
            LocalNetworkState.Off -> {
                _uiState.update {
                    it.copy(
                        modalState = HomeModalState.EnableWifi,
                        pendingAction = role,
                    )
                }
            }

            is LocalNetworkState.WifiOnNoNetwork -> {
                _uiState.update {
                    it.copy(
                        modalState = HomeModalState.ConnectNetwork,
                        pendingAction = role,
                    )
                }
            }

            is LocalNetworkState.Ready -> {
                _uiState.update {
                    it.copy(
                        modalState = HomeModalState.ReadyProceed(role, network),
                        pendingAction = null,
                    )
                }
            }
        }
    }

    private fun resolveStateAfterNetworkUpdate(
        current: HomeUiState,
        latestNetwork: LocalNetworkState,
    ): HomeUiState {
        val pending = current.pendingAction
        val updatedModal = when (latestNetwork) {
            is LocalNetworkState.Ready -> {
                if (pending != null) {
                    HomeModalState.ReadyProceed(pending, latestNetwork)
                } else if (current.modalState is HomeModalState.EnableWifi ||
                    current.modalState is HomeModalState.ConnectNetwork
                ) {
                    null
                } else {
                    current.modalState
                }
            }

            is LocalNetworkState.WifiOnNoNetwork -> {
                if (current.modalState is HomeModalState.EnableWifi) {
                    HomeModalState.ConnectNetwork
                } else {
                    current.modalState
                }
            }

            LocalNetworkState.Off -> current.modalState
        }

        val updatedPending = if (latestNetwork is LocalNetworkState.Ready) null else pending
        return current.copy(
            networkState = latestNetwork,
            modalState = updatedModal,
            pendingAction = updatedPending,
        )
    }

    companion object {
        fun factory(monitor: LocalNetworkMonitor): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HomeViewModel(
                        networkStateFlow = monitor.state,
                        triggerReprobe = monitor::reprobe,
                    ) as T
                }
            }
    }
}
