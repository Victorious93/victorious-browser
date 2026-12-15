package com.victorious.browser.linkcheck

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URL

/** One request the tracer made. Implementations must not follow redirects or keep cookies. */
interface HopTransport {
    @Throws(IOException::class)
    fun request(url: String, method: String, headers: Map<String, String>, maxBodyBytes: Int): HopResponse
}

class HopResponse(
    val status: Int,
    /** Header name -> values (names as the server sent them). */
    val headers: Map<String, List<String>>,
    /** At most the requested number of bytes; empty for HEAD. */
    val body: ByteArray = ByteArray(0),
) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()
}

data class Hop(
    val url: String,
    val method: String,
    val status: Int?,
    /** Where this hop pointed next (resolved), or null for the last hop. */
    val next: String? = null,
    /** "http" (3xx Location), "refresh" (Refresh header) or "meta" (meta refresh tag). */
    val via: String? = null,
    val error: String? = null,
)

class TraceResult(
    val hops: List<Hop>,
    val finalUrl: String?,
    val finalStatus: Int?,
    val finalHeaders: Map<String, List<String>>,
    /** Up to Limits.maxBodyBytes of the final page (only when it was read with GET). */
    val finalBody: ByteArray,
    /** Why the trace stopped early, if it did. */
    val stopReason: String? = null,
) {
    val redirectCount: Int get() = hops.count { it.next != null }
    fun header(name: String): String? = finalHeaders.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()
}

/**
 * Follows a link's redirects one hop at a time without rendering anything: HEAD first,
 * GET only when the server refuses HEAD or when the final page is HTML (to spot a
 * meta-refresh bounce, reading at most a small slice of the body). No JavaScript,
 * no cookies, capped hops, a deadline, loop detection, http(s) only, and it refuses
 * to follow a public link's redirect into a private or local address. Pure JVM; transport injected.
 */
