package com.victorious.browser.webext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserscriptManagerTest {
    private fun src(
        name: String = "Demo",
        runAt: String = "document-idle",
        match: String = "*://*.example.com/*",
        extra: String = "",
    ) = """
        // ==UserScript==
        // @name         $name
        // @namespace    ns
        // @version      1.0
        // @description  A demo
        // @match        $match
        // @run-at       $runAt
        $extra
        // ==/UserScript==
        console.log('x');
    """.trimIndent()

    // ---- metadata parser ----
    @Test fun parserReadsAllHeaderFields() {
        val r = UserscriptParser.parse(
            src(runAt = "document-start", extra = "// @include      https://other.org/*\n        // @exclude      *://bad.example.com/*"),
        ) as ParseResult.Ok
        assertEquals("Demo", r.meta.name)
        assertEquals("ns", r.meta.namespace)
        assertEquals("1.0", r.meta.version)
        assertEquals("A demo", r.meta.description)
        assertEquals(listOf("*://*.example.com/*"), r.meta.matches)
        assertEquals(RunAt.DOCUMENT_START, r.meta.runAt)
    }

    @Test fun parserRejectsMissingBlockOrName() {
        assertTrue(UserscriptParser.parse("console.log(1)") is ParseResult.Error)
        assertTrue(UserscriptParser.parse("// ==UserScript==\n// @version 1\n// ==/UserScript==") is ParseResult.Error)
    }

    // ---- match patterns / include / exclude ----
    @Test fun chromeMatchPatternRules() {
        assertTrue(MatchPattern.matches("*://*.example.com/*", "https://example.com/"))
        assertTrue(MatchPattern.matches("*://*.example.com/*", "http://a.b.example.com/x?y=1"))
        assertFalse(MatchPattern.matches("*://*.example.com/*", "https://notexample.com/"))
        assertFalse(MatchPattern.matches("*://*.example.com/*", "ftp://example.com/"))
        assertTrue(MatchPattern.matches("https://example.com/foo*", "https://example.com/foobar"))
        assertFalse(MatchPattern.matches("https://example.com/foo*", "https://example.com/bar"))
        assertFalse(MatchPattern.matches("https://example.com/path", "http://example.com/path"))
        assertTrue(MatchPattern.matches("<all_urls>", "https://anything.test/"))
        assertTrue(MatchPattern.matches("*://*/foo", "https://any.host/foo"))
    }

    @Test fun includeGlobAndExcludeWin() {
        assertTrue(UrlMatcher.shouldRun(emptyList(), listOf("*example.com/news*"), emptyList(), "https://www.example.com/news/1"))
        assertFalse(UrlMatcher.shouldRun(emptyList(), listOf("*example.com/news*"), emptyList(), "https://www.example.com/sport"))
        assertFalse(
            UrlMatcher.shouldRun(
                listOf("*://*.example.com/*"), emptyList(), listOf("*://*.example.com/private*"),
                "https://example.com/private/x",
            ),
        )
        assertFalse(UrlMatcher.shouldRun(emptyList(), emptyList(), emptyList(), "https://example.com/"))
    }

    // ---- run-at selection ----
    @Test fun runAtSelection() {
        assertEquals(RunAt.DOCUMENT_START, RunAt.parse("document-start"))
        assertEquals(RunAt.DOCUMENT_END, RunAt.parse("document-end"))
        assertEquals(RunAt.DOCUMENT_IDLE, RunAt.parse("document-idle"))
        assertEquals(RunAt.DOCUMENT_IDLE, RunAt.parse(null))
        assertEquals(RunAt.DOCUMENT_IDLE, RunAt.parse("weird"))
        val reg = ExtensionRegistry(newId = { "a" })
        reg.install(src(runAt = "document-end"))
        reg.setEnabled("a", true)
        assertEquals(1, reg.forPage("https://example.com/", RunAt.DOCUMENT_END).size)
        assertEquals(0, reg.forPage("https://example.com/", RunAt.DOCUMENT_START).size)
        assertEquals(0, reg.forPage("https://example.com/", RunAt.DOCUMENT_IDLE).size)
    }

    // ---- safety gating ----
    @Test fun newScriptsStartDisabled() {
        val reg = ExtensionRegistry(newId = { "a" })
        val r = reg.install(src()) as ExtensionRegistry.InstallResult.Installed
        assertFalse(r.extension.enabled)
        assertFalse(r.extension.allowInPrivate)
        assertEquals(0, reg.runningOn("https://example.com/").size)
        reg.setEnabled("a", true)
        assertEquals(1, reg.runningOn("https://example.com/").size)
    }

    @Test fun updateKeepsUsersChoice() {
        val reg = ExtensionRegistry(newId = { "a" })
        reg.install(src())
        reg.setEnabled("a", true)
        reg.setAllowInPrivate("a", true)
        val again = reg.install(src().replace("1.0", "2.0")) as ExtensionRegistry.InstallResult.Installed
        assertTrue(again.extension.enabled)
        assertTrue(again.extension.allowInPrivate)
    }

    @Test fun privateTabsNeedExplicitAllow() {
        val reg = ExtensionRegistry(newId = { "a" })
        reg.install(src())
        reg.setEnabled("a", true)
        assertEquals(1, reg.runningOn("https://example.com/", privateTab = false).size)
        assertEquals(0, reg.runningOn("https://example.com/", privateTab = true).size)
        reg.setAllowInPrivate("a", true)
        assertEquals(1, reg.runningOn("https://example.com/", privateTab = true).size)
    }

    @Test fun neverRunsOnNonWebOrInternalPages() {
        assertFalse(UserscriptSafety.isAllowedPage("file:///sdcard/a.html"))
        assertFalse(UserscriptSafety.isAllowedPage("about:blank"))
        assertFalse(UserscriptSafety.isAllowedPage("data:text/html,hi"))
        assertFalse(UserscriptSafety.isAllowedPage("content://x/y"))
        assertFalse(UserscriptSafety.isAllowedPage("victorious://newtab"))
        assertFalse(UserscriptSafety.isAllowedPage("https://appassets.androidplatform.net/manual"))
        assertFalse(UserscriptSafety.isAllowedPage(null))
        assertTrue(UserscriptSafety.isAllowedPage("https://example.com/"))
        assertTrue(UserscriptSafety.isAllowedPage("http://127.0.0.1:8080/panel"))

        val reg = ExtensionRegistry(newId = { "a" })
        reg.install(src(match = "<all_urls>"))
        reg.setEnabled("a", true)
        assertEquals(0, reg.runningOn("file:///sdcard/a.html").size)
        assertEquals(0, reg.runningOn("victorious://newtab").size)
        assertEquals(1, reg.runningOn("https://example.com/").size)
    }

    @Test fun perSitePauseStopsScripts() {
        val reg = ExtensionRegistry(newId = { "a" })
        reg.install(src())
        reg.setEnabled("a", true)
        reg.pausedHosts = setOf("example.com")
        assertEquals(0, reg.runningOn("https://example.com/").size)
        assertTrue(reg.isHostPaused("EXAMPLE.com"))
    }

    // ---- edit ----
    @Test fun editReparsesAndKeepsFlags() {
        val reg = ExtensionRegistry(newId = { "a" })
        reg.install(src())
        reg.setEnabled("a", true)
        val r = reg.updateSource("a", src(name = "Renamed", runAt = "document-start")) as ExtensionRegistry.InstallResult.Installed
        assertEquals("Renamed", r.extension.name)
        assertEquals(RunAt.DOCUMENT_START, r.extension.runAt)
        assertTrue(r.extension.enabled)
        assertTrue(reg.updateSource("a", "not a userscript") is ExtensionRegistry.InstallResult.Rejected)
        assertEquals("Renamed", reg.get("a")!!.name)
        assertTrue(reg.updateSource("missing", src()) is ExtensionRegistry.InstallResult.Rejected)
    }

    // ---- persistence / backup format ----
    @Test fun backupJsonKeepsPrivateFlag() {
        val reg = ExtensionRegistry(newId = { "a" })
        reg.install(src())
        reg.setAllowInPrivate("a", true)
        val decoded = ExtensionCodec.decode(ExtensionCodec.encode(reg.extensions, reg.snapshotValues()))
        assertTrue(decoded.extensions[0].allowInPrivate)
        assertFalse(decoded.extensions[0].enabled)
    }

    // ---- https import ----
    @Test fun downloadUrlMustBeHttps() {
        assertNull(UserscriptDownloader.validateUrl("http://example.com/a.user.js"))
        assertNull(UserscriptDownloader.validateUrl("file:///etc/passwd"))
        assertNull(UserscriptDownloader.validateUrl("https://user@example.com/a.user.js"))
        assertNull(UserscriptDownloader.validateUrl(""))
        assertEquals("https://example.com/a.user.js", UserscriptDownloader.validateUrl(" https://example.com/a.user.js "))
        assertEquals(1024 * 1024, UserscriptDownloader.MAX_BYTES)
    }

    // ---- document-start guard mirrors Kotlin matching ----
    @Test fun documentStartGuardContainsChecks() {
        val ext = Extension.fromMeta(
            "id",
            UserscriptMeta(name = "N", matches = listOf("*://*.example.com/*"), excludes = listOf("*://*.example.com/no*")),
            "console.log(1)", 0L,
        )
        val js = GmShim.wrap(ext, guardPage = true, pausedHosts = setOf("Paused.example.com"))
        assertTrue(js.contains("window.top!==window"))
        assertTrue(js.contains("paused.example.com"))
        assertTrue(js.contains("location.protocol"))
        assertFalse(GmShim.wrap(ext).contains("window.top!==window"))
        val mp = GmShim.matchPatternJs("*://*.example.com/*")
        assertTrue(mp.startsWith("new RegExp("))
        assertEquals("false", GmShim.matchPatternJs("garbage"))
    }
}
