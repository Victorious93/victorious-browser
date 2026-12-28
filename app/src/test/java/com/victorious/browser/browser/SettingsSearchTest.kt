package com.victorious.browser.browser

import com.victorious.browser.AppDestination
import com.victorious.browser.toolDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private fun titles(q: String) = SettingsSearchLogic.search(q).map { it.title }
    private fun ids(q: String) = SettingsSearchLogic.search(q).map { it.id }

    // ── Registry integrity ──

    @Test
    fun everyRegistryDestinationIsKnown() {
        val known = SettingsDestination.entries.toSet()
        for (e in SettingsSearchRegistry.entries) {
            assertTrue("unknown destination for ${e.id}", e.destination in known)
            if (e.destination == SettingsDestination.TOOL) {
                val id = e.toolId
                assertTrue("tool entry ${e.id} has no tool id", !id.isNullOrBlank())
                assertTrue("tool id $id is not in ToolsCatalog", ToolsCatalog.find(id!!) != null)
                assertFalse("tool id $id is not handled by toolDestination", toolDestination(id) is AppDestination.Browser)
            } else {
                assertEquals("non-tool entry ${e.id} should not carry a tool id", null, e.toolId)
            }
            e.highlight?.let { assertTrue("unknown highlight $it for ${e.id}", it in SettingsHighlight.all) }
            assertTrue("blank title for ${e.id}", e.title.isNotBlank())
        }
    }

    @Test
    fun registryIdsAreUnique() {
        val ids = SettingsSearchRegistry.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun everyFleetToolIsSearchable() {
        val toolIds = SettingsSearchRegistry.entries.filter { it.destination == SettingsDestination.TOOL }.map { it.toolId }.toSet()
        for (id in ToolsCatalog.allIds) assertTrue("fleet tool $id missing from settings search", id in toolIds)
    }

    // ── Matching ──

    @Test
    fun adsFindsAdBlocking() {
        assertEquals("Ad blocking", titles("ads").first())
    }

    @Test
    fun dnsFindsEncryptedDns() {
        assertTrue(ids("dns").contains("doh"))
        assertEquals("doh", ids("dns").first())
    }

    @Test
    fun commonWordsFindTheirSettings() {
        assertTrue(ids("backup").contains("backup"))
        assertTrue(ids("password").contains("passwords"))
        assertTrue(ids("cookie").contains("cookie_jar"))
        assertTrue(ids("proxy").contains("proxy_history"))
    }

    @Test
    fun caseAndAccentsDoNotMatter() {
        assertEquals(ids("dns"), ids("DNS"))
        assertEquals(ids("passwords"), ids("PÁSSWÖRDs"))
        assertEquals("adn", SettingsSearchLogic.normalize("  ÁDN "))
    }

    @Test
    fun emptyQueryReturnsNothing() {
        assertTrue(SettingsSearchLogic.search("").isEmpty())
        assertTrue(SettingsSearchLogic.search("   ").isEmpty())
    }

    @Test
    fun noMatchGivesEmptyList() {
        assertTrue(SettingsSearchLogic.search("zzqxwv").isEmpty())
    }

    // ── Ranking ──

    @Test
    fun exactTitleBeatsPrefixAndKeyword() {
        val exact = SettingsSearchEntry("a", "Fire", "", emptyList(), SettingsDestination.FIRE)
        val prefix = SettingsSearchEntry("b", "Fireproof sites", "", emptyList(), SettingsDestination.PRIVACY_SETTINGS)
        val keyword = SettingsSearchEntry("c", "Clear on exit", "", listOf("fire"), SettingsDestination.PRIVACY_SETTINGS)
        val summary = SettingsSearchEntry("d", "Something", "uses fire inside", emptyList(), SettingsDestination.FIRE)
        val ranked = SettingsSearchLogic.search("fire", listOf(summary, keyword, prefix, exact)).map { it.id }
        assertEquals(listOf("a", "b", "c", "d"), ranked)
    }

    @Test
    fun keywordBeatsSummary() {
        val keyword = SettingsSearchEntry("k", "Alpha", "", listOf("widget"), SettingsDestination.FIRE)
        val summary = SettingsSearchEntry("s", "Beta", "a widget here", emptyList(), SettingsDestination.FIRE)
        assertEquals(listOf("k", "s"), SettingsSearchLogic.search("widget", listOf(summary, keyword)).map { it.id })
    }

    @Test
    fun fireproofRanksAfterFireForQueryFire() {
        val t = titles("fire")
        assertEquals("Fire", t.first())
        assertTrue(t.contains("Fireproof sites"))
    }

    // ── Typo tolerance ──

    @Test
    fun oneLetterTypoStillFindsLongWords() {
        assertTrue(ids("passwrod").contains("passwords"))
        assertTrue(ids("backpu").contains("backup"))
        assertTrue(ids("histroy").contains("history"))
    }

    @Test
    fun shortWordsGetNoTypoTolerance() {
        // "dns" is short; "dnx" must not fuzzy-match it.
        assertFalse(ids("dnx").contains("doh"))
        assertEquals(1, SettingsSearchLogic.editDistance("dns", "dnx"))
        assertEquals(1, SettingsSearchLogic.editDistance("backup", "backpu"))
        assertEquals(1, SettingsSearchLogic.editDistance("passwrod", "password"))
        assertEquals(0, SettingsSearchLogic.editDistance("same", "same"))
    }

    // ── Multi-word ──

    @Test
    fun multiWordQueryNeedsEveryWord() {
        assertTrue(ids("private lock").contains("privacy_lock_private"))
        assertTrue(ids("lock zzqxwv").isEmpty())
    }

    @Test
    fun resultsAreCapped() {
        assertTrue(SettingsSearchLogic.search("e").size <= SettingsSearchLogic.MAX_RESULTS)
    }
}
