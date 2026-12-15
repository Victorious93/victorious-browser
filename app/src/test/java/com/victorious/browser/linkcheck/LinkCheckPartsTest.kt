package com.victorious.browser.linkcheck

import com.victorious.browser.osint.research.Rdap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Date

class LinkCheckPartsTest {
    // --- certificate ---
    @Test fun hostnameMatching() {
        assertTrue(CertInspector.hostMatches("www.example.com", listOf("example.com", "*.example.com")))
        assertTrue(CertInspector.hostMatches("example.com", listOf("example.com")))
        assertFalse(CertInspector.hostMatches("a.b.example.com", listOf("*.example.com")))
        assertFalse(CertInspector.hostMatches("evil.com", listOf("example.com", "*.example.com")))
        assertFalse(CertInspector.hostMatches("example.com", listOf("*.com")))
        assertFalse(CertInspector.hostMatches("example.com", listOf("*.example.com")))
    }

    @Test fun dnAttributes() {
        val dn = "CN=R11,O=Let's Encrypt,C=US"
        assertEquals("R11", CertInspector.dnAttr(dn, "CN"))
        assertEquals("Let's Encrypt", CertInspector.dnAttr(dn, "O"))
        assertNull(CertInspector.dnAttr(dn, "OU"))
        assertEquals("Acme, Inc", CertInspector.dnAttr("CN=x,O=Acme\\, Inc", "O"))
    }

    private fun facts(selfSigned: Boolean = false, from: Long = 0, to: Long = Long.MAX_VALUE / 2) = CertInspector.CertFacts(
        "CN=example.com", "example.com", "CN=CA", "CA", listOf("example.com"), Date(from), Date(to), selfSigned, "AA",
    )

    @Test fun certFindings() {
        val now = Date(1_000_000_000_000)
        val ok = CertInspector.Report("example.com", 443, facts(), 2, "TLSv1.3", "x", true, null, true)
        assertTrue(CertInspector.findings(ok, now).isEmpty())
        val expired = ok.copy(leaf = facts(to = 1_000))
        assertTrue(CertInspector.findings(expired, now).any { it.code == "cert_expired" })
        val mismatch = ok.copy(hostnameMatches = false)
        assertTrue(CertInspector.findings(mismatch, now).any { it.code == "cert_mismatch" && it.severity == Severity.HIGH })
        val self = ok.copy(leaf = facts(selfSigned = true), trusted = false)
        val codes = CertInspector.findings(self, now).map { it.code }
        assertTrue("cert_self_signed" in codes)
        assertFalse("cert_untrusted" in codes)
        val failed = ok.copy(leaf = null, error = "Connection refused")
        assertEquals("tls_failed", CertInspector.findings(failed, now).single().code)
    }

    // --- reputation ---
    @Test fun phishTankAnswers() {
        val confirmed = """{"results":{"url":"x","in_database":true,"phish_id":123,"verified":true,"valid":true}}"""
        assertEquals(Reputation.Status.LISTED, Reputation.interpretPhishTank(200, confirmed).status)
        val reported = """{"results":{"in_database":true,"verified":false,"valid":false}}"""
        assertEquals(Reputation.Status.SUSPECTED, Reputation.interpretPhishTank(200, reported).status)
        val clean = """{"results":{"in_database":false}}"""
        assertEquals(Reputation.Status.NOT_LISTED, Reputation.interpretPhishTank(200, clean).status)
        assertEquals(Reputation.Status.UNKNOWN, Reputation.interpretPhishTank(509, "").status)
        assertEquals(Reputation.Status.UNKNOWN, Reputation.interpretPhishTank(200, "<html>").status)
        assertTrue(Reputation.phishTankForm("https://a.example/?q=1").startsWith("url=https%3A%2F%2Fa.example"))
    }

    @Test fun safeBrowsingAnswers() {
        assertEquals(Reputation.Status.NOT_LISTED, Reputation.interpretGsb(200, "{}").status)
        val hit = """{"matches":[{"threatType":"SOCIAL_ENGINEERING"},{"threatType":"MALWARE"}]}"""
        val r = Reputation.interpretGsb(200, hit)
        assertEquals(Reputation.Status.LISTED, r.status)
        assertTrue(r.detail.contains("social engineering"))
        assertEquals(Reputation.Status.UNKNOWN, Reputation.interpretGsb(400, "").status)
        assertTrue(Reputation.gsbRequestBody("https://x.example/").contains("\"url\":\"https://x.example/\""))
    }

    @Test fun reputationFindings() {
        val f = Reputation.findings(listOf(
            Reputation.Result("PhishTank", Reputation.Status.LISTED, "x"),
            Reputation.Result("URLhaus", Reputation.Status.NOT_LISTED, "x"),
            Reputation.Result("Google Safe Browsing", Reputation.Status.SUSPECTED, "x"),
        ))
        assertEquals(listOf(Severity.CRITICAL, Severity.LOW), f.map { it.severity })
    }