class RedirectTracer(
    private val transport: HopTransport,
    private val limits: Limits = Limits(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Limits(
        val maxHops: Int = 10,
        val totalTimeoutMs: Long = 20_000,
        val maxBodyBytes: Int = 64 * 1024,
    )

    fun trace(startUrl: String, headers: Map<String, String> = emptyMap()): TraceResult {
        val start = clock()
        val hops = mutableListOf<Hop>()
        val seen = hashSetOf<String>()
        var current = startUrl
        var redirects = 0
        // A public link that bounces into a private/local address is refused (it could poke
        // at your own network). A link that starts on your network may move within it.
        val startPrivate = runCatching { UrlStructure.isPrivateAddress(URI(startUrl).host ?: "") }.getOrDefault(false)
        while (true) {
            if (!LinkInput.isFetchable(current)) {
                return TraceResult(hops + Hop(current, "-", null, error = "Not an http(s) address"), null, null, emptyMap(), ByteArray(0), "Stopped: not an http(s) address")
            }
            if (redirects > 0 && !startPrivate && UrlStructure.isPrivateAddress(URI(current).host ?: "")) {
                return TraceResult(hops + Hop(current, "-", null, error = "Private or local address, not followed"), current, null, emptyMap(), ByteArray(0), "Stopped: redirect into a private or local address")
            }
            if (!seen.add(current)) {
                return TraceResult(hops + Hop(current, "-", null, error = "Loop"), current, null, emptyMap(), ByteArray(0), "Stopped: redirect loop")
            }
            if (clock() - start > limits.totalTimeoutMs) {
                return TraceResult(hops, current, null, emptyMap(), ByteArray(0), "Stopped: took too long")
            }

            var method = "HEAD"
            var resp: HopResponse? = try {
                transport.request(current, "HEAD", headers, 0)
            } catch (e: IOException) {
                null
            }
            if (resp == null || resp.status in HEAD_REFUSED) {
                method = "GET"
                resp = try {
                    transport.request(current, "GET", headers, limits.maxBodyBytes)
                } catch (e: IOException) {
                    val why = e.message ?: e.javaClass.simpleName
                    hops += Hop(current, "GET", null, error = why)
                    return TraceResult(hops, current, null, emptyMap(), ByteArray(0), "Stopped: could not connect ($why)")
                }
            }
            var r: HopResponse = resp

            // HTTP redirect (Location) or Refresh header.
            val loc = if (r.status in REDIRECT_CODES) r.header("Location") else null
            val refresh = if (loc == null) r.header("Refresh")?.let { parseRefresh(it) } else null
            var nextRaw: String? = loc ?: refresh
            var via: String? = if (loc != null) "http" else if (refresh != null) "refresh" else null

            // Final page is HTML: peek for a meta-refresh bounce (common on shorteners).
            if (nextRaw == null && r.status in 200..299 && isHtml(r.header("Content-Type"))) {
                if (method == "HEAD") {
                    val g = try { transport.request(current, "GET", headers, limits.maxBodyBytes) } catch (_: IOException) { null }
                    if (g != null) { r = g; method = "GET" }
                }
                if (r.status in REDIRECT_CODES) {
                    nextRaw = r.header("Location"); via = "http"
                } else if (r.status in 200..299) {
                    metaRefresh(String(r.body, Charsets.UTF_8))?.let { nextRaw = it; via = "meta" }
                }
            }

            val target = nextRaw
            if (target == null) {
                hops += Hop(current, method, r.status)
                return TraceResult(hops, current, r.status, r.headers, r.body, null)
            }
            val next = resolve(current, target)
            if (next == null) {
                hops += Hop(current, method, r.status, error = "Points to an unreadable address: " + target.take(200))
                return TraceResult(hops, current, r.status, r.headers, ByteArray(0), "Stopped: redirect to an unreadable or non-web address")
            }
            hops += Hop(current, method, r.status, next = next, via = via)
            redirects++
            if (redirects > limits.maxHops) {
                return TraceResult(hops, next, null, emptyMap(), ByteArray(0), "Stopped: more than ${limits.maxHops} redirects")
            }
            current = next
        }
    }

    companion object {
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        /** Statuses that usually mean "this server doesn't do HEAD"; retry with GET. */
        val HEAD_REFUSED = setOf(400, 403, 404, 405, 406, 429, 500, 501, 502, 503)

        fun isHtml(contentType: String?): Boolean =
            contentType != null && (contentType.contains("text/html", true) || contentType.contains("xhtml", true))

        /** "0; url=https://example.com/" gives the URL part. */
        fun parseRefresh(value: String): String? =
            Regex("""(?i)url\s*=\s*['"]?([^'"\s>]+)""").find(value)?.groupValues?.get(1)

        /** First meta http-equiv="refresh" tag in the page. */
        fun metaRefresh(html: String): String? {
            val tag = Regex("""(?is)<meta\b[^>]*http-equiv\s*=\s*['"]?refresh['"]?[^>]*>""").find(html)?.value ?: return null
            val content = Regex("""(?is)content\s*=\s*(['"])(.*?)\1""").find(tag)?.groupValues?.get(2) ?: return null
            return parseRefresh(content.replace("&amp;", "&"))
        }

        /** Resolves a Location against the current URL; null unless the result is http(s). */
        fun resolve(base: String, ref: String): String? = runCatching {
            val cleaned = ref.trim().replace(" ", "%20")
            val u = URI(base).resolve(cleaned)
            if ((u.scheme == "http" || u.scheme == "https") && !u.host.isNullOrBlank()) {
                // A hop's user:pass@ is never sent; the offline checks report it instead.
                if (u.rawUserInfo != null) {
                    val port = if (u.port == -1) "" else ":" + u.port
                    u.scheme + "://" + u.rawAuthority.substringAfterLast('@').substringBefore(':').let { it } + port +
                        (u.rawPath ?: "") + (u.rawQuery?.let { "?$it" } ?: "") + (u.rawFragment?.let { "#$it" } ?: "")
                } else {
                    u.toString()
                }
            } else {
                null
            }
        }.getOrNull()
    }
}

/**
 * Real transport over HttpURLConnection: no automatic redirects, no cache, no cookies
 * (the app installs no default CookieHandler, so nothing from the WebView jar is sent),
 * short timeouts. Uses the local inspection proxy when [proxy] is given.
 */
class UrlConnectionHopTransport(
    private val proxy: Proxy? = null,
    private val sslSocketFactory: javax.net.ssl.SSLSocketFactory? = null,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 10_000,
) : HopTransport {
    override fun request(url: String, method: String, headers: Map<String, String>, maxBodyBytes: Int): HopResponse {
        val u = URL(url)
        val conn = (if (proxy != null) u.openConnection(proxy) else u.openConnection()) as HttpURLConnection
        try {
            if (sslSocketFactory != null && conn is javax.net.ssl.HttpsURLConnection) conn.sslSocketFactory = sslSocketFactory
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.requestMethod = method
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            val code = conn.responseCode
            val hdrs = conn.headerFields.orEmpty().filterKeys { it != null }.mapKeys { it.key!! }
            val body = if (method == "HEAD" || maxBodyBytes <= 0) ByteArray(0) else {
                val stream: InputStream? = try { if (code >= 400) conn.errorStream else conn.inputStream } catch (_: IOException) { null }
                stream?.use { readUpTo(it, maxBodyBytes) } ?: ByteArray(0)
            }
            return HopResponse(code, hdrs, body)
        } finally {
            conn.disconnect()
        }
    }

    private fun readUpTo(input: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(max, 16 * 1024))
        val buf = ByteArray(8 * 1024)
        try {
            while (out.size() < max) {
                val n = input.read(buf, 0, minOf(buf.size, max - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
        } catch (_: IOException) {
            // Keep what we have.
        }
        return out.toByteArray()
    }
}
