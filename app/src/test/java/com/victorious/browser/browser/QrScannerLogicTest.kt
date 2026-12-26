package com.victorious.browser.browser

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrScannerLogicTest {

    @Test
    fun classifyAcceptsHttpsAndHttpUrls() {
        val https = QrScannerLogic.classify("  https://example.com/path?a=1  ")
        assertNotNull(https)
        assertEquals(QrContentKind.SAFE_URL, https!!.kind)
        assertEquals("https://example.com/path?a=1", https.raw)

        val http = QrScannerLogic.classify("http://100.64.0.1:8080/panel")
        assertNotNull(http)
        assertEquals(QrContentKind.SAFE_URL, http!!.kind)
        assertEquals("http://100.64.0.1:8080/panel", http.raw)
    }

    @Test
    fun classifyBlocksUnsafeSchemesIncludingObfuscation() {
        val cases = listOf(
            "javascript:alert(1)" to "javascript",
            "JAVASCRIPT:void(0)" to "javascript",
            "java\nscript:alert(1)" to "javascript",
            "data:text/html,<script>alert(1)</script>" to "data",
            "file:///etc/hosts" to "file",
            "intent://scan/#Intent;scheme=zxing;end" to "intent",
            "content://com.example.provider/secret" to "content",
        )
        for ((payload, expectedScheme) in cases) {
            val res = QrScannerLogic.classify(payload)
            assertNotNull("Expected classification for $payload", res)
            assertEquals("Expected BLOCKED_SCHEME for $payload", QrContentKind.BLOCKED_SCHEME, res!!.kind)
            assertEquals(expectedScheme, res.blockedScheme)
        }
    }

    @Test
    fun classifyTreatsPlainTextAndBlankAppropriately() {
        assertNull(QrScannerLogic.classify(""))
        assertNull(QrScannerLogic.classify("   \n\t  "))

        val plain = QrScannerLogic.classify("  WIFI:T:WPA;S:LabNet;P:pass;;  ")
        assertNotNull(plain)
        assertEquals(QrContentKind.PLAIN_TEXT, plain!!.kind)
        assertEquals("WIFI:T:WPA;S:LabNet;P:pass;;", plain.raw)

        // http:// with no host falls back to PLAIN_TEXT rather than SAFE_URL
        val noHost = QrScannerLogic.classify("https://")
        assertNotNull(noHost)
        assertEquals(QrContentKind.PLAIN_TEXT, noHost!!.kind)
    }

    @Test
    fun decodeLuminanceDecodesRealSyntheticQrCode() {
        val expected = "https://victorious.example/qr-verify?id=42"
        val size = 240
        val matrix = QRCodeWriter().encode(expected, BarcodeFormat.QR_CODE, size, size)
        val luminance = ByteArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                // Black modules = 0, white quiet zone / background = 0xFF
                luminance[y * size + x] = if (matrix[x, y]) 0x00.toByte() else 0xFF.toByte()
            }
        }
        val decoded = QrScannerLogic.decodeLuminance(luminance, size, size)
        assertEquals(expected, decoded)
    }

    @Test
    fun copyTightLuminanceHandlesPaddedRowStride() {
        val width = 4
        val height = 2
        val rowStride = 6
        val padded = byteArrayOf(
            1, 2, 3, 4, 99, 99,
            5, 6, 7, 8, 99, 99,
        )
        val tight = QrScannerLogic.copyTightLuminance(padded, width, height, rowStride, pixelStride = 1)
        assertEquals(listOf<Byte>(1, 2, 3, 4, 5, 6, 7, 8), tight.toList())
    }
}
