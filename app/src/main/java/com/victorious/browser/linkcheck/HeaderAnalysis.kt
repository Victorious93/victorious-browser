package com.victorious.browser.linkcheck

import com.victorious.browser.osint.TechFingerprint

/**
 * Security-header checklist and small information leaks from a response's headers.
 * Tech detection is delegated to the existing [TechFingerprint]. Pure, unit-tested.
 */
object HeaderAnalysis {
    enum class Status { GOOD, WEAK, MISSING, NOT_APPLICABLE }

    data class Check(val name: String, val status: Status, val note: String)

    data class Report(
        val checks: List<Check>,
        val leaks: List<String>,
        val cookieNotes: List<String>,
        val tech: List<TechFingerprint.Signal>,
    ) {
        val goodCount: Int get() = checks.count { it.status == Status.GOOD }
        val applicableCount: Int get() = checks.count { it.status != Status.NOT_APPLICABLE }
    }

    const val HSTS_MIN_SECONDS = 15_552_000L // 180 days

    fun analyze(headers: Map<String, List<String>>, https: Boolean, html: String? = null): Report {
        fun all(name: String): List<String> = headers.entries.filter { it.key.equals(name, true) }.flatMap { it.value }
        fun one(name: String): String? = all(name).firstOrNull()?.trim()

        val checks = mutableListOf<Check>()

        // HSTS
        val hsts = one("Strict-Transport-Security")
        checks += when {
            !https -> Check("HSTS (always use HTTPS)", Status.NOT_APPLICABLE, "Only sent over HTTPS")
            hsts == null -> Check("HSTS (always use HTTPS)", Status.MISSING, "Browsers aren't told to stay on HTTPS")
            else -> {
                val maxAge = Regex("(?i)max-age\\s*=\\s*\"?(\\d+)").find(hsts)?.groupValues?.get(1)?.toLongOrNull() ?: 0
                if (maxAge >= HSTS_MIN_SECONDS) Check("HSTS (always use HTTPS)", Status.GOOD, "max-age $maxAge" + if (hsts.contains("includeSubDomains", true)) ", includes subdomains" else "")
                else Check("HSTS (always use HTTPS)", Status.WEAK, "max-age $maxAge is short (under 180 days)")
            }
        }

        // CSP
        val csp = one("Content-Security-Policy")
        val cspRo = one("Content-Security-Policy-Report-Only")
        checks += when {
            csp == null && cspRo != null -> Check("Content Security Policy", Status.WEAK, "Report-only: not enforced")
            csp == null -> Check("Content Security Policy", Status.MISSING, "No limits on which scripts can run")
            csp.contains("'unsafe-inline'") || csp.contains("'unsafe-eval'") ->
                Check("Content Security Policy", Status.WEAK, "Allows inline or eval'd scripts")
            else -> Check("Content Security Policy", Status.GOOD, "Present")
        }

        // Framing
        val xfo = one("X-Frame-Options")
        val frameAncestors = csp?.let { Regex("(?i)frame-ancestors\\s+([^;]+)").find(it)?.groupValues?.get(1)?.trim() }
        checks += when {
            frameAncestors != null -> Check("Clickjacking protection", if (frameAncestors == "*") Status.WEAK else Status.GOOD, "CSP frame-ancestors $frameAncestors")
            xfo != null && (xfo.equals("DENY", true) || xfo.equals("SAMEORIGIN", true)) -> Check("Clickjacking protection", Status.GOOD, "X-Frame-Options $xfo")
            xfo != null -> Check("Clickjacking protection", Status.WEAK, "X-Frame-Options $xfo (not understood by modern browsers)")
            else -> Check("Clickjacking protection", Status.MISSING, "Page can be framed by other sites")
        }

        val xcto = one("X-Content-Type-Options")
        checks += if (xcto != null && xcto.equals("nosniff", true)) Check("X-Content-Type-Options", Status.GOOD, "nosniff")
        else Check("X-Content-Type-Options", Status.MISSING, "Browsers may guess file types")

        val rp = one("Referrer-Policy")
        checks += when {
            rp == null -> Check("Referrer-Policy", Status.MISSING, "Browser default applies")
            rp.contains("unsafe-url", true) -> Check("Referrer-Policy", Status.WEAK, rp)
            else -> Check("Referrer-Policy", Status.GOOD, rp)
        }

        val pp = one("Permissions-Policy")
        checks += if (pp != null) Check("Permissions-Policy", Status.GOOD, "Present") else Check("Permissions-Policy", Status.MISSING, "No limits on camera, mic, location features")

        val coop = one("Cross-Origin-Opener-Policy")
        checks += if (coop != null) Check("Cross-Origin-Opener-Policy", Status.GOOD, coop) else Check("Cross-Origin-Opener-Policy", Status.MISSING, "Not set")

        // Leaks
        val leaks = mutableListOf<String>()
        one("Server")?.let { if (Regex("\\d").containsMatchIn(it)) leaks += "Server version shown: $it" }
        one("X-Powered-By")?.let { leaks += "Software shown: $it" }
        one("X-AspNet-Version")?.let { leaks += "ASP.NET version shown: $it" }
        one("X-Generator")?.let { leaks += "Generator shown: $it" }
        val acao = one("Access-Control-Allow-Origin")
        if (acao == "*" && one("Access-Control-Allow-Credentials").equals("true", true)) leaks += "CORS allows any site with credentials"

        // Cookies
        val cookieNotes = all("Set-Cookie").mapNotNull { c ->
            val name = c.substringBefore('=').trim().take(40)
            val missing = buildList {
                if (https && !c.contains("secure", true)) add("Secure")
                if (!c.contains("httponly", true)) add("HttpOnly")
                if (!c.contains("samesite", true)) add("SameSite")
            }
            if (missing.isEmpty()) null else "Cookie \"$name\" has no ${missing.joinToString(", ")}"
        }

        val pairs = headers.flatMap { (k, vs) -> vs.map { k to it } }
        val tech = TechFingerprint.analyze(pairs, html).signals
        return Report(checks, leaks, cookieNotes, tech)
    }

    /** Header findings that feed the verdict (kept mild: missing headers are common on safe sites). */
    fun findings(report: Report, https: Boolean): List<Finding> {
        val out = mutableListOf<Finding>()
        val missing = report.checks.count { it.status == Status.MISSING }
        if (https && missing >= 6) {
            out += Finding("headers_bare", Severity.INFO, "No security headers at all", "Common on small or throwaway sites.", FindingGroup.HEADERS)
        }
        report.leaks.filter { it.startsWith("CORS") }.forEach {
            out += Finding("cors_open", Severity.LOW, it, group = FindingGroup.HEADERS)
        }
        return out
    }
}
