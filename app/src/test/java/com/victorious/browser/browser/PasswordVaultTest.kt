package com.victorious.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordVaultTest {
    private class InMemoryVaultStorage : PasswordVaultStorage {
        var json: String? = null
        var neverSave: Set<String> = emptySet()
        var enabled: Boolean = true

        override fun readCredentialsJson(): String? = json
        override fun writeCredentialsJson(json: String) { this.json = json }
        override fun readNeverSaveOrigins(): Set<String> = neverSave
        override fun writeNeverSaveOrigins(origins: Set<String>) { neverSave = origins }
        override fun readSaveEnabled(): Boolean = enabled
        override fun writeSaveEnabled(enabled: Boolean) { this.enabled = enabled }
    }

    @Test
    fun originNormalization_stripsPathQueryDefaultPortsAndLowercases() {
        assertEquals("https://example.com", PasswordOriginPolicy.normalizeOrigin("HTTPS://Example.COM:443/login?next=/app#top"))
        assertEquals("https://example.com:8443", PasswordOriginPolicy.normalizeOrigin("https://Example.com:8443/auth"))
        assertEquals("http://localhost", PasswordOriginPolicy.normalizeOrigin("http://LOCALHOST:80/panel"))
        assertEquals("http://127.0.0.1:8080", PasswordOriginPolicy.normalizeOrigin("http://127.0.0.1:8080/"))
        assertEquals("http://[::1]:9090", PasswordOriginPolicy.normalizeOrigin("http://[::1]:9090/admin"))
        assertNull(PasswordOriginPolicy.normalizeOrigin("javascript:alert(1)"))
        assertNull(PasswordOriginPolicy.normalizeOrigin("file:///etc/passwd"))
        assertNull(PasswordOriginPolicy.normalizeOrigin("about:blank"))
        assertNull(PasswordOriginPolicy.normalizeOrigin(""))
    }

    @Test
    fun originEligibility_allowsHttpsAndPrivateHttp_refusesPublicHttp() {
        assertTrue(PasswordOriginPolicy.isOriginEligible("https://example.com/login"))
        assertTrue(PasswordOriginPolicy.isOriginEligible("http://localhost:8080/login"))
        assertTrue(PasswordOriginPolicy.isOriginEligible("http://127.0.0.1:3000"))
        assertTrue(PasswordOriginPolicy.isOriginEligible("http://192.168.1.50/admin"))
        assertTrue(PasswordOriginPolicy.isOriginEligible("http://10.0.0.5:8080"))
        assertTrue(PasswordOriginPolicy.isOriginEligible("http://100.64.0.10:8080"))
        assertTrue(PasswordOriginPolicy.isOriginEligible("http://headscale.ts.net:8080"))
        assertTrue(PasswordOriginPolicy.isOriginEligible("http://router.local"))

        assertFalse(PasswordOriginPolicy.isOriginEligible("http://example.com/login"))
        assertFalse(PasswordOriginPolicy.isOriginEligible("http://8.8.8.8/login"))
        assertFalse(PasswordOriginPolicy.isOriginEligible("ftp://example.com"))
    }

    @Test
    fun exactOriginMatching_preventsSubdomainSchemeAndPortLeakage() {
        val storage = InMemoryVaultStorage()
        val store = PasswordStore(storage, clock = { 1_000L })
        assertTrue(store.saveOrUpdate("https://example.com/login", "alice", "s3cr3t").isSuccess)
        assertTrue(store.saveOrUpdate("http://localhost:8080/panel", "admin", "localpass").isSuccess)

        // Exact match succeeds
        assertEquals(1, store.matchesFor("https://example.com/dashboard", isPrivateTab = false).size)
        assertEquals(1, store.matchesFor("https://EXAMPLE.COM:443/other", isPrivateTab = false).size)

        // Subdomain, different scheme, or different port must NEVER match
        assertTrue(store.matchesFor("https://evil.example.com/login", isPrivateTab = false).isEmpty())
        assertTrue(store.matchesFor("https://sub.example.com/login", isPrivateTab = false).isEmpty())
        assertTrue(store.matchesFor("http://example.com/login", isPrivateTab = false).isEmpty())
        assertTrue(store.matchesFor("https://example.com:8443/login", isPrivateTab = false).isEmpty())
        assertTrue(store.matchesFor("https://localhost:8080/panel", isPrivateTab = false).isEmpty())
        assertTrue(store.matchesFor("http://localhost:9090/panel", isPrivateTab = false).isEmpty())
    }

    @Test
    fun privateTabs_neverOfferSaveOrReturnMatches() {
        val storage = InMemoryVaultStorage()
        val store = PasswordStore(storage)
        store.saveOrUpdate("https://example.com", "alice", "pw123")

        assertTrue(store.matchesFor("https://example.com/login", isPrivateTab = true).isEmpty())
        assertNull(store.shouldOfferSave("https://example.com/login", "bob", "newpw", isPrivateTab = true))
        assertFalse(PasswordOriginPolicy.canUseVaultForTab("https://example.com", isPrivateTab = true))
    }

    @Test
    fun crudAndUpdateExisting_persistsAcrossReload() {
        var now = 100L
        val storage = InMemoryVaultStorage()
        val store = PasswordStore(storage, clock = { now })

        // Public HTTP save is rejected
        assertTrue(store.saveOrUpdate("http://example.com", "user", "pass").isFailure)
        // Empty password is rejected
        assertTrue(store.saveOrUpdate("https://example.com", "user", "").isFailure)

        val created = store.saveOrUpdate("https://example.com/signin", "alice", "oldPass").getOrThrow()
        assertEquals("https://example.com", created.origin)
        assertEquals("example.com", created.host)
        assertEquals(100L, created.createdAt)

        // Same password -> no prompt
        assertNull(store.shouldOfferSave("https://example.com/signin", "alice", "oldPass", isPrivateTab = false))

        // Changed password -> update proposal
        val proposal = store.shouldOfferSave("https://example.com/signin", "alice", "newPass", isPrivateTab = false)
        assertNotNull(proposal)
        assertTrue(proposal!!.isUpdate)
        assertEquals(created.id, proposal.existingId)

        now = 250L
        val updated = store.saveOrUpdate(proposal.origin, proposal.username, proposal.password, proposal.existingId).getOrThrow()
        assertEquals(created.id, updated.id)
        assertEquals("newPass", updated.password)
        assertEquals(100L, updated.createdAt)
        assertEquals(250L, updated.updatedAt)
        assertEquals(1, store.credentials.value.size)

        // Reload from storage
        val reloaded = PasswordStore(storage)
        assertEquals(1, reloaded.credentials.value.size)
        assertEquals("newPass", reloaded.credentials.value.first().password)

        // Delete
        reloaded.delete(created.id)
        assertTrue(reloaded.credentials.value.isEmpty())
    }

    @Test
    fun neverSaveAndToggle_gateSavePrompts() {
        val storage = InMemoryVaultStorage()
        val store = PasswordStore(storage)

        assertNotNull(store.shouldOfferSave("https://site.test/login", "u", "p", isPrivateTab = false))

        // Never save blocks that origin only
        assertTrue(store.addNeverSave("https://site.test/login"))
        assertNull(store.shouldOfferSave("https://site.test/other", "u", "p", isPrivateTab = false))
        assertNotNull(store.shouldOfferSave("https://other.test/login", "u", "p", isPrivateTab = false))

        // Removing from Never save re-enables prompts
        store.removeNeverSave("https://site.test")
        assertNotNull(store.shouldOfferSave("https://site.test/login", "u", "p", isPrivateTab = false))

        // Clear all
        store.addNeverSave("https://a.test")
        store.addNeverSave("https://b.test")
        store.clearNeverSave()
        assertTrue(store.neverSaveOrigins.value.isEmpty())

        // Global toggle off disables prompts
        store.setSavePasswordsEnabled(false)
        assertNull(store.shouldOfferSave("https://site.test/login", "u", "p", isPrivateTab = false))
    }

    @Test
    fun buildFillScript_escapesSpecialCharactersAndDispatchesEvents() {
        val nastyUser = "admin\"; alert('xss'); //\n\r</script>"
        val nastyPass = "p@ss\\\"\'\n\u2028\u2029</script><img onerror=1>"
        val script = PasswordFormScripts.buildFillScript(nastyUser, nastyPass)

        // Must not contain raw unescaped closing script tag or raw newlines inside quotes
        assertFalse(script.contains("</script>"))
        assertTrue(script.contains("<\\/script>"))
        assertTrue(script.contains("\\u2028"))
        assertTrue(script.contains("\\u2029"))
        assertTrue(script.contains("new Event('input', { bubbles: true })"))
        assertTrue(script.contains("new Event('change', { bubbles: true })"))
        assertTrue(script.contains("HTMLInputElement.prototype"))
    }
}
