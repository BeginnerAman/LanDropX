package com.landropx.data

import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.BrowserServerState
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.model.PeerDevice
import com.landropx.engine.model.SmartTextAction
import com.landropx.engine.model.SmartTextActionType
import com.landropx.engine.model.SmartTextNote
import com.landropx.engine.model.TransferFileType
import com.landropx.engine.model.TransferSummary
import com.landropx.platform.LinkStatusProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Phase 1 UI shell state repository.
 * Replaced by live engine, HTTP server, trusted device, and smart-text streams in Phases 2-3.
 */
class ShellStateRepository(
    private val linkStatusProvider: LinkStatusProvider
) {
    private val _linkStatus = MutableStateFlow(linkStatusProvider.currentLinkStatus())
    val linkStatus: StateFlow<LocalLinkStatus> = _linkStatus.asStateFlow()

    private val _trustedDevices = MutableStateFlow(
        listOf(
            PeerDevice(
                deviceId = "shell-peer-1",
                name = "Pixel Work",
                isTrusted = true,
                isOnline = true
            ),
            PeerDevice(
                deviceId = "shell-peer-2",
                name = "Galaxy Tab",
                isTrusted = true,
                isOnline = false
            )
        )
    )
    val trustedDevices: StateFlow<List<PeerDevice>> = _trustedDevices.asStateFlow()

    private val _browserServer = MutableStateFlow(
        BrowserServerState(
            isRunning = false,
            url = buildBrowserUrl(_linkStatus.value.localIp),
            pin = "4829",
            connectedClients = 0
        )
    )
    val browserServer: StateFlow<BrowserServerState> = _browserServer.asStateFlow()

    private val _activeTransfer = MutableStateFlow(
        ActiveTransferState(
            peerName = "Pixel Work",
            modeLabel = "Local Wi-Fi",
            fileName = "LanDropX_v1.0_release.apk",
            fileType = TransferFileType.APK,
            currentFileIndex = 1,
            totalFiles = 3,
            bytesTransferred = 18_400_000L,
            totalBytes = 42_000_000L,
            speedBytesPerSec = 36_800_000L,
            remainingSeconds = 1L
        )
    )
    val activeTransfer: StateFlow<ActiveTransferState> = _activeTransfer.asStateFlow()

    private val _lastSummary = MutableStateFlow(
        TransferSummary(
            peerName = "Pixel Work",
            totalFiles = 3,
            totalBytes = 42_000_000L,
            elapsedSeconds = 2L,
            averageSpeedBytesPerSec = 21_000_000L,
            wasPartial = false,
            containsSingleApk = false
        )
    )
    val lastSummary: StateFlow<TransferSummary> = _lastSummary.asStateFlow()

    private val _smartTextNotes = MutableStateFlow(
        listOf(
            SmartTextNote(
                id = "note-1",
                senderName = "Laptop Browser",
                body = "Your verification code is 492817 for staging login.",
                timestampLabel = "Just now",
                actions = listOf(
                    SmartTextAction(SmartTextActionType.OTP, "Copy OTP", "492817")
                )
            ),
            SmartTextNote(
                id = "note-2",
                senderName = "Pixel Work",
                body = "Call +1 415 555 0198 or check https://developer.android.com",
                timestampLabel = "2m ago",
                actions = listOf(
                    SmartTextAction(SmartTextActionType.PHONE, "Call", "+14155550198"),
                    SmartTextAction(SmartTextActionType.URL, "Open Link", "https://developer.android.com")
                )
            ),
            SmartTextNote(
                id = "note-3",
                senderName = "Laptop Browser",
                body = "Remember to pick up the USB-C adapter on the way home.",
                timestampLabel = "5m ago",
                actions = emptyList()
            )
        )
    )
    val smartTextNotes: StateFlow<List<SmartTextNote>> = _smartTextNotes.asStateFlow()

    fun refreshLinkStatus() {
        val updated = linkStatusProvider.currentLinkStatus()
        _linkStatus.value = updated
        _browserServer.update { current ->
            current.copy(url = buildBrowserUrl(updated.localIp))
        }
    }

    fun toggleBrowserServer(enable: Boolean) {
        val currentIp = linkStatusProvider.currentLinkStatus().localIp
        _browserServer.update { state ->
            state.copy(
                isRunning = enable,
                url = buildBrowserUrl(currentIp)
            )
        }
    }

    fun addShellSmartText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val note = SmartTextNote(
            id = "note-${System.currentTimeMillis()}",
            senderName = "This Device",
            body = trimmed,
            timestampLabel = "Just now",
            actions = emptyList()
        )
        _smartTextNotes.update { existing -> listOf(note) + existing }
    }

    fun startShellTransferPreview(peerName: String, modeLabel: String) {
        _activeTransfer.value = ActiveTransferState(
            peerName = peerName,
            modeLabel = modeLabel,
            fileName = "Build_Artifact_Preview.apk",
            fileType = TransferFileType.APK,
            currentFileIndex = 1,
            totalFiles = 1,
            bytesTransferred = 14_200_000L,
            totalBytes = 24_800_000L,
            speedBytesPerSec = 31_400_000L,
            remainingSeconds = 1L
        )
    }

    fun finishShellTransferPreview(wasCancelled: Boolean) {
        val active = _activeTransfer.value
        _lastSummary.value = TransferSummary(
            peerName = active.peerName,
            totalFiles = active.totalFiles,
            totalBytes = if (wasCancelled) active.bytesTransferred else active.totalBytes,
            elapsedSeconds = 2L,
            averageSpeedBytesPerSec = active.speedBytesPerSec,
            wasPartial = wasCancelled,
            containsSingleApk = active.totalFiles == 1 && active.fileType == TransferFileType.APK
        )
    }

    private fun buildBrowserUrl(ip: String?): String {
        val host = ip ?: "192.168.1.x"
        return "http://$host:8080"
    }
}
