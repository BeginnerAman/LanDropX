package com.landropx.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.landropx.app.ui.theme.LanDropColors

private val ProgressTrackShape = RoundedCornerShape(999.dp)
private val ProgressTrackColor = Color.White.copy(alpha = 0.08f)

/**
 * Sleek, matte-dark capsule progress bar with smooth frame interpolation
 * and zero Material 3 trailing stop dot or gap artifact.
 */
@Composable
fun TransferProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    paused: Boolean = false,
    fillColor: Color = if (paused) {
        LanDropColors.AccentWarning.copy(alpha = 0.85f)
    } else {
        LanDropColors.AccentPrimary.copy(alpha = 0.88f)
    },
    trackColor: Color = ProgressTrackColor,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 120, easing = LinearOutSlowInEasing),
        label = "transfer_progress",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(ProgressTrackShape)
            .background(trackColor, ProgressTrackShape),
    ) {
        if (animatedProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedProgress)
                    .background(fillColor, ProgressTrackShape),
            )
        }
    }
}

/**
 * Clean indeterminate sliding bar for transfers with unknown total size.
 */
@Composable
fun IndeterminateTransferProgressBar(
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    fillColor: Color = LanDropColors.AccentPrimary.copy(alpha = 0.85f),
    trackColor: Color = ProgressTrackColor,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "indeterminate_progress")
    val shift by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "indeterminate_shift",
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(ProgressTrackShape)
            .background(trackColor, ProgressTrackShape),
    ) {
        val barWidth = maxWidth * 0.35f
        val barOffset = maxWidth * shift
        Box(
            modifier = Modifier
                .offset(x = barOffset)
                .width(barWidth)
                .fillMaxHeight()
                .background(fillColor, ProgressTrackShape),
        )
    }
}
