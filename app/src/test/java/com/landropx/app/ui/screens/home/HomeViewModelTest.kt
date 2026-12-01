package com.landropx.app.ui.screens.home

import com.landropx.app.core.network.LocalNetworkState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `tapping Send when Off prompts EnableWifi and auto-proceeds when Ready arrives`() = runTest {
        val networkFlow = MutableStateFlow<LocalNetworkState>(LocalNetworkState.Off)
        val viewModel = HomeViewModel(networkFlow, triggerReprobe = {})

        viewModel.onSendTapped()
        assertEquals(HomeModalState.EnableWifi, viewModel.uiState.value.modalState)
        assertEquals(TransferEntryRole.SEND, viewModel.uiState.value.pendingAction)

        networkFlow.value = LocalNetworkState.WifiOnNoNetwork()
        assertEquals(HomeModalState.ConnectNetwork, viewModel.uiState.value.modalState)

        val ready = LocalNetworkState.Ready(ipv4 = "192.168.1.18", interfaceName = "wlan0")
        networkFlow.value = ready
        assertEquals(
            HomeModalState.ReadyProceed(TransferEntryRole.SEND, ready),
            viewModel.uiState.value.modalState,
        )
        assertNull(viewModel.uiState.value.pendingAction)
    }

    @Test
    fun `tapping Receive when Ready opens ReadyPreview immediately`() = runTest {
        val ready = LocalNetworkState.Ready(ipv4 = "10.0.0.5", interfaceName = "wlan1")
        val networkFlow = MutableStateFlow<LocalNetworkState>(ready)
        val viewModel = HomeViewModel(networkFlow, triggerReprobe = {})

        viewModel.onReceiveTapped()
        assertEquals(
            HomeModalState.ReadyProceed(TransferEntryRole.RECEIVE, ready),
            viewModel.uiState.value.modalState,
        )

        viewModel.onDismissModal()
        assertNull(viewModel.uiState.value.modalState)
    }

    @Test
    fun `onResumeLifecycle triggers reprobe callback`() = runTest {
        var reprobeCount = 0
        val networkFlow = MutableStateFlow<LocalNetworkState>(LocalNetworkState.Off)
        val viewModel = HomeViewModel(networkFlow, triggerReprobe = { reprobeCount++ })

        viewModel.onResumeLifecycle()
        assertEquals(1, reprobeCount)
        assertTrue(viewModel.uiState.value.networkState is LocalNetworkState.Off)
    }

    @Test
    fun `tapping Laptop when Off prompts EnableWifi and auto-proceeds to LAPTOP when Ready arrives`() = runTest {
        val networkFlow = MutableStateFlow<LocalNetworkState>(LocalNetworkState.Off)
        val viewModel = HomeViewModel(networkFlow, triggerReprobe = {})

        viewModel.onLaptopTapped()
        assertEquals(HomeModalState.EnableWifi, viewModel.uiState.value.modalState)
        assertEquals(TransferEntryRole.LAPTOP, viewModel.uiState.value.pendingAction)

        val ready = LocalNetworkState.Ready(ipv4 = "192.168.43.1", interfaceName = "wlan0")
        networkFlow.value = ready
        assertEquals(
            HomeModalState.ReadyProceed(TransferEntryRole.LAPTOP, ready),
            viewModel.uiState.value.modalState,
        )
        assertNull(viewModel.uiState.value.pendingAction)
    }
}
