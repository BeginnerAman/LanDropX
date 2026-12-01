package com.landropx.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.model.PeerDevice
import com.landropx.engine.model.SmartTextNote
import com.landropx.ui.components.GlassCard
import com.landropx.ui.components.LucideIcon
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.components.StatusPill
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography

@Composable
fun HomeHubScreen(
    linkStatus: LocalLinkStatus,
    trustedDevices: List<PeerDevice>,
    resumablePeerIds: Set<String> = emptySet(),
    latestNote: SmartTextNote?,
    isBrowserServerRunning: Boolean,
    onRefreshNetwork: () -> Unit,
    onToggleBrowserSheet: () -> Unit,
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit,
    onTrustedDeviceClick: (PeerDevice) -> Unit,
    onTrustedDeviceLongClick: (PeerDevice) -> Unit,
    onOpenSmartText: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        HomeTopBar(
            linkStatus = linkStatus,
            isBrowserServerRunning = isBrowserServerRunning,
            onRefreshNetwork = onRefreshNetwork,
            onToggleBrowserSheet = onToggleBrowserSheet
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PrimaryActionCard(
                title = "Send",
                subtitle = "Files, APK, Media",
                iconRes = LucideIconRes.Send,
                accentColor = LanColors.AccentPrimary,
                accentGlow = LanColors.AccentPrimaryGlow,
                onClick = onSendClick,
                modifier = Modifier.weight(1f)
            )
            PrimaryActionCard(
                title = "Receive",
                subtitle = "Listen on local LAN",
                iconRes = LucideIconRes.Download,
                accentColor = LanColors.AccentSuccess,
                accentGlow = LanColors.AccentSuccessGlow,
                onClick = onReceiveClick,
                modifier = Modifier.weight(1f)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Trusted Devices",
                    style = LanTypography.titleMedium,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Tap to send · Hold for options",
                    style = LanTypography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (trustedDevices.isEmpty()) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        text = "No nearby or trusted devices yet. Pair once to auto-reconnect.",
                        style = LanTypography.bodyMedium
                    )
                }
            } else {
                val haptics = LocalHapticFeedback.current
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(trustedDevices, key = { it.deviceId }) { device ->
                        TrustedDeviceChip(
                            device = device,
                            hasResumableTransfer = resumablePeerIds.contains(device.deviceId),
                            onClick = { onTrustedDeviceClick(device) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onTrustedDeviceLongClick(device)
                            }
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Smart Text",
                style = LanTypography.titleMedium
            )
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 18.dp,
                onClick = onOpenSmartText
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(LanColors.AccentPrimaryGlow),
                        contentAlignment = Alignment.Center
                    ) {
                        LucideIcon(
                            iconRes = LucideIconRes.MessageSquareText,
                            contentDescription = "Smart Text",
                            tint = LanColors.AccentPrimary,
                            size = 20.dp
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = latestNote?.senderName ?: "Quick Notes & Actions",
                            style = LanTypography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = latestNote?.body ?: "Send text, OTPs, phone numbers, and links offline",
                            style = LanTypography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LucideIcon(
                        iconRes = LucideIconRes.ExternalLink,
                        contentDescription = "Open Smart Text",
                        tint = LanColors.TextSecondary,
                        size = 16.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeTopBar(
    linkStatus: LocalLinkStatus,
    isBrowserServerRunning: Boolean,
    onRefreshNetwork: () -> Unit,
    onToggleBrowserSheet: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LanDropX",
                style = LanTypography.headlineLarge
            )
            StatusPill(
                label = if (isBrowserServerRunning) "Laptop On" else "Laptop Mode",
                iconRes = LucideIconRes.Laptop,
                accentColor = if (isBrowserServerRunning) LanColors.AccentSuccess else LanColors.AccentPrimary,
                backgroundColor = if (isBrowserServerRunning) LanColors.AccentSuccessGlow else LanColors.GlassSurfaceRest,
                borderColor = if (isBrowserServerRunning) LanColors.AccentSuccess.copy(alpha = 0.45f) else LanColors.GlassBorder,
                onClick = onToggleBrowserSheet
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(
                label = linkStatus.label,
                iconRes = if (linkStatus.isReady) LucideIconRes.Wifi else LucideIconRes.WifiOff,
                accentColor = if (linkStatus.isReady) LanColors.AccentSuccess else LanColors.AccentWarning,
                onClick = onRefreshNetwork
            )
            if (linkStatus.localIp != null) {
                Text(
                    text = linkStatus.localIp,
                    style = LanTypography.labelSmall,
                    color = LanColors.TextMuted
                )
            } else if (linkStatus.isReady) {
                Text(
                    text = "Direct Wi-Fi P2P · No router needed",
                    style = LanTypography.labelSmall,
                    color = LanColors.TextMuted
                )
            } else {
                Text(
                    text = "Turn on Wi-Fi on both phones",
                    style = LanTypography.labelSmall,
                    color = LanColors.AccentWarning
                )
            }
        }
    }
}

@Composable
private fun PrimaryActionCard(
    title: String,
    subtitle: String,
    iconRes: Int,
    accentColor: Color,
    accentGlow: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier.height(152.dp),
        cornerRadius = 22.dp,
        accentGlow = accentGlow,
        borderColor = accentColor.copy(alpha = 0.35f),
        contentPadding = PaddingValues(18.dp),
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                LucideIcon(
                    iconRes = iconRes,
                    contentDescription = title,
                    tint = accentColor,
                    size = 22.dp
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = LanTypography.headlineSmall
                )
                Text(
                    text = subtitle,
                    style = LanTypography.labelSmall,
                    color = LanColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TrustedDeviceChip(
    device: PeerDevice,
    hasResumableTransfer: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val badgeText = when {
        hasResumableTransfer -> "Resume available"
        device.isTrusted && device.isOnline -> "Trusted · Ready"
        device.isTrusted -> "Trusted · Saved"
        device.isOnline -> "Nearby"
        else -> "Offline"
    }
    val statusColor = when {
        hasResumableTransfer -> LanColors.AccentWarning
        device.isOnline -> LanColors.AccentSuccess
        device.isTrusted -> LanColors.AccentPrimary
        else -> LanColors.TextMuted
    }

    GlassCard(
        modifier = Modifier.widthIn(max = 220.dp),
        cornerRadius = 16.dp,
        borderColor = when {
            hasResumableTransfer -> LanColors.AccentWarning.copy(alpha = 0.50f)
            device.isTrusted && device.isOnline -> LanColors.AccentSuccess.copy(alpha = 0.40f)
            else -> null
        },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onClick,
        onLongClick = onLongClick
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LucideIcon(
                iconRes = if (device.isTrusted) LucideIconRes.ShieldCheck else LucideIconRes.Smartphone,
                contentDescription = null,
                tint = if (device.isOnline) LanColors.AccentPrimary else LanColors.TextMuted,
                size = 18.dp
            )
            Column {
                Text(
                    text = device.name,
                    style = LanTypography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = badgeText,
                        style = LanTypography.labelSmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(2.dp))
        }
    }
}
