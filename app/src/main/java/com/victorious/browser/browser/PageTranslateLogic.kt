package com.victorious.browser.browser

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Pure logic for privacy-first page translation.
 *
 * Guardrails:
 *  - Never sends anything automatically in the background; only on explicit user action.
 *  - Local, private LAN, Tailscale/mesh (100.64.0.0/10), and non-HTTP URLs are
 *    strictly blocked from being sent to external cloud translators.
 *  - Optional self-hosted LibreTranslate endpoint (default empty) allows translating
 *    extracted page text even for local/mesh pages on the user's own server.
 */
object PageTranslateLogic {

    const val DEFAULT_TARGET_LANG = "en"
    const val MAX_EXTRACTED_TEXT_CHARS = 4_000
    const val MAX_RESPONSE_BYTES = 64 * 1024
    const val CONNECT_TIMEOUT_MS = 8_000
    const val READ_TIMEOUT_MS = 15_000

    data class TranslateLanguage(
        val code: String,
        val name: String,
        val nativeName: String,
    )

    val SUPPORTED_LANGUAGES: List<TranslateLanguage> = listOf(
        TranslateLanguage("en", "English", "English"),
        TranslateLanguage("es", "Spanish", "Espanol"),
        TranslateLanguage("fr", "French", "Francais"),
        TranslateLanguage("de", "German", "Deutsch"),
        TranslateLanguage("pt", "Portuguese", "Portugues"),
        TranslateLanguage("ar", "Arabic", "العربية"),
        TranslateLanguage("zh-CN", "Chinese (Simplified)", "中文"),
        TranslateLanguage("ja", "Japanese", "日本語"),
        TranslateLanguage("ko", "Korean", "한국어"),
        TranslateLanguage("ru", "Russian", "Русский"),
        TranslateLanguage("it", "Italian", "Italiano"),
        TranslateLanguage("hi", "Hindi", "हिन्दी"),
        TranslateLanguage("tr", "Turkish", "Turkce"),
        TranslateLanguage("nl", "Dutch", "Nederlands"),
        TranslateLanguage("pl", "Polish", "Polski"),
        TranslateLanguage("vi", "Vietnamese", "Tieng Viet"),
    )

    enum class UrlExposure {
        PUBLIC_WEB,
        LOCAL_OR_MESH,
        NON_HTTP,
        INVALID,
    }

    private val LOCAL_SUFFIXES = listOf(
        ".local",
        ".internal",
        ".lan",
        ".home",
        ".home.arpa",
        ".arpa",
        ".mesh",
        ".ts.net",
        ".localhost",
        ".onion",
    )

    private val IPV4_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun findLanguage(code: String?): TranslateLanguage =
        SUPPORTED_LANGUAGES.firstOrNull { it.code.equals(code, ignoreCase = true) }
            ?: SUPPORTED_LANGUAGES.first()

