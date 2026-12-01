package com.landropx.app.ui.theme

import androidx.compose.ui.graphics.Color

object LanDropColors {
    val CanvasBg = Color(0xFF0B0F17)
    val GlassSurface = Color(0xFF121826).copy(alpha = 0.82f)
    val GlassBorder = Color.White.copy(alpha = 0.12f)
    val GlassElevated = Color(0xFF182235).copy(alpha = 0.88f)
    val GlassElevatedBorder = Color(0xFF38BDF8).copy(alpha = 0.24f)

    val ModalScrim = Color.Black.copy(alpha = 0.76f)
    val ModalSurface = Color(0xFF111827).copy(alpha = 0.97f)
    val ModalBorder = Color.White.copy(alpha = 0.14f)

    val AccentPrimary = Color(0xFF38BDF8)
    val AccentPrimarySubtle = Color(0xFF38BDF8).copy(alpha = 0.14f)
    val AccentSuccess = Color(0xFF34D399)
    val AccentSuccessSubtle = Color(0xFF34D399).copy(alpha = 0.14f)
    val AccentWarning = Color(0xFFFBBF24)
    val AccentWarningSubtle = Color(0xFFFBBF24).copy(alpha = 0.14f)
    val AccentDanger = Color(0xFFFB7185)
    val AccentDangerSubtle = Color(0xFFFB7185).copy(alpha = 0.14f)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}
