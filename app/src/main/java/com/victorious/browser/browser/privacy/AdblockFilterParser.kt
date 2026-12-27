package com.victorious.browser.browser.privacy

/**
 * Pure-Kotlin Adblock Plus filter-list parser (EasyList / EasyPrivacy / custom lists).
 *
 * No filter list contents are bundled in this repo or APK; lists are downloaded on-device
 * at runtime from their publishers under their own licenses.
 */
enum class AdblockResourceType(val bit: Int) {
    SCRIPT(1 shl 0),
    IMAGE(1 shl 1),
    STYLESHEET(1 shl 2),
    XMLHTTPREQUEST(1 shl 3),
    SUBDOCUMENT(1 shl 4),
    MEDIA(1 shl 5),
    FONT(1 shl 6),
    OTHER(1 shl 7),
}

data class AdblockNetworkRule(
    val pattern: String,
    val isException: Boolean = false,
    /** Set for `||host...` rules so matching can index directly by host suffix. */
    val anchorHost: String? = null,
    /** True when the rule is solely `||host^` or `||host` (no path/query/wildcard matching needed). */
    val isPureDomain: Boolean = false,
    val domainAnchor: Boolean = false,
    val startAnchor: Boolean = false,
    val endAnchor: Boolean = false,
    val isImportant: Boolean = false,
    val matchCase: Boolean = false,
    /** true = third-party only, false = first-party only, null = either. */
    val thirdParty: Boolean? = null,
    /** Bitmask of included resource types (0 = all types). */
    val includeTypes: Int = 0,
    /** Bitmask of excluded resource types (0 = none excluded). */
    val excludeTypes: Int = 0,
    val includeDomains: Set<String> = emptySet(),
    val excludeDomains: Set<String> = emptySet(),
    /** Best alphanumeric keyword token for inverted-index lookup (null if none). */
    val token: String? = null,
)

data class AdblockCosmeticRule(
    val selector: String,
    val isException: Boolean = false,
    val includeDomains: Set<String> = emptySet(),
    val excludeDomains: Set<String> = emptySet(),
) {
    val isGeneric: Boolean get() = includeDomains.isEmpty()
}

data class ParsedFilterList(
    val networkRules: List<AdblockNetworkRule>,
    val cosmeticRules: List<AdblockCosmeticRule>,
    val expiresHours: Int? = null,
    val skippedUnsupported: Int = 0,
    val totalLines: Int = 0,
) {
    val totalRules: Int get() = networkRules.size + cosmeticRules.size
}

object AdblockFilterParser {
        private val EXPIRES_RE = Regex("""^!\s*expires\s*:\s*(\d+)\s*(days?|d|hours?|h)\b""", RegexOption.IGNORE_CASE)
        private val HOST_CHARS_RE = Regex("""^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+$""")
    private val COSMETIC_PREFIX_RE = Regex("""^[~a-z0-9.,-]*$""")

    private val PROCEDURAL_MARKERS = listOf(
        "+js(",
        ":has(",
        ":has-text(",
        ":xpath(",
        ":upward(",
        ":matches-css(",
        ":matches-path(",
        ":matches-attr(",
        ":style(",
        ":remove(",
        ":remove-attr(",
        ":remove-class(",
        ":-abp-",
        ":min-text-length(",
        ":watch-attr(",
    )

    private val STOP_TOKENS = setOf(
        "http", "https", "www", "com", "net", "org", "html", "htm",
        "php", "asp", "jsp", "cdn", "api", "static", "assets", "js", "css",
    )

