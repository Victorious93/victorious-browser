package com.victorious.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class BookmarkHtmlCodecTest {
    @Test
    fun parse_handlesNestedChromeFirefoxFoldersAndEntities() {
        val html = """
            <!DOCTYPE NETSCAPE-Bookmark-file-1>
            <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
            <TITLE>Bookmarks</TITLE>
            <H1>Bookmarks</H1>
            <DL><p>
                <DT><H3 ADD_DATE="1700000000">Bookmarks Bar</H3>
                <DL><p>
                    <DT><A HREF="https://example.com/a?x=1&amp;y=2" ADD_DATE="1700000001">Example &amp; Docs &lt;v2&gt;</A>
                    <DT><H3>Nested Folder</H3>
                    <DL><p>
                        <DT><A HREF='http://localhost:8080/panel'>User&#39;s &quot;Local&quot; Panel</A>
                    </DL><p>
                </DL><p>
            </DL><p>
        """.trimIndent()

        val result = BookmarkHtmlCodec.parse(html)
        assertFalse(result.tooLarge)
        assertEquals(0, result.skippedUnsafeOrInvalid)
        assertEquals(2, result.bookmarks.size)
        assertEquals("https://example.com/a?x=1&y=2", result.bookmarks[0].url)
        assertEquals("Example & Docs <v2>", result.bookmarks[0].title)
        assertEquals("http://localhost:8080/panel", result.bookmarks[1].url)
        assertEquals("User's \"Local\" Panel", result.bookmarks[1].title)
    }

    @Test
    fun parse_rejectsUnsafeAndNonWebSchemes() {
        val html = """
            <DL><p>
                <DT><A HREF="javascript:alert(1)">Bookmarklet</A>
                <DT><A HREF="data:text/html,<h1>hi</h1>">Data URI</A>
                <DT><A HREF="file:///etc/passwd">Local File</A>
                <DT><A HREF="vbscript:msgbox(1)">VB</A>
                <DT><A HREF="about:blank">Blank</A>
                <DT><A HREF="not a valid url">Bad</A>
                <DT><A HREF="https://safe.example.org/">Safe</A>
            </DL><p>
        """.trimIndent()

        val result = BookmarkHtmlCodec.parse(html)
        assertEquals(1, result.bookmarks.size)
        assertEquals("https://safe.example.org/", result.bookmarks[0].url)
        assertEquals(6, result.skippedUnsafeOrInvalid)
    }

    @Test
    fun parseAndMerge_deduplicatesByNormalizedUrl() {
        val html = """
            <DL><p>
                <DT><A HREF="https://Example.COM:443/docs">Docs Upper</A>
                <DT><A HREF="https://example.com/docs">Docs Duplicate In File</A>
                <DT><A HREF="https://new.example.com/page">New Page</A>
            </DL><p>
        """.trimIndent()

        val parsed = BookmarkHtmlCodec.parse(html)
        assertEquals(2, parsed.bookmarks.size)
        assertEquals(1, parsed.skippedInFileDuplicates)

        val existing = listOf(Bookmark("https://example.com/docs", "Existing Docs"))
        val (merged, summary) = mergeImportedBookmarks(existing, parsed.bookmarks)
        assertEquals(1, summary.importedCount)
        assertEquals(1, summary.duplicateCount)
        assertEquals(2, merged.size)
        assertEquals("https://new.example.com/page", merged[1].url)
    }

    @Test
    fun sizeCap_rejectsOversizedInputAndStream() {
        val payload = "<DT><A HREF=\"https://example.com\">" + "A".repeat(256) + "</A>"
        val over = BookmarkHtmlCodec.parse(payload, maxBytes = 100)
        assertTrue(over.tooLarge)
        assertTrue(over.bookmarks.isEmpty())

        val bounded = BookmarkHtmlCodec.readBoundedUtf8(ByteArrayInputStream(payload.toByteArray()), maxBytes = 100)
        assertNull(bounded)

        val okStream = BookmarkHtmlCodec.readBoundedUtf8(ByteArrayInputStream(payload.toByteArray()), maxBytes = 1024)
        assertEquals(payload, okStream)
    }

    @Test
    fun exportAndParse_roundTripsSpecialCharactersCleanly() {
        val original = listOf(
            Bookmark("https://example.com/search?q=a&b=c", "Q & A <Test> \"Quoted\" 'Single'"),
            Bookmark("http://192.168.1.1:8080/status", "Router Status"),
        )
        val exported = BookmarkHtmlCodec.export(original)
        assertTrue(exported.startsWith("<!DOCTYPE NETSCAPE-Bookmark-file-1>"))
        assertTrue(exported.contains("&amp;"))
        assertTrue(exported.contains("&lt;Test&gt;"))

        val reimported = BookmarkHtmlCodec.parse(exported)
        assertFalse(reimported.tooLarge)
        assertEquals(original, reimported.bookmarks)
    }
}
