package com.victorious.browser.screenshot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws this app's own WebView into a bitmap. No MediaProjection and no screen
 * recording permission: only the page inside our WebView is captured.
 *
 * Full page: the WebView is drawn in vertical tiles at full content height
 * (works when [enableWholeDocumentDraw] ran before the first WebView existed),
 * and the result is checked against the real bottom of the page. If the check
 * fails, the page is scrolled step by step and the visible parts are stitched.
 * Must be called on the main thread.
 */
object PageScreenshotCapture {

    @Volatile
    var wholeDocumentDrawEnabled: Boolean = false
        private set

    /** Call once from Application.onCreate, before any WebView is created. */
    fun enableWholeDocumentDraw() {
        try {
            WebView.enableSlowWholeDocumentDraw()
            wholeDocumentDrawEnabled = true
        } catch (t: Throwable) {
            wholeDocumentDrawEnabled = false
        }
    }

    class Result(val bitmap: Bitmap, val downscaled: Boolean, val usedStitch: Boolean)

    /** Visible area only. */
    fun captureVisible(wv: WebView): Result? {
        val w = wv.width
        val h = wv.height
        if (w <= 0 || h <= 0) return null
        val size = ScreenshotLogic.outputSize(w, h)
        return try {
            val bmp = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.scale(size.scale, size.scale)
            wv.draw(canvas)
            Result(bmp, size.downscaled, usedStitch = false)
        } catch (t: Throwable) {
            null
        }
    }

    /** Full scrollable page, with progress (0..1) and coroutine cancellation. */
    suspend fun captureFullPage(wv: WebView, onProgress: (Float) -> Unit): Result? = withContext(Dispatchers.Main) {
        val viewW = wv.width
        val viewH = wv.height
        if (viewW <= 0 || viewH <= 0) return@withContext null
        // contentHeight is in CSS px; multiply by the scale to get view pixels.
        // scrollY / scrollTo and the drawn bitmap are in view pixels.
        @Suppress("DEPRECATION")
        val scale = wv.scale.takeIf { it > 0f } ?: 1f
        val contentPx = (wv.contentHeight * scale).roundToInt()
        val pageH = max(viewH, contentPx)
        val size = ScreenshotLogic.outputSize(viewW, pageH)
        val originalScrollX = wv.scrollX
        val originalScrollY = wv.scrollY
        try {
            onProgress(0f)
            var usedStitch = false
            var out: Bitmap? = null
            if (pageH <= viewH) {
                out = captureVisible(wv)?.bitmap
            } else {
                if (wholeDocumentDrawEnabled) {
                    out = drawWholeDocument(wv, viewW, pageH, size, onProgress)
                    if (out != null && !verifyBottom(wv, out, viewW, viewH, pageH, size)) {
                        out.recycle()
                        out = null
                    }
                }
                if (out == null) {
                    usedStitch = true
                    out = scrollAndStitch(wv, viewW, viewH, pageH, size, onProgress)
                }
            }
            onProgress(1f)
            out?.let { Result(it, size.downscaled, usedStitch) }
        } finally {
            wv.scrollTo(originalScrollX, originalScrollY)
        }
    }

