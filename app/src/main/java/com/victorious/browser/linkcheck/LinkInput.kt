package com.victorious.browser.linkcheck

import java.net.IDN
import java.net.URI

/**
 * Turns whatever the user typed or shared into one URL the checker can look at.
 *
 * Unlike [com.victorious.browser.linkembed.UrlSafety] this does NOT reject odd URLs:
 * a link with user:pass@, a raw IP or a strange scheme is exactly what the checker
 * needs to see and explain. Nothing here touches the network. Pure Kotlin.
 */
object LinkInput {
    const val MAX_INPUT = 16_384

    data class Parsed(
        /** The text as given (trimmed). */
        val original: String,
        /** Re-fanged, scheme-completed form that the checks run on. */
        val url: String,
        val scheme: String,
        /** Anything before an '@' in the authority, or null. */
        val userInfo: String?,
        /** Host in lower-case ASCII (punycode for IDNs), without brackets for IPv6. */
        val host: String,
        /** Host decoded to Unicode (same as [host] when it is plain ASCII). */
        val hostUnicode: String,
        /** Host exactly as it appeared in the text (may contain Unicode). */
        val hostAsWritten: String,
        val port: Int?,
        val path: String,
        val query: String,
        val fragment: String,
    ) {
        val isHttp: Boolean get() = scheme == "http" || scheme == "https"
        val isHttps: Boolean get() = scheme == "https"

        /** The same URL with any user:pass@ removed — the address a browser would really contact. */
        val withoutUserInfo: String
            get() = buildString {
                append(scheme).append("://")
                append(if (host.contains(':')) "[$host]" else host)
                port?.let { append(':').append(it) }
                append(path)
                if (query.isNotEmpty()) append('?').append(query)
                if (fragment.isNotEmpty()) append('#').append(fragment)
            }
    }

    private val SCHEME_URL = Regex("""(?i)\b(?:https?|hxxps?|h\*\*ps?|ftp)://[^\s<>"'\u00A0]+""")
    private val BARE_HOST = Regex("""(?i)(?<![@\w.-])(?:www\.)?(?:[\p{L}\p{N}](?:[\p{L}\p{N}-]{0,61}[\p{L}\p{N}])?\.)+(?:[a-z]{2,24}|xn--[a-z0-9-]{2,59})(?::\d{1,5})?(?:[/?#][^\s<>"'\u00A0]*)?""")
    private const val TRAILING = ".,;:!?)]}'\"»”’>"

    /** Undo the common "defanged" spellings people use when sharing bad links. */
    fun refang(s: String): String = s
        .replace(Regex("(?i)^hxxp"), "http")
        .replace(Regex("(?i)^h\\*\\*p"), "http")
        .replace("[.]", ".").replace("(.)", ".").replace("{.}", ".")
        .replace("[:]", ":").replace("[://]", "://")

    /**
     * Pulls the first link out of shared text (subject first, then body). Accepts
     * http(s), defanged hxxp(s), and bare hosts like "bit.ly/abc". Returns null when
     * nothing link-like is present.
     */
    fun extract(text: String?, subject: String? = null): String? {
        for (chunk in listOfNotNull(subject, text)) {
            val c = refangText(chunk.take(MAX_INPUT))
            SCHEME_URL.find(c)?.let { return trimTrailing(refang(it.value)) }
        }
        for (chunk in listOfNotNull(subject, text)) {
            val c = refangText(chunk.take(MAX_INPUT))
            BARE_HOST.find(c)?.let { return trimTrailing(it.value) }
        }
        return null
    }

    private fun refangText(s: String): String =
        s.replace("[.]", ".").replace("(.)", ".").replace("{.}", ".").replace("[:]", ":")
            .replace(Regex("(?i)\\bhxxp"), "http").replace(Regex("(?i)\\bh\\*\\*p"), "http")

