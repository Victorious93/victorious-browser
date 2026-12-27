package com.victorious.browser.webext

/**
 * Pure safety gates for userscript injection (JVM-testable).
 *
 * Userscripts only ever run on ordinary web pages (http/https). They never run on:
 *  - file://, content://, data:, about:, javascript:, blob: or app schemes (victorious://…)
 *  - the app's own internal pages (new-tab page, bundled manual/help, error pages)
 *  - private tabs, unless that one script has "Allow in private tabs" turned on.
 */
object UserscriptSafety {
    /** Hosts that serve the app's own pages even over http(s). */
    private val INTERNAL_HOSTS = setOf(
        "victorious.local",
        "appassets.androidplatform.net",
    )

    fun isAllowedPage(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val parts = UrlParts.parse(url.trim()) ?: return false
        if (parts.scheme != "http" && parts.scheme != "https") return false
        val host = parts.host.lowercase().removeSuffix(".")
        if (host.isBlank()) return false
        if (host in INTERNAL_HOSTS) return false
        return true
    }

    fun allowedInTab(allowInPrivate: Boolean, privateTab: Boolean): Boolean =
        !privateTab || allowInPrivate
}
