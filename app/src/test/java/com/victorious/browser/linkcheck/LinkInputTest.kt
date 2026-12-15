package com.victorious.browser.linkcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkInputTest {
    @Test fun extractsFirstLinkFromSharedText() {
        assertEquals("https://bit.ly/abc123", LinkInput.extract("Look at this https://bit.ly/abc123, crazy!"))
    }

    @Test fun subjectWinsOverBody() {
        assertEquals("https://a.example/x", LinkInput.extract("see https://b.example/y", subject = "https://a.example/x"))
    }

    @Test fun extractsBareHostWhenNoScheme() {
        assertEquals("tinyurl.com/xyz", LinkInput.extract("go to tinyurl.com/xyz now"))
    }

    @Test fun refangsDefangedLinks() {
        assertEquals("http://evil.example/login", LinkInput.extract("hxxp://evil[.]example/login"))
        assertEquals("https://evil.example", LinkInput.refang("hxxps://evil[.]example"))
    }

    @Test fun keepsBalancedParens() {
        assertEquals("https://en.wikipedia.org/wiki/Foo_(bar)", LinkInput.extract("(https://en.wikipedia.org/wiki/Foo_(bar))"))
    }

    @Test fun noLinkReturnsNull() {
        assertNull(LinkInput.extract("just some words here"))
        assertNull(LinkInput.extract(null))
    }

    @Test fun parseAddsHttpsWhenMissing() {
        val p = LinkInput.parse("example.com/path?q=1#top")!!
        assertEquals("https", p.scheme)
        assertEquals("example.com", p.host)
        assertEquals("/path", p.path)
        assertEquals("q=1", p.query)
        assertEquals("top", p.fragment)
        assertEquals("https://example.com/path?q=1#top", p.url)
    }

    @Test fun parseHostPortWithoutScheme() {
        val p = LinkInput.parse("192.168.1.10:8080/admin")!!
        assertEquals("192.168.1.10", p.host)
        assertEquals(8080, p.port)
    }

    @Test fun parseUserInfoTrick() {
        val p = LinkInput.parse("https://paypal.com@evil.example/login")!!
        assertEquals("paypal.com", p.userInfo)
        assertEquals("evil.example", p.host)
        assertEquals("https://evil.example/login", p.withoutUserInfo)
    }

    @Test fun parseIdnGivesAsciiAndUnicode() {
        val p = LinkInput.parse("https://bücher.example/")!!
        assertEquals("xn--bcher-kva.example", p.host)
        assertEquals("bücher.example", p.hostUnicode)
        val q = LinkInput.parse("https://xn--bcher-kva.example/")!!
        assertEquals("bücher.example", q.hostUnicode)
    }

    @Test fun parseIpv6Literal() {
        val p = LinkInput.parse("http://[::1]:8000/")!!
        assertEquals("::1", p.host)
        assertEquals(8000, p.port)
        assertEquals("http://[::1]:8000/", p.withoutUserInfo)
    }

    @Test fun nonWebSchemesAreKeptForReporting() {
        val p = LinkInput.parse("javascript:alert(1)")!!
        assertEquals("javascript", p.scheme)
        assertFalse(p.isHttp)
    }

    @Test fun backslashesTreatedAsSlashes() {
        val p = LinkInput.parse("https://good.example\\@evil.example/")!!
        assertEquals("good.example", p.host)
    }

    @Test fun rejectsEmptyAndBadPort() {
        assertNull(LinkInput.parse(""))
        assertNull(LinkInput.parse("https://example.com:99999/"))
        assertNotNull(LinkInput.parse("https://example.com:443/"))
    }

    @Test fun fetchableOnlyForHttpWithoutCredentials() {
        assertTrue(LinkInput.isFetchable("https://example.com/"))
        assertFalse(LinkInput.isFetchable("ftp://example.com/"))
        assertFalse(LinkInput.isFetchable("https://u:p@example.com/"))
    }
}
