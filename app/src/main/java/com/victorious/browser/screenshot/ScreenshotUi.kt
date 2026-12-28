package com.victorious.browser.screenshot

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** Dark neon colours for the screenshot screens (always dark, even with the light theme). */
object ScreenshotColors {
    val Background = Color(0xFF0B0F1A)
    val Panel = Color(0xFF141A2A)
    val Cyan = Color(0xFF00E5FF)
    val Magenta = Color(0xFFFF2BD6)
    val Text = Color(0xFFE7E9EE)
    val Muted = Color(0xFF9AA0AB)
}

/** A finished capture waiting in the preview. */
class ScreenshotPreview(
    val bitmap: Bitmap,
    val mode: ScreenshotLogic.Mode,
    val host: String,
    val isPrivateTab: Boolean,
    val downscaled: Boolean,
    val capturedAtMs: Long,
)

/** ⋮ → Screenshot: choose Visible area or Full page. */
@Composable
fun ScreenshotChoiceDialog(
    onVisible: () -> Unit,
    onFullPage: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ScreenshotColors.Background,
        titleContentColor = ScreenshotColors.Cyan,
        textContentColor = ScreenshotColors.Text,
        title = { Text("Screenshot") },
        text = {
            Column {
                Text("Visible area saves what you see now. Full page saves the whole scrollable page.", color = ScreenshotColors.Text)
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onVisible,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ScreenshotColors.Cyan, contentColor = Color.Black),
                ) { Text("Visible area") }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onFullPage,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ScreenshotColors.Magenta, contentColor = Color.Black),
                ) { Text("Full page") }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = ScreenshotColors.Muted) }
        },
    )
}

/** Progress while a full page is captured, with Cancel. */
@Composable
fun ScreenshotProgressDialog(progress: Float, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = ScreenshotColors.Background,
        titleContentColor = ScreenshotColors.Cyan,
        textContentColor = ScreenshotColors.Text,
        title = { Text("Capturing full page…") },
        text = {
            Column {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = ScreenshotColors.Cyan,
                    trackColor = ScreenshotColors.Panel,
                )
                Spacer(Modifier.height(8.dp))
                Text("${(progress.coerceIn(0f, 1f) * 100).toInt()}%", color = ScreenshotColors.Muted)
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) { Text("Cancel", color = ScreenshotColors.Magenta) }
        },
    )
}

/** Private tab: ask before saving or sharing. */
@Composable
fun PrivateScreenshotConfirmDialog(action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ScreenshotColors.Background,
        titleContentColor = ScreenshotColors.Magenta,
        textContentColor = ScreenshotColors.Text,
        title = { Text("Private tab") },
        text = { Text("This is a private tab — $action a screenshot anyway?") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Yes", color = ScreenshotColors.Cyan) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("No", color = ScreenshotColors.Muted) }
        },
    )
}

