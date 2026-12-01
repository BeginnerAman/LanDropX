package com.landropx

import android.app.Application
import com.landropx.di.AppContainer

class LanDropXApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }
}
