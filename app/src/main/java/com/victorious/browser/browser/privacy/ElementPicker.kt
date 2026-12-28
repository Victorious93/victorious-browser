package com.victorious.browser.browser.privacy

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Element picker (tap-to-hide). One session at a time.
 *
 * Page -> app messages use androidx.webkit WebViewCompat.addWebMessageListener, restricted to the
 * page's own origin, with a fresh random token per session. Only a selector string is accepted
 * (length-capped and validated). If the WebView does not support message listeners, the app polls
 * the page with evaluateJavascript instead. No addJavascriptInterface is used.
 */
class ElementPickerController(private val context: Context) {
    var activeWebView: WebView? = null
        private set
    var activeTabId: String? = null
        private set
    var sessionUrl: String? = null
        private set
    private var token: String? = null
    private var listenerInstalled = false
    private var polling = false
    private val handler = Handler(Looper.getMainLooper())
    private var onSelector: ((String) -> Unit)? = null

    val isActive: Boolean get() = activeWebView != null

    /** True for http(s) pages that are not the app's own pages. */
    fun canPick(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val u = url.trim().lowercase()
        return u.startsWith("http://") || u.startsWith("https://")
    }

    fun originOf(url: String): String? = runCatching {
        val u = Uri.parse(url)
        val scheme = u.scheme?.lowercase() ?: return null
        val host = u.host?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val port = u.port
        if (port != -1) "$scheme://$host:$port" else "$scheme://$host"
    }.getOrNull()

    fun start(webView: WebView, tabId: String, url: String, onSelector: (String) -> Unit): Boolean {
        if (!canPick(url)) return false
        val origin = originOf(url) ?: return false
        stop()
        this.onSelector = onSelector
        activeWebView = webView
        activeTabId = tabId
        sessionUrl = url
        val t = newToken()
        token = t
        polling = true
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            val ok = runCatching {
                WebViewCompat.addWebMessageListener(
                    webView,
                    BRIDGE,
                    setOf(origin),
                    object : WebViewCompat.WebMessageListener {
                        override fun onPostMessage(
                            view: WebView,
                            message: WebMessageCompat,
                            sourceOrigin: Uri,
                            isMainFrame: Boolean,
                            replyProxy: JavaScriptReplyProxy,
                        ) {
                            if (!isMainFrame) return
                            if (view !== activeWebView) return
                            handleMessage(message.data)
                        }
                    },
                )
                true
            }.getOrDefault(false)
            listenerInstalled = ok
            // Also poll: harmless duplicate reports, and covers pages where the listener object
            // only appears after the next load.
            polling = true
        }
        val script = loadScript()?.replace("__TOKEN__", JSONObject.quote(t)) ?: run { stop(); return false }
        webView.evaluateJavascript(script, null)
        schedulePoll()
        return true
    }

    private fun loadScript(): String? = runCatching {
        context.assets.open("adblock/element-picker.js").bufferedReader().use { it.readText() }
    }.getOrNull()

    private fun newToken(): String {
        val b = ByteArray(16)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    /** Accepts only {"t": token, "s": selector} with the current session token and a valid selector. */
    internal fun handleMessage(data: String?) {
        val t = token ?: return
        if (data == null || data.length > MAX_MESSAGE_CHARS) return
        val o = runCatching { JSONObject(data) }.getOrNull() ?: return
        if (o.optString("t") != t) return
        val sel = o.opt("s") as? String ?: return
        if (sel.isEmpty()) return
        if (!ElementSelector.isAcceptableSelector(sel)) return
        onSelector?.invoke(sel)
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            val wv = activeWebView ?: return
            if (!polling) return
            wv.evaluateJavascript("(function(){var p=window.__vbPicker;return p&&p.take?p.take():null;})();") { result ->
                // evaluateJavascript returns a JSON-encoded value; the value itself is a JSON string.
                if (!result.isNullOrBlank() && result != "null") {
                    val inner = runCatching { org.json.JSONTokener(result).nextValue() as? String }.getOrNull()
                    if (inner != null) handleMessage(inner)
                }
            }
            if (polling && activeWebView != null) handler.postDelayed(this, POLL_MS)
        }
    }

    private fun schedulePoll() {
        handler.removeCallbacks(pollRunnable)
        handler.postDelayed(pollRunnable, POLL_MS)
    }

    fun bigger() = command("bigger")
    fun smaller() = command("smaller")
    fun preview() = command("previewToggle")

    private fun command(name: String) {
        val wv = activeWebView ?: return
        val t = token ?: return
        wv.evaluateJavascript(
            "(function(){var p=window.__vbPicker;if(p&&p.token===" + JSONObject.quote(t) + "&&p." + name + "){p." + name + "();}})();",
            null,
        )
    }

    /** Ends the session: removes the picker script from the page and the message listener. */
    fun stop() {
        val wv = activeWebView
        polling = false
        handler.removeCallbacks(pollRunnable)
        if (wv != null) {
            runCatching {
                wv.evaluateJavascript("(function(){var p=window.__vbPicker;if(p&&p.stop){p.stop();}})();", null)
            }
            if (listenerInstalled) runCatching { WebViewCompat.removeWebMessageListener(wv, BRIDGE) }
        }
        listenerInstalled = false
        activeWebView = null
        activeTabId = null
        sessionUrl = null
        token = null
        onSelector = null
    }

    companion object {
        const val BRIDGE = "vbElementPicker"
        const val MAX_MESSAGE_CHARS = 2048
        const val POLL_MS = 350L
    }
}

/** Bottom bar shown while the element picker is active. */
@Composable
fun ElementPickerBar(
    selector: String?,
    previewing: Boolean,
    onBigger: () -> Unit,
    onSmaller: () -> Unit,
    onPreview: () -> Unit,
    onCancel: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(8.dp),
        color = Color(0xFF0B0F1A),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.7f)),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                if (selector.isNullOrBlank()) "Tap something on the page to hide it" else "Hide an element",
                color = NeonCyan,
            )
            if (!selector.isNullOrBlank()) {
                Text(
                    selector,
                    color = Color(0xFFE6Faff).copy(alpha = 1f).let { Color(0xFFB8F6FF) },
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                )
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val has = !selector.isNullOrBlank()
                TextButton(onClick = onBigger, enabled = has) { Text("Bigger", color = if (has) NeonCyan else Color.Gray) }
                TextButton(onClick = onSmaller, enabled = has) { Text("Smaller", color = if (has) NeonCyan else Color.Gray) }
                TextButton(onClick = onPreview, enabled = has) { Text(if (previewing) "End preview" else "Preview", color = if (has) NeonMagenta else Color.Gray) }
                TextButton(onClick = onCancel) { Text("Cancel", color = NeonMagenta) }
                TextButton(onClick = onHide, enabled = has) { Text("Hide on this site", color = if (has) NeonCyan else Color.Gray) }
            }
        }
    }
}
