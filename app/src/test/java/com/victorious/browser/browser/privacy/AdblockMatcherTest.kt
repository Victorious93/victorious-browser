package com.victorious.browser.browser.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdblockMatcherTest {
    private fun matcherOf(snippet: String): AdblockMatcher =
        AdblockMatcher.build(listOf(AdblockFilterParser.parse(snippet)))

    @Test
    fun domainAnchorMatchesHostAndSubdomainsOnly() {
        val m = matcherOf("||ads.example.com^")
        assertTrue(m.shouldBlock("https://ads.example.com/banner.js", "https://site.com/", false).blocked)
        assertTrue(m.shouldBlock("https://sub.ads.example.com/a/b", "https://site.com/", false).blocked)
        assertFalse(m.shouldBlock("https://notads.example.com/banner.js", "https://site.com/", false).blocked)
        assertFalse(m.shouldBlock("https://site.com/?ref=ads.example.com", "https://site.com/", false).blocked)
    }

    @Test
    fun anchorsWildcardsCaretAndPlainSubstrings() {
        val m = matcherOf(
            """
            |https://exact.com/pixel.gif|
            /ads/*/banner.js^
            adserver_token
            """.trimIndent(),
        )
        assertTrue(m.shouldBlock("https://exact.com/pixel.gif", "https://site.com/", false).blocked)
        assertFalse(m.shouldBlock("https://exact.com/pixel.gif?x=1", "https://site.com/", false).blocked)
        assertTrue(m.shouldBlock("https://cdn.com/ads/v2/banner.js?k=1", "https://site.com/", false).blocked)
        assertTrue(m.shouldBlock("https://cdn.com/ads/v2/banner.js", "https://site.com/", false).blocked)
        assertFalse(m.shouldBlock("https://cdn.com/ads/v2/banner.js2", "https://site.com/", false).blocked)
        assertTrue(m.shouldBlock("https://cdn.example.com/myadserver_token123/x", "https://site.com/", false).blocked)
    }

    @Test
    fun exceptionsAndImportantPrecedence() {
        val m = matcherOf(
            """
            ||tracker.com^
            @@||tracker.com/allowed.js^
            ||tracker.com/critical.js^${'$'}important
            @@||tracker.com/critical.js^
            """.trimIndent(),
        )
        assertTrue(m.shouldBlock("https://tracker.com/bad.js", "https://site.com/", false).blocked)
        val allowed = m.shouldBlock("https://tracker.com/allowed.js", "https://site.com/", false)
        assertFalse(allowed.blocked)
        assertTrue(allowed.isException)
        assertTrue(m.shouldBlock("https://tracker.com/critical.js", "https://site.com/", false).blocked)
    }

    @Test
    fun thirdPartyDomainAndResourceTypeOptions() {
        val m = matcherOf(
            """
            ||analytics.com^${'$'}third-party,script
            ||promo.com^${'$'}domain=news.com|~vip.news.com,image
            /local-ad.js${'$'}~third-party
            """.trimIndent(),
        )
        assertTrue(m.shouldBlock("https://analytics.com/a.js", "https://site.com/", false, AdblockResourceType.SCRIPT).blocked)
        assertFalse(m.shouldBlock("https://analytics.com/a.js", "https://site.com/", false, AdblockResourceType.IMAGE).blocked)
        assertFalse(m.shouldBlock("https://analytics.com/a.js", "https://analytics.com/home", false, AdblockResourceType.SCRIPT).blocked)

        assertTrue(m.shouldBlock("https://promo.com/p.png", "https://news.com/story", false, AdblockResourceType.IMAGE).blocked)
        assertFalse(m.shouldBlock("https://promo.com/p.png", "https://vip.news.com/story", false, AdblockResourceType.IMAGE).blocked)
        assertFalse(m.shouldBlock("https://promo.com/p.png", "https://other.com/story", false, AdblockResourceType.IMAGE).blocked)

        assertTrue(m.shouldBlock("https://site.com/local-ad.js", "https://site.com/page", false).blocked)
        assertFalse(m.shouldBlock("https://other.com/local-ad.js", "https://site.com/page", false).blocked)
    }

    @Test
    fun safetyNeverBlocksMainFrameOrPrivateLocalMeshHosts() {
        val m = matcherOf(
            """
            ||ads.com^
            ||localhost^
            ||127.0.0.1^
            ||10.0.0.5^
            ||192.168.1.10^
            ||100.64.0.42^
            ||panel.local^
            ||headscale.internal^
            ||node.ts.net^
            """.trimIndent(),
        )
        assertFalse(m.shouldBlock("https://ads.com/", "https://ads.com/", isMainFrame = true).blocked)

        val privateUrls = listOf(
            "http://localhost:8080/api.js",
            "http://127.0.0.1:9000/app.js",
            "http://10.0.0.5/panel.js",
            "http://192.168.1.10/ui.js",
            "http://100.64.0.42/admin.js",
            "http://panel.local/app.js",
            "http://headscale.internal/ui.js",
            "https://node.ts.net/app.js",
        )
        for (u in privateUrls) {
            assertFalse("Must bypass request " + u, m.shouldBlock(u, "https://public.com/", false).blocked)
        }

        assertFalse(m.shouldBlock("https://ads.com/x.js", "http://100.64.0.42:8080/", false).blocked)
        assertFalse(m.shouldBlock("https://ads.com/x.js", "http://localhost:3000/", false).blocked)
    }

    @Test
    fun perSiteAllowlistBypassesNetworkAndCosmetic() {
        val m = matcherOf("||ads.com^\n##.ad-slot\n")
        val allow = setOf("example.com")
        assertFalse(m.shouldBlock("https://ads.com/a.js", "https://www.example.com/p", false, allowlistedHosts = allow).blocked)
        assertNull(m.cosmeticCssFor("https://www.example.com/p", allowlistedHosts = allow))
        assertTrue(m.shouldBlock("https://ads.com/a.js", "https://other.com/p", false, allowlistedHosts = allow).blocked)
        assertNotNull(m.cosmeticCssFor("https://other.com/p", allowlistedHosts = allow))
    }

    @Test
    fun cosmeticCssRespectsDomainsExceptionsCapAndSafety() {
        val m = matcherOf(
            """
            ##.generic-ad
            ##.excepted-ad
            news.com##.news-banner
            news.com#@#.excepted-ad
            """.trimIndent(),
        )
        val css = m.cosmeticCssFor("https://sub.news.com/article")!!
        assertTrue(css.contains(".news-banner"))
        assertTrue(css.contains(".generic-ad"))
        assertFalse(css.contains(".excepted-ad"))
        assertTrue(css.endsWith("{display:none!important;}"))

        val capped = m.cosmeticCssFor("https://sub.news.com/article", maxSelectors = 1)!!
        assertEquals(".news-banner{display:none!important;}", capped)

        assertNull(m.cosmeticCssFor("http://127.0.0.1:8080/"))
        assertNull(m.cosmeticCssFor("http://100.64.1.2/"))
    }

    @Test
    fun resourceClassifierUsesHeadersAndExtensions() {
        assertEquals(AdblockResourceType.SCRIPT, AdblockResourceClassifier.classify("https://a.com/x.js"))
        assertEquals(AdblockResourceType.STYLESHEET, AdblockResourceClassifier.classify("https://a.com/x.css?v=1"))
        assertEquals(AdblockResourceType.IMAGE, AdblockResourceClassifier.classify("https://a.com/x.webp"))
        assertEquals(AdblockResourceType.FONT, AdblockResourceClassifier.classify("https://a.com/x.woff2"))
        assertEquals(AdblockResourceType.MEDIA, AdblockResourceClassifier.classify("https://a.com/x.mp4"))
        assertEquals(
            AdblockResourceType.SUBDOCUMENT,
            AdblockResourceClassifier.classify("https://a.com/embed", mapOf("Sec-Fetch-Dest" to "iframe")),
        )
        assertEquals(
            AdblockResourceType.XMLHTTPREQUEST,
            AdblockResourceClassifier.classify("https://a.com/api", mapOf("X-Requested-With" to "XMLHttpRequest")),
        )
    }

    @Test
    fun indexedMatchingStaysFastOnLargeSyntheticList() {
        val sb = StringBuilder()
        for (i in 0 until 15_000) {
            sb.append("||adhost").append(i).append(".example.com^\n")
        }
        for (i in 0 until 5_000) {
            sb.append("/promo/widget").append(i).append("/banner.js\n")
        }
        val matcher = matcherOf(sb.toString())
        assertEquals(20_000, matcher.networkRuleCount)

        val t0 = System.nanoTime()
        var blocked = 0
        for (i in 0 until 500) {
            val url = if (i % 2 == 0) {
                "https://sub.adhost" + (i * 20) + ".example.com/x.js"
            } else {
                "https://clean-site-" + i + ".example.org/assets/main.js"
            }
            if (matcher.shouldBlock(url, "https://reader.example.org/", false, AdblockResourceType.SCRIPT).blocked) {
                blocked++
            }
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertEquals(250, blocked)
        assertTrue("Expected fast indexed matching (<5000ms), got " + elapsedMs + "ms", elapsedMs < 5_000L)
    }
}
