package com.victorious.browser.linkcheck

import com.victorious.browser.antiphish.DomainAnalyzer
import com.victorious.browser.antiphish.KnownGoodBrands

/**
 * Offline checks on the shape of a link: no network at all. Reuses the anti-phishing
 * detector's host heuristics ([DomainAnalyzer]) for lookalikes, punycode, mixed scripts,
 * suspicious TLDs and odd host structure, and adds link-level tricks on top
 * (user:pass@, numeric IPs, obfuscation, length, shorteners, risky downloads).
 */
object UrlStructure {

    /** Common link shorteners and redirect services. Expanding them is the main reason to check. */
    val SHORTENERS: Set<String> = setOf(
        "bit.ly", "bitly.com", "j.mp", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "buff.ly", "is.gd", "v.gd",
        "rb.gy", "cutt.ly", "shorturl.at", "rebrand.ly", "t.ly", "tiny.cc", "s.id", "lnkd.in", "fb.me",
        "amzn.to", "amzn.eu", "youtu.be", "wp.me", "bl.ink", "short.io", "soo.gd", "clck.ru", "qr.ae",
        "trib.al", "dlvr.it", "ift.tt", "shorte.st", "adf.ly", "bit.do", "linktr.ee", "tr.ee", "x.co",
        "u.to", "cli.re", "zpr.io", "urlz.fr", "snip.ly", "spoti.fi", "apple.co", "g.co", "forms.gle",
        "maps.app.goo.gl", "page.link", "1url.com", "2no.co", "han.gl", "me2.do", "surl.li", "gg.gg",
    )

    /** File types that install or run code when opened. */
    val RISKY_EXTENSIONS: Set<String> = setOf(
        "apk", "xapk", "apks", "exe", "msi", "scr", "bat", "cmd", "com", "pif", "vbs", "js", "jse", "wsf",
        "ps1", "jar", "dmg", "pkg", "iso", "img", "lnk", "hta", "cpl", "reg", "docm", "xlsm", "pptm",
    )

    private val REDIRECT_PARAMS = setOf(
        "url", "u", "redirect", "redirect_uri", "redirect_url", "redir", "next", "target", "dest",
        "destination", "goto", "continue", "return", "returnurl", "return_to", "out", "link", "to",
    )

    private val LURE_WORDS = listOf(
        "login", "log-in", "signin", "sign-in", "verify", "verification", "account", "secure", "update",
        "unlock", "suspended", "confirm", "wallet", "password", "billing", "invoice", "recover",
    )

    const val LONG_URL = 200
    const val VERY_LONG_URL = 1000

    fun isShortener(host: String): Boolean {
        val h = DomainAnalyzer.normalizeHost(host).removePrefix("www.")
        return h in SHORTENERS || h.endsWith(".page.link")
    }

    /**
     * Reads a host written as a single number, hex, or octal (e.g. "3232235777",
     * "0xC0A80001", "0300.0250.0.1") the way browsers do, and returns the dotted IPv4 form.
     * Plain dotted-decimal returns null (that is an ordinary IP, handled separately).
     */
    fun obfuscatedIpv4(host: String): String? {
        val h = host.trim().lowercase()
        if (h.isEmpty() || h.any { !(it.isDigit() || it == '.' || it == 'x' || it in 'a'..'f') }) return null
        val parts = h.split('.')
        if (parts.size > 4 || parts.any { it.isEmpty() }) return null
        val plainDotted = parts.size == 4 && parts.all { p -> p.all(Char::isDigit) && (p == "0" || !p.startsWith("0")) }
        if (plainDotted) return null
        val nums = parts.map { p ->
            when {
                p.startsWith("0x") -> p.drop(2).takeIf { it.isNotEmpty() }?.toLongOrNull(16)
                p.length > 1 && p.startsWith("0") && p.all(Char::isDigit) -> p.drop(1).toLongOrNull(8)
                p.all(Char::isDigit) -> p.toLongOrNull()
                else -> null
            } ?: return null
        }
        // a.b.c.d / a.b.(16-bit) / a.(24-bit) / (32-bit)
        val value: Long = when (nums.size) {
            1 -> nums[0].takeIf { it <= 0xFFFFFFFFL }
            2 -> if (nums[0] <= 255 && nums[1] <= 0xFFFFFF) (nums[0] shl 24) or nums[1] else null
            3 -> if (nums[0] <= 255 && nums[1] <= 255 && nums[2] <= 0xFFFF) (nums[0] shl 24) or (nums[1] shl 16) or nums[2] else null
            4 -> if (nums.all { it <= 255 }) (nums[0] shl 24) or (nums[1] shl 16) or (nums[2] shl 8) or nums[3] else null
            else -> null
        } ?: return null
        // A lone small decimal number is more likely a typo than an IP.
        if (nums.size == 1 && parts[0].all(Char::isDigit) && value < 0x01000000L) return null
        return "${(value shr 24) and 255}.${(value shr 16) and 255}.${(value shr 8) and 255}.${value and 255}"
    }

