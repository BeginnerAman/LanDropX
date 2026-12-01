package com.landropx.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.landropx.app.LanDropXApp
import com.landropx.app.MainActivity
import com.landropx.app.R
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.core.transfer.TransferSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TransferForegroundService : Service() {

    private lateinit var serviceScope: CoroutineScope
    private lateinit var wakeLockGuard: WakeLockGuard
    private val throttlePolicy = NotificationThrottlePolicy()
    private var observationJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as LanDropXApp).appContainer
        serviceScope = CoroutineScope(SupervisorJob() + container.dispatchers.main)
        wakeLockGuard = WakeLockGuard(AndroidWakeLockHandle(this))
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as LanDropXApp).appContainer

        if (intent?.action == ACTION_CANCEL_TRANSFER) {
            container.transferEngine.cancelTransfer("Cancelled from notification")
            stopAndCleanup()
            return START_NOT_STICKY
        }

        val initialState = container.transferEngine.state.value
        val initialNotification = buildNotification(initialState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        if (observationJob == null) {
            observationJob = serviceScope.launch {
                container.transferEngine.state.collect { state ->
                    handleTransferState(state)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        observationJob?.cancel()
        wakeLockGuard.releaseSafely()
        if (::serviceScope.isInitialized) {
            serviceScope.cancel()
        }
        super.onDestroy()
    }

    private fun handleTransferState(state: TransferSessionState) {
        when (state) {
            is TransferSessionState.Transferring -> {
                if (state.isPaused) {
                    wakeLockGuard.releaseSafely()
                } else {
                    wakeLockGuard.ensureActive()
                }
                val stateKey = "${state.role.name}:${state.isPaused}:${state.currentIndex}"
                if (throttlePolicy.shouldEmit(System.currentTimeMillis(), stateKey, force = state.isPaused)) {
                    val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                    if (canPost) {
                        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        manager?.notify(NOTIFICATION_ID, buildNotification(state))
                    }
                }
            }

            is TransferSessionState.Completed,
            is TransferSessionState.Cancelled,
            is TransferSessionState.Failed,
            is TransferSessionState.InsufficientStorage,
            -> {
                stopAndCleanup()
            }

            TransferSessionState.Idle -> Unit
        }
    }

    private fun stopAndCleanup() {
        wakeLockGuard.releaseSafely()
        throttlePolicy.reset()
        observationJob?.cancel()
        observationJob = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(state: TransferSessionState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TransferForegroundService::class.java).apply {
                action = ACTION_CANCEL_TRANSFER
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lucide_send)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(
                R.drawable.ic_lucide_x,
                getString(R.string.action_cancel),
                cancelIntent,
            )

        if (state is TransferSessionState.Transferring) {
            val actionLabel = if (state.role == TransferRole.SENDER) {
                getString(R.string.notif_sending_title, state.currentIndex, state.totalFiles)
            } else {
                getString(R.string.notif_receiving_title, state.currentIndex, state.totalFiles)
            }
            val progressMax = 100
            val progressVal = if (state.totalBatchBytes > 0L) {
                ((state.totalBytesTransferred * 100L) / state.totalBatchBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }
            val detail = if (state.isPaused) {
                "${state.currentFileName} · ${getString(R.string.transfer_paused_badge)}"
            } else {
                "${state.currentFileName} · ${TransferFormatters.formatSpeed(state.speedBytesPerSec)}"
            }
            builder
                .setSmallIcon(
                    if (state.role == TransferRole.SENDER) R.drawable.ic_lucide_send else R.drawable.ic_lucide_download,
                )
                .setContentTitle(actionLabel)
                .setContentText(detail)
                .setProgress(progressMax, progressVal, false)
        } else {
            builder
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notif_preparing))
                .setProgress(0, 0, true)
        }

        return builder.build()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "landropx_transfer_channel"
        private const val NOTIFICATION_ID = 2042
        const val ACTION_START_TRANSFER = "com.landropx.app.action.START_TRANSFER"
        const val ACTION_CANCEL_TRANSFER = "com.landropx.app.action.CANCEL_TRANSFER"

        fun startTransferService(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, TransferForegroundService::class.java).apply {
                action = ACTION_START_TRANSFER
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }
        }
    }
}
