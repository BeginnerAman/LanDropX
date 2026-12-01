package com.landropx.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.landropx.R
import com.landropx.engine.model.TransferFileType
import com.landropx.ui.theme.LanColors

object LucideIconRes {
    val Send: Int = R.drawable.ic_lucide_send
    val Download: Int = R.drawable.ic_lucide_download
    val Laptop: Int = R.drawable.ic_lucide_laptop
    val Wifi: Int = R.drawable.ic_lucide_wifi
    val WifiOff: Int = R.drawable.ic_lucide_wifi_off
    val QrCode: Int = R.drawable.ic_lucide_qr_code
    val Copy: Int = R.drawable.ic_lucide_copy
    val Check: Int = R.drawable.ic_lucide_check
    val Close: Int = R.drawable.ic_lucide_x
    val Smartphone: Int = R.drawable.ic_lucide_smartphone
    val MessageSquareText: Int = R.drawable.ic_lucide_message_square_text
    val Package: Int = R.drawable.ic_lucide_package
    val Image: Int = R.drawable.ic_lucide_image
    val Video: Int = R.drawable.ic_lucide_video
    val FileArchive: Int = R.drawable.ic_lucide_file_archive
    val FileText: Int = R.drawable.ic_lucide_file_text
    val File: Int = R.drawable.ic_lucide_file
    val Phone: Int = R.drawable.ic_lucide_phone
    val ExternalLink: Int = R.drawable.ic_lucide_external_link
    val ShieldCheck: Int = R.drawable.ic_lucide_shield_check
    val RefreshCw: Int = R.drawable.ic_lucide_refresh_cw
    val AlertTriangle: Int = R.drawable.ic_lucide_alert_triangle
    val ArrowLeft: Int = R.drawable.ic_lucide_arrow_left
    val Plus: Int = R.drawable.ic_lucide_plus

    fun forFileType(type: TransferFileType): Int {
        return when (type) {
            TransferFileType.APK -> Package
            TransferFileType.IMAGE -> Image
            TransferFileType.VIDEO -> Video
            TransferFileType.ARCHIVE -> FileArchive
            TransferFileType.DOCUMENT -> FileText
            TransferFileType.OTHER -> File
        }
    }
}

@Composable
fun LucideIcon(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LanColors.TextPrimary,
    size: Dp = 20.dp
) {
    Icon(
        painter = painterResource(id = iconRes),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size)
    )
}
