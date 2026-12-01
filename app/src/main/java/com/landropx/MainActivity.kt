package com.landropx

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.landropx.ui.navigation.LanDropXRoot
import com.landropx.ui.navigation.MainViewModel
import com.landropx.ui.theme.LanDropXTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        val appContainer = (application as LanDropXApp).container
        setContent {
            LanDropXTheme {
                val mainViewModel: MainViewModel = viewModel(
                    factory = MainViewModel.factory(appContainer)
                )
                LanDropXRoot(viewModel = mainViewModel)
            }
        }
    }
}
