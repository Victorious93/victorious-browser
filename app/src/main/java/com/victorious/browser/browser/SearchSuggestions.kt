package com.victorious.browser.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Opt-in remote search suggestions with strict privacy guardrails.
 *
 * Keystrokes are NEVER sent remotely unless:
 *  - the user explicitly enabled [BrowserPrefs.searchSuggestions] (default off),
 *  - the active tab is NOT private/incognito,
 *  - the active engine has a built-in OpenSearch suggest endpoint (custom engines are skipped),
 *  - the input is at least 2 characters and looks like a plain search phrase
 *    (never URLs, IPs, emails/credentials, bang commands, or local/private/mesh hosts).
 */
object SearchSuggestionLogic {

    const val MIN_QUERY_LENGTH = 2
    const val MAX_SUGGESTIONS = 5
    const val MAX_RESPONSE_BYTES = 32 * 1024
    const val CONNECT_TIMEOUT_MS = 3_000
    const val READ_TIMEOUT_MS = 4_000

    private val LOCAL_SUFFIXES = listOf(
        ".local",
        ".lan",
        ".internal",
        ".home",
        ".home.arpa",
        ".arpa",
        ".mesh",
        ".ts.net",
        ".localhost",
    )

    private val IPV4_REGEX = Regex("""^(\d{1,3}\.){3}\d{1,3}(:\d{1,5})?$""")
    private val IPV6_HINT_REGEX = Regex("""^\[?[0-9a-fA-F:]+]?(:\d{1,5})?$""")

    /** Returns true only when it is safe and allowed to fetch remote suggestions for [query]. */
    fun shouldFetch(
        query: String,
        enabled: Boolean,
        isPrivateTab: Boolean,
        engine: SearchEngine,
    ): Boolean {
        if (!enabled || isPrivateTab) return false
        val trimmed = query.trim()
        if (trimmed.length < MIN_QUERY_LENGTH) return false
        if (suggestUrl(engine, trimmed) == null) return false

        val lower = trimmed.lowercase()

        // Bang commands (!g, !w, etc.) should not be leaked to the default engine.
        if (lower.startsWith("!")) return false

        // Emails, credentials (user:pass@host), or @-handles with host context.
        if ('@' in trimmed) return false

        // Explicit URL scheme or www. prefix.
        if ("://" in trimmed || lower.startsWith("www.")) return false

        // No-whitespace tokens containing a dot (domain.tld, 1.2.3.4) or colon (localhost:8080, about:blank, ::1).
        val hasWhitespace = trimmed.any { it.isWhitespace() }
        if (!hasWhitespace) {
            if ('.' in trimmed || ':' in trimmed) return false
            if (looksLikeUrl(trimmed)) return false
            if (isLocalOrMeshHost(lower)) return false
        } else {
            // Even in multi-word input, never leak an IP address, URL, or local/mesh host token.
            val tokens = lower.split(Regex("""\s+"""))
            if (tokens.any { token -> isSensitiveToken(token) }) return false
        }

        return true
    }

    private fun isSensitiveToken(token: String): Boolean {
        if (token.isEmpty()) return false
        if ("://" in token || token.startsWith("www.")) return true
        if (IPV4_REGEX.matches(token)) return true
        if (':' in token && IPV6_HINT_REGEX.matches(token)) return true
        val hostPart = token.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        return isLocalOrMeshHost(hostPart)
    }

    private fun isLocalOrMeshHost(host: String): Boolean {
        if (host == "localhost") return true
        if (LOCAL_SUFFIXES.any { host.endsWith(it) }) return true
        if (IPV4_REGEX.matches(host)) return true
        if (':' in host && IPV6_HINT_REGEX.matches(host)) return true
        return false
    }

    /**
     * Builds the OpenSearch JSON suggest URL for built-in [engine], or null for [SearchEngine.CUSTOM].
     */
    fun suggestUrl(engine: SearchEngine, query: String): String? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val encoded = URLEncoder.encode(q, "UTF-8")
        return when (engine) {
            SearchEngine.DUCKDUCKGO -> "https://duckduckgo.com/ac/?q=$encoded&type=list"
            SearchEngine.GOOGLE -> "https://suggestqueries.google.com/complete/search?client=firefox&q=$encoded"
            SearchEngine.BRAVE -> "https://search.brave.com/api/suggest?q=$encoded"
            SearchEngine.BING -> "https://api.bing.com/osjson.aspx?query=$encoded"
            SearchEngine.STARTPAGE -> "https://www.startpage.com/osuggestions?q=$encoded"
            SearchEngine.CUSTOM -> null
        }
    }

    /**
     * Parses a standard OpenSearch Suggest JSON array: ["query", ["suggestion 1", "suggestion 2", ...]].
     * Deduplicates case-insensitively, trims whitespace, caps at [maxCount], and safely returns
     * an empty list on malformed input.
     */
    fun parseOpenSearchJson(body: String, maxCount: Int = MAX_SUGGESTIONS): List<String> {
        if (body.isBlank() || maxCount <= 0) return emptyList()
        return runCatching {
            val root = JSONArray(body)
            if (root.length() < 2) return emptyList()
            val arr = root.optJSONArray(1) ?: return emptyList()
            val seen = HashSet<String>()
            val out = ArrayList<String>(minOf(arr.length(), maxCount))
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty() && seen.add(item.lowercase())) {
                    out += item
                    if (out.size >= maxCount) break
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    /**
     * Fetches remote OpenSearch suggestions with short timeouts, 32 KB response cap,
     * and redirects disabled. Returns emptyList() on any network/HTTP error.
     */
    suspend fun fetchSuggestions(
        engine: SearchEngine,
        query: String,
        maxCount: Int = MAX_SUGGESTIONS,
    ): List<String> {
        val urlStr = suggestUrl(engine, query) ?: return emptyList()
        return withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "VictoriousBrowser/1.0")
                }
                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK) return@withContext emptyList()
                val body = conn.inputStream.use { input ->
                    val buf = ByteArray(4096)
                    val out = ByteArrayOutputStream()
                    var total = 0
                    while (total < MAX_RESPONSE_BYTES) {
                        currentCoroutineContext().ensureActive()
                        val remaining = MAX_RESPONSE_BYTES - total
                        val n = input.read(buf, 0, minOf(buf.size, remaining))
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        total += n
                    }
                    out.toString(Charsets.UTF_8.name())
                }
                parseOpenSearchJson(body, maxCount)
            } catch (_: Exception) {
                emptyList()
            } finally {
                conn?.disconnect()
            }
        }
    }
}
