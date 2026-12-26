package com.victorious.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfViewerLogicTest {

    @Test
    fun detectsPdfByMimeTypeDispositionOrUrlPath() {
        assertTrue(PdfViewerLogic.isPdfMimeOrUrl("https://example.com/download?id=9", mimeType = "application/pdf"))
        assertTrue(PdfViewerLogic.isPdfMimeOrUrl("https://example.com/download?id=9", mimeType = "application/pdf; charset=binary"))
        assertTrue(PdfViewerLogic.isPdfMimeOrUrl("https://example.com/file", mimeType = "application/x-pdf"))
        assertTrue(
            PdfViewerLogic.isPdfMimeOrUrl(
                url = "https://example.com/export",
                mimeType = "application/octet-stream",
                contentDisposition = """attachment; filename="audit-report.PDF"""",
            ),
        )
        assertTrue(PdfViewerLogic.isPdfMimeOrUrl("https://example.com/docs/manual.pdf?token=abc#page=2"))
        assertTrue(PdfViewerLogic.isPdfMimeOrUrl("content://com.android.providers.downloads/document/report.pdf"))

        assertFalse(PdfViewerLogic.isPdfMimeOrUrl("https://example.com/docs/index.html", mimeType = "text/html"))
        assertFalse(PdfViewerLogic.isPdfMimeOrUrl("javascript:alert('a.pdf')"))
        assertFalse(PdfViewerLogic.isPdfMimeOrUrl(null, mimeType = null))
    }

    @Test
    fun extractsSafeFileNameFromDispositionOrUrl() {
        assertEquals(
            "quarterly_report.pdf",
            PdfViewerLogic.safeFileName(
                "https://example.com/dl?id=42",
                contentDisposition = """attachment; filename="quarterly_report.pdf"""",
            ),
        )
        assertEquals(
            "guide.pdf",
            PdfViewerLogic.safeFileName("https://example.com/path/to/guide.pdf?v=2"),
        )
        assertEquals(
            "document.pdf",
            PdfViewerLogic.safeFileName(""),
        )
        val sanitized = PdfViewerLogic.safeFileName(
            "https://example.com/a/b",
            contentDisposition = """attachment; filename="../evil:name?.pdf"""",
        )
        assertFalse(sanitized.contains('/'))
        assertFalse(sanitized.contains(':'))
        assertFalse(sanitized.contains('?'))
    }

    @Test
    fun clampsPagesAndZoomSafely() {
        assertEquals(0, PdfViewerLogic.clampPage(-5, 10))
        assertEquals(9, PdfViewerLogic.clampPage(99, 10))
        assertEquals(4, PdfViewerLogic.clampPage(4, 10))
        assertEquals(0, PdfViewerLogic.clampPage(2, 0))

        assertEquals(PdfViewerLogic.MIN_ZOOM, PdfViewerLogic.clampZoom(0.2f), 0.001f)
        assertEquals(PdfViewerLogic.MAX_ZOOM, PdfViewerLogic.clampZoom(8.0f), 0.001f)
        assertEquals(1.5f, PdfViewerLogic.clampZoom(1.5f), 0.001f)
        assertEquals(PdfViewerLogic.MIN_ZOOM, PdfViewerLogic.clampZoom(Float.NaN), 0.001f)
        assertEquals(PdfViewerLogic.MIN_ZOOM, PdfViewerLogic.clampZoom(Float.POSITIVE_INFINITY), 0.001f)
    }

    @Test
    fun computesRenderDimensionsWithinPixelBudget() {
        val (w1, h1) = PdfViewerLogic.computeRenderSize(
            pageWidthPts = 612,
            pageHeightPts = 792,
            targetWidthPx = 1000,
            zoom = 1.0f,
        )
        assertEquals(1000, w1)
        assertTrue(h1 in 1290..1298)
        assertTrue(w1.toLong() * h1.toLong() <= PdfViewerLogic.MAX_RENDER_PIXELS)

        val (w2, h2) = PdfViewerLogic.computeRenderSize(
            pageWidthPts = 612,
            pageHeightPts = 792,
            targetWidthPx = 3000,
            zoom = 3.0f,
            maxPixels = 2_000_000L,
        )
        assertTrue(w2.toLong() * h2.toLong() <= 2_000_000L)
        assertTrue(w2 >= 1 && h2 >= 1)
    }

    @Test
    fun validatesDownloadSizeMagicAndNetworkUrl() {
        assertTrue(PdfViewerLogic.validateSize(1L))
        assertTrue(PdfViewerLogic.validateSize(PdfViewerLogic.MAX_PDF_DOWNLOAD_BYTES))
        assertFalse(PdfViewerLogic.validateSize(0L))
        assertFalse(PdfViewerLogic.validateSize(-10L))
        assertFalse(PdfViewerLogic.validateSize(PdfViewerLogic.MAX_PDF_DOWNLOAD_BYTES + 1L))

        assertTrue(PdfViewerLogic.hasPdfMagic("%PDF-1.7\n".toByteArray()))
        assertFalse(PdfViewerLogic.hasPdfMagic("<html>login</html>".toByteArray()))
        assertFalse(PdfViewerLogic.hasPdfMagic("%PD".toByteArray()))

        assertTrue(PdfViewerLogic.isAllowedNetworkUrl("https://example.com/a.pdf"))
        assertTrue(PdfViewerLogic.isAllowedNetworkUrl("http://192.168.1.5:8080/report.pdf"))
        assertFalse(PdfViewerLogic.isAllowedNetworkUrl("file:///sdcard/a.pdf"))
        assertFalse(PdfViewerLogic.isAllowedNetworkUrl("javascript:void(0)"))
    }
}
