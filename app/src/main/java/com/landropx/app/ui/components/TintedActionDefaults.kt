package com.landropx.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.landropx.app.ui.theme.LanDropColors

private val EnabledPrimaryBorder = BorderStroke(1.dp, LanDropColors.AccentPrimary.copy(alpha = 0.35f))
private val DisabledPrimaryBorder = BorderStroke(1.dp, LanDropColors.GlassBorder)

/**
 * Calm matte-dark primary action style matching Smart Text's "Connect" button:
 * soft tinted cyan fill + subtle 35% hairline border + crisp cyan label/icon.
 */
object TintedActionDefaults {
    @Composable
    fun primaryColors(): ButtonColors = ButtonDefaults.buttonColors(
        containerColor = LanDropColors.AccentPrimarySubtle,
        contentColor = LanDropColors.AccentPrimary,
        disabledContainerColor = LanDropColors.GlassSurface,
        disabledContentColor = LanDropColors.TextMuted,
    )

    fun primaryBorder(enabled: Boolean = true): BorderStroke =
        if (enabled) EnabledPrimaryBorder else DisabledPrimaryBorder
}
