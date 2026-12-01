package com.landropx.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.engine.model.BrowserServerState
import com.landropx.ui.components.GlassCard
import com.landropx.ui.components.LucideIcon
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.components.StatusPill
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography
import com.landropx.ui.theme.TabularMetricStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaptopBrowserSheet(
    serverState: BrowserServerState,
    onToggleServer: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LanColors.BgElevated,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LucideIcon(
                        iconRes = LucideIconRes.Laptop,
                        contentDescription = null,
                        tint = LanColors.AccentPrimary,
                        size = 22.dp
                    )
                    Column {
                        Text(
                            text = "Laptop Browser Mode",
                            style = LanTypography.headlineSmall
                        )
                        Text(
                            text = if (serverState.isRunning) {
                                "Active · Local Network Only"
                            } else {
                                "Zero-install upload & download via browser"
                            },
                            style = LanTypography.labelSmall
                        )
                    }
                }
                StatusPill(
                    label = if (serverState.isRunning) "Stop" else "Start",
                    iconRes = if (serverState.isRunning) LucideIconRes.Close else LucideIconRes.Wifi,
                    accentColor = if (serverState.isRunning) LanColors.AccentDanger else LanColors.AccentSuccess,
                    borderColor = if (serverState.isRunning) {
                        LanColors.AccentDanger.copy(alpha = 0.4f)
                    } else {
                        LanColors.AccentSuccess.copy(alpha = 0.4f)
                    },
                    onClick = { onToggleServer(!serverState.isRunning) }
                )
            }

            // High-contrast QR container (live QR bitmap wired in Phase 2)
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(18.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(164.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        LucideIcon(
                            iconRes = LucideIconRes.QrCode,
                            contentDescription = "Local server QR code",
                            tint = LanColors.BgCanvas,
                            size = 112.dp
                        )
                    }

                    Text(
                        text = serverState.url,
                        style = TabularMetricStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = if (copied) "Link Copied" else "Copy Link",
                            iconRes = if (copied) LucideIconRes.Check else LucideIconRes.Copy,
                            accentColor = if (copied) LanColors.AccentSuccess else LanColors.AccentPrimary,
                            onClick = {
                                clipboard.setText(AnnotatedString(serverState.url))
                                copied = true
                            }
                        )
                        StatusPill(
                            label = "PIN ${serverState.pin}",
                            iconRes = LucideIconRes.ShieldCheck,
                            accentColor = LanColors.AccentSuccess
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
