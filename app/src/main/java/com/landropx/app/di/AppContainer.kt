package com.landropx.app.di

import android.content.Context
import com.landropx.app.core.common.DefaultDispatcherProvider
import com.landropx.app.core.common.DispatcherProvider
import com.landropx.app.core.network.LocalNetworkMonitor
import com.landropx.app.core.network.LocalNetworkResolver

class AppContainer(context: Context) {
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider()
    val networkResolver: LocalNetworkResolver = LocalNetworkResolver()
    val networkMonitor: LocalNetworkMonitor = LocalNetworkMonitor(
        context = context.applicationContext,
        dispatchers = dispatchers,
        resolver = networkResolver,
    )
}
