package com.victorious.browser.browser.privacy

import com.victorious.browser.export.EndpointSecurity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Safety policy for ad/tracker blocking:
 *  - Never block top-level main-frame navigations.
 *  - Never block loopback, RFC1918 LAN, Tailscale/Headscale mesh (100.64.0.0/10),
 *    single-label hosts, or .local/.internal/.ts.net fleet panels.
 */
object AdblockSafety {
    fun isBypassedHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return true
        return EndpointSecurity.isPrivateHost(host)
    }
}

/** Best-effort WebView subresource classification from request headers and URL extension. */
object AdblockResourceClassifier {
    fun classify(url: String, headers: Map<String, String> = emptyMap()): AdblockResourceType {
        // Case-insensitive header lookup without allocating a new map.
        var secFetchDest: String? = null
        var accept: String? = null
        var xrw: String? = null
        for ((k, v) in headers) {
            when {
                k.equals("Sec-Fetch-Dest", ignoreCase = true) -> secFetchDest = v.lowercase()
                k.equals("Accept", ignoreCase = true) -> accept = v.lowercase()
                k.equals("X-Requested-With", ignoreCase = true) -> xrw = v.lowercase()
            }
        }

        when (secFetchDest) {
            "script", "worker", "sharedworker", "serviceworker" -> return AdblockResourceType.SCRIPT
            "image" -> return AdblockResourceType.IMAGE
            "style" -> return AdblockResourceType.STYLESHEET
            "iframe", "frame" -> return AdblockResourceType.SUBDOCUMENT
            "audio", "video", "track" -> return AdblockResourceType.MEDIA
            "font" -> return AdblockResourceType.FONT
            "empty" -> if (xrw == "xmlhttprequest") return AdblockResourceType.XMLHTTPREQUEST
        }

        if (xrw == "xmlhttprequest") return AdblockResourceType.XMLHTTPREQUEST

        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val dot = path.lastIndexOf('.')
        val slash = path.lastIndexOf('/')
        if (dot > slash && dot >= 0) {
            when (path.substring(dot + 1)) {
                "js", "mjs", "cjs" -> return AdblockResourceType.SCRIPT
                "css" -> return AdblockResourceType.STYLESHEET
                "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "bmp" -> return AdblockResourceType.IMAGE
                "woff", "woff2", "ttf", "otf", "eot" -> return AdblockResourceType.FONT
                "mp4", "webm", "mp3", "ogg", "m4a", "m4v", "m3u8", "mpd", "wav" -> return AdblockResourceType.MEDIA
            }
        }

        if (accept != null) {
            when {
                accept.startsWith("text/css") -> return AdblockResourceType.STYLESHEET
                accept.startsWith("image/") -> return AdblockResourceType.IMAGE
                accept.contains("application/json") -> return AdblockResourceType.XMLHTTPREQUEST
                accept.startsWith("audio/") || accept.startsWith("video/") -> return AdblockResourceType.MEDIA
                accept.startsWith("font/") -> return AdblockResourceType.FONT
            }
        }

        return AdblockResourceType.OTHER
    }
}

data class AdblockMatchResult(
    val blocked: Boolean,
    val matchedPattern: String? = null,
    val isException: Boolean = false,
)

/**
 * Indexed Adblock Plus network + cosmetic matcher.
 *
 * Network rules are partitioned into three buckets (important blocks, exceptions, normal blocks)
 * and indexed by:
 *  1. `anchorHost` (O(host-depth) HashMap lookup for `||domain...` rules — majority of EasyList/EasyPrivacy)
 *  2. `token` (inverted index on longest >=3-char alphanumeric keyword)
 *  3. `generic` (small fallback list for rules with no host anchor or >=3-char token)
 */
