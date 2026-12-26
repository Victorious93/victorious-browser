package com.victorious.browser.browser

import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.ui.theme.OnDark
import com.victorious.browser.ui.theme.OnDarkMuted
import com.victorious.browser.ui.theme.StatusDanger
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private val QrDarkBg = Color(0xFF0B0F1A)
private val QrCardBg = Color(0xFF121829)

/**
 * Fullscreen dark-neon QR code scanner modal backed by CameraX + ZXing Core.
 * Never auto-navigates: pauses scanning on first decode and shows an explicit confirmation card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QrScannerDialog(
    onOpenUrl: (String) -> Unit,
    onSearchText: (String) -> Unit,
    onCheckLink: ((String) -> Unit)?,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var scanned by remember { mutableStateOf<QrScanResult?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var hasFlash by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    val paused = remember { AtomicBoolean(false) }
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            analyzerExecutor.shutdownNow()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(QrDarkBg),
        ) {
            if (cameraError == null) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener(
                            {
                                runCatching {
                                    val provider = future.get()
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = previewView.surfaceProvider
                                    }
                                    @Suppress("DEPRECATION")
                                    val analysis = ImageAnalysis.Builder()
                                        .setTargetResolution(Size(1280, 720))
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()
                                    analysis.setAnalyzer(analyzerExecutor) { image ->
                                        analyzeImage(image, paused) { decoded ->
                                            val result = QrScannerLogic.classify(decoded)
                                            if (result != null) {
                                                paused.set(true)
                                                ContextCompat.getMainExecutor(ctx).execute {
                                                    scanned = result
                                                }
                                            }
                                        }
                                    }
                                    provider.unbindAll()
                                    val cam = provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        analysis,
                                    )
                                    boundCamera = cam
                                    hasFlash = cam.cameraInfo.hasFlashUnit()
                                }.onFailure { err ->
                                    cameraError = err.message ?: "Camera unavailable on this device"
                                }
                            },
                            ContextCompat.getMainExecutor(ctx),
                        )
                        previewView
                    },
                )
            } else {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Camera unavailable", color = NeonMagenta, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        cameraError.orEmpty(),
                        color = OnDarkMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // Neon reticle overlay while actively scanning
            if (scanned == null && cameraError == null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(240.dp),
                ) {
                    QrReticleOverlay(modifier = Modifier.fillMaxSize())
                }
                Text(
                    "Align QR code inside the frame",
                    color = OnDark,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(top = 290.dp)
                        .background(QrDarkBg.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            // Top bar: title, optional torch toggle, Cancel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(QrDarkBg.copy(alpha = 0.85f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Scan QR code", color = NeonCyan, style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasFlash && cameraError == null) {
                        TextButton(
                            onClick = {
                                val next = !torchOn
                                torchOn = next
                                boundCamera?.cameraControl?.enableTorch(next)
                            },
                        ) {
                            Text(
                                if (torchOn) "Torch: on" else "Torch: off",
                                color = if (torchOn) NeonMagenta else NeonCyan,
                            )
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = OnDark)
                    }
                }
            }

            // Confirmation card once a QR code is decoded (never auto-navigates)
            scanned?.let { result ->
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .border(
                            1.5.dp,
                            if (result.kind == QrContentKind.BLOCKED_SCHEME) StatusDanger else NeonCyan,
                            RoundedCornerShape(14.dp),
                        )
                        .background(QrCardBg, RoundedCornerShape(14.dp))
                        .padding(16.dp),
                ) {
                    val headerLabel = when (result.kind) {
                        QrContentKind.SAFE_URL -> "QR link detected"
                        QrContentKind.PLAIN_TEXT -> "QR text detected"
                        QrContentKind.BLOCKED_SCHEME -> "Unsafe QR scheme blocked"
                    }
                    Text(
                        headerLabel,
                        color = when (result.kind) {
                            QrContentKind.BLOCKED_SCHEME -> StatusDanger
                            QrContentKind.SAFE_URL -> NeonCyan
                            QrContentKind.PLAIN_TEXT -> NeonMagenta
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (result.kind == QrContentKind.BLOCKED_SCHEME) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Scheme '" + result.blockedScheme + ":' is blocked from opening automatically for safety. You can copy the text or scan another code.",
                            color = StatusDanger,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        result.raw,
                        color = OnDark,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(QrDarkBg, RoundedCornerShape(8.dp))
                            .border(1.dp, NeonCyan.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when (result.kind) {
                            QrContentKind.SAFE_URL -> {
                                OutlinedButton(
                                    onClick = { onOpenUrl(result.raw) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                                ) { Text("Open") }
                                if (onCheckLink != null) {
                                    OutlinedButton(
                                        onClick = { onCheckLink(result.raw) },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonMagenta),
                                    ) { Text("Check link") }
                                }
                            }
                            QrContentKind.PLAIN_TEXT -> {
                                OutlinedButton(
                                    onClick = { onSearchText(result.raw) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                                ) { Text("Search") }
                            }
                            QrContentKind.BLOCKED_SCHEME -> Unit
                        }
                        OutlinedButton(
                            onClick = { onCopy(result.raw) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = OnDark),
                        ) { Text("Copy") }
                        TextButton(
                            onClick = {
                                scanned = null
                                paused.set(false)
                            },
                        ) { Text("Scan again", color = OnDarkMuted) }
                    }
                }
            }
        }
    }
}

private fun analyzeImage(
    image: ImageProxy,
    paused: AtomicBoolean,
    onDecoded: (String) -> Unit,
) {
    try {
        if (paused.get()) return
        val yPlane = image.planes.firstOrNull() ?: return
        val buffer = yPlane.buffer
        val raw = ByteArray(buffer.remaining())
        buffer.get(raw)
        val tight = QrScannerLogic.copyTightLuminance(
            plane = raw,
            width = image.width,
            height = image.height,
            rowStride = yPlane.rowStride,
            pixelStride = yPlane.pixelStride,
        )
        val text = QrScannerLogic.decodeLuminance(tight, image.width, image.height)
        if (!text.isNullOrBlank()) {
            onDecoded(text)
        }
    } finally {
        image.close()
    }
}

@Composable
private fun QrReticleOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 4.dp.toPx()
        val corner = 28.dp.toPx()
        val w = size.width
        val h = size.height
        drawLine(NeonCyan, Offset(0f, 0f), Offset(corner, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(NeonCyan, Offset(0f, 0f), Offset(0f, corner), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(NeonCyan, Offset(w - corner, 0f), Offset(w, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(NeonCyan, Offset(w, 0f), Offset(w, corner), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(NeonCyan, Offset(0f, h - corner), Offset(0f, h), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(NeonCyan, Offset(0f, h), Offset(corner, h), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(NeonCyan, Offset(w - corner, h), Offset(w, h), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(NeonCyan, Offset(w, h - corner), Offset(w, h), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(
            NeonMagenta.copy(alpha = 0.65f),
            Offset(stroke * 2, h / 2f),
            Offset(w - stroke * 2, h / 2f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/** Compact neon microphone glyph drawn with Canvas (avoids pulling in material-icons-extended). */