/**
 * Preview after capture: drag the cyan (top) and magenta (bottom) handles to crop,
 * then Save to gallery, Share, or Discard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenshotPreviewSheet(
    preview: ScreenshotPreview,
    onSave: (topFraction: Float, bottomFraction: Float) -> Unit,
    onShare: (topFraction: Float, bottomFraction: Float) -> Unit,
    onDiscard: () -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var top by remember(preview) { mutableFloatStateOf(0f) }
    var bottom by remember(preview) { mutableFloatStateOf(1f) }
    val bmp = preview.bitmap
    val crop = ScreenshotLogic.cropRange(bmp.height, top, bottom)
    val format = ScreenshotLogic.chooseFormat(bmp.width, crop.height)

    ModalBottomSheet(
        onDismissRequest = onDiscard,
        sheetState = state,
        containerColor = ScreenshotColors.Background,
        contentColor = ScreenshotColors.Text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(ScreenshotColors.Background)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (preview.mode == ScreenshotLogic.Mode.FULL_PAGE) "Full-page screenshot" else "Screenshot",
                    color = ScreenshotColors.Cyan,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                if (preview.isPrivateTab) Text("Private tab", color = ScreenshotColors.Magenta, fontSize = 13.sp)
            }
            Text(
                "${bmp.width} × ${crop.height} px · ${format.extension.uppercase()}" +
                    (if (preview.downscaled) " · shrunk to fit the size limit" else ""),
                color = ScreenshotColors.Muted,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text("Drag the handles to crop the top or bottom.", color = ScreenshotColors.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))

            // Show the whole capture, scaled down to fit, so both crop handles are reachable.
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .background(ScreenshotColors.Panel, RoundedCornerShape(8.dp))
                    .border(1.dp, ScreenshotColors.Cyan.copy(alpha = 0.4f), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val maxPreviewHeight = 420.dp
                val ratio = bmp.width.toFloat() / bmp.height.toFloat()
                val fitByHeight = maxWidth / maxPreviewHeight > ratio
                val boxModifier = if (fitByHeight) {
                    Modifier.height(maxPreviewHeight).width(maxPreviewHeight * ratio)
                } else {
                    Modifier.fillMaxWidth().height(maxWidth / ratio)
                }
                Box(
                    boxModifier
                        .pointerInput(preview) {
                            var draggingTop = true
                            detectVerticalDragGestures(
                                onDragStart = { start ->
                                    val f = if (size.height > 0) start.y / size.height else 0f
                                    draggingTop = abs(f - top) <= abs(f - bottom)
                                },
                            ) { change, _ ->
                                change.consume()
                                val f = if (size.height > 0) (change.position.y / size.height).coerceIn(0f, 1f) else 0f
                                val minSpan = ScreenshotLogic.MIN_CROP_FRACTION
                                if (draggingTop) {
                                    top = f.coerceIn(0f, (bottom - minSpan).coerceAtLeast(0f))
                                } else {
                                    bottom = f.coerceIn((top + minSpan).coerceAtMost(1f), 1f)
                                }
                            }
                        },
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Screenshot preview",
                        modifier = Modifier.fillMaxWidth(),
                        contentScale = ContentScale.FillBounds,
                    )
                    Canvas(Modifier.matchParentSize()) {
                        val w = size.width
                        val h = size.height
                        val shade = ScreenshotColors.Background.copy(alpha = 0.7f)
                        if (top > 0f) drawRect(shade, Offset.Zero, Size(w, top * h))
                        if (bottom < 1f) drawRect(shade, Offset(0f, bottom * h), Size(w, (1f - bottom) * h))
                        val stroke = 3.dp.toPx()
                        drawLine(ScreenshotColors.Cyan, Offset(0f, top * h + stroke / 2), Offset(w, top * h + stroke / 2), stroke)
                        drawLine(ScreenshotColors.Magenta, Offset(0f, bottom * h - stroke / 2), Offset(w, bottom * h - stroke / 2), stroke)
                        val gripW = 48.dp.toPx()
                        val gripH = 10.dp.toPx()
                        drawRoundRect(
                            ScreenshotColors.Cyan,
                            Offset((w - gripW) / 2, (top * h).coerceAtMost(h - gripH)),
                            Size(gripW, gripH),
                            CornerRadius(gripH / 2),
                        )
                        drawRoundRect(
                            ScreenshotColors.Magenta,
                            Offset((w - gripW) / 2, (bottom * h - gripH).coerceAtLeast(0f)),
                            Size(gripW, gripH),
                            CornerRadius(gripH / 2),
                        )
                    }
                }
            }
            if (top > 0f || bottom < 1f) {
                TextButton(onClick = { top = 0f; bottom = 1f }) { Text("Reset crop", color = ScreenshotColors.Cyan) }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSave(top, bottom) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = ScreenshotColors.Cyan, contentColor = Color.Black),
                ) { Text("Save to gallery") }
                Button(
                    onClick = { onShare(top, bottom) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = ScreenshotColors.Magenta, contentColor = Color.Black),
                ) { Text("Share") }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                OutlinedButton(onClick = onDiscard) { Text("Discard", color = ScreenshotColors.Muted) }
            }
        }
    }
}
