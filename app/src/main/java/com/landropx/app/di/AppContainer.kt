package com.landropx.app.di

import android.app.ActivityManager
import android.content.Context
import com.landropx.app.core.common.DefaultDispatcherProvider
import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.network.LocalNetworkMonitor
import com.landropx.app.core.network.LocalNetworkResolver
import com.landropx.app.core.protocol.HandshakeCoordinator
import com.landropx.app.core.storage.AndroidTargetFileFactory
import com.landropx.app.core.storage.FileUriResolver
import com.landropx.app.core.storage.InstalledAppsRepository
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.transfer.SocketRegistry
import com.landropx.app.core.transfer.TransferEngine

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val dispatchers: DispatcherProvider = DefaultDispatcherProvider()
    val networkResolver: LocalNetworkResolver = LocalNetworkResolver()
    val networkMonitor: LocalNetworkMonitor = LocalNetworkMonitor(
        context = appContext,
        dispatchers = dispatchers,
        resolver = networkResolver,
    )

    val installedAppsRepository: InstalledAppsRepository = InstalledAppsRepository(
        context = appContext,
        dispatchers = dispatchers,
    )
    val fileUriResolver: FileUriResolver = FileUriResolver(
        context = appContext,
        dispatchers = dispatchers,
    )
    val targetFileFactory: TargetFileFactory = AndroidTargetFileFactory(appContext)

    val socketRegistry: SocketRegistry = SocketRegistry()
    val handshakeCoordinator: HandshakeCoordinator = HandshakeCoordinator(socketRegistry)
    val transferEngine: TransferEngine = TransferEngine(
        dispatchers = dispatchers,
        socketRegistry = socketRegistry,
    )

    private val memoryInfo = ActivityManager.MemoryInfo().also { info ->
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.getMemoryInfo(info)
    }

    val deviceTotalRamBytes: Long = memoryInfo.totalMem
    val isLowRamDevice: Boolean = runCatching {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isLowRamDevice ?: false
    }.getOrDefault(false)
}
