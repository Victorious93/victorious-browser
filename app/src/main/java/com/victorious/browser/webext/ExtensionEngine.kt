package com.victorious.browser.webext

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import java.util.WeakHashMap

/**
 * Lifecycle injection for userscripts, called from
 * [com.victorious.browser.browser.VictoriousWebViewClient]:
 *  - document-start -> [androidx.webkit.WebViewCompat.addDocumentStartJavaScript] when the
 *    WebView supports it (runs before the page's own scripts, limited to http/https origins).
 *    On older WebViews it falls back to onPageStarted (best-effort, NOT guaranteed before page scripts).
 *  - document-end / document-idle -> onPageFinished (idle is deferred via setTimeout)
 *
 * Every path goes through [ExtensionRegistry.forPage], which applies the safety gates in
 * [UserscriptSafety] (web pages only, no internal pages, private tabs only for scripts
 * the user allowed there, per-site pause).
 */
object ExtensionEngine {
    private class Binding(val privateTab: Boolean, val handlers: MutableList<ScriptHandler> = mutableListOf())

    private val bindings = WeakHashMap<WebView, Binding>()
    private val stores = WeakHashMap<ExtensionStore, Boolean>()

    fun isDocumentStartSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    /**
     * Call once when a tab's WebView is created, before its first page loads.
     * [privateTab] is fixed for the life of the tab's WebView.
     */
    fun attach(view: WebView, privateTab: Boolean) {
        val store = ExtensionStore.get(view.context)
        bindings[view] = Binding(privateTab)
        if (stores.put(store, true) == null) {
            store.addChangeListener { refreshAll() }
        }
        attachBridgeIfNeeded(view)
        installDocumentStart(view)
    }

    private fun refreshAll() {
        bindings.keys.toList().forEach { v -> v.post { runCatching { installDocumentStart(v) } } }
    }

    /** (Re)installs document-start userscripts for this WebView. */
    fun installDocumentStart(view: WebView) {
        val binding = bindings[view] ?: return
        attachBridgeIfNeeded(view)
        if (!isDocumentStartSupported()) return
        binding.handlers.forEach { runCatching { it.remove() } }
        binding.handlers.clear()
        val store = ExtensionStore.get(view.context)
        store.snapshot().filter { it.enabled && it.runAt == RunAt.DOCUMENT_START }.forEach { ext ->
            if (binding.privateTab && !ext.allowInPrivate) return@forEach
            val js = GmShim.wrap(ext, guardPage = true, pausedHosts = store.pausedHosts.value)
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(view, js, setOf("*"))
            }.onSuccess { binding.handlers += it }
        }
    }

    fun inject(view: WebView, url: String?, runAt: RunAt, privateTabHint: Boolean = false) {
        if (url.isNullOrBlank()) return
        val privateTab = bindings[view]?.privateTab ?: privateTabHint
        if (runAt == RunAt.DOCUMENT_START && bindings.containsKey(view) && isDocumentStartSupported()) return
        val store = ExtensionStore.get(view.context)
        store.forPage(url, runAt, privateTab).forEach { ext -> view.evaluateJavascript(GmShim.wrap(ext), null) }
    }

    /**
     * Adds the GM storage bridge only if some enabled extension needs it — avoids
     * exposing a JS interface (a fingerprintable global) on every page otherwise.
     * The bridge only reads and writes that script's own saved values; it cannot
     * reach proxy history, passwords, or fleet commands.
     */
    @SuppressLint("JavascriptInterface")
    fun attachBridgeIfNeeded(view: WebView) {
        val store = ExtensionStore.get(view.context)
        if (store.extensions.value.any { it.enabled && GmShim.needsBridge(it) }) {
            view.addJavascriptInterface(ExtensionJsBridge(store), GmShim.BRIDGE_NAME)
        }
    }
}

/** Storage-only bridge. Every call is scoped to an extension id AND checked against its @grant list. */
class ExtensionJsBridge(private val store: ExtensionStore) {
    @JavascriptInterface fun getValue(id: String, key: String): String? = store.getValue(id, key)
    @JavascriptInterface fun setValue(id: String, key: String, value: String) = store.setValue(id, key, value)
    @JavascriptInterface fun deleteValue(id: String, key: String) = store.deleteValue(id, key)
    @JavascriptInterface fun listValues(id: String): String = JSONArray(store.listValues(id)).toString()
}
