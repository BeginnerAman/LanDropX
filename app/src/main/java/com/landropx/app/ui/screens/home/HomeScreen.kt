package com.landropx.app.ui.screens.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.network.WifiSettingsLauncher
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.components.OpaqueModalDialog
import com.landropx.app.ui.components.StatusPill
import com.landropx.app.ui.theme.LanDropColors

@Composable
fun HomeScreen(
    state: HomeUiState,
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit,
    onLaptopClick: () -> Unit,
    onSmartTextClick: () -> Unit,
    onStatusPillClick: () -> Unit,
    onDismissModal: () -> Unit,
) {
    val context = LocalContext.current

    LiquidGlassBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                TopBrandBar(
                    state = state,
                    onStatusPillClick = onStatusPillClick,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    HomeActionCard(
                        title = stringResource(R.string.home_send_title),
                        subtitle = stringResource(R.string.home_send_subtitle),
                        iconRes = R.drawable.ic_lucide_send,
                        accent = LanDropColors.AccentPrimary,
                        elevated = true,
                        onClick = onSendClick,
                    )

                    HomeActionCard(
                        title = stringResource(R.string.home_receive_title),
                        subtitle = stringResource(R.string.home_receive_subtitle),
                        iconRes = R.drawable.ic_lucide_download,
                        accent = LanDropColors.AccentSuccess,
                        elevated = false,
                        onClick = onReceiveClick,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HomeUtilityTile(
                            title = stringResource(R.string.home_laptop_pill),
                            subtitle = stringResource(R.string.home_laptop_subtitle),
                            iconRes = R.drawable.ic_lucide_laptop,
                            modifier = Modifier.weight(1f),
                            onClick = onLaptopClick,
                        )
                        HomeUtilityTile(
                            title = stringResource(R.string.home_smart_text_title),
                            subtitle = stringResource(R.string.home_smart_text_subtitle),
                            iconRes = R.drawable.ic_lucide_message_square_text,
                            modifier = Modifier.weight(1f),
                            onClick = onSmartTextClick,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    when (val modal = state.modalState) {
        HomeModalState.EnableWifi -> {
            WifiPromptModal(
                iconRes = R.drawable.ic_lucide_wifi_off,
                accent = LanDropColors.AccentDanger,
                title = stringResource(R.string.modal_wifi_off_title),
                body = stringResource(R.string.modal_wifi_off_body),
                primaryLabel = stringResource(R.string.action_turn_on_wifi),
                dismissLabel = stringResource(R.string.action_cancel),
                onPrimaryClick = { WifiSettingsLauncher.openWifiSettings(context) },
                onDismiss = onDismissModal,
            )
        }

        HomeModalState.ConnectNetwork -> {
            WifiPromptModal(
                iconRes = R.drawable.ic_lucide_alert_triangle,
                accent = LanDropColors.AccentWarning,
                title = stringResource(R.string.modal_wifi_no_net_title),
                body = stringResource(R.string.modal_wifi_no_net_body),
                primaryLabel = stringResource(R.string.action_open_wifi_settings),
                dismissLabel = stringResource(R.string.action_close),
                onPrimaryClick = { WifiSettingsLauncher.openWifiSettings(context) },
                onDismiss = onDismissModal,
            )
        }

        is HomeModalState.ReadyProceed,
        null -> Unit
    }
}

@Composable
private fun TopBrandBar(
    state: HomeUiState,
    onStatusPillClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(end = 10.dp),
        )
        StatusPill(
            networkState = state.networkState,
            modifier = Modifier.weight(1f, fill = false),
            onClick = onStatusPillClick,
        )
    }
}

@Composable
private fun HomeUtilityTile(
    title: String,
    subtitle: String,
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    GlassCard(
        modifier = modifier,
        elevated = false,
        cornerRadius = 16.dp,
        borderColor = LanDropColors.GlassBorder,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(LanDropColors.AccentPrimarySubtle, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = LanDropColors.AccentPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = LanDropColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = LanDropColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HomeActionCard(
    title: String,
    subtitle: String,
    @DrawableRes iconRes: Int,
    accent: Color,
    elevated: Boolean,
    onClick: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevated = elevated,
        borderColor = accent.copy(alpha = 0.28f),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(
                        color = accent.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(16.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(26.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LanDropColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun WifiPromptModal(
    @DrawableRes iconRes: Int,
    accent: Color,
    title: String,
    body: String,
    primaryLabel: String,
    dismissLabel: String,
    onPrimaryClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    OpaqueModalDialog(onDismissRequest = onDismiss) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ModalIconBadge(iconRes = iconRes, accent = accent)
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, LanDropColors.ModalBorder),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Text(
                    text = dismissLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = LanDropColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Button(
                onClick = onPrimaryClick,
                modifier = Modifier
                    .weight(1.3f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LanDropColors.AccentPrimary,
                    contentColor = LanDropColors.CanvasBg,
                ),
            ) {
                Text(
                    text = primaryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = LanDropColors.CanvasBg,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun ModalIconBadge(
    @DrawableRes iconRes: Int,
    accent: Color,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(accent.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp),
        )
    }
}