    /** True for loopback, private, link-local, CGNAT and other non-public literal addresses. */
    fun isPrivateAddress(host: String): Boolean {
        val h = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal")) return true
        if (h.contains(':')) {
            return h == "::1" || h == "::" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd") ||
                h.startsWith("::ffff:127.") || h.startsWith("::ffff:10.") || h.startsWith("::ffff:192.168.")
        }
        val dotted = obfuscatedIpv4(h) ?: h
        val segs = dotted.split('.')
        val p = segs.mapNotNull { it.toIntOrNull() }
        if (p.size != 4 || segs.size != 4) return false
        return p[0] == 10 || p[0] == 127 || p[0] == 0 ||
            (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) ||
            (p[0] == 169 && p[1] == 254) || (p[0] == 100 && p[1] in 64..127) || p[0] >= 224
    }

    /** Fraction of characters that are part of %XX escapes. */
    fun percentEncodedRatio(s: String): Double {
        if (s.isEmpty()) return 0.0
        val escapes = Regex("%[0-9A-Fa-f]{2}").findAll(s).count()
        return (escapes * 3).toDouble() / s.length
    }

    fun analyze(
        p: LinkInput.Parsed,
        knownGood: Collection<String> = KnownGoodBrands.DEFAULT_DOMAINS,
    ): List<Finding> {
        val out = mutableListOf<Finding>()
        fun add(code: String, sev: Severity, title: String, detail: String = "") {
            out += Finding(code, sev, title, detail, FindingGroup.STRUCTURE)
        }
        when (p.scheme) {
            "javascript", "vbscript" -> {
                add("script_scheme", Severity.CRITICAL, "This is a script, not a web address", "\"${p.scheme}:\" links run code when tapped.")
                return out
            }
            "data" -> {
                add("data_scheme", Severity.CRITICAL, "This link carries a whole page inside it", "\"data:\" links are a common way to hide fake login pages.")
                return out
            }
            "http", "https" -> Unit
            "ftp" -> add("ftp", Severity.LOW, "Old FTP link", "FTP is unencrypted and rarely used for normal sites.")
            else -> {
                add("other_scheme", Severity.MEDIUM, "Not a web link (\"${p.scheme}:\")", "It would open another app instead of a web page. It can't be checked online.")
                return out
            }
        }
        val host = p.host
        if (p.scheme == "http") add("no_https", Severity.LOW, "Not encrypted (http)", "Anything you type on this page can be read on the way.")

        // user:pass@ tricks — the real site is what comes after the @.
        p.userInfo?.let { ui ->
            val decoded = runCatching { java.net.URLDecoder.decode(ui, "UTF-8") }.getOrDefault(ui)
            val looksLikeHost = Regex("""(?i)[a-z0-9-]+\.[a-z]{2,}""").containsMatchIn(decoded)
            if (looksLikeHost) {
                add("userinfo_trick", Severity.CRITICAL, "Fake address before an @",
                    "The link starts with \"${decoded.take(80)}\" but really goes to $host. Everything before the @ is ignored.")
            } else {
                add("userinfo", Severity.HIGH, "Hidden username or password in the link",
                    "Text before the @ (\"${decoded.take(60)}\") is not the site. The real site is $host.")
            }
        }

        // IP addresses instead of names.
        val obf = obfuscatedIpv4(host)
        when {
            obf != null -> add("ip_obfuscated", Severity.HIGH, "Disguised IP address", "\"$host\" is the IP address $obf written in a hidden form.")
            DomainAnalyzer.isIpLiteral(host) -> add("ip_host", Severity.MEDIUM, "Uses a raw IP address instead of a name", "Real companies almost always use a domain name.")
        }
        if (isPrivateAddress(host)) add("private_host", Severity.MEDIUM, "Points at a local or private address", "$host is on your own network or this phone, not the internet.")

        val isIp = obf != null || DomainAnalyzer.isIpLiteral(host)
        if (!isIp && host.isNotEmpty()) {
            // Punycode / homoglyphs (anti-phish detector).
            val punycode = DomainAnalyzer.isPunycode(host) || DomainAnalyzer.hasNonAscii(host)
            if (DomainAnalyzer.hasMixedScriptLabel(host)) {
                add("mixed_script", Severity.HIGH, "Mixes alphabets in one name",
                    "\"${p.hostUnicode}\" mixes letters from different alphabets, a classic lookalike trick. Real address: $host")
            } else if (punycode) {
                add("idn", Severity.LOW, "Uses non-English letters",
                    "Shown as \"${p.hostUnicode}\", really \"$host\". Fine for local-language sites, risky if it imitates a brand.")
            }
            DomainAnalyzer.findLookalike(host, knownGood)?.let { m ->
                val how = when {
                    m.viaSkeleton -> "uses lookalike letters"
                    m.distance > 0 -> "is ${m.distance} letter${if (m.distance == 1) "" else "s"} away"
                    else -> "puts the brand name inside a different site"
                }
                add("lookalike", if (m.viaSkeleton || punycode) Severity.CRITICAL else Severity.HIGH,
                    "Looks like ${m.knownDomain} but isn't", "\"${p.hostUnicode}\" $how.")
            }
            val tld = DomainAnalyzer.tld(host)
            if (tld in DomainAnalyzer.SUSPICIOUS_TLDS) {
                add("suspicious_tld", Severity.LOW, "Ending often used by scam sites (.$tld)", "Not proof of anything, just more common in abuse reports.")
            }
            DomainAnalyzer.structuralFlags(host).forEachIndexed { i, flag -> add("structure_$i", Severity.LOW, flag) }
            if (p.hostAsWritten.contains('%')) add("host_encoded", Severity.HIGH, "Site name is hidden with % codes", "The name is written as \"${p.hostAsWritten}\".")
            if (isShortener(host)) add("shortener", Severity.INFO, "Short link", "${host.removePrefix("www.")} hides the real address. Run the online check to expand it.")
        }

        if (p.port != null && p.port != 80 && p.port != 443) {
            add("odd_port", Severity.LOW, "Unusual port (${p.port})", "Normal websites use the default port.")
        }

        val full = p.url
        when {
            full.length > VERY_LONG_URL -> add("very_long", Severity.MEDIUM, "Extremely long link (${full.length} characters)", "Very long links are often used to hide where they go.")
            full.length > LONG_URL -> add("long", Severity.LOW, "Long link (${full.length} characters)")
        }
        val pathQuery = p.path + "?" + p.query
        if (percentEncodedRatio(pathQuery) > 0.3 && pathQuery.length > 30) {
            add("obfuscated", Severity.MEDIUM, "Heavily scrambled with % codes", "Much of the link is encoded so you can't read it.")
        }
        if (Regex("%25[0-9A-Fa-f]{2}").containsMatchIn(full)) add("double_encoded", Severity.LOW, "Double-encoded characters")
        if (p.original.contains('\\')) add("backslash", Severity.MEDIUM, "Backslashes in the link", "Some apps and browsers read these differently, which can hide the real site.")

        // A URL nested in a redirect parameter: the link may bounce you somewhere else.
        UrlNesting.nestedTargets(p.query).firstOrNull { (_, target) ->
            val tHost = LinkInput.parse(target)?.host
            tHost != null && tHost != host
        }?.let { (param, target) ->
            val tHost = LinkInput.parse(target)?.host
            add("redirect_param", if (param.lowercase() in REDIRECT_PARAMS) Severity.LOW else Severity.INFO,
                "Forwards to another site", "The \"$param\" part sends you on to $tHost.")
        }

        val lastSegment = p.path.substringAfterLast('/').substringBefore(';').lowercase()
        val ext = lastSegment.substringAfterLast('.', "")
        if (ext in RISKY_EXTENSIONS) add("risky_download", Severity.MEDIUM, "Downloads a .$ext file", "Files like this can install or run programs. Only open them from sources you trust.")

        if (!isIp && host.isNotEmpty()) {
            val reg = DomainAnalyzer.registrableDomain(host)
            val lure = LURE_WORDS.filter { word -> host.contains(word) }
            if (lure.isNotEmpty() && knownGood.none { DomainAnalyzer.isSameOrSubdomain(host, it) }) {
                add("lure_words", Severity.LOW, "Bait words in the site name", "\"${lure.joinToString()}\" in $reg is common in fake login pages.")
            }
        }
        return out
    }
}

/** Finds URLs tucked inside query parameters (open-redirect style links). Pure. */
object UrlNesting {
    fun nestedTargets(query: String): List<Pair<String, String>> {
        if (query.isBlank()) return emptyList()
        return query.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val key = pair.substring(0, eq)
            var v = pair.substring(eq + 1)
            repeat(2) { v = runCatching { java.net.URLDecoder.decode(v, "UTF-8") }.getOrDefault(v) }
            if (Regex("(?i)^(https?:)?//[^/]").containsMatchIn(v)) key to (if (v.startsWith("//")) "https:$v" else v) else null
        }
    }
}
