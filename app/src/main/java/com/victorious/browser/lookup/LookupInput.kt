package com.victorious.browser.lookup

import java.net.IDN
import java.net.InetAddress

/** What a lookup is about. */
enum class LookupType(val label: String) {
    PHONE("Phone"),
    ADDRESS("Address / ZIP"),
    EMAIL("Email"),
    IP("IP"),
    DOMAIN("Domain"),
    UNKNOWN("Unknown"),
    ;

    companion object {
        /** Types the user can pick in the manual override selector. */
        val selectable: List<LookupType> = listOf(PHONE, ADDRESS, EMAIL, IP, DOMAIN)
    }
}

/**
 * Smart input detection for Lookup & Reverse Lookup. Pure Kotlin (plus [InetAddress] for
 * strict IP parsing). Finds the useful target inside noisy shared or highlighted text,
 * e.g. "Call (212) 555-0142 ext 9" or "mailto:user@example.com".
 */
object LookupInput {

    data class Detected(
        val type: LookupType,
        /** Cleaned target used for lookups. */
        val value: String,
        /** Extra candidates of the same or other types found in the text (bounded). */
        val alternatives: List<Pair<LookupType, String>> = emptyList(),
        /** True when the type came from the user's manual override. */
        val manual: Boolean = false,
    )

    private const val MAX_INPUT = 4000

