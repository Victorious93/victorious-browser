package com.victorious.browser

import android.app.Application
import com.victorious.browser.browser.BrowserPrefs
import com.victorious.browser.browser.privacy.AdblockListManager
import com.victorious.browser.browser.privacy.PublicSuffixes
import com.victorious.browser.browser.privacy.TrackerListStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VictoriousApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Full-page screenshots draw the whole document; this must run before any WebView exists.
        com.victorious.browser.screenshot.PageScreenshotCapture.enableWholeDocumentDraw()
        // Bundled Public Suffix List; parsed lazily on first lookup, not here.
        PublicSuffixes.opener = { assets.open("psl/public_suffix_list.dat") }
        // Re-apply a previously downloaded tracker-list update, if any.
        TrackerListStore.get(this).loadSaved()
        // Load previously downloaded adblock filter lists on a background thread;
        // auto-refresh only when ad blocking is enabled (zero network when off).
        val manager = AdblockListManager.get(this)
        val adBlockingOn = BrowserPrefs.get(this).adBlocking.value
        appScope.launch {
            manager.loadSaved()
            if (adBlockingOn) {
                manager.refreshDueIfEnabled(true)
            }
        }
    }
}
