package com.landropx.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.landropx.app.core.storage.AppIconLruCache
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.ui.theme.LanDropColors

private val RowShape16 = RoundedCornerShape(14.dp)
private val RowShape14 = RoundedCornerShape(12.dp)
private val ThumbShape = RoundedCornerShape(10.dp)

private val RowDefaultBorder = BorderStroke(1.dp, LanDropColors.GlassBorder)
private val RowSelectedBorder = BorderStroke(1.dp, LanDropColors.AccentPrimary.copy(alpha = 0.65f))

private val RowDefaultModifier = Modifier
    .clip(RowShape16)
    .background(LanDropColors.GlassSurface, RowShape16)
    .border(RowDefaultBorder, RowShape16)

private val RowSelectedModifier = Modifier
    .clip(RowShape16)
    .background(LanDropColors.GlassElevated, RowShape16)
    .border(RowSelectedBorder, RowShape16)

private val RowCompactModifier = Modifier
    .clip(RowShape14)
    .background(LanDropColors.GlassSurface, RowShape14)
    .border(RowDefaultBorder, RowShape14)

private val ThumbPlaceholderDefaultModifier = Modifier
    .size(40.dp)
    .background(LanDropColors.AccentPrimarySubtle, ThumbShape)

private val ThumbPlaceholderSuccessModifier = Modifier
    .size(40.dp)
    .background(LanDropColors.AccentSuccessSubtle, ThumbShape)

private val ThumbImageModifier = Modifier
    .size(40.dp)
    .clip(ThumbShape)

private val ThumbPlaceholderIconModifier = Modifier.size(20.dp)

/**
 * Zero-overdraw flat dark glass row for LazyColumn items.
 * Uses hoisted shapes, borders, and single-fill modifiers with zero Surface shadow layers.
 */
@Composable
fun FlatGlassListRow(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    compact: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val baseModifier = when {
        selected -> RowSelectedModifier
        compact -> RowCompactModifier
        else -> RowDefaultModifier
    }
    val finalModifier = if (onClick != null) {
        modifier.then(baseModifier).clickable(onClick = onClick)
    } else {
        modifier.then(baseModifier)
    }
    Box(modifier = finalModifier) {
        content()
    }
}

/**
 * Renders an installed app icon from [AppIconLruCache] cleanly without main-thread decoding.
 * Checks cache synchronously first so scrolling back shows the cached bitmap immediately.
 */
@Composable
fun AsyncAppIconThumb(
    packageName: String,
    iconCache: AppIconLruCache,
    targetPx: Int,
    @DrawableRes placeholderIconRes: Int,
) {
    var bitmap by remember(packageName, targetPx) {
        mutableStateOf(iconCache.getCachedAppIcon(packageName, targetPx))
    }
    if (bitmap == null) {
        LaunchedEffect(packageName, targetPx) {
            bitmap = iconCache.loadAppIcon(packageName, targetPx)
        }
    }

    AsyncThumbFrame(
        bitmap = bitmap,
        placeholderIconRes = placeholderIconRes,
        placeholderTint = LanDropColors.AccentPrimary,
        successTintBg = false,
    )
}

/**
 * Renders a media/APK thumbnail from [AppIconLruCache] off the main thread with instant flat fallback.
 */
@Composable
fun AsyncMediaThumb(
    cacheId: String,
    sourceUriString: String?,
    directFilePath: String?,
    category: PayloadCategory,
    iconCache: AppIconLruCache,
    targetPx: Int,
    @DrawableRes placeholderIconRes: Int,
    placeholderTint: Color,
    useSuccessPlaceholderBg: Boolean = false,
) {
    val canLoad = category == PayloadCategory.IMAGE ||
        category == PayloadCategory.VIDEO ||
        (category == PayloadCategory.APK && directFilePath != null)

    var bitmap by remember(cacheId, targetPx) {
        mutableStateOf(
            if (canLoad) iconCache.getCachedMediaThumbnail(cacheId, targetPx) else null,
        )
    }
    if (canLoad && bitmap == null) {
        LaunchedEffect(cacheId, targetPx) {
            bitmap = iconCache.loadMediaThumbnail(
                sourceUriString = sourceUriString,
                directFilePath = directFilePath,
                category = category,
                targetPx = targetPx,
            )
        }
    }

    AsyncThumbFrame(
        bitmap = bitmap,
        placeholderIconRes = placeholderIconRes,
        placeholderTint = placeholderTint,
        successTintBg = useSuccessPlaceholderBg,
    )
}

@Composable
private fun AsyncThumbFrame(
    bitmap: ImageBitmap?,
    @DrawableRes placeholderIconRes: Int,
    placeholderTint: Color,
    successTintBg: Boolean,
) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
            modifier = ThumbImageModifier,
        )
    } else {
        Box(
            modifier = if (successTintBg) ThumbPlaceholderSuccessModifier else ThumbPlaceholderDefaultModifier,
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(placeholderIconRes),
                contentDescription = null,
                tint = placeholderTint,
                modifier = ThumbPlaceholderIconModifier,
            )
        }
    }
}