@Composable
internal fun MicGlyph(tint: Color = NeonCyan, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val cx = size.width / 2f
        val capsuleW = size.width * 0.36f
        val capsuleH = size.height * 0.50f
        drawRoundRect(
            color = tint,
            topLeft = Offset(cx - capsuleW / 2f, size.height * 0.08f),
            size = androidx.compose.ui.geometry.Size(capsuleW, capsuleH),
            cornerRadius = CornerRadius(capsuleW / 2f, capsuleW / 2f),
            style = Stroke(width = stroke),
        )
        val arcTop = size.height * 0.38f
        val arcBot = size.height * 0.72f
        val arcR = size.width * 0.34f
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - arcR, arcTop),
            size = androidx.compose.ui.geometry.Size(arcR * 2f, arcBot - arcTop),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawLine(tint, Offset(cx, arcBot), Offset(cx, size.height * 0.90f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(
            tint,
            Offset(cx - size.width * 0.22f, size.height * 0.90f),
            Offset(cx + size.width * 0.22f, size.height * 0.90f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/** Compact neon QR scanner glyph drawn with Canvas (avoids pulling in material-icons-extended). */
@Composable
internal fun QrGlyph(tint: Color = NeonCyan, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val stroke = 1.7.dp.toPx()
        val box = size.width * 0.34f
        val pad = size.width * 0.10f
        drawRect(tint, Offset(pad, pad), androidx.compose.ui.geometry.Size(box, box), style = Stroke(stroke))
        drawRect(tint, Offset(size.width - pad - box, pad), androidx.compose.ui.geometry.Size(box, box), style = Stroke(stroke))
        drawRect(tint, Offset(pad, size.height - pad - box), androidx.compose.ui.geometry.Size(box, box), style = Stroke(stroke))
        val dot = size.width * 0.12f
        val brX = size.width - pad - box
        val brY = size.height - pad - box
        drawRect(tint, Offset(brX, brY), androidx.compose.ui.geometry.Size(dot, dot))
        drawRect(tint, Offset(brX + box - dot, brY + box - dot), androidx.compose.ui.geometry.Size(dot, dot))
    }
}
