package com.landropx.app

import android.app.Application
import com.landropx.app.di.AppContainer

class LanDropXApp : Application() {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
    }
}