    // --- domain ---
    @Test fun domainAgeAndRegistrar() {
        val json = """{"objectClassName":"domain","ldhName":"example.com",
            "events":[{"eventAction":"registration","eventDate":"2026-12-01T00:00:00Z"},{"eventAction":"expiration","eventDate":"2027-12-01T00:00:00Z"}],
            "entities":[{"roles":["registrar"],"vcardArray":["vcard",[["version",{},"text","4.0"],["fn",{},"text","Cheap Names LLC"]]]}]}"""
        val s = DomainFacts.fromRdap("example.com", Rdap.parse(json), now = Instant.parse("2026-12-14T00:00:00Z"))
        assertEquals(13L, s.ageDays)
        assertEquals("Cheap Names LLC", s.registrar)
        assertEquals("domain_very_new", DomainFacts.findings(s).single().code)
        assertTrue(DomainFacts.findings(s.copy(ageDays = 100)).single().severity == Severity.LOW)
        assertTrue(DomainFacts.findings(s.copy(ageDays = 4000)).isEmpty())
        assertTrue(DomainFacts.findings(s.copy(ageDays = null), nxdomain = true).any { it.code == "nxdomain" })
        assertNull(DomainFacts.ageDays("garbage"))
        assertEquals(1L, DomainFacts.ageDays("2026-12-13T00:00:00+00:00", Instant.parse("2026-12-14T00:00:00Z")))
    }

    // --- preview ---
    @Test fun htmlToText() {
        val html = """<html><head><title>Sign in &amp; verify</title><style>p{}</style></head>
            <body><script>evil()<\/script><h1>Hello</h1><p>Your&nbsp;account is <b>locked</b>.</p>
            <a href="https://phish.example/login">Fix now</a><a href="/rel">rel</a><!-- c --></body></html>"""
        val t = PagePreview.toText(html)
        assertEquals("Sign in & verify", t.title)
        assertTrue(t.body.contains("Hello"))
        assertTrue(t.body.contains("Your") && t.body.contains("account is") && t.body.contains("locked"))
        assertFalse(t.body.contains("evil"))
        assertFalse(t.body.contains("p{}"))
        assertEquals(listOf("https://phish.example/login"), t.links)
        assertEquals("é A", PagePreview.decodeEntities("&#233; &#x41;"))
    }

    // --- report / plan / share target ---
    @Test fun defangAndReport() {
        assertEquals("hxxps://evil[.]example/a.b", LinkCheckReport.defang("https://evil.example/a.b"))
        val p = LinkInput.parse("https://www.paypal.com@evil.example/")!!
        val s = CheckState(input = "x", parsed = p, structure = UrlStructure.analyze(p)).let { it.copy(verdict = LinkCheckVerdict.compute(it)) }
        val text = LinkCheckReport.text(s)
        assertTrue(text.startsWith("Link check: Dangerous"))
        assertFalse(text.contains("https://"))
    }

    @Test fun servicesListedBeforeOnlineCheck() {
        val p = LinkInput.parse("https://bit.ly/x")!!
        val names = LinkCheckPlan.services(p, LinkCheckPlan.Keys()).map { it.name }
        assertTrue(names.first().startsWith("bit.ly"))
        assertTrue(names.any { it.startsWith("PhishTank") })
        assertFalse(names.any { it.startsWith("VirusTotal") || it.startsWith("Google") || it.startsWith("URLhaus") })
        val all = LinkCheckPlan.services(p, LinkCheckPlan.Keys(phishTank = false, urlHaus = true, safeBrowsing = true, virusTotal = true)).map { it.name }
        assertFalse(all.any { it.startsWith("PhishTank") })
        assertTrue(all.any { it.startsWith("VirusTotal") })
        val ip = LinkCheckPlan.services(LinkInput.parse("http://203.0.113.5/")!!, LinkCheckPlan.Keys()).map { it.name }
        assertFalse(ip.any { it.contains("DNS") })
        assertTrue(LinkCheckPlan.services(LinkInput.parse("javascript:x")!!, LinkCheckPlan.Keys()).isEmpty())
    }

    @Test fun shareTargetRecognition() {
        assertTrue(LinkCheckShare.isCheckLinkShare(LinkCheckShare.ALIAS, "android.intent.action.SEND", "text/plain"))
        assertFalse(LinkCheckShare.isCheckLinkShare("com.victorious.browser.MainActivity", "android.intent.action.SEND", "text/plain"))
        assertFalse(LinkCheckShare.isCheckLinkShare(LinkCheckShare.ALIAS, "android.intent.action.VIEW", "text/plain"))
        assertFalse(LinkCheckShare.isCheckLinkShare(LinkCheckShare.ALIAS, "android.intent.action.SEND", "image/png"))
    }

    @Test fun handoffIsTakenOnce() {
        LinkCheckHandoff.request("https://a.example/", privateMode = true)
        val r = LinkCheckHandoff.take()!!
        assertEquals("https://a.example/", r.text)
        assertTrue(r.privateMode)
        assertNull(LinkCheckHandoff.take())
    }
}
