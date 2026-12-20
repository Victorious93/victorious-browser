package com.victorious.browser.bridge

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import com.victorious.browser.browser.TabStore
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Live [BrowserPageController] wired to [TabStore] and TabbedBrowserScreen's
 * per-tab [WebView] map. All WebView calls are marshalled onto the main looper
 * with a bounded timeout so [FleetBridgeService]'s background thread never blocks
 * indefinitely.
 */
class WebViewPageController(
    private val tabStore: TabStore,
    private val webViews: Map<String, WebView>,
    private val loadingMap: Map<String, Boolean>,
    private val onNavigateTab: (tabId: String, url: String) -> Unit,
) : BrowserPageController {
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun listTabs(limit: Int): List<BridgeTabInfo> {
        val active = tabStore.activeTabId.value
        val cap = limit.coerceIn(1, PageDomScripts.MAX_TABS)
        return tabStore.tabs.value.take(cap).map { t ->
            BridgeTabInfo(
                tabId = t.id,
                title = t.title,
                url = t.url,
                active = t.id == active,
                isPrivate = t.incognito,
                loading = loadingMap[t.id] == true,
                canGoBack = t.canGoBack,
                canGoForward = t.canGoForward,
            )
        }
    }

    override fun activeTabId(): String? = tabStore.activeTabId.value

    override fun getTab(tabId: String): BridgeTabInfo? {
        val t = tabStore.get(tabId) ?: return null
        return BridgeTabInfo(
            tabId = t.id,
            title = t.title,
            url = t.url,
            active = t.id == tabStore.activeTabId.value,
            isPrivate = t.incognito,
            loading = loadingMap[t.id] == true,
            canGoBack = t.canGoBack,
            canGoForward = t.canGoForward,
        )
    }

    override fun readPage(tabId: String, maxChars: Int, maxElements: Int): PageOpOutcome<JSONObject> {
        val raw = evalJson(tabId, PageDomScripts.buildReadScript(maxChars, maxElements))
            ?: return PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "page unavailable for tab: $tabId")
        val err = raw.optString("error", "")
        if (err.isNotEmpty()) {
            return PageOpOutcome.Err(BridgeErrorCategory.INTERNAL, "page read failed: $err")
        }
        return PageOpOutcome.Ok(PageDomScripts.sanitizeReadPayload(tabId, raw, maxChars, maxElements))
    }

    override fun navigate(tabId: String, url: String): PageOpOutcome<JSONObject> {
        if (tabStore.get(tabId) == null) {
            return PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "unknown tabId: $tabId")
        }
        val ok = runOnMain {
            onNavigateTab(tabId, url)
            true
        } ?: false
        if (!ok) {
            return PageOpOutcome.Err(BridgeErrorCategory.INTERNAL, "navigate timed out")
        }
        return PageOpOutcome.Ok(
            JSONObject()
                .put("tabId", tabId)
                .put("url", url)
                .put("status", "navigated"),
        )
    }

    override fun scroll(
        tabId: String,
        direction: ScrollDirection?,
        deltaY: Int?,
    ): PageOpOutcome<PageScrollResult> {
        val raw = evalJson(tabId, PageDomScripts.buildScrollScript(direction, deltaY))
            ?: return PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "page unavailable for tab: $tabId")
        if (!raw.optBoolean("ok", false)) {
            return PageOpOutcome.Err(BridgeErrorCategory.INTERNAL, raw.optString("reason", "scroll failed"))
        }
        return PageOpOutcome.Ok(PageScrollResult(tabId, true, raw.optInt("scrollY", 0)))
    }

    override fun goBack(tabId: String): PageOpOutcome<PageBackResult> {
        val res = runOnMain {
            val wv = webViews[tabId] ?: return@runOnMain null
            if (wv.canGoBack()) {
                wv.goBack()
                PageBackResult(tabId, navigatedBack = true, canGoBack = wv.canGoBack())
            } else {
                PageBackResult(tabId, navigatedBack = false, canGoBack = false)
            }
        } ?: return PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "page unavailable for tab: $tabId")
        return PageOpOutcome.Ok(res)
    }

    override fun click(tabId: String, ref: String): PageOpOutcome<PageClickResult> {
        val raw = evalJson(tabId, PageDomScripts.buildClickScript(ref))
            ?: return PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "page unavailable for tab: $tabId")
        if (!raw.optBoolean("ok", false)) {
            return mapJsFailure(raw.optString("reason", "click failed"))
        }
        return PageOpOutcome.Ok(
            PageClickResult(
                tabId = tabId,
                ref = ref,
                tag = raw.optString("tag", ""),
                label = raw.optString("label", ""),
            ),
        )
    }

    override fun type(
        tabId: String,
        ref: String,
        text: String,
        clear: Boolean,
    ): PageOpOutcome<PageTypeResult> {
        val raw = evalJson(tabId, PageDomScripts.buildTypeScript(ref, text, clear))
            ?: return PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "page unavailable for tab: $tabId")
        if (!raw.optBoolean("ok", false)) {
            return mapJsFailure(raw.optString("reason", "type failed"))
        }
        return PageOpOutcome.Ok(PageTypeResult(tabId, ref, raw.optInt("length", text.length)))
    }

    override fun submit(tabId: String, ref: String): PageOpOutcome<PageSubmitResult> {
        val raw = evalJson(tabId, PageDomScripts.buildSubmitScript(ref))
            ?: return PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "page unavailable for tab: $tabId")
        if (!raw.optBoolean("ok", false)) {
            return mapJsFailure(raw.optString("reason", "submit failed"))
        }
        return PageOpOutcome.Ok(PageSubmitResult(tabId, ref))
    }

    private fun mapJsFailure(reason: String): PageOpOutcome.Err = when (reason) {
        "ref_not_found" -> PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "element ref not found; call browser.page.read first")
        "no_form" -> PageOpOutcome.Err(BridgeErrorCategory.NOT_FOUND, "element is not associated with a form")
        "sensitive_field" -> PageOpOutcome.Err(BridgeErrorCategory.INVALID_PARAMETERS, "cannot type into sensitive or password field")
        "not_editable" -> PageOpOutcome.Err(BridgeErrorCategory.INVALID_PARAMETERS, "target element is not editable")
        "element_disabled" -> PageOpOutcome.Err(BridgeErrorCategory.INVALID_PARAMETERS, "target element is disabled")
        else -> PageOpOutcome.Err(BridgeErrorCategory.INTERNAL, reason)
    }

    private fun evalJson(tabId: String, script: String): JSONObject? {
        val latch = CountDownLatch(1)
        val out = AtomicReference<JSONObject?>(null)
        mainHandler.post {
            val wv = webViews[tabId]
            if (wv == null) {
                latch.countDown()
                return@post
            }
            wv.evaluateJavascript(script) { raw ->
                try {
                    out.set(parseEvalResult(raw))
                } catch (_: Throwable) {
                    out.set(null)
                } finally {
                    latch.countDown()
                }
            }
        }
        if (!latch.await(EVAL_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return null
        return out.get()
    }

    private fun <T> runOnMain(block: () -> T): T? {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val latch = CountDownLatch(1)
        val out = AtomicReference<T?>(null)
        mainHandler.post {
            try {
                out.set(block())
            } finally {
                latch.countDown()
            }
        }
        if (!latch.await(EVAL_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return null
        return out.get()
    }

    companion object {
        private const val EVAL_TIMEOUT_MS = 4_000L

        internal fun parseEvalResult(raw: String?): JSONObject? {
            if (raw.isNullOrBlank() || raw == "null") return null
            val parsed = JSONTokener(raw).nextValue()
            return when (parsed) {
                is JSONObject -> parsed
                is String -> JSONObject(parsed)
                else -> null
            }
        }
    }
}