    fun parse(text: String): ParsedFilterList {
        val network = ArrayList<AdblockNetworkRule>()
        val cosmetic = ArrayList<AdblockCosmeticRule>()
        var expiresHours: Int? = null
        var skippedUnsupported = 0
        var totalLines = 0

        text.lineSequence().forEach { rawLine ->
            totalLines++
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("!")) {
                if (expiresHours == null) {
                    EXPIRES_RE.find(line)?.let { m ->
                        val amount = m.groupValues[1].toIntOrNull() ?: return@let
                        val unit = m.groupValues[2].lowercase()
                        val hours = if (unit.startsWith("d")) amount * 24 else amount
                        if (hours > 0) expiresHours = hours
                    }
                }
                return@forEach
            }
            if (line.startsWith("[Adblock", ignoreCase = true)) return@forEach

            // Check cosmetic / element-hiding rules first.
            val cosmeticOutcome = tryParseCosmetic(line)
            if (cosmeticOutcome != CosmeticParse.NOT_COSMETIC) {
                when (cosmeticOutcome) {
                    is CosmeticParse.Rule -> cosmetic.add(cosmeticOutcome.rule)
                    CosmeticParse.Unsupported -> skippedUnsupported++
                    CosmeticParse.NOT_COSMETIC -> Unit
                }
                return@forEach
            }

            when (val netOutcome = parseNetworkRule(line)) {
                is NetworkParse.Rule -> network.add(netOutcome.rule)
                NetworkParse.Unsupported -> skippedUnsupported++
                NetworkParse.Ignored -> Unit
            }
        }

