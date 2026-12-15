package com.victorious.browser.linkcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlStructureTest {
    private fun codes(url: String) = UrlStructure.analyze(LinkInput.parse(url)!!).map { it.code }
    private fun find(url: String, code: String) = UrlStructure.analyze(LinkInput.parse(url)!!).first { it.code == code }

    @Test fun obfuscatedIpForms() {
        assertEquals("192.168.0.1", UrlStructure.obfuscatedIpv4("3232235521"))
        assertEquals("192.168.0.1", UrlStructure.obfuscatedIpv4("0xC0A80001"))
        assertEquals("192.168.0.1", UrlStructure.obfuscatedIpv4("0300.0250.0.1"))
        assertEquals("127.0.0.1", UrlStructure.obfuscatedIpv4("127.1"))
        assertNull(UrlStructure.obfuscatedIpv4("192.168.0.1"))
        assertNull(UrlStructure.obfuscatedIpv4("example.com"))
        assertNull(UrlStructure.obfuscatedIpv4("42"))
    }

    @Test fun privateAddresses() {
        assertTrue(UrlStructure.isPrivateAddress("192.168.1.1"))
        assertTrue(UrlStructure.isPrivateAddress("10.0.0.5"))
        assertTrue(UrlStructure.isPrivateAddress("127.0.0.1"))
        assertTrue(UrlStructure.isPrivateAddress("localhost"))
        assertTrue(UrlStructure.isPrivateAddress("100.64.1.2"))
        assertTrue(UrlStructure.isPrivateAddress("::1"))
        assertTrue(UrlStructure.isPrivateAddress("0x7f000001"))
        assertFalse(UrlStructure.isPrivateAddress("8.8.8.8"))
        assertFalse(UrlStructure.isPrivateAddress("example.com"))
    }

    @Test fun userInfoWithDomainIsCritical() {
        val f = find("https://www.paypal.com@evil.example/login", "userinfo_trick")
        assertEquals(Severity.CRITICAL, f.severity)
    }

    @Test fun plainUserInfoIsHigh() {
        assertEquals(Severity.HIGH, find("https://admin:pw@example.org/", "userinfo").severity)
    }

    @Test fun ipHosts() {
        assertTrue("ip_host" in codes("http://203.0.113.9/login"))
        assertTrue("ip_obfuscated" in codes("http://3232235521/"))
    }

    @Test fun cyrillicHomoglyphIsFlagged() {
        // "аpple.com" with a Cyrillic а: mixed scripts + lookalike of apple.com
        val c = codes("https://\u0430pple.com/")
        assertTrue(c.toString(), "lookalike" in c)
        assertEquals(Severity.CRITICAL, find("https://\u0430pple.com/", "lookalike").severity)
    }

    @Test fun mixedScriptLabel() {
        assertTrue("mixed_script" in codes("https://p\u0430ypal-secure.com/"))
    }

    @Test fun punycodeShowsRealAddress() {
        val f = UrlStructure.analyze(LinkInput.parse("https://xn--bcher-kva.example/")!!).first { it.code == "idn" }
        assertTrue(f.detail.contains("bücher.example"))
        assertTrue(f.detail.contains("xn--bcher-kva.example"))
    }

    @Test fun typosquatLookalike() {
        assertTrue("lookalike" in codes("https://paypa1.com/signin"))
    }

    @Test fun realBrandIsNotLookalike() {
        val c = codes("https://www.google.com/search?q=x")
        assertFalse("lookalike" in c)
        assertTrue(c.isEmpty())
    }

    @Test fun suspiciousTldAndHttp() {
        val c = codes("http://free-prizes.top/")
        assertTrue("suspicious_tld" in c)
        assertTrue("no_https" in c)
    }

    @Test fun shortenerIsInfo() {
        val f = find("https://bit.ly/3abc", "shortener")
        assertEquals(Severity.INFO, f.severity)
        assertTrue(UrlStructure.isShortener("www.tinyurl.com"))
        assertFalse(UrlStructure.isShortener("example.com"))
    }

    @Test fun longAndObfuscated() {
        val long = "https://example.com/" + "a".repeat(300)
        assertTrue("long" in codes(long))
        val veryLong = "https://example.com/" + "a".repeat(1200)
        assertTrue("very_long" in codes(veryLong))
        val enc = "https://example.com/" + "%41%42%43%44%45%46%47%48%49%4A%4B%4C%4D"
        assertTrue("obfuscated" in codes(enc))
    }

    @Test fun riskyDownload() {
        assertTrue("risky_download" in codes("https://example.com/files/update.apk"))
        assertFalse("risky_download" in codes("https://example.com/files/photo.jpg"))
    }

    @Test fun nestedRedirectParam() {
        assertTrue("redirect_param" in codes("https://example.com/out?url=https%3A%2F%2Fevil.example%2F"))
        assertEquals(listOf("next" to "https://x.example/a"), UrlNesting.nestedTargets("next=https%3A%2F%2Fx.example%2Fa&b=2"))
    }

    @Test fun scriptAndDataSchemesAreCritical() {
        assertEquals(Severity.CRITICAL, find("javascript:alert(1)", "script_scheme").severity)
        assertEquals(Severity.CRITICAL, find("data:text/html,<h1>x</h1>", "data_scheme").severity)
    }

    @Test fun oddPortAndBackslash() {
        assertTrue("odd_port" in codes("https://example.com:8443/"))
        assertTrue("backslash" in codes("https://good.example\\@evil.example/"))
    }
}
