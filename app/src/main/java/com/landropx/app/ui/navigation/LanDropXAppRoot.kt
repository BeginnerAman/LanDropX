package com.landropx.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.landropx.app.core.network.LocalNetworkState
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.TransferSessionState
import com.landropx.app.di.AppContainer
import com.landropx.app.ui.screens.complete.TransferOutcomeScreen
import com.landropx.app.ui.screens.connect.ConnectScreen
import com.landropx.app.ui.screens.connect.ConnectViewModel
import com.landropx.app.ui.screens.home.HomeModalState
import com.landropx.app.ui.screens.home.HomeScreen
import com.landropx.app.ui.screens.home.HomeViewModel
import com.landropx.app.ui.screens.home.TransferEntryRole
import com.landropx.app.ui.screens.picker.PayloadPickerScreen
import com.landropx.app.ui.screens.picker.PayloadPickerViewModel
import com.landropx.app.ui.screens.transfer.ActiveTransferScreen
import kotlinx.coroutines.launch

enum class AppScreenRoute {
    HOME,
    PICKER,
    CONNECT,
    ACTIVE_TRANSFER,
    OUTCOME,
}

@Composable
fun LanDropXAppRoot(container: AppContainer) {
    var currentRoute by remember { mutableStateOf(AppScreenRoute.HOME) }
    val uiScope = rememberCoroutineScope()

    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(container.networkMonitor),
    )
    val pickerViewModel: PayloadPickerViewModel = viewModel(
        factory = PayloadPickerViewModel.factory(
            appsRepository = container.installedAppsRepository,
            fileUriResolver = container.fileUriResolver,
        ),
    )
    val connectViewModel: ConnectViewModel = viewModel(
        factory = ConnectViewModel.factory(
            dispatchers = container.dispatchers,
            networkStateFlow = container.networkMonitor.state,
            socketRegistry = container.socketRegistry,
            handshakeCoordinator = container.handshakeCoordinator,
            transferEngine = container.transferEngine,
            deviceTotalRamBytes = container.deviceTotalRamBytes,
            isLowRamDevice = container.isLowRamDevice,
            onStartTransfer = { session, role, payloads ->
                currentRoute = AppScreenRoute.ACTIVE_TRANSFER
                if (role == TransferRole.SENDER) {
                    container.transferEngine.startSendSession(
                        session = session,
                        items = payloads,
                        sourceOpener = container.fileUriResolver::openSourceHandle,
                    )
                } else {
                    container.transferEngine.startReceiveSession(
                        session = session,
                        targetFactory = container.targetFileFactory,
                    )
                }
            },
        ),
    )

    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val pickerState by pickerViewModel.uiState.collectAsStateWithLifecycle()
    val connectState by connectViewModel.uiState.collectAsStateWithLifecycle()
    val transferState by container.transferEngine.state.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        homeViewModel.onResumeLifecycle()
    }

    LaunchedEffect(transferState) {
        when (transferState) {
            is TransferSessionState.Completed,
            is TransferSessionState.InsufficientStorage,
            is TransferSessionState.Cancelled,
            is TransferSessionState.Failed,
            -> {
                if (currentRoute == AppScreenRoute.ACTIVE_TRANSFER) {
                    currentRoute = AppScreenRoute.OUTCOME
                }
            }

            is TransferSessionState.Transferring -> {
                if (currentRoute == AppScreenRoute.CONNECT) {
                    currentRoute = AppScreenRoute.ACTIVE_TRANSFER
                }
            }

            TransferSessionState.Idle -> Unit
        }
    }

    BackHandler(enabled = currentRoute != AppScreenRoute.HOME) {
        when (currentRoute) {
            AppScreenRoute.HOME -> Unit
            AppScreenRoute.PICKER -> currentRoute = AppScreenRoute.HOME
            AppScreenRoute.CONNECT -> {
                connectViewModel.cancelConnecting()
                currentRoute = if (connectState.transferRole == TransferRole.SENDER) {
                    AppScreenRoute.PICKER
                } else {
                    AppScreenRoute.HOME
                }
            }

            AppScreenRoute.ACTIVE_TRANSFER -> container.transferEngine.cancelTransfer()
            AppScreenRoute.OUTCOME -> {
                container.transferEngine.resetToIdle()
                pickerViewModel.clearAll()
                currentRoute = AppScreenRoute.HOME
            }
        }
    }

    when (currentRoute) {
        AppScreenRoute.HOME -> {
            val modal = homeState.modalState
            if (modal is HomeModalState.ReadyProceed) {
                LaunchedEffect(modal) {
                    homeViewModel.onDismissModal()
                    if (modal.role == TransferEntryRole.SEND) {
                        currentRoute = AppScreenRoute.PICKER
                    } else {
                        connectViewModel.startSession(TransferRole.RECEIVER)
                        currentRoute = AppScreenRoute.CONNECT
                    }
                }
            }

            HomeScreen(
                state = homeState,
                onSendClick = {
                    if (homeState.networkState is LocalNetworkState.Ready) {
                        currentRoute = AppScreenRoute.PICKER
                    } else {
                        homeViewModel.onSendTapped()
                    }
                },
                onReceiveClick = {
                    if (homeState.networkState is LocalNetworkState.Ready) {
                        connectViewModel.startSession(TransferRole.RECEIVER)
                        currentRoute = AppScreenRoute.CONNECT
                    } else {
                        homeViewModel.onReceiveTapped()
                    }
                },
                onStatusPillClick = homeViewModel::onStatusPillTapped,
                onDismissModal = homeViewModel::onDismissModal,
            )
        }

        AppScreenRoute.PICKER -> PayloadPickerScreen(
            state = pickerState,
            appsRepository = container.installedAppsRepository,
            onBack = { currentRoute = AppScreenRoute.HOME },
            onSelectTab = pickerViewModel::selectTab,
            onSearchChange = pickerViewModel::updateSearchQuery,
            onToggleApp = pickerViewModel::toggleAppSelection,
            onUrisPicked = pickerViewModel::addPickedUris,
            onRemoveFile = pickerViewModel::removePickedFile,
            onContinueToQr = { payloads ->
                connectViewModel.startSession(TransferRole.SENDER, payloads)
                currentRoute = AppScreenRoute.CONNECT
            },
        )

        AppScreenRoute.CONNECT -> ConnectScreen(
            state = connectState,
            onBack = {
                connectViewModel.cancelConnecting()
                currentRoute = if (connectState.transferRole == TransferRole.SENDER) {
                    AppScreenRoute.PICKER
                } else {
                    AppScreenRoute.HOME
                }
            },
            onToggleRoleSwap = connectViewModel::toggleCameraRoleSwap,
            onQrScanned = connectViewModel::onQrScanned,
            onCameraUnavailable = connectViewModel::onCameraUnavailable,
            onOpenManualModal = connectViewModel::openManualModal,
            onCloseManualModal = connectViewModel::closeManualModal,
            onSubmitManual = connectViewModel::submitManualConnect,
            onRetry = connectViewModel::clearErrorAndRetry,
        )

        AppScreenRoute.ACTIVE_TRANSFER -> {
            val active = transferState as? TransferSessionState.Transferring
            if (active != null) {
                ActiveTransferScreen(
                    state = active,
                    onPauseResumeClick = { container.transferEngine.togglePauseResume() },
                    onAddFilesPicked = { uris ->
                        uiScope.launch {
                            val resolved = container.fileUriResolver.resolveOutgoingUris(uris)
                            if (resolved.isNotEmpty()) {
                                container.transferEngine.addFilesToActiveQueue(resolved)
                            }
                        }
                    },
                    onSkipFileClick = { fileId -> container.transferEngine.skipQueuedFile(fileId) },
                    onCancelClick = { container.transferEngine.cancelTransfer() },
                )
            } else {
                TransferOutcomeScreen(
                    state = transferState,
                    onDoneClick = {
                        container.transferEngine.resetToIdle()
                        pickerViewModel.clearAll()
                        currentRoute = AppScreenRoute.HOME
                    },
                )
            }
        }

        AppScreenRoute.OUTCOME -> TransferOutcomeScreen(
            state = transferState,
            onDoneClick = {
                container.transferEngine.resetToIdle()
                pickerViewModel.clearAll()
                currentRoute = AppScreenRoute.HOME
            },
        )
    }
}
