package com.victorious.browser.screenshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ScreenshotLogicTest {

    @Test fun smallCaptureKeepsItsSize() {
        val s = ScreenshotLogic.outputSize(1080, 2400)
        assertEquals(1080, s.width)
        assertEquals(2400, s.height)
        assertEquals(1f, s.scale, 0f)
        assertFalse(s.downscaled)
    }

    @Test fun tallCaptureIsCappedAtMaxHeight() {
        val s = ScreenshotLogic.outputSize(1080, 50_000)
        assertEquals(ScreenshotLogic.MAX_OUTPUT_HEIGHT, s.height)
        assertEquals(432, s.width)
        assertTrue(s.downscaled)
    }

    @Test fun wideCaptureIsCappedByPixelCount() {
        // 4000 x 10000 = 40 MP, over the 32 MP cap, height under 20,000.
        val s = ScreenshotLogic.outputSize(4000, 10_000)
        assertTrue(s.width.toLong() * s.height.toLong() <= ScreenshotLogic.MAX_OUTPUT_PIXELS)
        assertTrue(s.height <= ScreenshotLogic.MAX_OUTPUT_HEIGHT)
        assertTrue(s.downscaled)
        // Aspect ratio kept within rounding.
        assertEquals(0.4, s.width.toDouble() / s.height, 0.01)
    }

    @Test fun customCapsAndBadInputs() {
        val s = ScreenshotLogic.outputSize(100, 1000, maxHeight = 500, maxPixels = 1_000_000)
        assertEquals(500, s.height)
        assertEquals(50, s.width)
        val z = ScreenshotLogic.outputSize(0, -5)
        assertEquals(1, z.width)
        assertEquals(1, z.height)
    }

    @Test fun tilesCoverPageAndOutputExactlyOnce() {
        val tiles = ScreenshotLogic.tiles(10_000, 10_000, 4_096)
        assertEquals(3, tiles.size)
        assertEquals(0, tiles.first().srcTop)
        assertEquals(10_000, tiles.last().srcBottom)
        for (i in 1 until tiles.size) {
            assertEquals(tiles[i - 1].srcBottom, tiles[i].srcTop)
            assertEquals(tiles[i - 1].dstTop + tiles[i - 1].dstHeight, tiles[i].dstTop)
        }
        assertEquals(10_000, tiles.sumOf { it.dstHeight })
        assertTrue(tiles.all { it.srcHeight <= 4_096 })
    }

    @Test fun tilesMapOntoDownscaledOutput() {
        val tiles = ScreenshotLogic.tiles(50_000, 20_000, 4_096)
        assertEquals(13, tiles.size)
        assertEquals(0, tiles.first().dstTop)
        assertEquals(20_000, tiles.last().dstTop + tiles.last().dstHeight)
        assertEquals(20_000, tiles.sumOf { it.dstHeight })
        for (i in 1 until tiles.size) {
            assertEquals(tiles[i - 1].dstTop + tiles[i - 1].dstHeight, tiles[i].dstTop)
        }
    }

    @Test fun singleTileForShortPage() {
        val tiles = ScreenshotLogic.tiles(800, 800)
        assertEquals(1, tiles.size)
        assertEquals(800, tiles[0].dstHeight)
    }

    @Test fun scrollStopsEndAtBottom() {
        assertEquals(listOf(0), ScreenshotLogic.scrollStops(1000, 2000))
        assertEquals(listOf(0, 2000, 3000), ScreenshotLogic.scrollStops(5000, 2000))
        assertEquals(listOf(0, 2000, 4000), ScreenshotLogic.scrollStops(6000, 2000))
    }

    @Test fun cropRangeFromHandles() {
        assertEquals(ScreenshotLogic.CropRange(0, 1000), ScreenshotLogic.cropRange(1000, 0f, 1f))
        assertEquals(ScreenshotLogic.CropRange(100, 900), ScreenshotLogic.cropRange(1000, 0.1f, 0.9f))
        // Swapped handles are put back in order.
        assertEquals(ScreenshotLogic.CropRange(200, 800), ScreenshotLogic.cropRange(1000, 0.8f, 0.2f))
        // Too small a crop keeps a minimum slice.
        val tiny = ScreenshotLogic.cropRange(1000, 0.5f, 0.5f)
        assertTrue(tiny.height >= 20)
        val out = ScreenshotLogic.cropRange(1000, -1f, 2f)
        assertEquals(ScreenshotLogic.CropRange(0, 1000), out)
    }

    @Test fun formatChoice() {
        assertEquals(ScreenshotLogic.Format.PNG, ScreenshotLogic.chooseFormat(1080, 2400))
        assertEquals(ScreenshotLogic.Format.PNG, ScreenshotLogic.chooseFormat(1080, 4096))
        assertEquals(ScreenshotLogic.Format.JPEG, ScreenshotLogic.chooseFormat(1080, 4097))
        assertEquals(ScreenshotLogic.Format.JPEG, ScreenshotLogic.chooseFormat(4000, 3000))
        assertEquals("image/jpeg", ScreenshotLogic.Format.JPEG.mimeType)
        assertEquals("png", ScreenshotLogic.Format.PNG.extension)
    }

    @Test fun hostSanitizing() {
        assertEquals("example.com", ScreenshotLogic.sanitizeHost("Example.COM"))
        assertEquals("sub.example.co.uk", ScreenshotLogic.sanitizeHost("sub.example.co.uk"))
        assertEquals("weird_host", ScreenshotLogic.sanitizeHost("weird host/../"))
        assertEquals("2001_db8_1", ScreenshotLogic.sanitizeHost("[2001:db8::1]"))
        assertEquals("page", ScreenshotLogic.sanitizeHost(null))
        assertEquals("page", ScreenshotLogic.sanitizeHost(""))
        assertEquals("page", ScreenshotLogic.sanitizeHost("///"))
        assertTrue(ScreenshotLogic.sanitizeHost("a".repeat(200)).length <= 60)
    }

    @Test fun fileNames() {
        val utc = TimeZone.getTimeZone("UTC")
        val ts = 1_798_416_000_000L // 2026-12-27 18:40:00 UTC
        assertEquals(
            "victorious-example.com-20261228-000000-full.jpg",
            ScreenshotLogic.fileName("example.com", ts, ScreenshotLogic.Mode.FULL_PAGE, ScreenshotLogic.Format.JPEG, utc),
        )
        assertEquals(
            "victorious-page-20261228-000000-visible.png",
            ScreenshotLogic.fileName(null, ts, ScreenshotLogic.Mode.VISIBLE, ScreenshotLogic.Format.PNG, utc),
        )
        val odd = ScreenshotLogic.fileName("a b/c", ts, ScreenshotLogic.Mode.VISIBLE, ScreenshotLogic.Format.PNG, utc)
        assertFalse(odd.contains(" "))
        assertFalse(odd.contains("/"))
    }

    @Test fun blankPagesAndPrivateConfirm() {
        assertTrue(ScreenshotLogic.isBlankPage(null))
        assertTrue(ScreenshotLogic.isBlankPage(""))
        assertTrue(ScreenshotLogic.isBlankPage("about:blank"))
        assertTrue(ScreenshotLogic.isBlankPage("victorious://newtab"))
        assertFalse(ScreenshotLogic.isBlankPage("https://example.com"))
        assertFalse(ScreenshotLogic.isBlankPage("file:///sdcard/a.html"))
        assertTrue(ScreenshotLogic.needsPrivateConfirmation(true))
        assertFalse(ScreenshotLogic.needsPrivateConfirmation(false))
    }
}