    /**
     * Classifies [rawUrl] to enforce the external-translation privacy guardrail.
     * Only [UrlExposure.PUBLIC_WEB] URLs may be sent to external cloud translators.
     */
    fun classifyUrl(rawUrl: String?): UrlExposure {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return UrlExposure.INVALID

        val uri = try {
            URI(trimmed)
        } catch (_: Throwable) {
            return UrlExposure.INVALID
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return UrlExposure.INVALID
        if (scheme != "http" && scheme != "https") {
            return UrlExposure.NON_HTTP
        }

        val rawHost = uri.host?.trim()?.lowercase(Locale.ROOT)?.removePrefix("[")?.removeSuffix("]")
            ?: return UrlExposure.INVALID
        if (rawHost.isEmpty()) return UrlExposure.INVALID

        val host = rawHost.trimEnd('.')
        if (host.isEmpty()) return UrlExposure.INVALID

        if (isLocalOrMeshHost(host)) {
            return UrlExposure.LOCAL_OR_MESH
        }
        return UrlExposure.PUBLIC_WEB
    }

    /** Returns true if [host] is loopback, RFC1918, CGNAT/mesh, link-local, single-label, or a local suffix. */
    fun isLocalOrMeshHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase(Locale.ROOT)
            .removePrefix("[").removeSuffix("]").trimEnd('.')
        if (host.isEmpty()) return true
        if (host == "localhost" || host.endsWith(".localhost")) return true
        if (LOCAL_SUFFIXES.any { host.endsWith(it) }) return true

        // Literal IPv4 checks
        val v4 = IPV4_REGEX.matchEntire(host)
        if (v4 != null) {
            val a = v4.groupValues[1].toIntOrNull() ?: return true
            val b = v4.groupValues[2].toIntOrNull() ?: return true
            val c = v4.groupValues[3].toIntOrNull() ?: return true
            val d = v4.groupValues[4].toIntOrNull() ?: return true
            if (a > 255 || b > 255 || c > 255 || d > 255) return true
            return when {
                a == 0 -> true                         // 0.0.0.0/8
                a == 10 -> true                        // 10.0.0.0/8 (RFC1918)
                a == 127 -> true                       // 127.0.0.0/8 (loopback)
                a == 169 && b == 254 -> true           // 169.254.0.0/16 (link-local)
                a == 172 && b in 16..31 -> true        // 172.16.0.0/12 (RFC1918)
                a == 192 && b == 168 -> true           // 192.168.0.0/16 (RFC1918)
                a == 100 && b in 64..127 -> true       // 100.64.0.0/10 (Tailscale / CGNAT / mesh)
                else -> false
            }
        }

        // Literal IPv6 checks
        if (':' in host) {
            val h = host.substringBefore('%') // strip zone ID
            if (h == "::1" || h == "::" || h == "0:0:0:0:0:0:0:1" || h == "0:0:0:0:0:0:0:0") return true
            if (h.startsWith("fc") || h.startsWith("fd")) return true // ULA fc00::/7
            if (h.startsWith("fe8") || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb")) return true // link-local fe80::/10
            if (h.startsWith("::ffff:")) {
                val mapped = h.removePrefix("::ffff:")
                return isLocalOrMeshHost(mapped)
            }
            return false
        }

        // Single-label hostname (e.g. "router", "headscale", "nas")
        if ('.' !in host) return true

        return false
    }

    /**
     * Builds the Google Translate web URL for a public web page.
     * Returns null if the URL is local, mesh, non-HTTP, or invalid.
     */
    fun buildGoogleTranslateUrl(pageUrl: String, targetLang: String): String? {
        if (classifyUrl(pageUrl) != UrlExposure.PUBLIC_WEB) return null
        val lang = findLanguage(targetLang).code
        val encoded = URLEncoder.encode(pageUrl.trim(), "UTF-8")
        return "https://translate.google.com/translate?sl=auto&tl=$lang&u=$encoded"
    }

    /**
     * Validates an optional self-hosted LibreTranslate base URL.
     * Returns trimmed URL without trailing slash, empty string if blank (to clear),
     * or null if invalid.
     */
    fun validateCustomLibreTranslateUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
                trimmed
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Builds the LibreTranslate JSON request payload. */
    fun buildLibreTranslateRequestJson(
        text: String,
        targetLang: String,
        sourceLang: String = "auto",
    ): String {
        // LibreTranslate uses 2-letter codes like "zh" instead of "zh-CN".
        val normalizedTarget = targetLang.substringBefore('-').lowercase(Locale.ROOT)
        return JSONObject().apply {
            put("q", text.take(MAX_EXTRACTED_TEXT_CHARS))
            put("source", sourceLang)
            put("target", normalizedTarget)
            put("format", "text")
        }.toString()
    }

    /** Parses a LibreTranslate JSON response body into translated text or a clear error. */
    fun parseLibreTranslateResponse(jsonText: String): Result<String> {
        return try {
            val obj = JSONObject(jsonText)
            if (obj.has("error") && !obj.isNull("error")) {
                return Result.failure(IllegalStateException(obj.optString("error", "Translation error")))
            }
            val translated = obj.optString("translatedText", "")
            if (translated.isBlank()) {
                Result.failure(IllegalStateException("Empty translation response from server"))
            } else {
                Result.success(translated)
            }
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("Invalid JSON from translation server: ${t.message}"))
        }
    }

    /**
     * Calls a user-configured LibreTranslate server with strict timeouts,
     * no redirects, and a 64 KB response cap.
     */
    fun translateViaLibreTranslate(
        endpointBaseUrl: String,
        text: String,
        targetLang: String,
    ): Result<String> {
        val cleanBase = validateCustomLibreTranslateUrl(endpointBaseUrl)
            ?.takeIf { it.isNotEmpty() }
            ?: return Result.failure(IllegalArgumentException("Invalid LibreTranslate server URL"))
        val trimmedText = text.trim().take(MAX_EXTRACTED_TEXT_CHARS)
        if (trimmedText.isEmpty()) {
            return Result.failure(IllegalArgumentException("No visible text on this page to translate"))
        }

        val targetUrl = if (cleanBase.endsWith("/translate")) cleanBase else "$cleanBase/translate"
        val payload = buildLibreTranslateRequestJson(trimmedText, targetLang).toByteArray(Charsets.UTF_8)

        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            conn = c
            c.outputStream.use { it.write(payload) }

            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val bodyBytes = ByteArrayOutputStream()
            stream?.use { input ->
                val buf = ByteArray(4096)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    val allowed = minOf(n, MAX_RESPONSE_BYTES - total)
                    if (allowed > 0) {
                        bodyBytes.write(buf, 0, allowed)
                        total += allowed
                    }
                    if (total >= MAX_RESPONSE_BYTES) break
                }
            }
            val bodyText = bodyBytes.toString("UTF-8")
            if (code !in 200..299) {
                val parsed = parseLibreTranslateResponse(bodyText)
                val msg = parsed.exceptionOrNull()?.message ?: "HTTP $code"
                Result.failure(IllegalStateException("Server error (HTTP $code): $msg"))
            } else {
                parseLibreTranslateResponse(bodyText)
            }
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("Translation request failed: ${t.message ?: t.javaClass.simpleName}"))
        } finally {
            conn?.disconnect()
        }
    }

    /** JavaScript snippet to safely extract visible page text up to [maxChars]. */
    fun extractPageTextScript(maxChars: Int = MAX_EXTRACTED_TEXT_CHARS): String {
        val cap = maxChars.coerceIn(100, 16_000)
        return "(function(){var t=(document.body&&document.body.innerText)?document.body.innerText:'';return t.trim().slice(0,$cap);})();"
    }

    /** Decodes WebView's JSON-quoted string result from evaluateJavascript. */
    fun decodeJsStringResult(raw: String?): String {
        if (raw == null || raw == "null") return ""
        return try {
            JSONObject("""{"v":$raw}""").optString("v", "")
        } catch (_: Throwable) {
            raw.trim('"')
        }
    }
}