        return ParsedFilterList(
            networkRules = network,
            cosmeticRules = cosmetic,
            expiresHours = expiresHours,
            skippedUnsupported = skippedUnsupported,
            totalLines = totalLines,
        )
    }

    private sealed class CosmeticParse {
        data object NOT_COSMETIC : CosmeticParse()
        data object Unsupported : CosmeticParse()
        data class Rule(val rule: AdblockCosmeticRule) : CosmeticParse()
    }

    private sealed class NetworkParse {
        data object Ignored : NetworkParse()
        data object Unsupported : NetworkParse()
        data class Rule(val rule: AdblockNetworkRule) : NetworkParse()
    }

    private fun tryParseCosmetic(line: String): CosmeticParse {
        // Extended / procedural cosmetic syntax — skip safely rather than mis-applying.
        for (marker in listOf("#@#", "#?#", "#$#", "#@?#", "#@$#", "##")) {
            val idx = line.indexOf(marker)
            if (idx < 0) continue
            val prefix = line.substring(0, idx).lowercase()
            // Avoid mistaking a URL fragment like http://example.com/a##b for a cosmetic rule.
            if (prefix.contains("://") || prefix.contains('/')) continue
            if (prefix.isNotEmpty() && !COSMETIC_PREFIX_RE.matches(prefix)) continue

            if (marker == "#?#" || marker == "#$#" || marker == "#@?#" || marker == "#@$#") {
                return CosmeticParse.Unsupported
            }
            val selector = line.substring(idx + marker.length).trim()
            if (selector.isEmpty() || selector.length > 512) return CosmeticParse.Unsupported
            val lowerSel = selector.lowercase()
            if (PROCEDURAL_MARKERS.any { lowerSel.contains(it) }) return CosmeticParse.Unsupported
            if ('{' in selector || '}' in selector || '\n' in selector || '\r' in selector || lowerSel.contains("</style")) {
                return CosmeticParse.Unsupported
            }

            val include = HashSet<String>()
            val exclude = HashSet<String>()
            if (prefix.isNotEmpty()) {
                for (part in prefix.split(',')) {
                    val d = part.trim().removeSuffix(".")
                    if (d.isEmpty()) continue
                    if (d.startsWith("~")) {
                        val h = d.substring(1).trim()
                        if (h.isNotEmpty()) exclude.add(h)
                    } else {
                        include.add(d)
                    }
                }
            }
            return CosmeticParse.Rule(
                AdblockCosmeticRule(
                    selector = selector,
                    isException = marker == "#@#",
                    includeDomains = include,
                    excludeDomains = exclude,
                ),
            )
        }
        return CosmeticParse.NOT_COSMETIC
    }

    private fun parseNetworkRule(line: String): NetworkParse {
        var work = line
        val isException = work.startsWith("@@")
        if (isException) work = work.substring(2)

        // Split $options from pattern (only when not a regex rule).
        var patternPart = work
        var optionsPart: String? = null
        val dollarIdx = work.lastIndexOf('$')
        if (dollarIdx >= 0 && !(work.startsWith("/") && work.endsWith("/") && work.length > 2)) {
            val candidateOpts = work.substring(dollarIdx + 1)
            // Options never contain '/' or '?' unless malformed; if they don't, treat as options.
            if (candidateOpts.isNotEmpty() && '/' !in candidateOpts && '?' !in candidateOpts) {
                patternPart = work.substring(0, dollarIdx)
                optionsPart = candidateOpts
            }
        }

        // Skip regex rules /.../ safely.
        if (patternPart.length >= 2 && patternPart.startsWith("/") && patternPart.endsWith("/")) {
            return NetworkParse.Unsupported
        }

        var isImportant = false
        var matchCase = false
        var thirdParty: Boolean? = null
        var includeTypes = 0
        var excludeTypes = 0
        val includeDomains = HashSet<String>()
        val excludeDomains = HashSet<String>()

        if (optionsPart != null) {
            for (rawOpt in optionsPart.split(',')) {
                val opt = rawOpt.trim()
                if (opt.isEmpty()) continue
                val eqIdx = opt.indexOf('=')
                if (eqIdx >= 0) {
                    val key = opt.substring(0, eqIdx).trim().lowercase()
                    val value = opt.substring(eqIdx + 1).trim()
                    when (key) {
                        "domain", "from" -> {
                            if (value.isEmpty()) return NetworkParse.Unsupported
                            for (part in value.split('|')) {
                                val d = part.trim().lowercase().removeSuffix(".")
                                if (d.isEmpty()) continue
                                if (d.startsWith("~")) {
                                    val h = d.substring(1).trim()
                                    if (h.isNotEmpty()) excludeDomains.add(h)
                                } else {
                                    includeDomains.add(d)
                                }
                            }
                        }
                        // Unsupported parameterized options (redirect=, csp=, rewrite=, removeparam=, header=, etc.)
                        else -> return NetworkParse.Unsupported
                    }
                    continue
                }

                val lower = opt.lowercase()
                val negated = lower.startsWith("~")
                val name = if (negated) lower.substring(1) else lower
                when (name) {
                    "third-party", "3p" -> thirdParty = !negated
                    "first-party", "1p" -> thirdParty = negated
                    "important" -> if (!negated) isImportant = true else return NetworkParse.Unsupported
                    "match-case" -> if (!negated) matchCase = true else return NetworkParse.Unsupported
                    "all" -> if (negated) return NetworkParse.Unsupported
                    "script" -> if (negated) excludeTypes = excludeTypes or AdblockResourceType.SCRIPT.bit else includeTypes = includeTypes or AdblockResourceType.SCRIPT.bit
                    "image" -> if (negated) excludeTypes = excludeTypes or AdblockResourceType.IMAGE.bit else includeTypes = includeTypes or AdblockResourceType.IMAGE.bit
                    "stylesheet", "css" -> if (negated) excludeTypes = excludeTypes or AdblockResourceType.STYLESHEET.bit else includeTypes = includeTypes or AdblockResourceType.STYLESHEET.bit
                    "xmlhttprequest", "xhr", "fetch" -> if (negated) excludeTypes = excludeTypes or AdblockResourceType.XMLHTTPREQUEST.bit else includeTypes = includeTypes or AdblockResourceType.XMLHTTPREQUEST.bit
                    "subdocument", "frame" -> if (negated) excludeTypes = excludeTypes or AdblockResourceType.SUBDOCUMENT.bit else includeTypes = includeTypes or AdblockResourceType.SUBDOCUMENT.bit
                    "media" -> if (negated) excludeTypes = excludeTypes or AdblockResourceType.MEDIA.bit else includeTypes = includeTypes or AdblockResourceType.MEDIA.bit
                    "font" -> if (negated) excludeTypes = excludeTypes or AdblockResourceType.FONT.bit else includeTypes = includeTypes or AdblockResourceType.FONT.bit
                    "other", "ping", "beacon", "websocket", "object", "object-subrequest", "dtd" ->
                        if (negated) excludeTypes = excludeTypes or AdblockResourceType.OTHER.bit else includeTypes = includeTypes or AdblockResourceType.OTHER.bit
                    // Any unsupported flag (popup, document, elemhide, generichide, badfilter, csp, redirect, etc.)
                    else -> return NetworkParse.Unsupported
                }
            }
        }

        // Parse anchors.
        var domainAnchor = false
        var startAnchor = false
        var endAnchor = false
        var pat = patternPart

        if (pat.startsWith("||")) {
            domainAnchor = true
            pat = pat.substring(2)
        } else if (pat.startsWith("|")) {
            startAnchor = true
            pat = pat.substring(1)
        }
        if (pat.endsWith("|")) {
            endAnchor = true
            pat = pat.substring(0, pat.length - 1)
        }

        // Trim redundant outer wildcards when unanchored on that side.
        if (!domainAnchor && !startAnchor) {
            while (pat.startsWith("*")) pat = pat.substring(1)
        }
        if (!endAnchor) {
            while (pat.endsWith("*")) pat = pat.substring(0, pat.length - 1)
        }

        // Never allow an empty pattern to match every request unless scoped to specific domains.
        if (pat.isEmpty() && includeDomains.isEmpty()) return NetworkParse.Ignored

        val normalizedPat = if (matchCase) pat else pat.lowercase()

        // Fast-path host extraction for ||domain... rules.
        var anchorHost: String? = null
        var isPureDomain = false
        if (domainAnchor && normalizedPat.isNotEmpty()) {
            val lowerPat = normalizedPat.lowercase()
            val strippedCaret = if (lowerPat.endsWith("^") && lowerPat.indexOf('^') == lowerPat.length - 1) {
                lowerPat.substring(0, lowerPat.length - 1)
            } else {
                lowerPat
            }
            if (!endAnchor && HOST_CHARS_RE.matches(strippedCaret)) {
                anchorHost = strippedCaret
                isPureDomain = true
            } else {
                // Extract leading host prefix before '/', '^', ':', '?', '*'
                val endHostIdx = lowerPat.indexOfFirst { it == '/' || it == '^' || it == ':' || it == '?' || it == '*' }
                val candidateHost = if (endHostIdx > 0) lowerPat.substring(0, endHostIdx) else ""
                if (HOST_CHARS_RE.matches(candidateHost)) {
                    anchorHost = candidateHost
                }
            }
        }

        val token = if (anchorHost != null) null else extractBestToken(normalizedPat.lowercase(), startAnchored = startAnchor || domainAnchor, endAnchored = endAnchor)

        return NetworkParse.Rule(
            AdblockNetworkRule(
                pattern = normalizedPat,
                isException = isException,
                anchorHost = anchorHost,
                isPureDomain = isPureDomain,
                domainAnchor = domainAnchor,
                startAnchor = startAnchor,
                endAnchor = endAnchor,
                isImportant = isImportant,
                matchCase = matchCase,
                thirdParty = thirdParty,
                includeTypes = includeTypes,
                excludeTypes = excludeTypes,
                includeDomains = includeDomains,
                excludeDomains = excludeDomains,
                token = token,
            ),
        )
    }

    /**
     * Pick the most selective >=3-char alphanumeric token from [pattern] that is bounded on both
     * sides by non-wildcard separators (or anchors), so any matching URL is guaranteed to contain
     * the exact same whole alphanumeric token.
     */
    internal fun extractBestToken(
        pattern: String,
        startAnchored: Boolean = false,
        endAnchored: Boolean = false,
    ): String? {
        var bestNonStop: String? = null
        var bestAny: String? = null
        var start = -1
        for (i in 0..pattern.length) {
            val ch = if (i < pattern.length) pattern[i] else ' '
            val isAlnum = (ch in 'a'..'z') || (ch in '0'..'9')
            if (isAlnum) {
                if (start < 0) start = i
            } else if (start >= 0) {
                val len = i - start
                val leftBounded = (start > 0 && pattern[start - 1] != '*') || (start == 0 && startAnchored)
                val rightBounded = (i < pattern.length && pattern[i] != '*') || (i == pattern.length && endAnchored)
                if (len >= 3 && leftBounded && rightBounded) {
                    val tok = pattern.substring(start, i)
                    if (bestAny == null || tok.length > bestAny.length) bestAny = tok
                    if (tok !in STOP_TOKENS && (bestNonStop == null || tok.length > bestNonStop.length)) {
                        bestNonStop = tok
                    }
                }
                start = -1
            }
        }
        return bestNonStop ?: bestAny
    }
}
