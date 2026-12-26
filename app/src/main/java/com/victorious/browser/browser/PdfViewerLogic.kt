package com.victorious.browser.browser

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

/**
 * Pure logic for the built-in PDF viewer (zero external dependencies).
 *
 * Uses Android's built-in PdfRenderer in the UI layer; this file handles
 * PDF detection, filename sanitizing, page/zoom/render-size clamping, and
 * bounded HTTP(S) downloading into the app's private cache directory.
 */
object PdfViewerLogic {

    const val MAX_PDF_DOWNLOAD_BYTES: Long = 25L * 1024L * 1024L
    const val MAX_RENDER_PIXELS: Long = 4_000_000L
    const val MIN_ZOOM: Float = 1.0f
    const val MAX_ZOOM: Float = 3.0f
    const val ZOOM_STEP: Float = 0.25f
    const val CONNECT_TIMEOUT_MS: Int = 10_000
    const val READ_TIMEOUT_MS: Int = 20_000
    const val MAX_REDIRECTS: Int = 5

    private val PDF_MAGIC = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D) // "%PDF-"
    private val DISPOSITION_FILENAME_REGEX = Regex(
        """filename\*?=(?:UTF-8''|utf-8'')?"?([^";\r\n]+)"?""",
        RegexOption.IGNORE_CASE,
    )

    sealed class DownloadResult {
        data class Success(val file: File, val fileName: String, val bytes: Long) : DownloadResult()
        data class Error(val message: String) : DownloadResult()
    }

    /**
     * Returns true if the MIME type, Content-Disposition filename, or URL path
     * indicates a PDF document.
     */
    fun isPdfMimeOrUrl(
        url: String?,
        mimeType: String? = null,
        contentDisposition: String? = null,
    ): Boolean {
        val cleanMime = mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
        if (cleanMime == "application/pdf" || cleanMime == "application/x-pdf") {
            return true
        }

        if (!contentDisposition.isNullOrBlank()) {
            val match = DISPOSITION_FILENAME_REGEX.find(contentDisposition)
            val dispName = match?.groupValues?.getOrNull(1)?.trim()?.lowercase(Locale.ROOT)
            if (dispName != null && dispName.endsWith(".pdf")) {
                return true
            }
        }

        val trimmedUrl = url?.trim().orEmpty()
        if (trimmedUrl.isEmpty()) return false
        val scheme = trimmedUrl.substringBefore(':', "").lowercase(Locale.ROOT)
        if (scheme !in setOf("http", "https", "file", "content")) return false

        val path = try {
            URI(trimmedUrl).path.orEmpty()
        } catch (_: Throwable) {
            trimmedUrl.substringBefore('#').substringBefore('?')
        }.lowercase(Locale.ROOT)

        return path.endsWith(".pdf")
    }

    /** Extracts a safe display filename for the PDF header bar. */
    fun safeFileName(
        url: String?,
        contentDisposition: String? = null,
        fallback: String = "document.pdf",
    ): String {
        val fromDisposition = contentDisposition?.let { cd ->
            DISPOSITION_FILENAME_REGEX.find(cd)?.groupValues?.getOrNull(1)?.trim()
        }
        val fromUrl = url?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            val path = try {
                URI(raw).path.orEmpty()
            } catch (_: Throwable) {
                raw.substringBefore('#').substringBefore('?')
            }
            path.substringAfterLast('/').takeIf { it.isNotBlank() }
        }

        val candidate = (fromDisposition ?: fromUrl ?: fallback)
            .replace(Regex("""[/\\:*?"<>|\r\n\t]"""), "_")
            .trim()
            .take(80)

        return if (candidate.isEmpty()) fallback else candidate
    }

    /** Clamps [index] into valid 0-based page bounds for [pageCount]. */
    fun clampPage(index: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 0
        return index.coerceIn(0, pageCount - 1)
    }

    /** Clamps zoom into [MIN_ZOOM]..[MAX_ZOOM], replacing NaN/Infinite with 1.0f. */
    fun clampZoom(zoom: Float): Float {
        if (!zoom.isFinite()) return MIN_ZOOM
        return zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    /**
     * Computes scaled bitmap dimensions for a PDF page while preserving aspect
     * ratio and respecting [maxPixels] so large pages never OOM.
     */
    fun computeRenderSize(
        pageWidthPts: Int,
        pageHeightPts: Int,
        targetWidthPx: Int,
        zoom: Float,
        maxPixels: Long = MAX_RENDER_PIXELS,
    ): Pair<Int, Int> {
        val pw = pageWidthPts.coerceAtLeast(1)
        val ph = pageHeightPts.coerceAtLeast(1)
        val baseW = targetWidthPx.coerceAtLeast(1)
        val safeZoom = clampZoom(zoom)

        var desiredW = (baseW * safeZoom).toDouble()
        var desiredH = desiredW * (ph.toDouble() / pw.toDouble())

        val pixels = desiredW * desiredH
        val budget = maxPixels.coerceAtLeast(1L).toDouble()
        if (pixels > budget) {
            val scale = kotlin.math.sqrt(budget / pixels)
            desiredW *= scale
            desiredH *= scale
        }

        return desiredW.toInt().coerceAtLeast(1) to desiredH.toInt().coerceAtLeast(1)
    }

    /** Returns true when [bytes] is positive and does not exceed [maxBytes]. */
    fun validateSize(bytes: Long, maxBytes: Long = MAX_PDF_DOWNLOAD_BYTES): Boolean =
        bytes in 1L..maxBytes

    /** Returns true if [header] begins with the standard "%PDF-" magic bytes. */
    fun hasPdfMagic(header: ByteArray, length: Int = header.size): Boolean {
        if (length < PDF_MAGIC.size) return false
        for (i in PDF_MAGIC.indices) {
            if (header[i] != PDF_MAGIC[i]) return false
        }
        return true
    }

    /** Returns true only for http:// or https:// URLs with a non-blank host. */
    fun isAllowedNetworkUrl(rawUrl: String): Boolean {
        return try {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Downloads a remote HTTP(S) PDF into [cacheDir]/pdf_viewer with a strict
     * 25 MB size cap, manual redirect validation (http/https only), and magic-byte
     * verification. Caller is responsible for deleting the returned file on close.
     */
    fun downloadPdfToCache(
        url: String,
        cacheDir: File,
        userAgent: String? = null,
        cookies: String? = null,
        maxBytes: Long = MAX_PDF_DOWNLOAD_BYTES,
    ): DownloadResult {
        var currentUrl = url.trim()
        if (!isAllowedNetworkUrl(currentUrl)) {
            return DownloadResult.Error("Only http:// and https:// PDF links can be opened.")
        }

        val pdfDir = File(cacheDir, "pdf_viewer").apply { mkdirs() }
        val tempFile = File(pdfDir, "view_${System.currentTimeMillis()}_${(0..9999).random()}.pdf")

        var conn: HttpURLConnection? = null
        try {
            var redirects = 0
            while (true) {
                if (!isAllowedNetworkUrl(currentUrl)) {
                    return DownloadResult.Error("Blocked redirect to a non-web URL.")
                }
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/pdf, */*;q=0.5")
                    if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                    if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
                }
                conn = c
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    if (loc.isNullOrBlank()) {
                        return DownloadResult.Error("Server sent an empty redirect.")
                    }
                    if (++redirects > MAX_REDIRECTS) {
                        return DownloadResult.Error("Too many redirects while loading PDF.")
                    }
                    currentUrl = URI(currentUrl).resolve(loc).toString()
                    continue
                }
                if (code !in 200..299) {
                    return DownloadResult.Error("Server returned HTTP $code.")
                }

                val declaredLength = c.contentLengthLong
                if (declaredLength > maxBytes) {
                    val mb = maxBytes / (1024L * 1024L)
                    return DownloadResult.Error("PDF is larger than the $mb MB in-browser viewer limit. Use Download instead.")
                }

                val disposition = c.getHeaderField("Content-Disposition")
                val fileName = safeFileName(currentUrl, disposition)

                var totalBytes = 0L
                val magicBuf = ByteArray(PDF_MAGIC.size)
                var magicRead = 0

                c.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            if (magicRead < PDF_MAGIC.size) {
                                val take = minOf(n, PDF_MAGIC.size - magicRead)
                                System.arraycopy(buf, 0, magicBuf, magicRead, take)
                                magicRead += take
                            }
                            totalBytes += n
                            if (totalBytes > maxBytes) {
                                tempFile.delete()
                                val mb = maxBytes / (1024L * 1024L)
                                return DownloadResult.Error("PDF exceeded the $mb MB in-browser viewer limit. Use Download instead.")
                            }
                            output.write(buf, 0, n)
                        }
                    }
                }

                if (totalBytes <= 0L) {
                    tempFile.delete()
                    return DownloadResult.Error("The PDF file was empty.")
                }
                if (!hasPdfMagic(magicBuf, magicRead)) {
                    tempFile.delete()
                    return DownloadResult.Error("This link did not return a valid PDF document (the site may require sign-in).")
                }

                return DownloadResult.Success(tempFile, fileName, totalBytes)
            }
        } catch (t: Throwable) {
            tempFile.delete()
            return DownloadResult.Error("Could not load PDF: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }
}