    private suspend fun drawWholeDocument(
        wv: WebView,
        viewW: Int,
        pageH: Int,
        size: ScreenshotLogic.OutputSize,
        onProgress: (Float) -> Unit,
    ): Bitmap? {
        wv.scrollTo(0, 0)
        awaitFrame(wv)
        val tiles = ScreenshotLogic.tiles(pageH, size.height)
        val output = try {
            Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        } catch (t: Throwable) {
            return null
        }
        val outCanvas = Canvas(output)
        try {
            for (tile in tiles) {
                coroutineContext.ensureActive()
                if (tile.dstHeight <= 0) continue
                val piece = Bitmap.createBitmap(viewW, tile.srcHeight, Bitmap.Config.ARGB_8888)
                try {
                    val c = Canvas(piece)
                    c.translate(0f, -tile.srcTop.toFloat())
                    wv.draw(c)
                    outCanvas.drawBitmap(
                        piece,
                        Rect(0, 0, viewW, tile.srcHeight),
                        Rect(0, tile.dstTop, size.width, tile.dstTop + tile.dstHeight),
                        null,
                    )
                } finally {
                    piece.recycle()
                }
                onProgress(0.9f * tile.srcBottom / pageH)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            output.recycle()
            throw e
        } catch (t: Throwable) {
            output.recycle()
            return null
        }
        return output
    }

    /**
     * Scroll to the bottom and compare the visible bottom of the page with the
     * bottom of [candidate]. If the whole-document draw only painted the visible
     * part, the two differ and we fall back to stitching.
     */
    private suspend fun verifyBottom(
        wv: WebView,
        candidate: Bitmap,
        viewW: Int,
        viewH: Int,
        pageH: Int,
        size: ScreenshotLogic.OutputSize,
    ): Boolean {
        val maxScroll = max(0, pageH - viewH)
        wv.scrollTo(0, maxScroll)
        awaitFrame(wv)
        val actualScroll = wv.scrollY
        val bottomView = captureViewport(wv) ?: return false
        return try {
            val bandH = min(viewH, 240)
            val bandTopInView = viewH - bandH
            val pageTop = actualScroll + bandTopInView
            val dstTop = (pageTop.toDouble() * size.height / pageH).roundToInt().coerceIn(0, size.height - 1)
            val dstBottom = ((pageTop + bandH).toDouble() * size.height / pageH).roundToInt().coerceIn(dstTop + 1, size.height)
            val a = Bitmap.createBitmap(candidate, 0, dstTop, candidate.width, dstBottom - dstTop)
            val b = Bitmap.createBitmap(bottomView, 0, bandTopInView, bottomView.width, bandH)
            try {
                similarity(a, b) >= 0.97
            } finally {
                a.recycle()
                b.recycle()
            }
        } catch (t: Throwable) {
            false
        } finally {
            bottomView.recycle()
        }
    }

    private suspend fun scrollAndStitch(
        wv: WebView,
        viewW: Int,
        viewH: Int,
        pageH: Int,
        size: ScreenshotLogic.OutputSize,
        onProgress: (Float) -> Unit,
    ): Bitmap? {
        val output = try {
            Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        } catch (t: Throwable) {
            return null
        }
        val canvas = Canvas(output)
        val stops = ScreenshotLogic.scrollStops(pageH, viewH)
        var coveredTo = 0
        try {
            for ((i, stop) in stops.withIndex()) {
                coroutineContext.ensureActive()
                wv.scrollTo(0, stop)
                awaitFrame(wv)
                val actual = wv.scrollY.coerceIn(0, pageH)
                val view = captureViewport(wv) ?: continue
                try {
                    // Only paint the part not already covered by the previous step.
                    val from = max(coveredTo, actual)
                    val to = min(pageH, actual + viewH)
                    if (to > from) {
                        val srcTop = (from - actual).coerceIn(0, view.height - 1)
                        val srcBottom = (to - actual).coerceIn(srcTop + 1, view.height)
                        val dstTop = (from.toDouble() * size.height / pageH).roundToInt().coerceIn(0, size.height)
                        val dstBottom = if (i == stops.lastIndex && to >= pageH - 1) size.height
                        else (to.toDouble() * size.height / pageH).roundToInt().coerceIn(dstTop, size.height)
                        canvas.drawBitmap(
                            view,
                            Rect(0, srcTop, view.width, srcBottom),
                            Rect(0, dstTop, size.width, dstBottom),
                            null,
                        )
                        coveredTo = to
                    }
                } finally {
                    view.recycle()
                }
                onProgress(0.95f * (i + 1) / stops.size)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            output.recycle()
            throw e
        } catch (t: Throwable) {
            output.recycle()
            return null
        }
        return output
    }

    private fun captureViewport(wv: WebView): Bitmap? {
        return try {
            val bmp = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
            wv.draw(Canvas(bmp))
            bmp
        } catch (t: Throwable) {
            null
        }
    }

    /** Wait until the WebView has drawn its current state, with a timeout. */
    private suspend fun awaitFrame(wv: WebView) {
        withTimeoutOrNull(1_500) {
            suspendCancellableCoroutine<Unit> { cont ->
                try {
                    wv.postVisualStateCallback(
                        System.nanoTime(),
                        object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (cont.isActive) cont.resume(Unit)
                            }
                        },
                    )
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        }
        // Give lazy-loaded images a moment to paint.
        kotlinx.coroutines.delay(120)
    }

    /** Fraction of sampled pixels that are close in colour (0..1). */
    internal fun similarity(a: Bitmap, b: Bitmap): Double {
        val w = 32
        val h = 32
        val sa = Bitmap.createScaledBitmap(a, w, h, true)
        val sb = Bitmap.createScaledBitmap(b, w, h, true)
        try {
            var close = 0
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val pa = sa.getPixel(x, y)
                    val pb = sb.getPixel(x, y)
                    val d = abs(((pa shr 16) and 0xFF) - ((pb shr 16) and 0xFF)) +
                        abs(((pa shr 8) and 0xFF) - ((pb shr 8) and 0xFF)) +
                        abs((pa and 0xFF) - (pb and 0xFF))
                    if (d < 60) close++
                }
            }
            return close.toDouble() / (w * h)
        } finally {
            if (sa !== a) sa.recycle()
            if (sb !== b) sb.recycle()
        }
    }
}
