package com.victorious.browser.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLookupTest {
    private fun ok(s: String): PhoneLookup.Info {
        val o = PhoneLookup.analyze(s)
        assertTrue("expected ok for $s but got $o", o is PhoneLookup.Outcome.Ok)
        return (o as PhoneLookup.Outcome.Ok).info
    }

    @Test fun e164AndNational() {
        val p = ok("(212) 555-0142")
        // 555-01xx is reserved; libphonenumber still formats it.
        assertEquals("+12125550142", p.e164)
        assertEquals("(212) 555-0142", p.national)
        assertEquals(1, p.countryCallingCode)
        assertEquals("US", p.regionCode)
    }

    @Test fun international() {
        val p = ok("+44 20 7946 0958")
        assertEquals(44, p.countryCallingCode)
        assertEquals("GB", p.regionCode)
        assertEquals("United Kingdom", p.countryName)
        assertTrue(p.international.startsWith("+44"))
    }

    @Test fun tollFree() {
        for (npa in listOf("800", "888", "877", "866", "855", "844", "833")) {
            val n = PhoneLookup.nanp("+1" + npa + "5551234")
            assertNotNull(n)
            assertTrue(n!!.tollFree)
            assertEquals("Toll-free", n.kind)
        }
        assertEquals("Toll-free", ok("1-800-555-0199").lineType)
    }

    @Test fun premiumAndSpecial() {
        assertTrue(PhoneLookup.nanp("+19005551234")!!.premium)
        assertTrue(PhoneLookup.SPECIAL.containsKey("710"))
        assertEquals("Personal communications services", PhoneLookup.nanp("+15005551234")!!.kind)
        val geo = PhoneLookup.nanp("+12125551234")!!
        assertEquals("212", geo.areaCode)
        assertFalse(geo.tollFree)
        assertNull(PhoneLookup.nanp("+442079460958"))
    }

    @Test fun fictional() {
        assertTrue(PhoneLookup.nanp("+12125550142")!!.fictional)
        assertFalse(PhoneLookup.nanp("+12125551234")!!.fictional)
    }

    @Test fun extension() {
        assertEquals("9", PhoneLookup.extension("Call (212) 555-0142 ext 9"))
        assertEquals("(212) 555-0142", PhoneLookup.clean("(212) 555-0142 ext 9"))
        assertTrue(ok("(212) 555-0142 ext 9").notes.any { it == "Extension 9" })
    }

    @Test fun invalid() {
        assertTrue(PhoneLookup.analyze("12") is PhoneLookup.Outcome.Error)
        assertTrue(PhoneLookup.analyze("1234567890123456789") is PhoneLookup.Outcome.Error)
        assertTrue(PhoneLookup.analyze("hello") is PhoneLookup.Outcome.Error)
        val o = PhoneLookup.analyze("000-000-0000")
        if (o is PhoneLookup.Outcome.Ok) assertFalse(o.info.valid)
    }
}
