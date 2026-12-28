package com.victorious.browser.webext.editor

import com.victorious.browser.webext.MatchPattern
import com.victorious.browser.webext.ParseResult
import com.victorious.browser.webext.UrlMatcher
import com.victorious.browser.webext.UserscriptParser
import com.victorious.browser.webext.UserscriptSafety

data class MatchTestResult(
    val wouldRun: Boolean,
    /** Short plain-language explanation. */
    val summary: String,
    /** The @match / @include rule that matched, if any. */
    val matchedRule: String? = null,
    /** The @exclude rule that blocked it, if any. */
    val excludedBy: String? = null,
)

/**
 * "Would this script run on this URL?" Uses the same matching code the engine uses
 * ([UrlMatcher]) and the same page safety gate ([UserscriptSafety.isAllowedPage]).
 * It does not consider the script's on/off switch, private tabs or per-site pause.
 */
object MatchTester {
    /** Adds https:// when the user typed a bare host. */
    private val NON_WEB_SCHEMES = setOf(
        "about", "javascript", "data", "blob", "file", "content", "victorious", "chrome", "mailto", "intent",
    )
    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

    fun normalizeUrl(input: String): String {
        val t = input.trim()
        if (t.isEmpty() || t.contains("://")) return t
        val m = SCHEME.find(t)
        if (m != null && m.value.dropLast(1).lowercase() in NON_WEB_SCHEMES) return t
        return "https://$t"
    }

    fun test(source: String, urlInput: String): MatchTestResult {
        val url = normalizeUrl(urlInput)
        if (url.isBlank()) return MatchTestResult(false, "Type a web address to test.")
        val meta = when (val r = UserscriptParser.parse(source)) {
            is ParseResult.Error -> return MatchTestResult(false, "The script cannot be saved: ${r.message}.")
            is ParseResult.Ok -> r.meta
        }
        if (!UserscriptSafety.isAllowedPage(url)) {
            return MatchTestResult(false, "Scripts never run on this address (only normal http/https web pages, never app pages or files).")
        }
        val excluded = meta.excludes.firstOrNull { UrlMatcher.matchesRule(it, url) }
        if (excluded != null) {
            return MatchTestResult(false, "Blocked by an exclude rule.", excludedBy = excluded)
        }
        val matched = meta.matches.firstOrNull { MatchPattern.matches(it, url) }
        if (matched != null) return MatchTestResult(true, "The script would run here (if it is turned on).", matchedRule = "@match $matched")
        val included = meta.includes.firstOrNull { UrlMatcher.matchesRule(it, url) }
        if (included != null) return MatchTestResult(true, "The script would run here (if it is turned on).", matchedRule = "@include $included")
        if (meta.matches.isEmpty() && meta.includes.isEmpty()) {
            return MatchTestResult(false, "The script has no @match or @include, so it never runs.")
        }
        return MatchTestResult(false, "No @match or @include rule matches this address.")
    }
}
