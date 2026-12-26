package com.victorious.browser.browser

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.net.URI

/** Classification of decoded QR code text for safe user confirmation before any action. */
enum class QrContentKind {
    /** Valid http:// or https:// URL with a non-empty host. */
    SAFE_URL,
    /** Arbitrary non-URL text (can be searched or copied). */
    PLAIN_TEXT,
    /** Dangerous scheme (javascript:, data:, file:, intent:, etc.) — blocked from auto-opening. */
    BLOCKED_SCHEME,
}

data class QrScanResult(
    val raw: String,
    val kind: QrContentKind,
    val blockedScheme: String? = null,
)

/**
 * Pure QR decoding and URL-safety classification logic (ZXing Core, Apache-2.0, zero Play Services).
 */
object QrScannerLogic {

    private val BLOCKED_SCHEMES = listOf(
        "javascript",
        "data",
        "file",
        "intent",
        "content",
        "blob",
        "vbscript",
    )

    private val decodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )

    /**
     * Classifies decoded QR text into [QrContentKind.SAFE_URL], [QrContentKind.BLOCKED_SCHEME],
     * or [QrContentKind.PLAIN_TEXT]. Returns null if [rawText] is blank.
     */
    fun classify(rawText: String): QrScanResult? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        // Strip leading/embedded ASCII control characters when inspecting the scheme so
        // obfuscated payloads like "java\nscript:alert(1)" are still caught.
        val schemeCheck = trimmed.filter { it.code >= 0x20 }.lowercase()
        for (scheme in BLOCKED_SCHEMES) {
            if (schemeCheck.startsWith("$scheme:")) {
                return QrScanResult(
                    raw = trimmed,
                    kind = QrContentKind.BLOCKED_SCHEME,
                    blockedScheme = scheme,
                )
            }
        }

        val lower = trimmed.lowercase()
        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            val host = runCatching { URI(trimmed).host }.getOrNull()
            if (!host.isNullOrBlank()) {
                return QrScanResult(raw = trimmed, kind = QrContentKind.SAFE_URL)
            }
        }

        return QrScanResult(raw = trimmed, kind = QrContentKind.PLAIN_TEXT)
    }

    /**
     * Decodes a QR code from a tightly packed [width] x [height] grayscale/Y-plane byte array
     * using ZXing [MultiFormatReader]. Returns null when no QR code is found.
     */
    fun decodeLuminance(luminance: ByteArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || luminance.size < width * height) return null
        val source = PlanarYUVLuminanceSource(
            luminance,
            width,
            height,
            0,
            0,
            width,
            height,
            false,
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader().apply { setHints(decodeHints) }
        return try {
            reader.decodeWithState(bitmap).text
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }

    /**
     * Copies a Y-plane buffer with arbitrary [rowStride] / [pixelStride] into a tightly packed
     * [width] x [height] luminance array for [decodeLuminance].
     */
    fun copyTightLuminance(
        plane: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
    ): ByteArray {
        if (rowStride == width && pixelStride == 1 && plane.size >= width * height) {
            return plane
        }
        val out = ByteArray(width * height)
        var dst = 0
        for (row in 0 until height) {
            val rowStart = row * rowStride
            if (pixelStride == 1) {
                val len = minOf(width, plane.size - rowStart).coerceAtLeast(0)
                if (len > 0) System.arraycopy(plane, rowStart, out, dst, len)
                dst += width
            } else {
                for (col in 0 until width) {
                    val idx = rowStart + col * pixelStride
                    out[dst++] = if (idx in plane.indices) plane[idx] else 0
                }
            }
        }
        return out
    }
}
