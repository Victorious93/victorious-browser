package com.victorious.browser.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchSuggestionsTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(BrowserPrefs.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        BrowserPrefs.resetForTest()
    }

    @After
    fun tearDown() {
        BrowserPrefs.resetForTest()
    }

    @Test
    fun browserPrefsSearchSuggestionsDefaultsOffAndPersists() {
        val prefs = BrowserPrefs.get(context)
        assertFalse(prefs.searchSuggestions.value)

        prefs.setSearchSuggestions(true)
        assertTrue(prefs.searchSuggestions.value)

        BrowserPrefs.resetForTest()
        assertTrue(BrowserPrefs.get(context).searchSuggestions.value)

        BrowserPrefs.get(context).setSearchSuggestions(false)
        BrowserPrefs.resetForTest()
        assertFalse(BrowserPrefs.get(context).searchSuggestions.value)
    }

    @Test
    fun privacyFilterRefusesPrivateTabsAndDisabledToggle() {
        assertFalse(SearchSuggestionLogic.shouldFetch("kotlin coroutines", enabled = false, isPrivateTab = false, engine = SearchEngine.DUCKDUCKGO))
        assertFalse(SearchSuggestionLogic.shouldFetch("kotlin coroutines", enabled = true, isPrivateTab = true, engine = SearchEngine.DUCKDUCKGO))
    }

    @Test
    fun privacyFilterRefusesShortBlankAndCustomEngineQueries() {
        assertFalse(SearchSuggestionLogic.shouldFetch("", enabled = true, isPrivateTab = false, engine = SearchEngine.DUCKDUCKGO))
        assertFalse(SearchSuggestionLogic.shouldFetch("   ", enabled = true, isPrivateTab = false, engine = SearchEngine.DUCKDUCKGO))
        assertFalse(SearchSuggestionLogic.shouldFetch("a", enabled = true, isPrivateTab = false, engine = SearchEngine.DUCKDUCKGO))
        assertFalse(SearchSuggestionLogic.shouldFetch("kotlin", enabled = true, isPrivateTab = false, engine = SearchEngine.CUSTOM))
    }

    @Test
    fun privacyFilterRefusesUrlsIpsEmailsBangsAndLocalMeshHosts() {
        val blocked = listOf(
            "https://example.com",
            "http://internal.site/admin",
            "www.example.com",
            "example.com",
            "192.168.1.1",
            "10.0.0.5:8080",
            "100.64.0.1",
            "::1",
            "fe80::1",
            "[2001:db8::1]",
            "user@example.com",
            "admin:secret@10.0.0.1",
            "localhost",
            "localhost:3000",
            "headscale.ts.net",
            "node.mesh",
            "printer.local",
            "router.lan",
            "service.internal",
            "about:blank",
            "!w kotlin",
            "check 192.168.1.10 status",
            "open headscale.ts.net panel",
        )
        for (q in blocked) {
            assertFalse(
                "Expected query to be blocked: $q",
                SearchSuggestionLogic.shouldFetch(q, enabled = true, isPrivateTab = false, engine = SearchEngine.DUCKDUCKGO),
            )
        }
    }

    @Test
    fun privacyFilterAllowsPlainSearchPhrases() {
        val allowed = listOf(
            "ko",
            "kotlin coroutines",
            "android 16 release notes",
            "wireguard mtu size",
        )
        for (q in allowed) {
            assertTrue(
                "Expected query to be allowed: $q",
                SearchSuggestionLogic.shouldFetch(q, enabled = true, isPrivateTab = false, engine = SearchEngine.DUCKDUCKGO),
            )
        }
    }

    @Test
    fun suggestUrlBuildsExpectedEndpointsAndSkipsCustom() {
        assertEquals(
            "https://duckduckgo.com/ac/?q=kotlin+flow&type=list",
            SearchSuggestionLogic.suggestUrl(SearchEngine.DUCKDUCKGO, "kotlin flow"),
        )
        assertEquals(
            "https://suggestqueries.google.com/complete/search?client=firefox&q=kotlin+flow",
            SearchSuggestionLogic.suggestUrl(SearchEngine.GOOGLE, "kotlin flow"),
        )
        assertEquals(
            "https://search.brave.com/api/suggest?q=kotlin+flow",
            SearchSuggestionLogic.suggestUrl(SearchEngine.BRAVE, "kotlin flow"),
        )
        assertNull(SearchSuggestionLogic.suggestUrl(SearchEngine.CUSTOM, "kotlin flow"))
        assertNull(SearchSuggestionLogic.suggestUrl(SearchEngine.DUCKDUCKGO, "   "))
    }

    @Test
    fun parseOpenSearchJsonDeduplicatesTrimsLimitsAndHandlesMalformed() {
        val json = """["kot", ["  kotlin  ", "Kotlin", "kotlin coroutines", "", "kotlin flow", "kotlin compose", "kotlin multiplatform", "kotlin android"]]"""
        val parsed = SearchSuggestionLogic.parseOpenSearchJson(json, maxCount = 5)
        assertEquals(
            listOf("kotlin", "kotlin coroutines", "kotlin flow", "kotlin compose", "kotlin multiplatform"),
            parsed,
        )

        assertEquals(emptyList<String>(), SearchSuggestionLogic.parseOpenSearchJson(""))
        assertEquals(emptyList<String>(), SearchSuggestionLogic.parseOpenSearchJson("{not json"))
        assertEquals(emptyList<String>(), SearchSuggestionLogic.parseOpenSearchJson("""{"key":"value"}"""))
        assertEquals(emptyList<String>(), SearchSuggestionLogic.parseOpenSearchJson("""["only_one"]"""))
    }
}
