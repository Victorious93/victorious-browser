package com.victorious.browser.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.victorious.browser.inject.InjectionDialog
import com.victorious.browser.reader.ReaderModeController
import com.victorious.browser.sandbox.SandboxManager
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.urltools.UrlToolsDialog
import com.victorious.browser.userscript.UserScriptInjector
import com.victorious.browser.netid.NetIdSettings
import com.victorious.browser.netid.SpoofInjector
import com.victorious.browser.userscript.UserScriptStore
import com.victorious.browser.webext.ExtensionEngine
import com.victorious.browser.antiphish.AntiPhishController
import com.victorious.browser.antiphish.AntiPhishWarningBanner
import com.victorious.browser.linkembed.LinkPreviewSheet

private const val HOME_URL = "https://example.com"

@Composable
fun BrowserScreen(
    initialUrl: String = HOME_URL,
    onOpenNetwork: () -> Unit = {},
    onOpenScripts: () -> Unit = {},
    onBackToLauncher: (() -> Unit)? = null,
    onOpenAntiPhish: (() -> Unit)? = null,
    /** Lite App mode: no title strip, address bar, UA/Network controls. */
    liteMode: Boolean = false,
    /** Sandbox (androidx.webkit Profile) to isolate this WebView's cookies/storage into.
     *  Applied once, before the first navigation — see [SandboxManager.applyToNewWebView]. */
    sandboxName: String? = null,
    modifier: Modifier = Modifier,
) {
    var urlBarText by remember { mutableStateOf(initialUrl) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf("Victorious Browser") }
    var progress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var desktopUa by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val focusManager = LocalFocusManager.current
    val appContext = LocalContext.current
    val textZoom by BrowserPrefs.get(appContext).textZoom.collectAsState()
    val nightSettings = NightModeSettings.get(appContext)
    val nightMode by nightSettings.enabled.collectAsState()
    var readerMode by remember { mutableStateOf(false) }
    var showUrlTools by remember { mutableStateOf(false) }
    var showInject by remember { mutableStateOf(false) }
    var linkMenu by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var previewUrl by remember { mutableStateOf<String?>(null) }

    val antiPhish = remember { AntiPhishController.get(appContext) }
    val phishResult by antiPhish.lastResult.collectAsState()
    val phishBanner by antiPhish.bannerVisible.collectAsState()

    fun syncNav(wv: WebView?) {
        canGoBack = wv?.canGoBack() == true
        canGoForward = wv?.canGoForward() == true
    }

    fun navigateTo(raw: String) {
        val target = normalizeUrl(raw)
        urlBarText = target
        webViewRef?.loadUrl(target)
        focusManager.clearFocus()
    }

    BackHandler(enabled = canGoBack || onBackToLauncher != null) {
        if (canGoBack) {
            webViewRef?.goBack()
            syncNav(webViewRef)
        } else {
            onBackToLauncher?.invoke()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (!liteMode) {
            // Title strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = pageTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = NeonMagenta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (sandboxName != null) {
                    Text(
                        text = "[$sandboxName]",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan,
                    )
                }
            }

            // Address bar + Go
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = urlBarText,
                    onValueChange = { urlBarText = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onBackground,
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        cursorColor = NeonCyan,
                        focusedLabelColor = NeonCyan,
                    ),
                    label = { Text("URL") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { navigateTo(urlBarText) }),
                )
                Spacer(Modifier.width(6.dp))
                TextButton(
                    onClick = { navigateTo(urlBarText) },
                    colors = ButtonDefaults.textButtonColors(contentColor = NeonCyan),
                ) {
                    Text("Go")
                }
            }
        }

        // Nav controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavButton("◀", enabled = canGoBack) {
                webViewRef?.goBack()
                syncNav(webViewRef)
            }
            NavButton("▶", enabled = canGoForward) {
                webViewRef?.goForward()
                syncNav(webViewRef)
            }
            NavButton("↻", enabled = true) {
                webViewRef?.reload()
            }
            Spacer(Modifier.weight(1f))
            if (!liteMode) {
                FilterChip(
                    selected = desktopUa,
                    onClick = {
                        desktopUa = !desktopUa
                        webViewRef?.let { wv ->
                            applyVictoriousWebSettings(wv, desktopUa, textZoom)
                            wv.reload()
                        }
                    },
                    label = {
                        Text(if (desktopUa) "Desktop UA" else "Mobile UA")
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonCyan.copy(alpha = 0.25f),
                        selectedLabelColor = NeonCyan,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
                Spacer(Modifier.width(4.dp))
            }
            FilterChip(
                selected = nightMode,
                onClick = { nightSettings.setEnabled(!nightMode) },
                label = { Text("Night") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = NeonMagenta.copy(alpha = 0.25f),
                    selectedLabelColor = NeonMagenta,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
            Spacer(Modifier.width(4.dp))
            FilterChip(
                selected = readerMode,
                onClick = {
                    val wv = webViewRef ?: return@FilterChip
                    if (readerMode) {
                        readerMode = false
                        wv.loadUrl(currentUrl)
                    } else {
                        ReaderModeController.enter(wv, nightMode) { found ->
                            if (found) {
                                readerMode = true
                            } else {
                                Toast.makeText(appContext, "Reader mode isn't available for this page", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                },
                label = { Text("Reader") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = NeonCyan.copy(alpha = 0.25f),
                    selectedLabelColor = NeonCyan,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
            if (!liteMode) {
                Spacer(Modifier.width(4.dp))
                if (onBackToLauncher != null) {
                    TextButton(
                        onClick = onBackToLauncher,
                        colors = ButtonDefaults.textButtonColors(contentColor = NeonMagenta),
                    ) {
                        Text("Panels")
                    }
                }
                TextButton(
                    onClick = onOpenNetwork,
                    colors = ButtonDefaults.textButtonColors(contentColor = NeonMagenta),
                ) {
                    Text("Network")
                }
                TextButton(
                    onClick = onOpenScripts,
                    colors = ButtonDefaults.textButtonColors(contentColor = NeonMagenta),
                ) {
                    Text("Scripts")
                }
                TextButton(
                    onClick = { showUrlTools = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = NeonMagenta),
                ) {
                    Text("URL")
                }
                TextButton(
                    onClick = { showInject = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = NeonMagenta),
                ) {
                    Text("Inject")
                }
            }
        }

        if (isLoading || (progress in 1..99)) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = NeonCyan,
                trackColor = Color.Transparent,
            )
        } else {
            Spacer(Modifier.height(3.dp))
        }


        if (phishBanner) {
            phishResult?.let { r ->
                AntiPhishWarningBanner(
                    result = r,
                    onDismiss = { antiPhish.dismissCurrent() },
                    onReport = {
                        antiPhish.reportCurrent()
                        Toast.makeText(appContext, "Reported to Anti-Phish log", Toast.LENGTH_SHORT).show()
                    },
                    onOpenModule = onOpenAntiPhish,
                )
            }
        }

        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    // Must happen before any navigation — the Profile API doesn't
                    // support reassigning a profile mid-session. No-ops onto the
                    // default (unsandboxed) profile when sandboxName is null, invalid,
                    // or the device's WebView doesn't support multiple profiles.
                    SandboxManager.applyToNewWebView(this, sandboxName)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    applyVictoriousWebSettings(this, desktopUa, textZoom)
                    applyNightMode(this, nightMode)
                    // Document-start injection is scoped to this WebView instance;
                    // scripts added/edited afterward need a fresh WebView (see
                    // UserScriptInjector's doc). Fallback path (onPageStarted) always
                    // reads the live store, so it stays current even without recreation.
                    UserScriptInjector.installAll(this, UserScriptStore.get(context).scripts.value)
                    ExtensionEngine.attach(this, privateTab = false)
                    val netId = NetIdSettings.get(context)
                    SpoofInjector.installDocumentStart(this, netId)
                    SpoofInjector.applyUserAgent(this, netId.fingerprint.value)
                    webViewClient = VictoriousWebViewClient(
                        onUrlChanged = { url ->
                            // A real navigation away from the rendered article (e.g. a
                            // link tapped inside it) lands here with a different URL —
                            // exit reader mode so its chip doesn't lie about page state.
                            if (readerMode && url != currentUrl) readerMode = false
                            currentUrl = url
                            urlBarText = url
                            syncNav(this)
                        },
                        onLoadingChanged = { loading ->
                            isLoading = loading
                            syncNav(this)
                        },
                    )
                    webChromeClient = VictoriousWebChromeClient(
                        onProgressChanged = { p ->
                            progress = p
                            if (p >= 100) isLoading = false
                        },
                        onTitleChanged = { title -> pageTitle = title },
                    )
                    setOnLongClickListener { v ->
                        val wv = v as WebView
                        val hit = wv.hitTestResult
                        when (hit.type) {
                            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                                hit.extra?.let { linkMenu = it to false }
                                hit.extra != null
                            }
                            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                                val msg = Handler(Looper.getMainLooper()).obtainMessage()
                                wv.requestFocusNodeHref(msg)
                                val href = msg.data.getString("url")?.takeIf { it.isNotBlank() }
                                (href ?: hit.extra)?.let { linkMenu = it to (href == null) }
                                true
                            }
                            else -> false
                        }
                    }
                    webViewRef = this
                    loadUrl(initialUrl)
                }
            },
            update = { wv ->
                // Keep ref fresh across recompositions; do not recreate the WebView.
                webViewRef = wv
                applyNightMode(wv, nightMode)
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
    }

    fun copyText(text: String, toast: String = "Copied") {
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("link", text))
        Toast.makeText(appContext, toast, Toast.LENGTH_SHORT).show()
    }
    fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        runCatching { appContext.startActivity(Intent.createChooser(send, "Share link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(appContext, "No app available to share", Toast.LENGTH_SHORT).show() }
    }

    linkMenu?.let { (url, isImage) ->
        LinkMenuDialog(
            url = url,
            isImage = isImage,
            onDismiss = { linkMenu = null },
            onOpen = { navigateTo(url) },
            onOpenNewTab = { navigateTo(url) }, // single-tab sandbox: open in place
            onOpenBackground = { navigateTo(url) },
            onCopy = { copyText(url) },
            onPreview = { previewUrl = url },
            onShare = { shareText(url) },
            onBookmark = { Toast.makeText(appContext, "Bookmarks live in the main browser", Toast.LENGTH_SHORT).show() },
            onDownload = { Toast.makeText(appContext, "Downloads live in the main browser", Toast.LENGTH_SHORT).show() },
        )
    }
    previewUrl?.let { target ->
        LinkPreviewSheet(
            initialUrl = target,
            isPrivate = false,
            onDismiss = { previewUrl = null },
            onOpen = { u -> navigateTo(u) },
            onOpenNewTab = { u -> navigateTo(u) },
            onCopy = { text, toast -> copyText(text, toast) },
        )
    }

    if (showUrlTools) {
        UrlToolsDialog(
            initialUrl = currentUrl,
            onOpenUrl = { url -> navigateTo(url) },
            onDismiss = { showUrlTools = false },
        )
    }
    if (showInject) {
        InjectionDialog(webView = webViewRef, onDismiss = { showInject = false })
    }
}

@Composable
private fun NavButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(
            contentColor = NeonCyan,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
        ),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Turn address-bar input into a URL, like a regular browser's "search or enter address":
 *   - already has a scheme (`https://`, `http://`, `about:`, `file:`, `data:`, …) → use as-is
 *   - looks like a host/URL (a dotted host, `localhost`, or an explicit `host:port`) → prepend `https://`
 *   - anything else (spaces, or a single bare word with no dot) → web search via [SEARCH_URL]
 */
internal fun normalizeUrl(raw: String, searchPrefix: String = SEARCH_URL): String =
    normalizeUrlWith(raw) { q -> searchPrefix + java.net.URLEncoder.encode(q, "UTF-8") }

/**
 * Like [normalizeUrl], but a search query is turned into a URL by [buildSearch]
 * instead of a fixed prefix — so a custom engine ([CustomSearchEngine]) with a
 * mid-URL `%s` placeholder works, not only a trailing-prefix one.
 */
internal fun normalizeUrlWith(raw: String, buildSearch: (String) -> String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return HOME_URL
    // Hierarchical URL with an explicit scheme, e.g. https://… , or a known opaque
    // scheme (about:blank, data:…, mailto:…). A known-scheme allowlist is used rather
    // than a generic "word:" match so host:port input like "localhost:3000" is NOT
    // mistaken for a scheme.
    if (trimmed.contains("://")) return trimmed
    val lower = trimmed.lowercase()
    if (OPAQUE_SCHEMES.any { lower.startsWith(it) }) return trimmed
    if (looksLikeUrl(trimmed)) return "https://$trimmed"
    return buildSearch(trimmed)
}

private val OPAQUE_SCHEMES = listOf(
    "about:", "data:", "file:", "mailto:", "tel:", "javascript:",
    "view-source:", "blob:", "content:",
)

/** Heuristic: does this no-scheme input name a host rather than a search query? */
internal fun looksLikeUrl(input: String): Boolean {
    if (input.any { it.isWhitespace() }) return false
    val host = input.substringBefore('/').substringBefore('?').substringBefore('#')
    if (host.equals("localhost", ignoreCase = true) || host.startsWith("localhost:")) return true
    // host[:port] with at least one dot and no dot at either end (rules out "3.14" style but
    // allows example.com, a.b.c, 127.0.0.1:8080).
    val hostNoPort = host.substringBefore(':')
    return hostNoPort.contains('.') && !hostNoPort.startsWith('.') && !hostNoPort.endsWith('.')
}

/** Default search engine: DuckDuckGo (privacy-respecting, fits this app's role). */
internal const val SEARCH_URL = "https://duckduckgo.com/?q="
