package com.victorious.browser.linkcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderAnalysisTest {
    private fun h(vararg pairs: Pair<String, String>): Map<String, List<String>> =
        pairs.groupBy({ it.first }, { it.second })

    private fun status(r: HeaderAnalysis.Report, name: String) = r.checks.first { it.name.startsWith(name) }.status

    @Test fun strongHeadersAllGood() {
        val r = HeaderAnalysis.analyze(
            h(
                "Strict-Transport-Security" to "max-age=31536000; includeSubDomains",
                "Content-Security-Policy" to "default-src 'self'; frame-ancestors 'none'",
                "X-Content-Type-Options" to "nosniff",
                "Referrer-Policy" to "strict-origin-when-cross-origin",
                "Permissions-Policy" to "camera=()",
                "Cross-Origin-Opener-Policy" to "same-origin",
            ),
            https = true,
        )
        assertEquals(r.applicableCount, r.goodCount)
        assertTrue(r.leaks.isEmpty())
    }

    @Test fun missingHeadersOnBareSite() {
        val r = HeaderAnalysis.analyze(h("Content-Type" to "text/html"), https = true)
        assertEquals(HeaderAnalysis.Status.MISSING, status(r, "HSTS"))
        assertEquals(HeaderAnalysis.Status.MISSING, status(r, "Content Security"))
        assertEquals(HeaderAnalysis.Status.MISSING, status(r, "Clickjacking"))
        assertTrue(HeaderAnalysis.findings(r, true).any { it.code == "headers_bare" && it.severity == Severity.INFO })
    }

    @Test fun hstsNotApplicableOnHttpAndWeakWhenShort() {
        assertEquals(HeaderAnalysis.Status.NOT_APPLICABLE, status(HeaderAnalysis.analyze(emptyMap(), https = false), "HSTS"))
        val r = HeaderAnalysis.analyze(h("strict-transport-security" to "max-age=300"), https = true)
        assertEquals(HeaderAnalysis.Status.WEAK, status(r, "HSTS"))
    }

    @Test fun weakCspAndXfo() {
        val r = HeaderAnalysis.analyze(h("Content-Security-Policy" to "script-src 'self' 'unsafe-inline'", "X-Frame-Options" to "SAMEORIGIN"), true)
        assertEquals(HeaderAnalysis.Status.WEAK, status(r, "Content Security"))
        assertEquals(HeaderAnalysis.Status.GOOD, status(r, "Clickjacking"))
        val ro = HeaderAnalysis.analyze(h("Content-Security-Policy-Report-Only" to "default-src 'self'"), true)
        assertEquals(HeaderAnalysis.Status.WEAK, status(ro, "Content Security"))
    }

    @Test fun leaksAndCookies() {
        val r = HeaderAnalysis.analyze(
            h(
                "Server" to "Apache/2.4.41 (Ubuntu)",
                "X-Powered-By" to "PHP/7.4.3",
                "Set-Cookie" to "sid=abc; Path=/",
                "Set-Cookie" to "ok=1; Secure; HttpOnly; SameSite=Lax",
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Allow-Credentials" to "true",
            ),
            https = true,
        )
        assertTrue(r.leaks.any { it.contains("Apache/2.4.41") })
        assertTrue(r.leaks.any { it.contains("PHP/7.4.3") })
        assertEquals(1, r.cookieNotes.size)
        assertTrue(r.cookieNotes[0].contains("sid"))
        assertTrue(HeaderAnalysis.findings(r, true).any { it.code == "cors_open" })
        assertTrue(r.tech.any { it.technology.contains("Apache") })
    }
}
