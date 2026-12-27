package com.victorious.browser.browser.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdblockFilterParserTest {
    @Test
    fun parsesCommentsHeadersAndExpires() {
        val snippet = """
            [Adblock Plus 2.0]
            ! Title: Hand-written test list
            ! Expires: 5 days (update frequency)
            ! Plain comment
            ||ads.example.com^
        """.trimIndent()
        val parsed = AdblockFilterParser.parse(snippet)
        assertEquals(120, parsed.expiresHours)
        assertEquals(1, parsed.networkRules.size)
        assertEquals("ads.example.com", parsed.networkRules[0].anchorHost)
        assertTrue(parsed.networkRules[0].isPureDomain)
        assertEquals(0, parsed.skippedUnsupported)
    }

    @Test
    fun parsesExpiresInHours() {
        val parsed = AdblockFilterParser.parse("! Expires: 12 hours\n||tracker.example.com^\n")
        assertEquals(12, parsed.expiresHours)
        assertEquals(1, parsed.networkRules.size)
    }

    @Test
    fun parsesAnchorsWildcardsExceptionsAndOptions() {
        val snippet = """
            ||cdn.ads.com/banner/*/img.png^${'$'}image,third-party,domain=news.com|~safe.news.com
            @@||cdn.ads.com/banner/ok.png^${'$'}image
            |https://exact.com/pixel.gif|${'$'}important,script,~media
            /tracking/beacon^${'$'}xmlhttprequest,~third-party
            adserver_plain
        """.trimIndent()
        val parsed = AdblockFilterParser.parse(snippet)
        assertEquals(5, parsed.networkRules.size)
        assertEquals(0, parsed.skippedUnsupported)

        val r0 = parsed.networkRules[0]
        assertTrue(r0.domainAnchor)
        assertEquals("cdn.ads.com", r0.anchorHost)
        assertFalse(r0.isPureDomain)
        assertEquals(true, r0.thirdParty)
        assertEquals(AdblockResourceType.IMAGE.bit, r0.includeTypes)
        assertEquals(setOf("news.com"), r0.includeDomains)
        assertEquals(setOf("safe.news.com"), r0.excludeDomains)

        val r1 = parsed.networkRules[1]
        assertTrue(r1.isException)

        val r2 = parsed.networkRules[2]
        assertTrue(r2.startAnchor)
        assertTrue(r2.endAnchor)
        assertTrue(r2.isImportant)
        assertEquals(AdblockResourceType.SCRIPT.bit, r2.includeTypes)
        assertEquals(AdblockResourceType.MEDIA.bit, r2.excludeTypes)

        val r3 = parsed.networkRules[3]
        assertEquals(false, r3.thirdParty)
        assertEquals(AdblockResourceType.XMLHTTPREQUEST.bit, r3.includeTypes)
        assertEquals("tracking", r3.token)

        val r4 = parsed.networkRules[4]
        assertNull(r4.token)
    }

    @Test
    fun skipsUnsupportedOptionsAndRegexRulesSafely() {
        val snippet = """
            ||ads.com/a.js${'$'}redirect=noopjs
            ||ads.com/b.js${'$'}csp=script-src 'none'
            ||ads.com/c.js${'$'}rewrite=abp-resource:blank-js
            ||ads.com/d.js${'$'}removeparam=utm_source
            ||ads.com/e.js${'$'}popup
            ||ads.com/f.js${'$'}unknown-future-opt
            /^https?:\/\/bad\.com\/[0-9]+/
            ||kept.com^
        """.trimIndent()
        val parsed = AdblockFilterParser.parse(snippet)
        assertEquals(1, parsed.networkRules.size)
        assertEquals("kept.com", parsed.networkRules[0].anchorHost)
        assertEquals(7, parsed.skippedUnsupported)
    }

    @Test
    fun parsesCosmeticRulesAndSkipsProceduralOrUnsafe() {
        val snippet = """
            ##.ad-banner
            news.com,~vip.news.com###top-promo
            #@#.ad-banner
            news.com#@#.sponsor-box
            news.com#?#.card:has(.sponsored)
            news.com#${'$'}#abort-on-property-read.js
            ##+js(set-constant, ads, false)
            ##.bad { display: block }
            ##.bad</style><script>alert(1)</script>
        """.trimIndent()
        val parsed = AdblockFilterParser.parse(snippet)
        assertEquals(4, parsed.cosmeticRules.size)
        assertEquals(5, parsed.skippedUnsupported)
        assertTrue(parsed.cosmeticRules[0].isGeneric)
        assertFalse(parsed.cosmeticRules[0].isException)
        assertEquals(setOf("news.com"), parsed.cosmeticRules[1].includeDomains)
        assertEquals(setOf("vip.news.com"), parsed.cosmeticRules[1].excludeDomains)
        assertTrue(parsed.cosmeticRules[2].isException)
        assertTrue(parsed.cosmeticRules[3].isException)
    }
}