    private val EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9](?:[A-Za-z0-9\-]*[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9\-]*[A-Za-z0-9])?)*\.[A-Za-z]{2,}""")
    private val URL = Regex("""(?i)\b(?:https?|ftp)://[^\s<>"']+|\bwww\.[^\s<>"']+""")
    private val IPV4 = Regex("""(?<![\w.])(?:\d{1,3}\.){3}\d{1,3}(?![\w.])""")
    // IPv6 candidate: hex groups and colons (optionally with an embedded IPv4 tail), validated strictly after.
    private val IPV6 = Regex("""(?<![\w:.])(?:[0-9A-Fa-f]{0,4}:){2,7}(?:[0-9A-Fa-f]{0,4}|(?:\d{1,3}\.){3}\d{1,3})(?![\w:])""")
    private val PHONE = Regex("""(?<![\w.])(?:\+|00)?\(?\d{1,4}\)?(?:[\s.\-]?\(?\d{1,4}\)?){1,5}(?![\w])""")
    private val DOMAIN = Regex("""(?<![\w@.\-/])(?:[A-Za-z0-9](?:[A-Za-z0-9\-]{0,61}[A-Za-z0-9])?\.)+(?:[A-Za-z]{2,63}|xn--[A-Za-z0-9\-]{2,59})\.?(?![\w@\-])""")
    private val ZIP = Regex("""(?<![\w\-])\d{5}(?:-\d{4})?(?![\w\-])""")
    private val STREET = Regex(
        """(?i)\b\d{1,6}[A-Za-z]?\s+(?:[A-Za-z0-9.'\-]+\s+){0,5}(?:street|st|avenue|ave|road|rd|boulevard|blvd|lane|ln|drive|dr|court|ct|way|place|pl|terrace|ter|parkway|pkwy|circle|cir|highway|hwy|square|sq|trail|trl|plaza|loop|alley|crescent|cres|close|row|walk)\b\.?""",
    )
    private val PO_BOX = Regex("""(?i)\bP\.?\s?O\.?\s+Box\s+\d+""")

    /** Strict IPv4 check: four 0-255 octets, no leading zeros tricks are still accepted as decimal. */
    fun isIpv4(s: String): Boolean {
        val parts = s.trim().split('.')
        if (parts.size != 4) return false
        return parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all { it.isDigit() } && p.toInt() in 0..255 }
    }

    /** Strict IPv6 check without DNS: only hex digits, colons and dots, must contain ':', parse as a literal. */
    fun isIpv6(s: String): Boolean {
        val t = s.trim().removeSurrounding("[", "]").substringBefore('%')
        if (!t.contains(':') || t.length > 45) return false
        if (!t.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) return false
        return runCatching { InetAddress.getByName(t) }.getOrNull() is java.net.Inet6Address
    }

    fun isIp(s: String): Boolean = isIpv4(s) || isIpv6(s)

    /** Host of a URL, or the bare domain itself, lower-cased ASCII (punycode). Null if not a domain. */
    fun hostOf(raw: String): String? {
        var t = raw.trim().trim('<', '>', '"', '\'', '(', ')', ',', ';')
        if (t.isEmpty()) return null
        val scheme = Regex("""(?i)^[a-z][a-z0-9+.\-]*://""")
        if (scheme.containsMatchIn(t)) t = t.replaceFirst(scheme, "")
        t = t.substringBefore('/').substringBefore('?').substringBefore('#')
        if (t.contains('@')) t = t.substringAfterLast('@')
        if (t.startsWith("[")) t = t.substringAfter('[').substringBefore(']') else if (t.count { it == ':' } == 1) t = t.substringBefore(':')
        t = t.trimEnd('.')
        if (t.isEmpty() || isIp(t)) return null
        val ascii = runCatching { IDN.toASCII(t, IDN.ALLOW_UNASSIGNED) }.getOrNull()?.lowercase() ?: return null
        if (!ascii.contains('.')) return null
        val labels = ascii.split('.')
        if (labels.any { it.isEmpty() || it.length > 63 || !it.matches(Regex("[a-z0-9_](?:[a-z0-9_\\-]*[a-z0-9_])?")) }) return null
        val tld = labels.last()
        if (!(tld.matches(Regex("[a-z]{2,63}")) || tld.startsWith("xn--"))) return null
        return ascii
    }

    private fun clean(text: String): String = text.take(MAX_INPUT).replace('\u00A0', ' ').trim()

    private fun stripPhoneTail(s: String): String = s.replace(Regex("""(?i)\s*(?:ext|extn|extension|x)\.?\s*\d+\s*$"""), "").trim()

    private fun digits(s: String) = s.count { it.isDigit() }

    private fun phoneCandidates(text: String): List<String> =
        PHONE.findAll(text).map { stripPhoneTail(it.value) }
            .filter { c ->
                val d = digits(c)
                d in 7..15 && !isIpv4(c.trim()) && !ZIP.matches(c.trim())
            }
            .map { it.trim() }
            .toList()

    private fun ipv6Candidates(text: String): List<String> =
        IPV6.findAll(text).map { it.value.trim(':', '.').let { v -> it.value } }
            .filter { isIpv6(it) }
            .map { it.trim() }
            .toList()

    /**
     * Detect the type and clean target. [override] forces a type (manual selector); the
     * extractor then looks for that type first and falls back to the trimmed text.
     */
    fun detect(raw: String, override: LookupType? = null): Detected {
        val text = clean(raw)
        if (text.isEmpty()) return Detected(override ?: LookupType.UNKNOWN, "", manual = override != null)
        val found = candidates(text)
        if (override != null && override != LookupType.UNKNOWN) {
            val hit = found.firstOrNull { it.first == override }
            val value = hit?.second ?: fallbackFor(override, text)
            return Detected(override, value, found.filter { it.second != value }.take(5), manual = true)
        }
        val best = found.firstOrNull() ?: return Detected(LookupType.UNKNOWN, text.take(300))
        return Detected(best.first, best.second, found.drop(1).take(5))
    }

    private fun fallbackFor(type: LookupType, text: String): String = when (type) {
        LookupType.DOMAIN -> hostOf(text) ?: text.take(253)
        LookupType.EMAIL -> text.removePrefix("mailto:").substringBefore('?').trim().take(254)
        LookupType.PHONE -> text.filter { it.isDigit() || it == '+' }.take(20)
        else -> text.take(300)
    }

    /** All candidates in priority order (best first). */
    private fun candidates(text: String): List<Pair<LookupType, String>> {
        val out = mutableListOf<Pair<LookupType, String>>()
        val whole = text.trim()

        // Email (also mailto:)
        EMAIL.findAll(text.removePrefix("mailto:")).forEach { out += LookupType.EMAIL to it.value.trimEnd('.') }

        // IP
        IPV4.findAll(text).map { it.value }.filter { isIpv4(it) }.forEach { out += LookupType.IP to it }
        ipv6Candidates(text).forEach { out += LookupType.IP to it }

        // URL → host (IP host becomes an IP lookup)
        URL.findAll(text).forEach { m ->
            val u = m.value.trimEnd('.', ',', ')', ';')
            val h = hostOf(u)
            if (h != null) out += LookupType.DOMAIN to h
            else {
                var rest = u.replaceFirst(Regex("""(?i)^[a-z]+://"""), "").substringBefore('/')
                rest = rest.removeSurrounding("[", "]").substringBefore(']')
                if (isIp(rest)) out += LookupType.IP to rest
                else if (rest.startsWith("[")) rest.removePrefix("[").substringBefore(']').takeIf { isIpv6(it) }?.let { out += LookupType.IP to it }
            }
        }

        // Address: street line (with the rest of the line, e.g. city/state/ZIP) or a bare ZIP.
        val street = STREET.find(text) ?: PO_BOX.find(text)
        val addressLike = street != null
        if (street != null) {
            val lineStart = text.lastIndexOf('\n', street.range.first).let { if (it < 0) 0 else it + 1 }
            val lineEnd = text.indexOf('\n', street.range.first).let { if (it < 0) text.length else it }
            val line = text.substring(lineStart, lineEnd).trim().trim(',', ';')
            // Keep from the street number onward when the line has a label before it ("Ship to: 12 Main St").
            val idx = line.indexOf(street.value)
            val from = if (idx > 0) line.substring(0, idx).let { pre -> Regex("""\d{1,6}[A-Za-z]?\s+$""").find(pre)?.range?.first ?: idx } else 0
            out += LookupType.ADDRESS to line.substring(from).trim().take(200)
        }

        // Phone: skip when the text is clearly a street address and the digits are a ZIP.
        val phones = phoneCandidates(text).filter { c ->
            val d = digits(c)
            !(addressLike && d <= 5) && !(d == 5 && ZIP.matches(c))
        }
        phones.forEach { out += LookupType.PHONE to it }

        // Bare domain
        DOMAIN.findAll(text).map { it.value.trimEnd('.') }.forEach { d ->
            if (!isIpv4(d) && hostOf(d) != null) out += LookupType.DOMAIN to (hostOf(d) ?: d)
        }

        // ZIP alone (or ZIP with a short place name like "Springfield, IL 62704")
        if (street == null) {
            val z = ZIP.find(text)
            if (z != null && (whole == z.value || (text.length <= 80 && Regex("""[A-Za-z]""").containsMatchIn(text) && phones.none { digits(it) >= 7 }))) {
                out += LookupType.ADDRESS to (if (whole == z.value) z.value else text.take(120))
            } else if (z != null && whole == z.value) {
                out += LookupType.ADDRESS to z.value
            }
        }

        // If the whole text is a plain address-looking string with commas and digits, treat as address.
        if (out.isEmpty() && whole.length in 6..200 && whole.contains(',') && whole.any { it.isDigit() } && whole.any { it.isLetter() }) {
            out += LookupType.ADDRESS to whole
        }

        // Priority tweaks: a whole-text exact match wins; an address with a street beats stray numbers.
        val distinct = out.distinctBy { it.first to it.second.lowercase() }
        val exact = distinct.firstOrNull { (_, v) -> v.equals(whole, true) || v.equals(whole.removePrefix("mailto:"), true) }
        val sorted = if (addressLike) {
            distinct.sortedBy { if (it.first == LookupType.ADDRESS) 0 else 1 }
        } else distinct
        return if (exact != null && !addressLike) listOf(exact) + sorted.filter { it != exact } else sorted
    }
}
