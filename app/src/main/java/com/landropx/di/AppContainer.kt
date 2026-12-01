package com.landropx.di

import android.content.Context
import com.landropx.data.ShellStateRepository
import com.landropx.platform.AdSlotProvider
import com.landropx.platform.LinkStatusProvider
import com.landropx.platform.NoOpAdSlotProvider
import com.landropx.platform.ShellLinkStatusProvider

/**
 * Lightweight manual dependency container (avoids Hilt/Dagger APK overhead).
 */
class AppContainer(appContext: Context) {
    val linkStatusProvider: LinkStatusProvider = ShellLinkStatusProvider(appContext)
    val shellRepository: ShellStateRepository = ShellStateRepository(linkStatusProvider)
    val adSlotProvider: AdSlotProvider = NoOpAdSlotProvider()
}
