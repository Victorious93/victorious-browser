package com.victorious.browser.browser

/**
 * Pure-Kotlin eligibility rules for WebView pull-to-refresh.
 *
 * Pull-to-refresh should only trigger when the user is at the very top of a
 * real, reloadable page (not the blank/new-tab page, not an about: page, not a
 * crashed renderer overlay, and not a locked private tab).
 */
internal object PullToRefreshLogic {
    /** True when [url] represents a real page that makes sense to reload. */
    fun isReloadableUrl(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        if (isNewTabUrl(trimmed)) return false
        if (trimmed.startsWith("about:", ignoreCase = true)) return false
        return true
    }

    /**
     * True when pulling down on the WebView should trigger a refresh rather than
     * letting the page scroll normally.
     */
    fun canPullToRefresh(
        url: String?,
        scrollY: Int,
        isCrashed: Boolean = false,
        isLocked: Boolean = false,
    ): Boolean = !isCrashed && !isLocked && scrollY <= 0 && isReloadableUrl(url)
}
