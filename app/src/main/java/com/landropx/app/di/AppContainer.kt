package com.landropx.app.di

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.landropx.app.core.common.DefaultDispatcherProvider
import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.http.LocalHttpServer
import com.landropx.app.core.network.LocalNetworkMonitor
import com.landropx.app.core.network.LocalNetworkResolver
import com.landropx.app.core.protocol.HandshakeCoordinator
import com.landropx.app.core.smarttext.SmartTextPeerSession
import com.landropx.app.core.smarttext.SmartTextSyncManager
import com.landropx.app.core.storage.AndroidStorageSpaceProvider
import com.landropx.app.core.storage.AndroidTargetFileFactory
import com.landropx.app.core.storage.AppIconLruCache
import com.landropx.app.core.storage.FileUriResolver
import com.landropx.app.core.storage.InstalledAppsRepository
import com.landropx.app.core.storage.ResumeJournal
import com.landropx.app.core.storage.StorageSpaceChecker
import com.landropx.app.core.storage.TargetFileFactory
import com.landropx.app.core.transfer.SocketRegistry
import com.landropx.app.core.transfer.TransferEngine
import com.landropx.app.ui.ads.AdMobAdSlotController
import com.landropx.app.ui.ads.AdSlotController
import java.io.File

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val dispatchers: DispatcherProvider = DefaultDispatcherProvider()
    val networkResolver: LocalNetworkResolver = LocalNetworkResolver()
    val networkMonitor: LocalNetworkMonitor = LocalNetworkMonitor(
        context = appContext,
        dispatchers = dispatchers,
        resolver = networkResolver,
    )

    val appIconCache: AppIconLruCache = AppIconLruCache(
        context = appContext,
        dispatchers = dispatchers,
    )

    val installedAppsRepository: InstalledAppsRepository = InstalledAppsRepository(
        context = appContext,
        dispatchers = dispatchers,
        iconCache = appIconCache,
    )
    val fileUriResolver: FileUriResolver = FileUriResolver(
        context = appContext,
        dispatchers = dispatchers,
    )

    val resumeJournal: ResumeJournal = ResumeJournal(
        File(appContext.filesDir, "resume_journal/journal.bin"),
    )
    val targetFileFactory: TargetFileFactory = AndroidTargetFileFactory(
        context = appContext,
        resumeJournal = resumeJournal,
    )
    val storageSpaceChecker: StorageSpaceChecker = StorageSpaceChecker(
        AndroidStorageSpaceProvider(appContext),
    )

    val smartTextSyncManager: SmartTextSyncManager = SmartTextSyncManager()

    private val localDeviceName: String =
        Build.MODEL?.takeIf { it.isNotBlank() } ?: "LanDropX Phone"

    val smartTextPeerSession: SmartTextPeerSession = SmartTextPeerSession(
        dispatchers = dispatchers,
        localDeviceName = localDeviceName,
        syncManager = smartTextSyncManager,
    )

    val socketRegistry: SocketRegistry = SocketRegistry()
    val handshakeCoordinator: HandshakeCoordinator = HandshakeCoordinator(socketRegistry)
    val transferEngine: TransferEngine = TransferEngine(
        dispatchers = dispatchers,
        socketRegistry = socketRegistry,
        storageSpaceChecker = storageSpaceChecker,
        onRemoteTextReceived = { text, senderName ->
            smartTextSyncManager.onRemoteTextReceived(text, senderName)
        },
    ).also { engine ->
        smartTextSyncManager.attachTcpSender { text ->
            smartTextPeerSession.sendText(text) ||
                engine.sendTextOverActiveSession(text, localDeviceName)
        }
    }

    val localHttpServer: LocalHttpServer = LocalHttpServer(
        dispatchers = dispatchers,
        deviceName = Build.MODEL?.takeIf { it.isNotBlank() } ?: "LanDropX",
        webUiHtmlProvider = {
            runCatching {
                appContext.assets.open("web/index.html").use { it.readBytes() }
            }.getOrDefault("<html><body>LanDropX Web UI Missing</body></html>".toByteArray())
        },
        targetFactory = targetFileFactory,
        sourceOpener = fileUriResolver::openSourceHandle,
        smartTextManager = smartTextSyncManager,
    )

    val adSlotController: AdSlotController = AdMobAdSlotController(appContext)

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
