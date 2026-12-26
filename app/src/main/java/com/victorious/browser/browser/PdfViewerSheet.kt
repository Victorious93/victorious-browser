package com.victorious.browser.browser

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.CookieManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.victorious.browser.ui.theme.CharcoalElevated
import com.victorious.browser.ui.theme.CharcoalLine
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.ui.theme.OnDark
import com.victorious.browser.ui.theme.OnDarkMuted
import com.victorious.browser.ui.theme.StatusDanger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private val PdfViewerBg = Color(0xFF0B0F1A)

sealed class PdfSource {
    data class LocalUri(
        val uri: Uri,
        val displayName: String,
    ) : PdfSource()

    data class RemoteUrl(
        val url: String,
        val displayName: String,
        val userAgent: String?,
        val isPrivateTab: Boolean,
    ) : PdfSource()
}

/**
 * Fullscreen dark-neon PDF viewer backed by Android's built-in [PdfRenderer].
 * Temporary remote cache files are deleted automatically when the viewer closes.
 */
@Composable
fun PdfViewerDialog(
    source: PdfSource,
    onDownloadInstead: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val viewportWidthPx = remember(config.screenWidthDp, density) {
        with(density) { (config.screenWidthDp.dp - 24.dp).toPx().roundToInt().coerceAtLeast(320) }
    }

    var loading by remember(source) { mutableStateOf(true) }
    var errorMessage by remember(source) { mutableStateOf<String?>(null) }
    var title by remember(source) {
        mutableStateOf(
            when (source) {
                is PdfSource.LocalUri -> source.displayName
                is PdfSource.RemoteUrl -> source.displayName
            },
        )
    }
    var pageCount by remember(source) { mutableIntStateOf(0) }
    var currentPage by remember(source) { mutableIntStateOf(0) }
    var zoom by remember(source) { mutableFloatStateOf(1.0f) }
    var renderedBitmap by remember(source) { mutableStateOf<Bitmap?>(null) }
    var renderingPage by remember(source) { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }

    // Managed native handles cleaned up on DisposableEffect.
    var pfdHolder by remember(source) { mutableStateOf<ParcelFileDescriptor?>(null) }
    var rendererHolder by remember(source) { mutableStateOf<PdfRenderer?>(null) }
    var tempFileHolder by remember(source) { mutableStateOf<File?>(null) }

    DisposableEffect(source) {
        onDispose {
            runCatching { rendererHolder?.close() }
            runCatching { pfdHolder?.close() }
            runCatching { tempFileHolder?.delete() }
            renderedBitmap = null
        }
    }

    // Load PDF file descriptor and initialize PdfRenderer on Dispatchers.IO.
    LaunchedEffect(source) {
        loading = true
        errorMessage = null
        pageCount = 0
        currentPage = 0
        zoom = 1.0f

        val result = withContext(Dispatchers.IO) {
            try {
                val pfd: ParcelFileDescriptor = when (source) {
                    is PdfSource.LocalUri -> {
                        context.contentResolver.openFileDescriptor(source.uri, "r")
                            ?: return@withContext Result.failure<Triple<ParcelFileDescriptor, PdfRenderer, File?>>(
                                IllegalStateException("Could not open the selected PDF file."),
                            )
                    }
                    is PdfSource.RemoteUrl -> {
                        val cookies = if (source.isPrivateTab) {
                            null
                        } else {
                            runCatching { CookieManager.getInstance().getCookie(source.url) }.getOrNull()
                        }
                        when (val dl = PdfViewerLogic.downloadPdfToCache(source.url, context.cacheDir, source.userAgent, cookies)) {
                            is PdfViewerLogic.DownloadResult.Error -> {
                                return@withContext Result.failure(IllegalStateException(dl.message))
                            }
                            is PdfViewerLogic.DownloadResult.Success -> {
                                title = dl.fileName
                                tempFileHolder = dl.file
                                ParcelFileDescriptor.open(dl.file, ParcelFileDescriptor.MODE_READ_ONLY)
                            }
                        }
                    }
                }

                val renderer = try {
                    PdfRenderer(pfd)
                } catch (_: SecurityException) {
                    runCatching { pfd.close() }
                    return@withContext Result.failure(
                        SecurityException("This PDF is password-protected or encrypted and cannot be opened here."),
                    )
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    return@withContext Result.failure(
                        IllegalStateException("Could not read this PDF file (it may be damaged or unsupported)."),
                    )
                }

                if (renderer.pageCount <= 0) {
                    runCatching { renderer.close() }
                    runCatching { pfd.close() }
                    return@withContext Result.failure(IllegalStateException("This PDF has no pages."))
                }

                Result.success(Triple(pfd, renderer, tempFileHolder))
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

        result.onSuccess { (pfd, renderer, _) ->
            pfdHolder = pfd
            rendererHolder = renderer
            pageCount = renderer.pageCount
            loading = false
        }.onFailure { err ->
            errorMessage = err.message ?: "Unable to open PDF."
            loading = false
        }
    }

    // Render active page whenever page index or zoom changes.
    LaunchedEffect(rendererHolder, currentPage, zoom, viewportWidthPx) {
        val renderer = rendererHolder ?: return@LaunchedEffect
        if (pageCount <= 0) return@LaunchedEffect
        val safePage = PdfViewerLogic.clampPage(currentPage, pageCount)
        renderingPage = true

        val bmp = withContext(Dispatchers.IO) {
            try {
                renderer.openPage(safePage).use { page ->
                    val (w, h) = PdfViewerLogic.computeRenderSize(
                        pageWidthPts = page.width,
                        pageHeightPts = page.height,
                        targetWidthPx = viewportWidthPx,
                        zoom = zoom,
                    )
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    // PDF pages assume white paper unless they draw their own background.
                    canvas.drawColor(AndroidColor.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            } catch (_: Throwable) {
                null
            }
        }

        renderedBitmap = bmp
        renderingPage = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = PdfViewerBg,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CharcoalElevated)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = OnDark,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = when {
                            loading -> "Loading PDF…"
                            errorMessage != null -> "PDF viewer"
                            else -> "Page ${currentPage + 1} of $pageCount · ${(zoom * 100).roundToInt()}%"
                        }
                        Text(
                            text = subtitle,
                            color = NeonCyan,
                            fontSize = 12.sp,
                        )
                    }

                    if (source is PdfSource.LocalUri) {
                        TextButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(source.uri, "application/pdf")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(Intent.createChooser(intent, "Open PDF with…")) }
                                    .onFailure {
                                        Toast.makeText(context, "No external PDF app installed", Toast.LENGTH_SHORT).show()
                                    }
                            },
                        ) {
                            Text("Open in app", color = NeonMagenta, fontSize = 12.sp)
                        }
                    }

                    TextButton(onClick = onDismiss) {
                        Text("Close", color = NeonCyan, fontWeight = FontWeight.SemiBold)
                    }
                }

                HorizontalDivider(color = CharcoalLine)

                // Body
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(PdfViewerBg),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        loading -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = NeonCyan)
                                Spacer(Modifier.height(12.dp))
                                Text("Preparing PDF…", color = OnDarkMuted, fontSize = 13.sp)
                            }
                        }

                        errorMessage != null -> {
                            Column(
                                modifier = Modifier
                                    .padding(24.dp)
                                    .border(1.dp, StatusDanger.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                    .background(CharcoalElevated, RoundedCornerShape(12.dp))
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = "Couldn't open PDF",
                                    color = StatusDanger,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = errorMessage.orEmpty(),
                                    color = OnDark,
                                    fontSize = 13.sp,
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (source is PdfSource.RemoteUrl && onDownloadInstead != null) {
                                        Button(
                                            onClick = {
                                                onDismiss()
                                                onDownloadInstead(source.url)
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = PdfViewerBg),
                                        ) {
                                            Text("Download instead")
                                        }
                                    }
                                    OutlinedButton(onClick = onDismiss) {
                                        Text("Close", color = OnDark)
                                    }
                                }
                            }
                        }

                        else -> {
                            val bmp = renderedBitmap
                            if (bmp != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "PDF page ${currentPage + 1}",
                                        contentScale = ContentScale.None,
                                        modifier = Modifier.border(1.dp, NeonCyan.copy(alpha = 0.35f)),
                                    )
                                }
                            }
                            if (renderingPage) {
                                CircularProgressIndicator(
                                    color = NeonMagenta,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }
                        }
                    }
                }

                // Bottom controls (only when PDF is loaded)
                if (!loading && errorMessage == null && pageCount > 0) {
                    HorizontalDivider(color = CharcoalLine)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CharcoalElevated)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            OutlinedButton(
                                onClick = { currentPage = PdfViewerLogic.clampPage(currentPage - 1, pageCount) },
                                enabled = currentPage > 0,
                            ) {
                                Text("Prev", color = if (currentPage > 0) NeonCyan else OnDarkMuted)
                            }

                            TextButton(onClick = { showJumpDialog = true }) {
                                Text(
                                    text = "Page ${currentPage + 1} / $pageCount",
                                    color = OnDark,
                                    fontWeight = FontWeight.Medium,
                                )
                            }

                            OutlinedButton(
                                onClick = { currentPage = PdfViewerLogic.clampPage(currentPage + 1, pageCount) },
                                enabled = currentPage < pageCount - 1,
                            ) {
                                Text("Next", color = if (currentPage < pageCount - 1) NeonCyan else OnDarkMuted)
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            TextButton(
                                onClick = { zoom = PdfViewerLogic.clampZoom(zoom - PdfViewerLogic.ZOOM_STEP) },
                                enabled = zoom > PdfViewerLogic.MIN_ZOOM,
                            ) {
                                Text("− Zoom", color = if (zoom > PdfViewerLogic.MIN_ZOOM) NeonCyan else OnDarkMuted)
                            }
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { zoom = 1.0f }) {
                                Text("Fit (${(zoom * 100).roundToInt()}%)", color = NeonMagenta)
                            }
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                onClick = { zoom = PdfViewerLogic.clampZoom(zoom + PdfViewerLogic.ZOOM_STEP) },
                                enabled = zoom < PdfViewerLogic.MAX_ZOOM,
                            ) {
                                Text("+ Zoom", color = if (zoom < PdfViewerLogic.MAX_ZOOM) NeonCyan else OnDarkMuted)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showJumpDialog && pageCount > 0) {
        var input by remember { mutableStateOf((currentPage + 1).toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            containerColor = CharcoalElevated,
            titleContentColor = NeonCyan,
            textContentColor = OnDark,
            title = { Text("Jump to page") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Page (1–$pageCount)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = input.toIntOrNull()
                        if (parsed != null) {
                            currentPage = PdfViewerLogic.clampPage(parsed - 1, pageCount)
                        }
                        showJumpDialog = false
                    },
                ) { Text("Go", color = NeonCyan) }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text("Cancel", color = OnDarkMuted) }
            },
        )
    }
}

/**
 * Confirmation dialog shown when a WebView download looks like a PDF so the user
 * can open it right inside Victorious Browser or download it normally.
 */
@Composable
fun PdfLinkChoiceDialog(
    url: String,
    fileName: String,
    onViewInBrowser: () -> Unit,
    onDownloadFile: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalElevated,
        titleContentColor = NeonCyan,
        textContentColor = OnDark,
        title = { Text("PDF document") },
        text = {
            Column {
                Text(
                    text = fileName,
                    color = OnDark,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Open this PDF right inside Victorious Browser (up to 25 MB, temporary cache deleted on close) or save it to Downloads.",
                    color = OnDarkMuted,
                    fontSize = 13.sp,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onViewInBrowser,
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = PdfViewerBg),
            ) {
                Text("View PDF")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDownloadFile) { Text("Download", color = NeonMagenta) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = OnDarkMuted) }
            }
        },
    )
}
