package com.landropx.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    sharedFileCount: Int,
    onToggleServer: (Boolean) -> Unit,
    onScanLaptopQr: () -> Unit,
    onAddSharedFiles: () -> Unit,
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
                    modifier = Modifier.weight(1f),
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
                                "Active · ${serverState.connectedClients} active · $sharedFileCount shared"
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

            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                accentGlow = LanColors.AccentPrimaryGlow,
                borderColor = LanColors.AccentPrimary.copy(alpha = 0.42f),
                contentPadding = PaddingValues(20.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = serverState.url,
                        style = TabularMetricStyle.copy(
                            fontSize = 21.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = LanColors.TextPrimary
                        ),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = "Open this URL in your laptop browser — bookmark it for 1-click access",
                        style = LanTypography.bodyMedium,
                        color = LanColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = if (copied) "URL Copied" else "Copy URL",
                            iconRes = if (copied) LucideIconRes.Check else LucideIconRes.Copy,
                            accentColor = if (copied) LanColors.AccentSuccess else LanColors.AccentPrimary,
                            backgroundColor = LanColors.AccentPrimaryGlow,
                            borderColor = LanColors.AccentPrimary.copy(alpha = 0.4f),
                            onClick = {
                                clipboard.setText(AnnotatedString(serverState.url))
                                copied = true
                            }
                        )
                        StatusPill(
                            label = if (sharedFileCount > 0) "Share Files ($sharedFileCount)" else "Add Files",
                            iconRes = LucideIconRes.Plus,
                            accentColor = LanColors.AccentPrimary,
                            onClick = onAddSharedFiles
                        )
                    }
                }
            }

            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 18.dp,
                accentGlow = LanColors.AccentSuccessGlow,
                borderColor = LanColors.AccentSuccess.copy(alpha = 0.4f),
                contentPadding = PaddingValues(vertical = 15.dp, horizontal = 16.dp),
                onClick = onScanLaptopQr
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LucideIcon(
                        iconRes = LucideIconRes.QrCode,
                        contentDescription = "Scan Laptop QR",
                        tint = LanColors.AccentSuccess,
                        size = 20.dp
                    )
                    Spacer(modifier = Modifier.size(10.dp))
                    Text(
                        text = "Scan Laptop QR to Pair",
                        style = LanTypography.titleMedium,
                        color = LanColors.AccentSuccess
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                StatusPill(
                    label = "Fallback Manual PIN: ${serverState.pin}",
                    iconRes = LucideIconRes.ShieldCheck,
                    accentColor = LanColors.TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
