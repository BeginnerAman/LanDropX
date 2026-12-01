package com.landropx.app.core.network

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

object WifiSettingsLauncher {
    fun openWifiSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val panelIntent = Intent(Settings.Panel.ACTION_WIFI).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(panelIntent) }.isSuccess) {
                return true
            }
        }
        val settingsIntent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(settingsIntent) }.isSuccess) {
            return true
        }
        val fallbackIntent = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(fallbackIntent) }.isSuccess
    }
}
