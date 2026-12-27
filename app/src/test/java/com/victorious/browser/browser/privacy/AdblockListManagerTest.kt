package com.victorious.browser.browser.privacy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.victorious.browser.browser.BrowserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AdblockListManagerTest {
    private lateinit var ctx: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        BrowserPrefs.resetForTest()
        AdblockListManager.resetForTest()
        AdblockEngine.clear()
        ctx.getSharedPreferences(BrowserPrefs.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("adblock_test_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        tempDir = File(ctx.cacheDir, "adblock_test_" + System.nanoTime()).apply { mkdirs() }
    }

    @After
    fun tearDown() {
        AdblockEngine.clear()
        tempDir.deleteRecursively()
    }

    @Test
    fun browserPrefsAdBlockingDefaultsOffAndPersistsAllowlist() {
        val prefs = BrowserPrefs.get(ctx)
        assertFalse(prefs.adBlocking.value)
        assertTrue(prefs.adblockAllowlist.value.isEmpty())

        prefs.setAdBlocking(true)
        prefs.setAdblockAllowed("https://www.News.Example.com/article", true)
        assertTrue(prefs.adBlocking.value)
        assertTrue(prefs.isAdblockAllowed("news.example.com"))
        assertTrue(prefs.isAdblockAllowed("sub.news.example.com"))

        BrowserPrefs.resetForTest()
        val reloaded = BrowserPrefs.get(ctx)
        assertTrue(reloaded.adBlocking.value)
        assertTrue(reloaded.isAdblockAllowed("news.example.com"))

        reloaded.setAdblockAllowed("news.example.com", false)
        assertFalse(reloaded.isAdblockAllowed("news.example.com"))
    }

    @Test
    fun urlValidationAndAutoRefreshPolicy() {
        assertNotNull(AdblockListPolicy.validateListUrl("https://easylist.to/easylist/easylist.txt"))
        assertNull(AdblockListPolicy.validateListUrl("http://easylist.to/easylist/easylist.txt"))
        assertNull(AdblockListPolicy.validateListUrl("file:///sdcard/list.txt"))
        assertNull(AdblockListPolicy.validateListUrl("https://user:pass@example.com/list.txt"))
        assertNull(AdblockListPolicy.validateListUrl("not a url"))

        val base = AdblockListPolicy.BUILTIN_PRESETS.first()
        val now = 1_700_000_000_000L
        assertFalse(AdblockListPolicy.shouldAutoRefresh(false, base, now))
        assertTrue(AdblockListPolicy.shouldAutoRefresh(true, base, now))
        val recent = base.copy(lastUpdatedMs = now - 3L * 24 * 3_600_000L, expiresHours = 24)
        assertFalse(AdblockListPolicy.shouldAutoRefresh(true, recent, now))
        val dueAfter4Days = base.copy(lastUpdatedMs = now - 4L * 24 * 3_600_000L, expiresHours = 24)
        assertTrue(AdblockListPolicy.shouldAutoRefresh(true, dueAfter4Days, now))
        val dueAfter7Days = base.copy(lastUpdatedMs = now - 7L * 24 * 3_600_000L, expiresHours = 30 * 24)
        assertTrue(AdblockListPolicy.shouldAutoRefresh(true, dueAfter7Days, now))
    }

    @Test
    fun downloadSavesAndKeepsLastGoodCopyOnFailure() = runBlocking {
        var now = 1_700_000_000_000L
        var shouldFail = false
        var fetchCalls = 0
        val prefs = ctx.getSharedPreferences("adblock_test_prefs", Context.MODE_PRIVATE)
        val mgr = AdblockListManager(
            listsDir = tempDir,
            prefs = prefs,
            fetcher = { url ->
                fetchCalls++
                if (shouldFail) {
                    Result.failure(RuntimeException("network offline"))
                } else if (url.contains("easyprivacy")) {
                    Result.success("! Expires: 6 days\n||tracker.example.com^\n")
                } else {
                    Result.success("! Expires: 4 days\n||ads.example.com^\n##.ad-slot\n")
                }
            },
            clockMs = { now },
        )

        assertEquals(0, mgr.refreshDueIfEnabled(adBlockingEnabled = false))
        assertEquals(0, fetchCalls)

        val updated = mgr.updateAllEnabled()
        assertEquals(2, updated)
        assertTrue(mgr.hasAnyDownloaded())
        assertTrue(AdblockEngine.matcher.shouldBlock("https://ads.example.com/b.js", "https://site.com/", false).blocked)
        assertTrue(AdblockEngine.matcher.shouldBlock("https://tracker.example.com/t.js", "https://site.com/", false).blocked)

        shouldFail = true
        now += 5L * 24 * 3_600_000L
        val failedCount = mgr.updateAllEnabled()
        assertEquals(0, failedCount)
        assertTrue(AdblockEngine.matcher.shouldBlock("https://ads.example.com/b.js", "https://site.com/", false).blocked)
        assertNotNull(mgr.lists.value.first().lastError)

        mgr.setListEnabled(AdblockListPolicy.EASYLIST_ID, false)
        assertFalse(AdblockEngine.matcher.shouldBlock("https://ads.example.com/b.js", "https://site.com/", false).blocked)
        assertTrue(AdblockEngine.matcher.shouldBlock("https://tracker.example.com/t.js", "https://site.com/", false).blocked)
    }

    @Test
    fun customListsAddValidateDedupeAndRemove() = runBlocking {
        val prefs = ctx.getSharedPreferences("adblock_test_prefs", Context.MODE_PRIVATE)
        val mgr = AdblockListManager(
            listsDir = tempDir,
            prefs = prefs,
            fetcher = { Result.success("||custom-ad.com^\n") },
        )

        assertNotNull(mgr.addCustomList("http://insecure.com/list.txt"))
        assertNull(mgr.addCustomList("https://filters.example.com/custom.txt"))
        assertNotNull(mgr.addCustomList("https://filters.example.com/custom.txt"))

        val custom = mgr.lists.value.first { !it.isPreset }
        assertTrue(mgr.updateSingle(custom.id))
        assertTrue(AdblockEngine.matcher.shouldBlock("https://custom-ad.com/x.js", "https://site.com/", false).blocked)

        mgr.removeCustomList(custom.id)
        assertFalse(mgr.lists.value.any { it.id == custom.id })
        assertFalse(AdblockEngine.matcher.shouldBlock("https://custom-ad.com/x.js", "https://site.com/", false).blocked)
    }
}
