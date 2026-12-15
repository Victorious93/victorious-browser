package com.victorious.browser.linkcheck

/** Plain-text summary of a check for sharing or saving. Pure. */
object LinkCheckReport {
    fun text(s: CheckState): String = buildString {
        val p = s.parsed ?: return "No link checked."
        appendLine("Link check: " + (s.verdict?.level?.label ?: "-") + if (s.verdict?.offlineOnly == true) " (offline checks only)" else "")
        appendLine("Link: " + defang(p.url))
        s.finalUrl?.takeIf { it != p.withoutUserInfo }?.let { appendLine("Ends at: " + defang(it)) }
        s.trace?.let { t -> if (t.redirectCount > 0) appendLine("Redirects: " + t.redirectCount) }
        s.domain?.ageDays?.let { appendLine("Domain age: $it days") }
        s.domain?.registrar?.let { appendLine("Registrar: $it") }
        s.cert?.leaf?.let { appendLine("Certificate: " + (it.issuerOrg ?: it.issuer) + ", matches site: " + (if (s.cert.hostnameMatches) "yes" else "no")) }
        s.reputation.forEach { appendLine(it.source + ": " + it.detail) }
        val reasons = s.verdict?.reasons.orEmpty()
        if (reasons.isNotEmpty()) {
            appendLine("Why:")
            reasons.forEach { appendLine("- " + it.title + if (it.detail.isNotBlank()) ": " + it.detail else "") }
        }
        append("Checked with Victorious Browser")
    }

    /** Makes a link unclickable in chat apps: https://evil.com becomes hxxps://evil[.]com */
    fun defang(url: String): String {
        val schemeFixed = url.replaceFirst(Regex("(?i)^http"), "hxxp")
        val hostEnd = schemeFixed.indexOf('/', schemeFixed.indexOf("://") + 3).let { if (it < 0) schemeFixed.length else it }
        val head = schemeFixed.substring(0, hostEnd).replace(".", "[.]")
        return head + schemeFixed.substring(hostEnd)
    }
}
