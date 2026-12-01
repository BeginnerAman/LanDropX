package com.landropx.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.landropx.engine.model.PeerDevice
import com.landropx.engine.model.SmartTextAction
import com.landropx.engine.model.SmartTextActionType
import com.landropx.engine.model.SmartTextNote
import com.landropx.ui.components.GlassCard
import com.landropx.ui.components.LucideIcon
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.components.StatusPill
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography

@Composable
fun SmartTextScreen(
    notes: List<SmartTextNote>,
    onlinePeers: List<PeerDevice>,
    onSendNote: (String, PeerDevice?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var selectedPeer by remember { mutableStateOf<PeerDevice?>(null) }
    var copiedNoteKey by remember { mutableStateOf<String?>(null) }

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                    .background(LanColors.GlassSurfaceRest)
                    .border(1.dp, LanColors.GlassBorder, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                LucideIcon(
                    iconRes = LucideIconRes.ArrowLeft,
                    contentDescription = "Back",
                    size = 18.dp
                )
            }
            Column {
                Text(
                    text = "Smart Text",
                    style = LanTypography.headlineSmall
                )
                Text(
                    text = "Offline action detection for OTP, Call & Links",
                    style = LanTypography.labelSmall
                )
            }
        }

        if (onlinePeers.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    StatusPill(
                        label = "Local + Browser",
                        iconRes = LucideIconRes.Laptop,
                        accentColor = if (selectedPeer == null) LanColors.AccentSuccess else LanColors.TextSecondary,
                        borderColor = if (selectedPeer == null) LanColors.AccentSuccess.copy(alpha = 0.5f) else LanColors.GlassBorder,
                        onClick = { selectedPeer = null }
                    )
                }
                items(onlinePeers, key = { it.deviceId }) { peer ->
                    val isSelected = selectedPeer?.deviceId == peer.deviceId
                    StatusPill(
                        label = peer.name,
                        iconRes = LucideIconRes.Smartphone,
                        accentColor = if (isSelected) LanColors.AccentPrimary else LanColors.TextSecondary,
                        borderColor = if (isSelected) LanColors.AccentPrimary.copy(alpha = 0.5f) else LanColors.GlassBorder,
                        onClick = { selectedPeer = peer }
                    )
                }
            }
        }

        if (notes.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                GlassCard(
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Text(
                        text = "Send or receive quick notes offline. OTPs, phone numbers, and links unlock instant action chips.",
                        style = LanTypography.bodyMedium
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(notes, key = { it.id }) { note ->
                    SmartTextCard(
                        note = note,
                        copiedActionKey = copiedNoteKey,
                        onActionClick = { action ->
                            when (action.type) {
                                SmartTextActionType.OTP -> {
                                    clipboard.setText(AnnotatedString(action.value))
                                    copiedNoteKey = "${note.id}:${action.value}"
                                }
                                SmartTextActionType.PHONE -> {
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${action.value}"))
                                        context.startActivity(intent)
                                    }
                                }
                                SmartTextActionType.URL -> {
                                    val validHttp = action.value.startsWith("https://", ignoreCase = true) ||
                                        action.value.startsWith("http://", ignoreCase = true)
                                    if (validHttp) {
                                        runCatching {
                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(action.value))
                                            context.startActivity(intent)
                                        }
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 18.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (draft.isEmpty()) {
                        Text(
                            text = "Share text, OTP, phone, or link...",
                            style = LanTypography.bodyMedium,
                            color = LanColors.TextMuted
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 16_384) draft = it },
                        textStyle = LanTypography.bodyMedium.copy(color = LanColors.TextPrimary),
                        cursorBrush = SolidColor(LanColors.AccentPrimary),
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                StatusPill(
                    label = "Paste",
                    iconRes = LucideIconRes.Copy,
                    accentColor = LanColors.TextSecondary,
                    onClick = {
                        val pasted = clipboard.getText()?.text.orEmpty()
                        if (pasted.isNotEmpty()) {
                            draft = (draft + pasted).take(16_384)
                        }
                    }
                )

                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(LanColors.AccentPrimaryGlow)
                        .border(1.dp, LanColors.AccentPrimary.copy(alpha = 0.45f), CircleShape)
                        .clickable {
                            if (draft.isNotBlank()) {
                                onSendNote(draft, selectedPeer)
                                draft = ""
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    LucideIcon(
                        iconRes = LucideIconRes.Send,
                        contentDescription = "Send text",
                        tint = LanColors.AccentPrimary,
                        size = 17.dp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartTextCard(
    note: SmartTextNote,
    copiedActionKey: String?,
    onActionClick: (SmartTextAction) -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = note.senderName,
                    style = LanTypography.labelMedium,
                    color = LanColors.AccentPrimary
                )
                Text(
                    text = note.timestampLabel,
                    style = LanTypography.labelSmall
                )
            }

            Text(
                text = note.body,
                style = LanTypography.bodyMedium.copy(color = LanColors.TextPrimary)
            )

            // Conditional pill chips appear ONLY when OTP, Phone, or URL entities are detected
            if (note.actions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    note.actions.forEach { action ->
                        val isCopied = action.type == SmartTextActionType.OTP &&
                            copiedActionKey == "${note.id}:${action.value}"
                        val iconRes = when {
                            isCopied -> LucideIconRes.Check
                            action.type == SmartTextActionType.OTP -> LucideIconRes.Copy
                            action.type == SmartTextActionType.PHONE -> LucideIconRes.Phone
                            else -> LucideIconRes.ExternalLink
                        }
                        val label = if (isCopied) "Copied ${action.value}" else action.label
                        val accent = when (action.type) {
                            SmartTextActionType.OTP -> LanColors.AccentSuccess
                            SmartTextActionType.PHONE -> LanColors.AccentPrimary
                            SmartTextActionType.URL -> LanColors.AccentPrimary
                        }
                        StatusPill(
                            label = label,
                            iconRes = iconRes,
                            accentColor = accent,
                            backgroundColor = accent.copy(alpha = 0.12f),
                            borderColor = accent.copy(alpha = 0.35f),
                            onClick = { onActionClick(action) }
                        )
                    }
                }
            }
        }
    }
}
