package com.victorious.browser.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupInputTest {
    private fun type(s: String) = LookupInput.detect(s).type
    private fun value(s: String) = LookupInput.detect(s).value

    @Test fun phone() {
        assertEquals(LookupType.PHONE, type("(212) 555-0142"))
        assertEquals(LookupType.PHONE, type("+44 20 7946 0958"))
        assertEquals(LookupType.PHONE, type("212-555-0142"))
    }

    @Test fun noisyPhone() {
        val d = LookupInput.detect("Call (555) 234-5678 ext 9")
        assertEquals(LookupType.PHONE, d.type)
        assertEquals("(555) 234-5678", d.value)
    }

    @Test fun email() {
        assertEquals(LookupType.EMAIL, type("jane.doe+tag@example.com"))
        val d = LookupInput.detect("mailto:user@example.com")
        assertEquals(LookupType.EMAIL, d.type)
        assertEquals("user@example.com", d.value)
        val n = LookupInput.detect("Please email me at bob@example.org soon")
        assertEquals(LookupType.EMAIL, n.type)
        assertEquals("bob@example.org", n.value)
    }

    @Test fun ipv4() {
        assertEquals(LookupType.IP, type("8.8.8.8"))
        assertEquals(LookupType.IP, type("192.168.1.1"))
        assertEquals("1.1.1.1", value("server 1.1.1.1 responded"))
        assertFalse(LookupInput.isIpv4("999.1.1.1"))
        assertFalse(LookupInput.isIpv4("1.2.3"))
    }

    @Test fun ipv6() {
        assertEquals(LookupType.IP, type("2001:4860:4860::8888"))
        assertEquals(LookupType.IP, type("::1"))
        assertEquals(LookupType.IP, type("[2606:4700:4700::1111]"))
        assertTrue(LookupInput.isIpv6("fe80::1"))
        assertFalse(LookupInput.isIpv6("example.com"))
        assertFalse(LookupInput.isIpv6("12:34"))
    }

    @Test fun domainAndUrl() {
        assertEquals(LookupType.DOMAIN, type("example.com"))
        assertEquals("example.com", value("example.com"))
        val d = LookupInput.detect("https://www.example.org/path?q=1")
        assertEquals(LookupType.DOMAIN, d.type)
        assertEquals("www.example.org", d.value)
        assertEquals("example.com", LookupInput.hostOf("http://user@Example.COM:8080/x"))
        assertNull(LookupInput.hostOf("localhost"))
        val ipUrl = LookupInput.detect("http://8.8.4.4/index.html")
        assertEquals(LookupType.IP, ipUrl.type)
        assertEquals("8.8.4.4", ipUrl.value)
    }

    @Test fun streetAddress() {
        val d = LookupInput.detect("1600 Pennsylvania Ave NW, Washington, DC 20500")
        assertEquals(LookupType.ADDRESS, d.type)
        assertTrue(d.value.startsWith("1600 Pennsylvania Ave"))
        assertEquals(LookupType.ADDRESS, type("350 5th Avenue, New York, NY 10118"))
    }

    @Test fun zip() {
        assertEquals(LookupType.ADDRESS, type("20500"))
        assertEquals(LookupType.ADDRESS, type("20500-0003"))
        assertEquals("20500", value("20500"))
    }

    @Test fun unknown() {
        assertEquals(LookupType.UNKNOWN, type("hello world"))
        assertEquals(LookupType.UNKNOWN, type(""))
    }

    @Test fun manualOverride() {
        val d = LookupInput.detect("20500", LookupType.PHONE)
        assertEquals(LookupType.PHONE, d.type)
        assertTrue(d.manual)
        val e = LookupInput.detect("Call (212) 555-0142 or visit example.com", LookupType.DOMAIN)
        assertEquals(LookupType.DOMAIN, e.type)
        assertEquals("example.com", e.value)
        val p = LookupInput.detect("Call (212) 555-0142 or visit example.com", LookupType.PHONE)
        assertEquals("(212) 555-0142", p.value)
    }
}
