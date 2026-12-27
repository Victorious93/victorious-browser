package com.victorious.browser.webext

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Downloads a userscript from the web for import.
 *  - https:// only, including every redirect hop (redirects are followed by hand).
 *  - Hard size cap of [MAX_BYTES] (1 MB), checked on the declared length and while reading.
 *  - Timeouts so a slow server cannot hang the import.
 * The downloaded text is only parsed and stored; it is never run until the user turns the script on.
 */
object UserscriptDownloader {
    const val MAX_BYTES = 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    /** Returns the normalized URL when [raw] is a plain https URL, else null. */
    fun validateUrl(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty() || s.length > 2048) return null
        val uri = runCatching { URI(s) }.getOrNull() ?: return null
        if (!"https".equals(uri.scheme, ignoreCase = true)) return null
        if (uri.host.isNullOrBlank()) return null
        if (uri.userInfo != null) return null
        return s
    }

    fun download(url: String): Result<String> = runCatching {
        var current = validateUrl(url) ?: error("Only https:// links are allowed")
        var hops = 0
        while (true) {
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Accept", "text/javascript, application/javascript, text/plain, */*;q=0.5")
                conn.setRequestProperty("User-Agent", "VictoriousBrowser/1.0")
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    hops++
                    check(hops <= MAX_REDIRECTS) { "Too many redirects" }
                    val loc = conn.getHeaderField("Location") ?: error("Redirect without Location")
                    val resolved = URI(current).resolve(loc).toString()
                    current = validateUrl(resolved) ?: error("Blocked a redirect that is not https://")
                    continue
                }
                check(code in 200..299) { "HTTP $code" }
                if (conn.contentLengthLong > MAX_BYTES) error("Script is larger than 1 MB")
                return@runCatching conn.inputStream.use { ins ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val r = ins.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        check(out.size() <= MAX_BYTES) { "Script is larger than 1 MB" }
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }
}