    /**
     * Parses one URL. Adds https:// when the text has no scheme. Returns null when the
     * text has no usable host at all.
     */
    fun parse(raw: String?): Parsed? {
        val original = raw?.trim()?.take(MAX_INPUT) ?: return null
        if (original.isEmpty()) return null
        var s = refang(original)
        val schemeMatch = Regex("^([A-Za-z][A-Za-z0-9+.-]*):").find(s)
        val scheme: String
        if (schemeMatch == null || (!s.substring(schemeMatch.range.last + 1).startsWith("//") && looksLikeHostPort(s))) {
            s = "https://" + s.removePrefix("//")
            scheme = "https"
        } else {
            scheme = schemeMatch.groupValues[1].lowercase()
        }
        if (scheme != "http" && scheme != "https" && scheme != "ftp") {
            // Non-web schemes (javascript:, data:, intent:…) are reported, not parsed further.
            return Parsed(original, s, scheme, null, "", "", "", null, "", "", "")
        }
        val afterScheme = s.substring(s.indexOf(':') + 1).trimStart('/', '\\')
        val authorityEnd = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' || it == '\\' }
            .let { if (it < 0) afterScheme.length else it }
        val authority = afterScheme.substring(0, authorityEnd)
        val rest = afterScheme.substring(authorityEnd).replace('\\', '/')
        val at = authority.lastIndexOf('@')
        val userInfo = if (at >= 0) authority.substring(0, at) else null
        val hostPort = if (at >= 0) authority.substring(at + 1) else authority
        val (hostRaw, port) = splitHostPort(hostPort) ?: return null
        if (hostRaw.isBlank()) return null
        val hostAscii = toAscii(hostRaw) ?: return null
        val path = rest.substringBefore('?').substringBefore('#')
        val query = if ('?' in rest) rest.substringAfter('?').substringBefore('#') else ""
        val fragment = if ('#' in rest) rest.substringAfter('#') else ""
        val normalized = buildString {
            append(scheme).append("://")
            if (userInfo != null) append(userInfo).append('@')
            append(if (hostAscii.contains(':')) "[$hostAscii]" else hostAscii)
            port?.let { append(':').append(it) }
            append(path)
            if ('?' in rest) append('?').append(query)
            if ('#' in rest) append('#').append(fragment)
        }
        return Parsed(
            original = original,
            url = normalized,
            scheme = scheme,
            userInfo = userInfo,
            host = hostAscii,
            hostUnicode = toUnicode(hostAscii),
            hostAsWritten = hostRaw.lowercase(),
            port = port,
            path = path,
            query = query,
            fragment = fragment,
        )
    }

    private fun looksLikeHostPort(s: String): Boolean = Regex("^[^/:]+:\\d{1,5}(?:[/?#]|$)").containsMatchIn(s)

    private fun splitHostPort(hp: String): Pair<String, Int?>? {
        if (hp.startsWith("[")) {
            val end = hp.indexOf(']')
            if (end < 0) return null
            val host = hp.substring(1, end)
            val portPart = hp.substring(end + 1).removePrefix(":")
            return host to portPart.toIntOrNull()?.takeIf { it in 1..65535 }
        }
        val colon = hp.lastIndexOf(':')
        if (colon >= 0 && hp.count { it == ':' } == 1) {
            val p = hp.substring(colon + 1)
            if (p.isEmpty()) return hp.substring(0, colon) to null
            val port = p.toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            return hp.substring(0, colon) to port
        }
        return hp to null
    }

    /** Lower-case ASCII form of a host (IDNA). Null if it cannot be encoded. */
    fun toAscii(host: String): String? {
        val h = host.trim().trimEnd('.').lowercase()
        if (h.isEmpty()) return null
        if (h.contains(':')) return h // IPv6 literal
        if (h.any { it.isWhitespace() }) return null
        return runCatching { IDN.toASCII(h, IDN.ALLOW_UNASSIGNED).lowercase() }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
    }

    fun toUnicode(host: String): String =
        runCatching { IDN.toUnicode(host, IDN.ALLOW_UNASSIGNED) }.getOrDefault(host)

    /** Sanity check used before a network hop: absolute http(s) with a host. */
    fun isFetchable(url: String): Boolean = runCatching {
        val u = URI(url)
        (u.scheme == "http" || u.scheme == "https") && !u.host.isNullOrBlank() && u.rawUserInfo == null
    }.getOrDefault(false)

    private fun trimTrailing(s: String): String {
        var end = s.length
        while (end > 0 && s[end - 1] in TRAILING) {
            if (s[end - 1] == ')' && s.substring(0, end).count { it == '(' } >= s.substring(0, end).count { it == ')' }) break
            end--
        }
        return s.substring(0, end)
    }
}
