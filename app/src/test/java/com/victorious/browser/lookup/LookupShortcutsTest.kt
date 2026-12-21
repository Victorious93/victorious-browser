package com.victorious.browser.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class LookupShortcutsTest {

    @Test fun encoding() {
        assertEquals("a%20b", LookupShortcuts.enc("a b"))
        assertEquals("a%2Bb", LookupShortcuts.enc("a+b"))
        assertEquals("user%40example.com", LookupShortcuts.enc("user@example.com"))
        assertEquals("2001%3Adb8%3A%3A1", LookupShortcuts.enc("2001:db8::1"))
        assertEquals("a%26b%3Dc%3Fd%23e%2Ff", LookupShortcuts.enc("a&b=c?d#e/f"))
        assertEquals("%22q%22", LookupShortcuts.enc("\"q\""))
    }

    private fun queryValues(url: String): String = URI(url).rawQuery ?: ""

    @Test fun allTypesProduceHttpsPrivateTargets() {
        val samples = mapOf(
            LookupType.PHONE to "(212) 555-0142",
            LookupType.ADDRESS to "1600 Pennsylvania Ave NW, Washington, DC 20500",
            LookupType.EMAIL to "jane+tag@example.com",
            LookupType.IP to "2001:db8::1",
            LookupType.DOMAIN to "example.com",
        )
        for ((type, v) in samples) {
            val list = LookupShortcuts.forTarget(type, v)
            assertTrue("$type should have shortcuts", list.size >= 4)
            assertTrue("$type should include Melissa", list.any { it.url.startsWith("https://lookups.melissa.com/") })
            for (s in list) {
                val target = LookupShortcuts.privateTabTarget(s)
                assertNotNull(s.url, target)
                assertTrue(target!!.incognito)
                assertTrue(s.url.startsWith("https://"))
                // Must be a valid URI: all special characters safely encoded.
                URI(s.url)
                assertFalse(s.url.contains(" "))
            }
        }
    }

    @Test fun valuesAreEncodedInUrls() {
        val email = LookupShortcuts.forTarget(LookupType.EMAIL, "jane+tag@example.com")
        val melissa = email.first { it.label == "Melissa Lookups: email" }
        assertEquals("https://lookups.melissa.com/home/emailcheck/email/?email=jane%2Btag%40example.com", melissa.url)

        val addr = LookupShortcuts.forTarget(LookupType.ADDRESS, "1 Main St & 2nd Ave").first { it.label == "Melissa Lookups: address" }
        assertTrue(addr.url.contains("address=1%20Main%20St%20%26%202nd%20Ave"))

        val ip = LookupShortcuts.forTarget(LookupType.IP, "2001:db8::1").first { it.label == "Melissa Lookups: IP location" }
        assertTrue(ip.url.endsWith("ip=2001%3Adb8%3A%3A1"))
        assertTrue(queryValues(ip.url).contains("%3A"))

        val phone = LookupShortcuts.forTarget(LookupType.PHONE, "+1 (212) 555-0142").first { it.label == "Melissa Lookups: phone" }
        assertTrue(phone.url.endsWith("phone=2125550142"))

        val dom = LookupShortcuts.forTarget(LookupType.DOMAIN, "example.com").map { it.url }
        assertTrue(dom.contains("https://lookup.icann.org/en/lookup?name=example.com"))
        assertTrue(dom.contains("https://crt.sh/?q=example.com"))
    }

    @Test fun injectionCannotEscapeQuery() {
        val evil = "x&admin=1#frag javascript:"
        for (type in LookupType.selectable) {
            for (s in LookupShortcuts.forTarget(type, evil)) {
                assertFalse(s.url, s.url.contains("&admin=1"))
                assertFalse(s.url, s.url.contains("#frag"))
                assertFalse(s.url, s.url.contains(" "))
            }
        }
    }

    @Test fun nonHttpsRejectedAndEmpty() {
        assertNull(LookupShortcuts.privateTabTarget(LookupShortcuts.Shortcut("x", "http://example.com")))
        assertNull(LookupShortcuts.privateTabTarget(LookupShortcuts.Shortcut("x", "javascript:alert(1)")))
        assertTrue(LookupShortcuts.forTarget(LookupType.IP, "  ").isEmpty())
    }

    @Test fun shareTargetsRecognized() {
        assertTrue(LookupShare.isLookupIntent(LookupShare.SEND_ALIAS, "android.intent.action.SEND", "text/plain"))
        assertTrue(LookupShare.isLookupIntent(LookupShare.PROCESS_TEXT_ALIAS, "android.intent.action.PROCESS_TEXT", "text/plain"))
        assertFalse(LookupShare.isLookupIntent("com.victorious.browser.CheckLinkShareTarget", "android.intent.action.SEND", "text/plain"))
        assertFalse(LookupShare.isLookupIntent("com.victorious.browser.MainActivity", "android.intent.action.SEND", "text/plain"))
        assertFalse(LookupShare.isLookupIntent(LookupShare.SEND_ALIAS, "android.intent.action.SEND", "image/png"))
        assertFalse(LookupShare.isLookupIntent(LookupShare.SEND_ALIAS, "android.intent.action.VIEW", "text/plain"))
        // Check link detection is unchanged.
        assertTrue(com.victorious.browser.linkcheck.LinkCheckShare.isCheckLinkShare("com.victorious.browser.CheckLinkShareTarget", "android.intent.action.SEND", "text/plain"))
        assertFalse(com.victorious.browser.linkcheck.LinkCheckShare.isCheckLinkShare(LookupShare.SEND_ALIAS, "android.intent.action.SEND", "text/plain"))
    }
}
