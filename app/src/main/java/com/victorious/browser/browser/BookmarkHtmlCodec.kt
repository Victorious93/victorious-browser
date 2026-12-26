package com.victorious.browser.browser

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI

/** Result of parsing a Netscape Bookmark HTML file. */
data class BookmarkHtmlParseResult(
    val bookmarks: List<Bookmark>,
    val skippedUnsafeOrInvalid: Int = 0,
    val skippedInFileDuplicates: Int = 0,
    val tooLarge: Boolean = false,
)

/** Summary returned by [BookmarkStore.importBookmarks]. */
data class BookmarkImportResult(
    val importedCount: Int,
    val duplicateCount: Int,
)

/**
 * Pure Kotlin Netscape Bookmark HTML (<!DOCTYPE NETSCAPE-Bookmark-file-1>) parser and
 * exporter compatible with Chrome, Firefox, Brave, and Edge bookmark exports.
 */
object BookmarkHtmlCodec {
    /** 5 MB cap so oversized files cannot OOM the app. */
    const val MAX_IMPORT_BYTES = 5 * 1024 * 1024

    private val ANCHOR_REGEX = Regex(
        """<a\b([^>]*)>(.*?)</a\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val HREF_ATTR_REGEX = Regex(
        """\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
        setOf(RegexOption.IGNORE_CASE),
    )

    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(x[0-9a-fA-F]+|\d+);""")

    /**
     * Reads up to [maxBytes] bytes from [input]. Returns null if the stream exceeds [maxBytes].
     */
    fun readBoundedUtf8(input: InputStream, maxBytes: Int = MAX_IMPORT_BYTES): String? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * Normalizes an http(s) URL for deduplication: lowercases scheme & host and removes
     * default ports (:80 for http, :443 for https). Returns null for non-http(s) or
     * invalid URLs.
     */
    fun normalizeWebUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.trim().orEmpty()
        if (host.isEmpty()) return null
        val defaultPort = if (scheme == "https") 443 else 80
        val port = if (uri.port == -1 || uri.port == defaultPort) -1 else uri.port
        val rawPath = uri.rawPath.orEmpty()
        val rawQuery = uri.rawQuery?.let { "?$it" }.orEmpty()
        val rawFragment = uri.rawFragment?.let { "#$it" }.orEmpty()
        val hostPart = if (':' in host && !host.startsWith("[")) "[$host]" else host
        val portPart = if (port == -1) "" else ":$port"
        val userInfo = uri.rawUserInfo?.let { "$it@" }.orEmpty()
        return "$scheme://$userInfo$hostPart$portPart$rawPath$rawQuery$rawFragment"
    }

    /**
     * Parses a Netscape Bookmark HTML document. Handles nested <DL>/<H3> folders
     * gracefully, decodes common HTML entities, skips unsafe/non-web schemes
     * (javascript:, data:, file:, etc.), deduplicates by normalized URL, and enforces
     * [maxBytes].
     */
    fun parse(html: String, maxBytes: Int = MAX_IMPORT_BYTES): BookmarkHtmlParseResult {
        if (html.toByteArray(Charsets.UTF_8).size > maxBytes) {
            return BookmarkHtmlParseResult(bookmarks = emptyList(), tooLarge = true)
        }
        val seen = LinkedHashSet<String>()
        val results = ArrayList<Bookmark>()
        var skippedUnsafe = 0
        var skippedDupes = 0

        for (match in ANCHOR_REGEX.findAll(html)) {
            val attrs = match.groupValues[1]
            val rawTitle = match.groupValues[2]
            val hrefMatch = HREF_ATTR_REGEX.find(attrs)
            if (hrefMatch == null) {
                skippedUnsafe++
                continue
            }
            val rawHref = (
                hrefMatch.groupValues[1].ifEmpty {
                    hrefMatch.groupValues[2].ifEmpty { hrefMatch.groupValues[3] }
                }
                )
            val decodedHref = decodeHtmlEntities(rawHref).trim()
            val normalizedKey = normalizeWebUrl(decodedHref)
            if (normalizedKey == null) {
                skippedUnsafe++
                continue
            }
            if (!seen.add(normalizedKey)) {
                skippedDupes++
                continue
            }
            val cleanTitle = decodeHtmlEntities(HTML_TAG_REGEX.replace(rawTitle, ""))
                .replace(Regex("""\s+"""), " ")
                .trim()
                .ifEmpty { decodedHref }
            results.add(Bookmark(url = decodedHref, title = cleanTitle))
        }

        return BookmarkHtmlParseResult(
            bookmarks = results,
            skippedUnsafeOrInvalid = skippedUnsafe,
            skippedInFileDuplicates = skippedDupes,
            tooLarge = false,
        )
    }

    /**
     * Exports [bookmarks] to a valid Netscape Bookmark HTML file with proper HTML escaping.
     */
    fun export(bookmarks: List<Bookmark>): String = buildString {
        appendLine("<!DOCTYPE NETSCAPE-Bookmark-file-1>")
        appendLine("<!-- This is an automatically generated file.")
        appendLine("     It will be read and overwritten.")
        appendLine("     DO NOT EDIT! -->")
        appendLine("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">")
        appendLine("<TITLE>Bookmarks</TITLE>")
        appendLine("<H1>Bookmarks</H1>")
        appendLine("<DL><p>")
        for (bm in bookmarks) {
            val safeUrl = escapeHtml(bm.url)
            val safeTitle = escapeHtml(bm.title.ifBlank { bm.url })
            appendLine("    <DT><A HREF=\"$safeUrl\">$safeTitle</A>")
        }
        appendLine("</DL><p>")
    }

    fun escapeHtml(text: String): String = buildString(text.length + 16) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    fun decodeHtmlEntities(text: String): String {
        if ('&' !in text) return text
        val numericDecoded = NUMERIC_ENTITY_REGEX.replace(text) { m ->
            val token = m.groupValues[1]
            val code = if (token.startsWith("x", ignoreCase = true)) {
                token.substring(1).toIntOrNull(16)
            } else {
                token.toIntOrNull(10)
            }
            if (code != null && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
        return numericDecoded
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }
}
