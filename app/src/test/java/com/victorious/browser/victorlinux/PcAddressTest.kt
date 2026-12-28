package com.victorious.browser.victorlinux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PcAddressTest {
    private fun ok(text: String, plain: Boolean = false) = PcAddress.parse(text, plain) as PcAddress.Parsed.Ok

    @Test
    fun defaultsToHttpsAndPort8080() {
        assertEquals(PcOrigin("https", "192.168.1.50", 8080), ok("192.168.1.50").origin)
        assertEquals("https://pc.mesh:9000", ok("https://PC.mesh:9000/").origin.base)
        assertEquals(PcOrigin("https", "pc", 8080), ok("https://pc:8080/v1").origin)
    }

    @Test
    fun ipv6IsBracketed() {
        assertEquals("https://[fd7a::1]:8080", ok("https://[fd7a::1]:8080").origin.base)
    }

    @Test
    fun refusesPlainHttpUnlessTrusted() {
        assertTrue(PcAddress.parse("http://pc:8080", false) is PcAddress.Parsed.Error)
        assertEquals("http", ok("http://pc:8080", plain = true).origin.scheme)
    }

    @Test
    fun refusesExtras() {
        listOf("", "  ", "ftp://pc", "https://user@pc", "https://pc/admin", "https://pc?x=1", "https://pc#a", "pc:99999", "p c")
            .forEach { assertTrue(it, PcAddress.parse(it, true) is PcAddress.Parsed.Error) }
    }

    @Test
    fun flagsLoopback() {
        assertTrue(ok("127.0.0.1").loopback)
        assertTrue(ok("localhost:8080").loopback)
        assertTrue(ok("[::1]").loopback)
        assertFalse(ok("10.0.0.2").loopback)
    }

    @Test
    fun keyGoesOnlyToTheSavedOrigin() {
        val o = PcOrigin("https", "192.168.1.50", 8080)
        assertTrue(PcAddress.sameOrigin(o, "https://192.168.1.50:8080/victor/companion"))
        assertFalse(PcAddress.sameOrigin(o, "https://192.168.1.50:8443/victor/companion"))
        assertFalse(PcAddress.sameOrigin(o, "http://192.168.1.50:8080/victor/companion"))
        assertFalse(PcAddress.sameOrigin(o, "https://192.168.1.51:8080/"))
        assertFalse(PcAddress.sameOrigin(o, "https://evil@192.168.1.50:8080/"))
        assertFalse(PcAddress.sameOrigin(o, "https://192.168.1.50/"))
        assertFalse(PcAddress.sameOrigin(o, "not a url"))
        assertTrue(PcAddress.sameOrigin(PcOrigin("https", "pc", 443), "https://PC/x"))
    }

    @Test
    fun savedBaseReadsBack() {
        val o = PcOrigin("http", "fd7a::2", 8080)
        assertEquals(o, PcOrigin.fromBase(o.base))
    }
}
