package com.victorious.browser.screenshot

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin helpers for page screenshots: output size / downscale, tiling,
 * crop ranges, file format choice and file names. No Android classes here so
 * everything is covered by plain JVM unit tests.
 */
object ScreenshotLogic {

    /** Tallest capture we keep, in output pixels. */
    const val MAX_OUTPUT_HEIGHT = 20_000

    /** Most pixels (width x height) we keep in one capture: 32 MP = 128 MB ARGB_8888. */
    const val MAX_OUTPUT_PIXELS = 32_000_000L

    /** Tallest single tile drawn at full resolution, in pixels. */
    const val MAX_TILE_HEIGHT = 4_096

    /** Captures taller than this (or bigger than [PNG_MAX_PIXELS]) are saved as JPEG. */
    const val PNG_MAX_HEIGHT = 4_096
    const val PNG_MAX_PIXELS = 8_000_000L

    /** Smallest kept part of a cropped image, as a fraction of its height. */
    const val MIN_CROP_FRACTION = 0.02f

    enum class Mode { VISIBLE, FULL_PAGE }

    /** Size of the finished image and the scale applied to the page pixels. */
    data class OutputSize(val width: Int, val height: Int, val scale: Float) {
        val downscaled: Boolean get() = scale < 0.999f
    }

    /**
     * Fit a capture of [srcWidth] x [srcHeight] page pixels under the height and
     * pixel caps, keeping the aspect ratio. Never scales up.
     */
    fun outputSize(
        srcWidth: Int,
        srcHeight: Int,
        maxHeight: Int = MAX_OUTPUT_HEIGHT,
        maxPixels: Long = MAX_OUTPUT_PIXELS,
    ): OutputSize {
        val w = max(1, srcWidth)
        val h = max(1, srcHeight)
        var scale = 1.0
        if (h > maxHeight) scale = min(scale, maxHeight.toDouble() / h)
        val pixels = w.toDouble() * h.toDouble()
        if (pixels > maxPixels) scale = min(scale, sqrt(maxPixels.toDouble() / pixels))
        if (scale >= 1.0) return OutputSize(w, h, 1f)
        var ow = max(1, floor(w * scale).toInt())
        var oh = max(1, floor(h * scale).toInt())
        // Rounding guard: stay inside both caps.
        while (oh > maxHeight || ow.toLong() * oh.toLong() > maxPixels) {
            if (oh > 1) oh-- else ow = max(1, ow - 1)
            if (ow == 1 && oh == 1) break
        }
        return OutputSize(ow, oh, (oh.toDouble() / h).toFloat())
    }

    /** One vertical slice of the page, in page pixels, and where it lands in the output. */
    data class Tile(
        val index: Int,
        val srcTop: Int,
        val srcHeight: Int,
        val dstTop: Int,
        val dstHeight: Int,
    ) {
        val srcBottom: Int get() = srcTop + srcHeight
    }

    /**
     * Split a page [srcHeight] pixels tall into tiles of at most [maxTileHeight]
     * pixels, and map each tile onto the output of [dstHeight] pixels. The tiles
     * cover the page exactly once, and the output rows exactly once.
     */
    fun tiles(srcHeight: Int, dstHeight: Int, maxTileHeight: Int = MAX_TILE_HEIGHT): List<Tile> {
        val sh = max(1, srcHeight)
        val dh = max(1, dstHeight)
        val tileH = max(1, maxTileHeight)
        val count = ceil(sh.toDouble() / tileH).toInt()
        val out = ArrayList<Tile>(count)
        for (i in 0 until count) {
            val top = i * tileH
            val bottom = min(sh, top + tileH)
            val dTop = Math.round(top.toDouble() * dh / sh).toInt().coerceIn(0, dh)
            val dBottom = if (i == count - 1) dh else Math.round(bottom.toDouble() * dh / sh).toInt().coerceIn(0, dh)
            out += Tile(i, top, bottom - top, dTop, max(0, dBottom - dTop))
        }
        return out
    }

    /**
     * Scroll positions (page pixels) for scroll-and-stitch: each step moves by one
     * viewport, and the last step is aligned to the bottom of the page.
     */
    fun scrollStops(pageHeight: Int, viewportHeight: Int): List<Int> {
        val vp = max(1, viewportHeight)
        val ph = max(vp, pageHeight)
        if (ph <= vp) return listOf(0)
        val stops = ArrayList<Int>()
        var y = 0
        while (y + vp < ph) {
            stops += y
            y += vp
        }
        stops += ph - vp
        return stops
    }

    /** Kept vertical range of an image, in pixels: [top, bottom). */
    data class CropRange(val top: Int, val bottom: Int) {
        val height: Int get() = bottom - top
    }

    /**
     * Turn crop handle positions (fractions 0..1 from the top) into a pixel range,
     * keeping at least [MIN_CROP_FRACTION] of the height.
     */
    fun cropRange(imageHeight: Int, topFraction: Float, bottomFraction: Float): CropRange {
        val h = max(1, imageHeight)
        var t = topFraction.coerceIn(0f, 1f)
        var b = bottomFraction.coerceIn(0f, 1f)
        if (b < t) {
            val tmp = t; t = b; b = tmp
        }
        val minSpan = min(1f, MIN_CROP_FRACTION)
        if (b - t < minSpan) {
            if (t + minSpan <= 1f) b = t + minSpan else { b = 1f; t = 1f - minSpan }
        }
        val top = floor(t * h).toInt().coerceIn(0, h - 1)
        val bottom = ceil(b * h).toInt().coerceIn(top + 1, h)
        return CropRange(top, bottom)
    }

    enum class Format(val extension: String, val mimeType: String) {
        PNG("png", "image/png"),
        JPEG("jpg", "image/jpeg"),
    }

    /** PNG for small captures (sharp text), JPEG for very tall or very large ones. */
    fun chooseFormat(width: Int, height: Int): Format {
        val pixels = max(1, width).toLong() * max(1, height).toLong()
        return if (height > PNG_MAX_HEIGHT || pixels > PNG_MAX_PIXELS) Format.JPEG else Format.PNG
    }

    /** Make a host safe for a file name: lowercase, only letters, digits, dot, dash. */
    fun sanitizeHost(host: String?): String {
        val raw = host?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val cleaned = raw
            .removePrefix("[").removeSuffix("]")
            .replace(Regex("[^a-z0-9.-]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '.', '-')
            .take(60)
            .trim('_', '.', '-')
        return cleaned.ifEmpty { "page" }
    }

    /** e.g. victorious-example.com-20261227-234501-full.jpg */
    fun fileName(
        host: String?,
        timestampMs: Long,
        mode: Mode,
        format: Format,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply { this.timeZone = timeZone }
            .format(Date(timestampMs))
        val kind = if (mode == Mode.FULL_PAGE) "full" else "visible"
        return "victorious-" + sanitizeHost(host) + "-" + stamp + "-" + kind + "." + format.extension
    }

    /** True when the page can't be captured: blank, the new-tab page, or no page at all. */
    fun isBlankPage(url: String?, newTabUrl: String = "victorious://newtab"): Boolean {
        val u = url?.trim().orEmpty()
        return u.isEmpty() ||
            u.equals("about:blank", ignoreCase = true) ||
            u.equals(newTabUrl, ignoreCase = true)
    }

    /** Private tabs must confirm before a screenshot is saved or shared. */
    fun needsPrivateConfirmation(isPrivateTab: Boolean): Boolean = isPrivateTab
}
