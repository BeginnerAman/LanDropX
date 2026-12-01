package com.landropx.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.landropx.ui.components.GlassCard
import com.landropx.ui.components.LucideIcon
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.components.StatusPill
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrScannerSheet(
    onQrScanned: (String) -> Unit,
    onFallbackToManual: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LanColors.BgElevated,
        scrimColor = Color.Black.copy(alpha = 0.72f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Scan Pairing QR", style = LanTypography.headlineSmall)
                StatusPill(
                    label = "Manual IP",
                    iconRes = LucideIconRes.ArrowLeft,
                    accentColor = LanColors.AccentPrimary,
                    onClick = onFallbackToManual
                )
            }

            if (hasCameraPermission && cameraError == null) {
                val handled = remember { AtomicBoolean(false) }
                val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
                val previewView = remember { PreviewView(context) }

                DisposableEffect(lifecycleOwner) {
                    val cameraFuture = ProcessCameraProvider.getInstance(context)
                    val mainExecutor = ContextCompat.getMainExecutor(context)
                    var boundProvider: ProcessCameraProvider? = null

                    cameraFuture.addListener({
                        runCatching {
                            val provider = cameraFuture.get()
                            boundProvider = provider
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also { analyzer ->
                                    analyzer.setAnalyzer(analysisExecutor) { proxy ->
                                        decodeQrFromYuv(proxy)?.let { raw ->
                                            if (handled.compareAndSet(false, true)) {
                                                mainExecutor.execute { onQrScanned(raw) }
                                            }
                                        }
                                        proxy.close()
                                    }
                                }
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                        }.onFailure { err ->
                            cameraError = err.message ?: "Camera unavailable on this device"
                        }
                    }, mainExecutor)

                    onDispose {
                        runCatching { boundProvider?.unbindAll() }
                        analysisExecutor.shutdown()
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(LanColors.BgCanvas)
                        .border(1.dp, LanColors.AccentPrimary.copy(alpha = 0.4f), RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .size(176.dp)
                            .border(2.dp, LanColors.AccentPrimary, RoundedCornerShape(16.dp))
                    )
                }

                Text(
                    text = "Point at the QR code shown on the receiving phone. 100% offline.",
                    style = LanTypography.labelSmall
                )
            } else {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    accentGlow = LanColors.AccentWarningGlow,
                    borderColor = LanColors.AccentWarning.copy(alpha = 0.4f),
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            LucideIcon(
                                iconRes = LucideIconRes.AlertTriangle,
                                contentDescription = null,
                                tint = LanColors.AccentWarning,
                                size = 20.dp
                            )
                            Text(
                                text = cameraError ?: "Camera permission is disabled",
                                style = LanTypography.titleMedium
                            )
                        }
                        Text(
                            text = "You can still connect instantly via nearby auto-discovery or manual IP address.",
                            style = LanTypography.bodyMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (cameraError == null) {
                                StatusPill(
                                    label = "Allow Camera",
                                    iconRes = LucideIconRes.QrCode,
                                    accentColor = LanColors.AccentPrimary,
                                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }
                                )
                            }
                            StatusPill(
                                label = "Use Manual IP",
                                iconRes = LucideIconRes.Wifi,
                                accentColor = LanColors.AccentSuccess,
                                onClick = onFallbackToManual
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun decodeQrFromYuv(image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val width = image.width
    val height = image.height
    if (width <= 0 || height <= 0) return null

    val rowStride = plane.rowStride
    val buffer = plane.buffer
    val yData = ByteArray(width * height)

    if (rowStride == width) {
        buffer.get(yData, 0, minOf(buffer.remaining(), yData.size))
    } else {
        val rowBuf = ByteArray(rowStride)
        for (row in 0 until height) {
            val remaining = buffer.remaining()
            if (remaining <= 0) break
            val toRead = minOf(rowStride, remaining)
            buffer.get(rowBuf, 0, toRead)
            System.arraycopy(rowBuf, 0, yData, row * width, minOf(width, toRead))
        }
    }

    return runCatching {
        val source = PlanarYUVLuminanceSource(yData, width, height, 0, 0, width, height, false)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        QRCodeReader().decode(bitmap).text
    }.getOrNull()
}
