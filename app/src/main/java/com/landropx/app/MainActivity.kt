package com.landropx.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.landropx.app.ui.screens.home.HomeScreen
import com.landropx.app.ui.screens.home.HomeViewModel
import com.landropx.app.ui.theme.LanDropXTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        val container = (application as LanDropXApp).appContainer

        setContent {
            LanDropXTheme {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = HomeViewModel.factory(container.networkMonitor),
                )
                val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()

                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    homeViewModel.onResumeLifecycle()
                }

                HomeScreen(
                    state = uiState,
                    onSendClick = homeViewModel::onSendTapped,
                    onReceiveClick = homeViewModel::onReceiveTapped,
                    onStatusPillClick = homeViewModel::onStatusPillTapped,
                    onDismissModal = homeViewModel::onDismissModal,
                )
            }
        }
    }
}
