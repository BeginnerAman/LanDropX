package com.landropx.platform.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.landropx.LanDropXApp
import com.landropx.MainActivity
import com.landropx.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service keeping Phone-to-Phone transfers and Laptop Browser Mode reliable in background.
 * Uses dataSync type with zero emojis and bounded WakeLock only while actively transferring.
 */
class TransferForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val coordinator = (application as LanDropXApp).container.transferCoordinator
        if (intent?.action == ACTION_STOP_ALL) {
            coordinator.stopAllBackgroundWork()
            releaseWakeLock()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        promoteForeground("LanDropX local session active")

        if (observerJob == null) {
            observerJob = serviceScope.launch {
                combine(
                    coordinator.browserServer,
                    coordinator.isReceiving,
                    coordinator.isTransferring,
                    coordinator.activeTransfer
                ) { browser, receiving, transferring, active ->
                    ServiceStatus(
                        keepAlive = browser.isRunning || receiving || transferring,
                        transferring = transferring,
                        text = when {
                            transferring -> "${active.fileName} (${(active.progressFraction * 100).toInt()}%)"
                            browser.isRunning -> "Laptop Browser Mode: ${browser.url}"
                            receiving -> "Listening for incoming local devices"
                            else -> "Idle"
                        }
                    )
                }.collect { status ->
                    if (!status.keepAlive) {
                        releaseWakeLock()
                        stopForegroundCompat()
                        stopSelf()
                    } else {
                        if (status.transferring) acquireWakeLock() else releaseWakeLock()
                        updateNotification(status.text)
                    }
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteForeground(text: String) {
        val notification = buildNotification(text)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun updateNotification(text: String) {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        mgr?.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TransferForegroundService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lucide_wifi)
            .setContentTitle("LanDropX")
            .setContentText(contentText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_lucide_x, "Stop", stopIntent)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LanDropX Local Transfer",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active local network file transfers and Browser Mode server"
            }
            mgr.createNotificationChannel(channel)
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                runCatching {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LanDropX:Transfer").apply {
                        setReferenceCounted(false)
                        acquire(20 * 60 * 1000L)
                    }
                }
            }
        }
        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                runCatching {
                    wifiLock = wm.createWifiLock(mode, "LanDropX:WifiTransfer").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private data class ServiceStatus(
        val keepAlive: Boolean,
        val transferring: Boolean,
        val text: String
    )

    companion object {
        private const val CHANNEL_ID = "landropx_transfer"
        private const val NOTIFICATION_ID = 47801
        private const val ACTION_STOP_ALL = "com.landropx.action.STOP_ALL"

        fun ensureRunning(context: Context) {
            runCatching {
                val intent = Intent(context, TransferForegroundService::class.java)
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
