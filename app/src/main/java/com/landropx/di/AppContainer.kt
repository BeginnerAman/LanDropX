package com.landropx.di

import android.content.Context
import com.landropx.data.TransferCoordinator
import com.landropx.data.TrustedDeviceRepository
import com.landropx.platform.AdSlotProvider
import com.landropx.platform.GuardedAdSlotProvider
import com.landropx.platform.discovery.LocalDiscoveryManager
import com.landropx.platform.discovery.WifiDirectManager
import com.landropx.platform.network.LocalNetworkManager
import com.landropx.platform.server.LaptopHttpServer
import com.landropx.platform.storage.StorageManager
import com.landropx.platform.transfer.TcpTransferEngine

/**
 * Lightweight manual dependency container (avoids Hilt/Dagger APK overhead).
 */
class AppContainer(appContext: Context) {
    val networkManager = LocalNetworkManager(appContext)
    val storageManager = StorageManager(appContext)
    val trustedRepository = TrustedDeviceRepository(appContext)
    val discoveryManager = LocalDiscoveryManager(appContext, networkManager)
    val wifiDirectManager = WifiDirectManager(appContext)
    val tcpEngine = TcpTransferEngine(networkManager, storageManager, trustedRepository)
    val httpServer = LaptopHttpServer(appContext, networkManager, storageManager)
    val adSlotProvider: AdSlotProvider = GuardedAdSlotProvider(networkManager)

    val transferCoordinator = TransferCoordinator(
        appContext = appContext,
        networkManager = networkManager,
        discoveryManager = discoveryManager,
        wifiDirectManager = wifiDirectManager,
        storageManager = storageManager,
        trustedRepo = trustedRepository,
        tcpEngine = tcpEngine,
        httpServer = httpServer,
        adSlotProvider = adSlotProvider
    )
}
