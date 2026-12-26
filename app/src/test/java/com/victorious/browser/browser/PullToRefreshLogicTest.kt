package com.victorious.browser.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PullToRefreshLogicTest {

    @Test
    fun isReloadableUrlRejectsBlankNewTabAndAboutPages() {
        assertFalse(PullToRefreshLogic.isReloadableUrl(null))
        assertFalse(PullToRefreshLogic.isReloadableUrl(""))
        assertFalse(PullToRefreshLogic.isReloadableUrl("   "))
        assertFalse(PullToRefreshLogic.isReloadableUrl(NEW_TAB_URL))
        assertFalse(PullToRefreshLogic.isReloadableUrl("about:blank"))
        assertFalse(PullToRefreshLogic.isReloadableUrl("ABOUT:SRCDOC"))
    }

    @Test
    fun isReloadableUrlAcceptsWebAndLocalUrls() {
        assertTrue(PullToRefreshLogic.isReloadableUrl("https://example.com"))
        assertTrue(PullToRefreshLogic.isReloadableUrl("http://127.0.0.1:8080/panel"))
        assertTrue(PullToRefreshLogic.isReloadableUrl("http://100.64.0.1:3000"))
    }

    @Test
    fun canPullToRefreshRequiresTopOfPageAndHealthyUnlockedState() {
        assertTrue(PullToRefreshLogic.canPullToRefresh("https://example.com", scrollY = 0))
        assertFalse(PullToRefreshLogic.canPullToRefresh("https://example.com", scrollY = 1))
        assertFalse(PullToRefreshLogic.canPullToRefresh("https://example.com", scrollY = 420))
        assertFalse(PullToRefreshLogic.canPullToRefresh(NEW_TAB_URL, scrollY = 0))
        assertFalse(PullToRefreshLogic.canPullToRefresh("https://example.com", scrollY = 0, isCrashed = true))
        assertFalse(PullToRefreshLogic.canPullToRefresh("https://example.com", scrollY = 0, isLocked = true))
    }
}
