package com.victorious.browser.bridge

import org.json.JSONObject

enum class ScrollDirection(val wire: String) {
    UP("up"),
    DOWN("down"),
    TOP("top"),
    BOTTOM("bottom");

    companion object {
        fun parse(raw: String): ScrollDirection? =
            entries.firstOrNull { it.wire == raw.trim().lowercase() }
    }
}

data class BridgeTabInfo(
    val tabId: String,
    val title: String,
    val url: String,
    val active: Boolean,
    val isPrivate: Boolean,
    val loading: Boolean,
    val canGoBack: Boolean,
    val canGoForward: Boolean,
)

sealed class PageOpOutcome<out T> {
    data class Ok<T>(val value: T) : PageOpOutcome<T>()
    data class Err(val category: BridgeErrorCategory, val message: String) : PageOpOutcome<Nothing>()
}

data class PageScrollResult(val tabId: String, val scrolled: Boolean, val scrollY: Int)
data class PageBackResult(val tabId: String, val navigatedBack: Boolean, val canGoBack: Boolean)
data class PageClickResult(val tabId: String, val ref: String, val tag: String, val label: String)
data class PageTypeResult(val tabId: String, val ref: String, val length: Int)
data class PageSubmitResult(val tabId: String, val ref: String)

/**
 * Controller contract between [BridgeDispatcher] and the live browser UI / WebView layer.
 * Implemented by [WebViewPageController] when TabbedBrowserScreen is mounted, and by
 * fakes in JVM/Robolectric unit tests.
 */
interface BrowserPageController {
    fun listTabs(limit: Int): List<BridgeTabInfo>
    fun activeTabId(): String?
    fun getTab(tabId: String): BridgeTabInfo?
    fun readPage(tabId: String, maxChars: Int, maxElements: Int): PageOpOutcome<JSONObject>
    fun navigate(tabId: String, url: String): PageOpOutcome<JSONObject>
    fun scroll(tabId: String, direction: ScrollDirection?, deltaY: Int?): PageOpOutcome<PageScrollResult>
    fun goBack(tabId: String): PageOpOutcome<PageBackResult>
    fun click(tabId: String, ref: String): PageOpOutcome<PageClickResult>
    fun type(tabId: String, ref: String, text: String, clear: Boolean): PageOpOutcome<PageTypeResult>
    fun submit(tabId: String, ref: String): PageOpOutcome<PageSubmitResult>
}

/**
 * Process-local holder for the active [BrowserPageController].
 * Null when the UI/WebView activity is not attached.
 */
object BrowserPageBridge {
    @Volatile
    var controller: BrowserPageController? = null
        private set

    fun attach(c: BrowserPageController) {
        controller = c
    }

    fun detach(c: BrowserPageController) {
        if (controller === c) controller = null
    }

    /** Test helper. */
    fun reset() {
        controller = null
    }
}
