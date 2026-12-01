package com.landropx.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.landropx.ui.components.LiquidGlassBackground
import com.landropx.ui.screens.ActiveTransferScreen
import com.landropx.ui.screens.HomeHubScreen
import com.landropx.ui.screens.LaptopBrowserSheet
import com.landropx.ui.screens.SmartTextScreen
import com.landropx.ui.screens.TransferCompleteScreen

@Composable
fun LanDropXRoot(viewModel: MainViewModel) {
    val destination by viewModel.destination.collectAsState()
    val linkStatus by viewModel.linkStatus.collectAsState()
    val trustedDevices by viewModel.trustedDevices.collectAsState()
    val browserServer by viewModel.browserServer.collectAsState()
    val isBrowserSheetOpen by viewModel.isBrowserSheetOpen.collectAsState()
    val activeTransfer by viewModel.activeTransfer.collectAsState()
    val lastSummary by viewModel.lastSummary.collectAsState()
    val smartTextNotes by viewModel.smartTextNotes.collectAsState()

    BackHandler(enabled = isBrowserSheetOpen || destination != AppDestination.HOME) {
        viewModel.handleBack()
    }

    LiquidGlassBackground {
        val safeModifier = Modifier.safeDrawingPadding()

        when (destination) {
            AppDestination.HOME -> HomeHubScreen(
                linkStatus = linkStatus,
                trustedDevices = trustedDevices,
                latestNote = smartTextNotes.firstOrNull(),
                isBrowserServerRunning = browserServer.isRunning,
                onRefreshNetwork = viewModel::refreshNetwork,
                onToggleBrowserSheet = viewModel::openBrowserSheet,
                onSendClick = viewModel::startSendShell,
                onReceiveClick = viewModel::startReceiveShell,
                onTrustedDeviceClick = viewModel::connectTrustedDevice,
                onOpenSmartText = viewModel::openSmartText,
                modifier = safeModifier
            )

            AppDestination.ACTIVE_TRANSFER -> ActiveTransferScreen(
                state = activeTransfer,
                onCancel = viewModel::cancelActiveTransfer,
                modifier = safeModifier
            )

            AppDestination.TRANSFER_COMPLETE -> TransferCompleteScreen(
                summary = lastSummary,
                adSlotProvider = viewModel.adSlotProvider,
                onSendMore = viewModel::startSendShell,
                onDone = viewModel::navigateHome,
                modifier = safeModifier
            )

            AppDestination.SMART_TEXT -> SmartTextScreen(
                notes = smartTextNotes,
                onSendNote = viewModel::sendSmartText,
                onBack = viewModel::navigateHome,
                modifier = safeModifier
            )
        }

        if (isBrowserSheetOpen) {
            LaptopBrowserSheet(
                serverState = browserServer,
                onToggleServer = viewModel::toggleBrowserServer,
                onDismiss = viewModel::closeBrowserSheet
            )
        }
    }
}
