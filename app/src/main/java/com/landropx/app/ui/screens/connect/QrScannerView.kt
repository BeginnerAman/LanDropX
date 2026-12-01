package com.landropx.app.ui.screens.connect

import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrScannerView(
    modifier: Modifier = Modifier,
    onQrCodeDetected: (String) -> Unit,
    onCameraUnavailable: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnQr by rememberUpdatedState(onQrCodeDetected)
    val latestOnError by rememberUpdatedState(onCameraUnavailable)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val hasDelivered = AtomicBoolean(false)
        var boundProvider: ProcessCameraProvider? = null

        val listener = Runnable {
            runCatching {
                val provider = cameraProviderFuture.get()
                boundProvider = provider

                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

                @Suppress("DEPRECATION")
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(960, 720))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                val analyzer = ZxingQrAnalyzer { decodedText ->
                    if (hasDelivered.compareAndSet(false, true)) {
                        ContextCompat.getMainExecutor(context).execute {
                            latestOnQr(decodedText)
                        }
                    }
                }
                analysis.setAnalyzer(analysisExecutor, analyzer)

                val selector = CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                if (!provider.hasCamera(selector)) {
                    latestOnError("No rear camera available on this device.")
                    return@runCatching
                }
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            }.onFailure { ex ->
                latestOnError(ex.message ?: "Unable to start camera scanner.")
            }
        }

        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            runCatching { boundProvider?.unbindAll() }
            analysisExecutor.shutdownNow()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier,
    )
}

private class ZxingQrAnalyzer(
    private val onDecoded: (String) -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }

    override fun analyze(image: ImageProxy) {
        try {
            val yPlane = image.planes.firstOrNull() ?: return
            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0) return

            val yBuffer = yPlane.buffer
            val rowStride = yPlane.rowStride
            val pixelStride = yPlane.pixelStride
            val packed = ByteArray(width * height)

            if (pixelStride == 1 && rowStride == width) {
                yBuffer.rewind()
                yBuffer.get(packed, 0, packed.size)
            } else {
                val rowData = ByteArray(rowStride)
                yBuffer.rewind()
                for (row in 0 until height) {
                    val remaining = yBuffer.remaining()
                    if (remaining <= 0) break
                    val toCopy = minOf(rowStride, remaining)
                    yBuffer.get(rowData, 0, toCopy)
                    if (pixelStride == 1) {
                        System.arraycopy(rowData, 0, packed, row * width, minOf(width, toCopy))
                    } else {
                        for (col in 0 until width) {
                            val srcIdx = col * pixelStride
                            if (srcIdx < toCopy) {
                                packed[row * width + col] = rowData[srcIdx]
                            }
                        }
                    }
                }
            }

            val source = PlanarYUVLuminanceSource(
                packed,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = runCatching { reader.decodeWithState(bitmap) }.getOrNull()
            if (result != null && result.text.isNotBlank()) {
                onDecoded(result.text)
            }
        } finally {
            reader.reset()
            image.close()
        }
    }
}
