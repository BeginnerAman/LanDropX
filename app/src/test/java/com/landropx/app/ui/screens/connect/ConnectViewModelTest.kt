package com.landropx.app.ui.screens.connect

import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.network.LocalNetworkState
import com.landropx.app.core.protocol.HandshakeCoordinator
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.StorageSpaceChecker
import com.landropx.app.core.storage.StorageSpaceProvider
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.SocketRegistry
import com.landropx.app.core.transfer.TransferEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val dispatchers = object : DispatcherProvider {
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
        override val main: CoroutineDispatcher = testDispatcher
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `broken-camera role swap toggles QR and Scan without flipping Sender or Receiver role`() = runTest {
        val networkFlow = MutableStateFlow<LocalNetworkState>(LocalNetworkState.Off)
        val registry = SocketRegistry()
        val storageChecker = StorageSpaceChecker(object : StorageSpaceProvider {
            override fun queryAvailableBytes(): Long = 10L * 1024L * 1024L * 1024L
        })
        val viewModel = ConnectViewModel(
            dispatchers = dispatchers,
            networkStateFlow = networkFlow,
            socketRegistry = registry,
            handshakeCoordinator = HandshakeCoordinator(registry),
            transferEngine = TransferEngine(dispatchers, registry, storageChecker),
            deviceTotalRamBytes = 4L * 1024 * 1024 * 1024,
            isLowRamDevice = false,
            onStartTransfer = { _, _, _ -> },
        )

        // Receiver defaults to SCAN_QR; swapping moves to SHOW_QR while preserving RECEIVER role.
        viewModel.startSession(TransferRole.RECEIVER)
        assertEquals(TransferRole.RECEIVER, viewModel.uiState.value.transferRole)
        assertEquals(ConnectViewMode.SCAN_QR, viewModel.uiState.value.viewMode)

        viewModel.toggleCameraRoleSwap()
        assertEquals(TransferRole.RECEIVER, viewModel.uiState.value.transferRole)
        assertEquals(ConnectViewMode.SHOW_QR, viewModel.uiState.value.viewMode)

        // Sender defaults to SHOW_QR; swapping moves to SCAN_QR while preserving SENDER role.
        val payloads = listOf(
            OutgoingPayloadItem("1", "demo.apk", 1024L, "application/vnd.android.package-archive", PayloadCategory.APK, "file:///demo.apk"),
        )
        viewModel.startSession(TransferRole.SENDER, payloads)
        assertEquals(TransferRole.SENDER, viewModel.uiState.value.transferRole)
        assertEquals(ConnectViewMode.SHOW_QR, viewModel.uiState.value.viewMode)

        viewModel.toggleCameraRoleSwap()
        assertEquals(TransferRole.SENDER, viewModel.uiState.value.transferRole)
        assertEquals(ConnectViewMode.SCAN_QR, viewModel.uiState.value.viewMode)
    }
}
