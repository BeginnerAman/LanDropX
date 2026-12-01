package com.landropx.app.core.storage

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.landropx.app.core.transfer.ReceivedFileResult
import java.io.File

enum class ActionLaunchOutcome {
    OPENED,
    NEEDS_INSTALL_PERMISSION,
    NO_VIEWER_APP,
    FILE_UNAVAILABLE,
}

object ReceivedActionLauncher {

    fun openOrInstall(
        context: Context,
        item: ReceivedFileResult,
    ): ActionLaunchOutcome {
        val targetUri = resolveShareableUri(context, item) ?: return ActionLaunchOutcome.FILE_UNAVAILABLE

        if (item.category == PayloadCategory.APK) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(permIntent) }
                return ActionLaunchOutcome.NEEDS_INSTALL_PERMISSION
            }

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(targetUri, InstalledAppEntry.MIME_APK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(installIntent)
                ActionLaunchOutcome.OPENED
            } catch (_: ActivityNotFoundException) {
                ActionLaunchOutcome.NO_VIEWER_APP
            } catch (_: SecurityException) {
                ActionLaunchOutcome.FILE_UNAVAILABLE
            }
        }

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(targetUri, item.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(viewIntent)
            ActionLaunchOutcome.OPENED
        } catch (_: ActivityNotFoundException) {
            ActionLaunchOutcome.NO_VIEWER_APP
        } catch (_: SecurityException) {
            ActionLaunchOutcome.FILE_UNAVAILABLE
        }
    }

    private fun resolveShareableUri(context: Context, item: ReceivedFileResult): Uri? {
        item.uriString?.let { raw ->
            return runCatching { Uri.parse(raw) }.getOrNull()
        }
        val path = item.directFilePath ?: return null
        val file = File(path)
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }
}