class AdblockMatcher private constructor(
    private val importantIndex: RuleIndex,
    private val exceptionIndex: RuleIndex,
    private val normalIndex: RuleIndex,
    private val genericCosmetic: List<String>,
    private val domainCosmetic: Map<String, List<AdblockCosmeticRule>>,
    private val genericCosmeticExceptions: Set<String>,
    private val domainCosmeticExceptions: Map<String, List<AdblockCosmeticRule>>,
    val networkRuleCount: Int,
    val cosmeticRuleCount: Int,
) {
    val totalRuleCount: Int get() = networkRuleCount + cosmeticRuleCount

    fun shouldBlock(
        requestUrl: String,
        pageUrl: String?,
        isMainFrame: Boolean,
        resourceType: AdblockResourceType = AdblockResourceType.OTHER,
        allowlistedHosts: Set<String> = emptySet(),
    ): AdblockMatchResult {
        if (isMainFrame) return NOT_BLOCKED
        if (networkRuleCount == 0) return NOT_BLOCKED

        val requestHost = HostUtil.hostOf(requestUrl) ?: return NOT_BLOCKED
        if (AdblockSafety.isBypassedHost(requestHost)) return NOT_BLOCKED

        val pageHost = HostUtil.hostOf(pageUrl)
        if (pageHost != null) {
            if (AdblockSafety.isBypassedHost(pageHost)) return NOT_BLOCKED
            if (allowlistedHosts.isNotEmpty() && allowlistedHosts.any { HostUtil.matchesSuffix(pageHost, it) }) {
                return NOT_BLOCKED
            }
        }

        val lowerUrl = requestUrl.lowercase()
        val isThirdParty = HostUtil.isThirdParty(requestHost, pageHost)
        val tokens = extractUrlTokens(lowerUrl)

        // 1. $important blocking rules override @@ exceptions.
        importantIndex.findMatch(requestUrl, lowerUrl, requestHost, pageHost, isThirdParty, resourceType, tokens)?.let {
            return AdblockMatchResult(blocked = true, matchedPattern = it.pattern, isException = false)
        }

        // 2. @@ exception rules override normal blocking rules.
        exceptionIndex.findMatch(requestUrl, lowerUrl, requestHost, pageHost, isThirdParty, resourceType, tokens)?.let {
            return AdblockMatchResult(blocked = false, matchedPattern = it.pattern, isException = true)
        }

        // 3. Normal blocking rules.
        normalIndex.findMatch(requestUrl, lowerUrl, requestHost, pageHost, isThirdParty, resourceType, tokens)?.let {
            return AdblockMatchResult(blocked = true, matchedPattern = it.pattern, isException = false)
        }

        return NOT_BLOCKED
    }

    /**
     * Build a compact `display:none !important` stylesheet for [pageUrl], or null if none apply.
     * Skips local/private/mesh hosts and allowlisted sites. Caps total selectors to [maxSelectors].
     */
    fun cosmeticCssFor(
        pageUrl: String?,
        allowlistedHosts: Set<String> = emptySet(),
        maxSelectors: Int = DEFAULT_MAX_COSMETIC_SELECTORS,
    ): String? {
        if (cosmeticRuleCount == 0 || maxSelectors <= 0) return null
        val pageHost = HostUtil.hostOf(pageUrl) ?: return null
        if (AdblockSafety.isBypassedHost(pageHost)) return null
        if (allowlistedHosts.isNotEmpty() && allowlistedHosts.any { HostUtil.matchesSuffix(pageHost, it) }) {
            return null
        }

        // Collect active #@# exceptions for this host.
        val excluded = HashSet<String>(genericCosmeticExceptions)
        forEachHostSuffix(pageHost) { suffix ->
            domainCosmeticExceptions[suffix]?.forEach { rule ->
                if (!matchesAnyDomain(pageHost, rule.excludeDomains)) {
                    excluded.add(rule.selector)
                }
            }
        }

        val selectors = LinkedHashSet<String>()
        // Prioritize domain-specific selectors first.
        forEachHostSuffix(pageHost) { suffix ->
            domainCosmetic[suffix]?.forEach { rule ->
                if (selectors.size >= maxSelectors) return@forEach
                if (rule.selector !in excluded && !matchesAnyDomain(pageHost, rule.excludeDomains)) {
                    selectors.add(rule.selector)
                }
            }
        }
        // Fill remaining budget with generic selectors.
        for (sel in genericCosmetic) {
            if (selectors.size >= maxSelectors) break
            if (sel !in excluded) selectors.add(sel)
        }

        if (selectors.isEmpty()) return null
        return selectors.joinToString(",") + "{display:none!important;}"
    }

    private class RuleIndex(
        val byDomain: Map<String, List<AdblockNetworkRule>>,
        val byToken: Map<String, List<AdblockNetworkRule>>,
        val generic: List<AdblockNetworkRule>,
    ) {
        val isEmpty: Boolean get() = byDomain.isEmpty() && byToken.isEmpty() && generic.isEmpty()

        fun findMatch(
            rawUrl: String,
            lowerUrl: String,
            requestHost: String,
            pageHost: String?,
            isThirdParty: Boolean,
            resourceType: AdblockResourceType,
            urlTokens: Set<String>,
        ): AdblockNetworkRule? {
            if (isEmpty) return null

            // Check domain-anchored rules by walking host suffixes (O(host depth)).
            if (byDomain.isNotEmpty()) {
                var idx = 0
                while (true) {
                    val suffix = if (idx == 0) requestHost else requestHost.substring(idx)
                    val list = byDomain[suffix]
                    if (list != null) {
                        for (rule in list) {
                            if (matchesRule(rule, rawUrl, lowerUrl, requestHost, pageHost, isThirdParty, resourceType)) {
                                return rule
                            }
                        }
                    }
                    val dot = requestHost.indexOf('.', idx)
                    if (dot < 0) break
                    idx = dot + 1
                }
            }

            // Check token-indexed rules.
            if (byToken.isNotEmpty()) {
                for (tok in urlTokens) {
                    val list = byToken[tok] ?: continue
                    for (rule in list) {
                        if (matchesRule(rule, rawUrl, lowerUrl, requestHost, pageHost, isThirdParty, resourceType)) {
                            return rule
                        }
                    }
                }
            }

            // Check small generic fallback list.
            for (rule in generic) {
                if (matchesRule(rule, rawUrl, lowerUrl, requestHost, pageHost, isThirdParty, resourceType)) {
                    return rule
                }
            }

            return null
        }
    }

    companion object {
        const val DEFAULT_MAX_COSMETIC_SELECTORS = 300
        private val NOT_BLOCKED = AdblockMatchResult(blocked = false)

        val EMPTY = build(emptyList())

        fun build(lists: List<ParsedFilterList>): AdblockMatcher {
            val impDomain = HashMap<String, MutableList<AdblockNetworkRule>>()
            val impToken = HashMap<String, MutableList<AdblockNetworkRule>>()
            val impGeneric = ArrayList<AdblockNetworkRule>()

            val excDomain = HashMap<String, MutableList<AdblockNetworkRule>>()
            val excToken = HashMap<String, MutableList<AdblockNetworkRule>>()
            val excGeneric = ArrayList<AdblockNetworkRule>()

            val normDomain = HashMap<String, MutableList<AdblockNetworkRule>>()
            val normToken = HashMap<String, MutableList<AdblockNetworkRule>>()
            val normGeneric = ArrayList<AdblockNetworkRule>()

            val genCosmetic = ArrayList<String>()
            val domCosmetic = HashMap<String, MutableList<AdblockCosmeticRule>>()
            val genCosmeticExc = HashSet<String>()
            val domCosmeticExc = HashMap<String, MutableList<AdblockCosmeticRule>>()

            var netCount = 0
            var cosCount = 0

            for (list in lists) {
                for (r in list.networkRules) {
                    netCount++
                    val domMap: MutableMap<String, MutableList<AdblockNetworkRule>>
                    val tokMap: MutableMap<String, MutableList<AdblockNetworkRule>>
                    val genList: MutableList<AdblockNetworkRule>
                    when {
                        !r.isException && r.isImportant -> { domMap = impDomain; tokMap = impToken; genList = impGeneric }
                        r.isException -> { domMap = excDomain; tokMap = excToken; genList = excGeneric }
                        else -> { domMap = normDomain; tokMap = normToken; genList = normGeneric }
                    }
                    when {
                        r.anchorHost != null -> domMap.getOrPut(r.anchorHost) { ArrayList() }.add(r)
                        r.token != null -> tokMap.getOrPut(r.token) { ArrayList() }.add(r)
                        else -> genList.add(r)
                    }
                }
                for (c in list.cosmeticRules) {
                    cosCount++
                    if (c.isException) {
                        if (c.isGeneric) {
                            genCosmeticExc.add(c.selector)
                        } else {
                            for (d in c.includeDomains) {
                                domCosmeticExc.getOrPut(d) { ArrayList() }.add(c)
                            }
                        }
                    } else {
                        if (c.isGeneric) {
                            genCosmetic.add(c.selector)
                        } else {
                            for (d in c.includeDomains) {
                                domCosmetic.getOrPut(d) { ArrayList() }.add(c)
                            }
                        }
                    }
                }
            }

            return AdblockMatcher(
                importantIndex = RuleIndex(impDomain, impToken, impGeneric),
                exceptionIndex = RuleIndex(excDomain, excToken, excGeneric),
                normalIndex = RuleIndex(normDomain, normToken, normGeneric),
                genericCosmetic = genCosmetic,
                domainCosmetic = domCosmetic,
                genericCosmeticExceptions = genCosmeticExc,
                domainCosmeticExceptions = domCosmeticExc,
                networkRuleCount = netCount,
                cosmeticRuleCount = cosCount,
            )
        }

        private inline fun forEachHostSuffix(host: String, action: (String) -> Unit) {
            var idx = 0
            while (true) {
                action(if (idx == 0) host else host.substring(idx))
                val dot = host.indexOf('.', idx)
                if (dot < 0) break
                idx = dot + 1
            }
        }

        private fun matchesAnyDomain(host: String, domains: Set<String>): Boolean {
            if (domains.isEmpty()) return false
            var idx = 0
            while (true) {
                val suffix = if (idx == 0) host else host.substring(idx)
                if (suffix in domains) return true
                val dot = host.indexOf('.', idx)
                if (dot < 0) break
                idx = dot + 1
            }
            return false
        }

        private fun extractUrlTokens(lowerUrl: String): Set<String> {
            val out = HashSet<String>(16)
            var start = -1
            for (i in 0..lowerUrl.length) {
                val ch = if (i < lowerUrl.length) lowerUrl[i] else ' '
                val isAlnum = (ch in 'a'..'z') || (ch in '0'..'9')
                if (isAlnum) {
                    if (start < 0) start = i
                } else if (start >= 0) {
                    if (i - start >= 3) out.add(lowerUrl.substring(start, i))
                    start = -1
                }
            }
            return out
        }

        internal fun matchesRule(
            rule: AdblockNetworkRule,
            rawUrl: String,
            lowerUrl: String,
            requestHost: String,
            pageHost: String?,
            isThirdParty: Boolean,
            resourceType: AdblockResourceType,
        ): Boolean {
            // 1. Third-party / first-party option.
            if (rule.thirdParty != null && rule.thirdParty != isThirdParty) return false

            // 2. Resource type bitmask.
            val typeBit = resourceType.bit
            if (rule.includeTypes != 0 && (rule.includeTypes and typeBit) == 0) return false
            if (rule.excludeTypes != 0 && (rule.excludeTypes and typeBit) != 0) return false

            // 3. Page-domain restrictions ($domain=a.com|~b.com).
            if (rule.includeDomains.isNotEmpty()) {
                if (pageHost == null || !matchesAnyDomain(pageHost, rule.includeDomains)) return false
            }
            if (rule.excludeDomains.isNotEmpty() && pageHost != null) {
                if (matchesAnyDomain(pageHost, rule.excludeDomains)) return false
            }

            // 4. Fast path for pure domain rules (||domain^ or ||domain).
            if (rule.isPureDomain) {
                val anchor = rule.anchorHost ?: return false
                return HostUtil.matchesSuffix(requestHost, anchor)
            }

            // 5. Empty pattern (only allowed when scoped by includeDomains above).
            if (rule.pattern.isEmpty()) return true

            val target = if (rule.matchCase) rawUrl else lowerUrl
            return matchPattern(
                url = target,
                pattern = rule.pattern,
                domainAnchor = rule.domainAnchor,
                startAnchor = rule.startAnchor,
                endAnchor = rule.endAnchor,
            )
        }

        /**
         * Pure-Kotlin Adblock Plus pattern matcher supporting `||`, `|`, `*`, and `^`
         * without allocating Regex objects.
         */
        internal fun matchPattern(
            url: String,
            pattern: String,
            domainAnchor: Boolean,
            startAnchor: Boolean,
            endAnchor: Boolean,
        ): Boolean {
            val segments = pattern.split('*')
            if (domainAnchor) {
                // Match must start at a domain boundary: immediately after "://" or after '.' in the host part.
                val schemeEnd = url.indexOf("://")
                if (schemeEnd < 0) return false
                val hostStart = schemeEnd + 3
                val hostEnd = url.indexOfFirstFrom(hostStart) { it == '/' || it == '?' || it == '#' || it == ':' }
                    .let { if (it < 0) url.length else it }
                var pos = hostStart
                while (pos < hostEnd) {
                    if (matchSegmentsFrom(url, pos, segments, 0, anchoredStart = true, endAnchor = endAnchor)) {
                        return true
                    }
                    val dot = url.indexOf('.', pos)
                    if (dot < 0 || dot >= hostEnd) break
                    pos = dot + 1
                }
                return false
            }
            return matchSegmentsFrom(url, 0, segments, 0, anchoredStart = startAnchor, endAnchor = endAnchor)
        }

        private inline fun String.indexOfFirstFrom(startIndex: Int, predicate: (Char) -> Boolean): Int {
            for (i in startIndex until length) {
                if (predicate(this[i])) return i
            }
            return -1
        }

        private fun matchSegmentsFrom(
            url: String,
            urlPos: Int,
            segments: List<String>,
            segIdx: Int,
            anchoredStart: Boolean,
            endAnchor: Boolean,
        ): Boolean {
            if (segIdx >= segments.size) return !endAnchor || urlPos == url.length
            val seg = segments[segIdx]
            val isLast = segIdx == segments.lastIndex

            if (seg.isEmpty()) {
                return if (isLast) !endAnchor || urlPos <= url.length
                else matchSegmentsFrom(url, urlPos, segments, segIdx + 1, anchoredStart = false, endAnchor = endAnchor)
            }

            if (anchoredStart) {
                val nextPos = matchLiteralWithCaret(url, urlPos, seg)
                if (nextPos < 0) return false
                if (isLast) return !endAnchor || nextPos == url.length
                return matchSegmentsFrom(url, nextPos, segments, segIdx + 1, anchoredStart = false, endAnchor = endAnchor)
            }

            // Unanchored search for seg in url starting at urlPos.
            var search = urlPos
            while (search <= url.length) {
                val nextPos = matchLiteralWithCaret(url, search, seg)
                if (nextPos >= 0) {
                    if (isLast) {
                        if (!endAnchor || nextPos == url.length) return true
                    } else if (matchSegmentsFrom(url, nextPos, segments, segIdx + 1, anchoredStart = false, endAnchor = endAnchor)) {
                        return true
                    }
                }
                search++
            }
            return false
        }

        /**
         * Match [seg] (which contains no `*`, only literal chars and `^` separator tokens)
         * at [urlStart] in [url]. Returns the end index in [url] on match, or -1 on mismatch.
         */
        private fun matchLiteralWithCaret(url: String, urlStart: Int, seg: String): Int {
            var u = urlStart
            for (i in 0 until seg.length) {
                val pc = seg[i]
                if (pc == '^') {
                    if (u == url.length) {
                        return if (i == seg.length - 1) u else -1
                    }
                    if (!isSeparator(url[u])) return -1
                    u++
                } else {
                    if (u >= url.length || url[u] != pc) return -1
                    u++
                }
            }
            return u
        }

        private fun isSeparator(ch: Char): Boolean {
            val isWord = (ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9') ||
                ch == '_' || ch == '-' || ch == '.' || ch == '%'
            return !isWord
        }
    }
}

/** Process-wide live adblock matcher + reactive loaded-rule count. */
object AdblockEngine {
    @Volatile
    var matcher: AdblockMatcher = AdblockMatcher.EMPTY
        private set

    private val _loadedRuleCount = MutableStateFlow(0)
    val loadedRuleCount: StateFlow<Int> = _loadedRuleCount.asStateFlow()

    private val _loadedCosmeticCount = MutableStateFlow(0)
    val loadedCosmeticCount: StateFlow<Int> = _loadedCosmeticCount.asStateFlow()

    fun update(newMatcher: AdblockMatcher) {
        matcher = newMatcher
        _loadedRuleCount.value = newMatcher.networkRuleCount
        _loadedCosmeticCount.value = newMatcher.cosmeticRuleCount
    }

    fun clear() = update(AdblockMatcher.EMPTY)
}
