package com.victorious.browser.linkcheck

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.victorious.browser.osint.research.KV
import com.victorious.browser.osint.research.RCard
import com.victorious.browser.osint.research.SecretBox
import com.victorious.browser.osint.research.copyToClipboard
import com.victorious.browser.osint.research.shareText
import com.victorious.browser.osint.research.toast
import com.victorious.browser.ui.components.NeonButton
import com.victorious.browser.ui.components.NeonOutlineButton
import com.victorious.browser.ui.components.ToolScaffold
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.ui.theme.StatusDanger
import com.victorious.browser.ui.theme.StatusOk
import com.victorious.browser.ui.theme.StatusWarn
import com.victorious.browser.urltools.UrlHausSettings
import com.victorious.browser.urltools.VirusTotalSettings
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private fun levelColor(l: VerdictLevel): Color = when (l) {
    VerdictLevel.SAFE -> StatusOk
    VerdictLevel.CAUTION -> StatusWarn
    VerdictLevel.DANGEROUS -> StatusDanger
}

private fun sevColor(s: Severity): Color = when (s) {
    Severity.CRITICAL, Severity.HIGH -> StatusDanger
    Severity.MEDIUM, Severity.LOW -> StatusWarn
    Severity.INFO -> NeonCyan
}

/**
 * Check link: expand a link without opening it, look for tricks, read its certificate,
 * domain age and reputation, and give one plain verdict. Offline checks run at once;
 * online lookups only when the user taps (or turns on auto in Settings).
 */
@Composable
fun LinkCheckScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenPrivate: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { LinkCheckSession(context, scope) }
    val state by session.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var input by remember { mutableStateOf("") }

    // A link handed over by the browser menu, a long-press or the "Check link" share target.
    val pending by LinkCheckHandoff.pending.collectAsState()
    LaunchedEffect(pending) {
        val req = LinkCheckHandoff.take() ?: return@LaunchedEffect
        input = req.text
        tab = 0
        session.check(req.text, req.privateMode)
    }

    ToolScaffold(
        title = "Check link",
        subtitle = "See where a link goes before you open it",
        modifier = modifier,
        onBack = onBack,
    ) {
        Column(Modifier.fillMaxSize()) {
            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface, contentColor = NeonCyan) {
                listOf("Check", "History", "Settings").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                }
            }
            when (tab) {
                0 -> CheckTab(
                    state = state,
                    input = input,
                    onInput = { input = it },
                    onCheck = { session.check(input) },
                    onRunOnline = { session.runOnline() },
                    onCancel = { session.cancel() },
                    services = LinkCheckPlan.services(state.parsed, session.keys()),
                    viaProxy = session.viaProxy,
                    onOpenUrl = onOpenUrl,
                    onOpenPrivate = onOpenPrivate,
                    fetchPage = { url -> LinkCheckNet(context).fetchPage(url) },
                )
                1 -> HistoryTab(onPick = { url -> input = url; tab = 0; session.check(url) })
                else -> SettingsTab()
            }
        }
    }
}

@Composable
private fun CheckTab(
    state: CheckState,
    input: String,
    onInput: (String) -> Unit,
    onCheck: () -> Unit,
    onRunOnline: () -> Unit,
    onCancel: () -> Unit,
    services: List<LinkCheckPlan.Service>,
    viaProxy: Boolean,
    onOpenUrl: (String) -> Unit,
    onOpenPrivate: (String) -> Unit,
    fetchPage: suspend (String) -> com.victorious.browser.linkembed.FetchResult,
) {
    val context = LocalContext.current
    var confirmOpen by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = input,
                onValueChange = onInput,
                label = { Text("Paste or type a link") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 4,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NeonButton(text = "Check", onClick = onCheck, enabled = input.isNotBlank())
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (text.isNotBlank()) { onInput(text) } else context.toast("Clipboard is empty")
                }) { Text("Paste") }
                if (input.isNotEmpty()) TextButton(onClick = { onInput("") }) { Text("Clear") }
            }
        }
        val p = state.parsed
        if (state.input.isNotBlank() && p == null) {
            item { Text("That doesn't look like a link.", color = StatusWarn) }
            return@LazyColumn
        }
        if (p == null) {
            item {
                Text(
                    "Checks run on your phone first, with nothing sent anywhere. Online checks are separate, and you'll see exactly which services they contact before you tap.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@LazyColumn
        }
        state.verdict?.let { v -> item { VerdictCard(v, state.privateMode) } }

        if (p.isHttp && p.host.isNotEmpty()) item {
            RCard("Online checks", accent = NeonMagenta) {
                if (state.running) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = NeonCyan)
                    Text(state.step ?: "Checking…", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onCancel) { Text("Stop") }
                } else {
                    Text(
                        if (state.onlineDone) "Done. These were contacted:" else "Tapping the button contacts only these:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    services.forEach { s ->
                        Text("• " + s.name + ": " + s.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        "Nothing else leaves your phone. No page is opened, no scripts run, no cookies are sent." +
                            if (viaProxy) " The inspection proxy is on, so these requests show in proxy history (the certificate is read directly)." else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    NeonOutlineButton(text = if (state.onlineDone) "Run online checks again" else "Run online checks", onClick = onRunOnline)
                }
            }
        }

        item { AddressCard(p) }
        state.trace?.let { t -> item { RedirectCard(t, context) } }
        state.cert?.let { c -> item { CertCard(c) } }
        state.domain?.let { d -> item { DomainCard(d, state.nxdomain) } }
        if (state.reputation.isNotEmpty()) item { ReputationCard(state.reputation) }
        state.headers?.let { h -> item { HeadersCard(h) } }

        val previewTarget = state.finalUrl ?: if (p.isHttp && state.trace == null) p.withoutUserInfo else null
        if (previewTarget != null) item { PreviewCard(previewTarget, fetchPage) }

        if (p.isHttp) item {
            RCard("Open") {
                val dangerous = state.verdict?.level == VerdictLevel.DANGEROUS
                val target = state.finalUrl ?: p.withoutUserInfo
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { if (dangerous) confirmOpen = target to false else onOpenUrl(target) }) { Text("Open in browser") }
                    TextButton(onClick = { if (dangerous) confirmOpen = target to true else onOpenPrivate(target) }) { Text("Private tab") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { context.copyToClipboard(target, "Link copied") }) { Text("Copy link") }
                    TextButton(onClick = { context.shareText(LinkCheckReport.text(state), "Link check") }) { Text("Share report") }
                }
                if (state.finalUrl != null && state.finalUrl != p.withoutUserInfo) {
                    Text("Opens the final address the link leads to.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    confirmOpen?.let { (url, private) ->
        AlertDialog(
            onDismissRequest = { confirmOpen = null },
            title = { Text("This link looks dangerous") },
            text = { Text("Open it anyway? Don't enter passwords or payment details there.") },
            confirmButton = {
                TextButton(onClick = { confirmOpen = null; if (private) onOpenPrivate(url) else onOpenUrl(url) }) { Text("Open anyway", color = StatusDanger) }
            },
            dismissButton = { TextButton(onClick = { confirmOpen = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun VerdictCard(v: Verdict, privateMode: Boolean) {
    val c = levelColor(v.level)
    Column(
        Modifier
            .fillMaxWidth()
            .border(2.dp, c, RoundedCornerShape(16.dp))
            .background(c.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).background(c, RoundedCornerShape(7.dp)))
            Spacer(Modifier.width(10.dp))
            Text(v.level.label, style = MaterialTheme.typography.headlineSmall, color = c, fontWeight = FontWeight.Bold)
        }
        Text(
            if (v.offlineOnly) "From the offline checks only. Run online checks for the full picture." else "From offline and online checks.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (privateMode) Text("Private: this check is not saved to history.", style = MaterialTheme.typography.labelSmall, color = NeonMagenta)
        Spacer(Modifier.height(6.dp))
        if (v.reasons.isEmpty()) {
            Text("Nothing suspicious found.", style = MaterialTheme.typography.bodyMedium)
        }
        v.reasons.forEach { f ->
            Row(Modifier.padding(vertical = 3.dp)) {
                Text("●", color = sevColor(f.severity), modifier = Modifier.padding(end = 8.dp))
                Column {
                    Text(f.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    if (f.detail.isNotBlank()) Text(f.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AddressCard(p: LinkInput.Parsed) {
    RCard("The link") {
        SelectionContainer { Text(p.url, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        Spacer(Modifier.height(4.dp))
        KV("Type", p.scheme)
        if (p.host.isNotEmpty()) {
            KV("Real site", p.host, mono = true)
            if (p.hostUnicode != p.host) KV("Shown as", p.hostUnicode, mono = true)
            if (p.hostAsWritten != p.host && p.hostAsWritten != p.hostUnicode) KV("Written as", p.hostAsWritten, mono = true)
            KV("Main domain", LinkCheckSession.siteOf(p.host), mono = true)
        }
        p.userInfo?.let { KV("Before the @", it, mono = true) }
        p.port?.let { KV("Port", it.toString()) }
        if (p.path.length > 1) KV("Path", p.path.take(300), mono = true)
        if (p.query.isNotEmpty()) KV("Query", "${p.query.split('&').size} part(s)")
        val nested = UrlNesting.nestedTargets(p.query)
        nested.take(3).forEach { (k, t) -> KV("Forwards via \"$k\"", t.take(200), mono = true) }
    }
}

@Composable
private fun RedirectCard(t: TraceResult, context: Context) {
    RCard("Where it goes") {
        t.hops.forEachIndexed { i, h ->
            val status = h.status?.toString() ?: "-"
            val how = when (h.via) { "meta" -> " (page redirect)"; "refresh" -> " (refresh header)"; else -> "" }
            Text("${i + 1}. $status ${h.method}$how", style = MaterialTheme.typography.labelMedium, color = if (h.error != null) StatusWarn else NeonCyan)
            SelectionContainer { Text(h.url, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            h.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = StatusWarn) }
        }
        t.stopReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = StatusWarn) }
        t.finalUrl?.let { f ->
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Final address", style = MaterialTheme.typography.labelMedium, color = NeonMagenta)
            SelectionContainer { Text(f, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            TextButton(onClick = { context.copyToClipboard(f, "Final address copied") }) { Text("Copy final address") }
        }
    }
}

@Composable
private fun CertCard(c: CertInspector.Report) {
    RCard("Certificate") {
        if (c.error != null) {
            Text("Couldn't read it: " + c.error, style = MaterialTheme.typography.bodySmall, color = StatusWarn)
            return@RCard
        }
        val leaf = c.leaf ?: return@RCard
        val df = DateFormat.getDateInstance(DateFormat.MEDIUM)
        KV("Issued to", leaf.commonName ?: leaf.subject)
        KV("Issued by", leaf.issuerOrg ?: leaf.issuer)
        KV("Valid", df.format(leaf.notBefore) + " to " + df.format(leaf.notAfter))
        KV("Matches site", if (c.hostnameMatches) "Yes" else "No")
        KV("Trusted by Android", if (c.trusted) "Yes" else "No")
        if (leaf.selfSigned) KV("Self-signed", "Yes")
        KV("Connection", listOfNotNull(c.protocol, c.cipher).joinToString(" · "))
        if (leaf.sans.isNotEmpty()) KV("Covers", leaf.sans.take(8).joinToString() + if (leaf.sans.size > 8) " +${leaf.sans.size - 8} more" else "", mono = true)
        KV("SHA-256", leaf.sha256, mono = true)
    }
}

@Composable
private fun DomainCard(d: DomainFacts.Summary, nx: Boolean) {
    RCard("Domain and server") {
        KV("Domain", d.domain, mono = true)
        if (nx) Text("This domain doesn't exist in DNS.", color = StatusWarn, style = MaterialTheme.typography.bodySmall)
        d.ageDays?.let { KV("Age", "$it days (registered ${d.registered?.take(10)})") }
        d.registrar?.let { KV("Registrar", it) }
        d.expires?.let { KV("Expires", it.take(10)) }
        d.rdapError?.let { KV("Registration info", "Not available ($it)") }
        if (d.a.isNotEmpty()) KV("IPv4", d.a.take(6).joinToString(), mono = true)
        if (d.aaaa.isNotEmpty()) KV("IPv6", d.aaaa.take(4).joinToString(), mono = true)
        if (d.cname.isNotEmpty()) KV("Alias of", d.cname.joinToString(), mono = true)
        if (d.mx.isNotEmpty()) KV("Mail servers", d.mx.take(5).joinToString(), mono = true)
        if (d.ns.isNotEmpty()) KV("Name servers", d.ns.take(5).joinToString(), mono = true)
        d.dnsError?.let { KV("DNS", "Lookup failed ($it)") }
        d.ipCountry?.let { KV("IP registered in", it) }
        d.ipNetwork?.let { KV("Network", it) }
        if (d.ipCountry != null) {
            Text(
                "Country comes from the IP registry (RDAP): where the address block is registered, not always where the server sits.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReputationCard(results: List<Reputation.Result>) {
    RCard("Reputation") {
        results.forEach { r ->
            val color = when (r.status) {
                Reputation.Status.LISTED -> StatusDanger
                Reputation.Status.SUSPECTED -> StatusWarn
                Reputation.Status.NOT_LISTED -> StatusOk
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(r.source, style = MaterialTheme.typography.labelMedium, color = color)
            Text(r.detail, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "\"Not listed\" only means these lists don't know the link yet. It is not proof that it's safe.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HeadersCard(h: HeaderAnalysis.Report) {
    var showTech by remember { mutableStateOf(false) }
    RCard("Security headers (${h.goodCount}/${h.applicableCount})") {
        h.checks.forEach { c ->
            val (mark, color) = when (c.status) {
                HeaderAnalysis.Status.GOOD -> "✓" to StatusOk
                HeaderAnalysis.Status.WEAK -> "!" to StatusWarn
                HeaderAnalysis.Status.MISSING -> "✗" to StatusDanger
                HeaderAnalysis.Status.NOT_APPLICABLE -> "–" to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(mark, color = color, modifier = Modifier.width(20.dp), fontWeight = FontWeight.Bold)
                Column {
                    Text(c.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text(c.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        (h.leaks + h.cookieNotes).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = StatusWarn) }
        if (h.tech.isNotEmpty()) {
            TextButton(onClick = { showTech = !showTech }) { Text(if (showTech) "Hide detected tech" else "Detected tech (${h.tech.size})") }
            if (showTech) h.tech.forEach { s ->
                Text("${s.technology} · ${s.confidence.name.lowercase()} · ${s.evidence.take(80)}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
            if (showTech) Text("Best guesses from headers and page code.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PreviewCard(url: String, fetchPage: suspend (String) -> com.victorious.browser.linkembed.FetchResult) {
    val scope = rememberCoroutineScope()
    var mode by remember(url) { mutableStateOf(0) } // 0 off, 1 text, 2 static
    var loading by remember(url) { mutableStateOf(false) }
    var html by remember(url) { mutableStateOf<String?>(null) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    fun load(next: Int) {
        mode = next
        if (html != null || loading) return
        loading = true
        scope.launch {
            val r = fetchPage(url)
            loading = false
            if (r.status == null) error = r.error ?: "No response"
            else if (r.contentType?.let { it.contains("html", true) || it.startsWith("text/", true) } == false) error = "Not a web page (" + r.contentType + ")"
            else html = r.text()
        }
    }
    RCard("Preview (optional)", accent = NeonMagenta) {
        Text(
            "Off until you tap. Downloads the final page once, with no scripts, no cookies and no other files. Contacts only that site.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { load(1) }) { Text("Text only") }
            TextButton(onClick = { load(2) }) { Text("Static view") }
            if (mode != 0) TextButton(onClick = { mode = 0 }) { Text("Hide") }
        }
        if (mode == 0) return@RCard
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = NeonCyan)
        error?.let { Text(it, color = StatusWarn, style = MaterialTheme.typography.bodySmall) }
        val page = html ?: return@RCard
        if (mode == 1) {
            val t = remember(page) { PagePreview.toText(page) }
            t.title?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = NeonCyan) }
            SelectionContainer { Text(t.body.take(6000), style = MaterialTheme.typography.bodySmall) }
            if (t.links.isNotEmpty()) {
                Text("Links on the page (${t.links.size})", style = MaterialTheme.typography.labelMedium, color = NeonMagenta)
                t.links.take(15).forEach { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        } else {
            Text("Static view: no scripts, no network, links don't work.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            StaticPageView(page, Modifier.fillMaxWidth().height(420.dp))
        }
    }
}

/**
 * Renders already-downloaded HTML in a locked-down WebView: JavaScript off, every
 * network/file request answered with an empty response (so no images, scripts or
 * cookies go anywhere), no DOM storage, no file access, navigation blocked, and an
 * about:blank origin so it has no access to the site's cookies.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun StaticPageView(html: String, modifier: Modifier) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) {
        onDispose { webView?.let { it.stopLoading(); it.destroy() } }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true
                settings.blockNetworkImage = true
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.setGeolocationEnabled(false)
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                        WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                }
                loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
                webView = this
            }
        },
    )
}

@Composable
private fun HistoryTab(onPick: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { LinkCheckHistoryStore.get(context) }
    val entries by store.entries.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("Saved on this phone only. Private-tab checks are never saved.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (entries.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("Clear all", color = NeonMagenta) }
            }
        }
        if (entries.isEmpty()) item { Text("No checks yet.", style = MaterialTheme.typography.bodyMedium) }
        items(entries, key = { it.id }) { e ->
            val c = levelColor(e.level)
            Row(
                Modifier
                    .fillMaxWidth()
                    .border(1.dp, c.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .clickable { onPick(e.url) }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(e.level.label + if (e.offlineOnly) " (offline)" else "", color = c, style = MaterialTheme.typography.labelMedium)
                    Text(e.url, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    e.finalUrl?.takeIf { it != e.url }?.let {
                        Text("→ $it", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(df.format(Date(e.timeMs)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { store.delete(e.id) }) { Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = NeonMagenta) }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all checks?") },
            text = { Text("This deletes the whole check history on this phone.") },
            confirmButton = { TextButton(onClick = { store.clear(); confirmClear = false }) { Text("Clear all", color = StatusDanger) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SettingsTab() {
    val context = LocalContext.current
    val settings = remember { LinkCheckSettings.get(context) }
    val auto by settings.autoOnline.collectAsState()
    val pt by settings.phishTank.collectAsState()
    val secrets = remember { SecretBox(context) }
    val vt = remember { VirusTotalSettings.get(context) }
    val uh = remember { UrlHausSettings.get(context) }
    val vtKey by vt.apiKey.collectAsState()
    val uhKey by uh.authKey.collectAsState()
    var gsbSaved by remember { mutableStateOf(secrets.has(SecretBox.SAFE_BROWSING)) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            RCard("Online checks") {
                ToggleRow("Run online checks automatically", "Off: you tap \"Run online checks\" each time.", auto) { settings.setAutoOnline(it) }
                ToggleRow("Use PhishTank", "Free phishing list, no key needed.", pt) { settings.setPhishTank(it) }
            }
        }
        item {
            RCard("Your own API keys (optional)", accent = NeonMagenta) {
                Text(
                    "Keys are stored encrypted on this phone and sent only to their own service. None are built in, and the paid tiers are never needed.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KeyRow("Google Safe Browsing", "Free key from Google Cloud console", gsbSaved,
                    onSave = { secrets.put(SecretBox.SAFE_BROWSING, it); gsbSaved = secrets.has(SecretBox.SAFE_BROWSING) },
                    onRemove = { secrets.put(SecretBox.SAFE_BROWSING, ""); gsbSaved = false })
                KeyRow("VirusTotal", "Free key from virustotal.com. The link is submitted to VirusTotal.", vtKey.isNotBlank(),
                    onSave = { vt.setApiKey(it) }, onRemove = { vt.setApiKey("") })
                KeyRow("URLhaus (abuse.ch)", "Free Auth-Key from auth.abuse.ch", uhKey.isNotBlank(),
                    onSave = { uh.setAuthKey(it) }, onRemove = { uh.setAuthKey("") })
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, note: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
private fun KeyRow(name: String, note: String, saved: Boolean, onSave: (String) -> Unit, onRemove: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(name + if (saved) " · saved" else " · not set", style = MaterialTheme.typography.labelLarge, color = if (saved) StatusOk else NeonCyan)
        Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(if (saved) "Replace key" else "Paste key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row {
            TextButton(onClick = { onSave(text.trim()); text = "" }, enabled = text.isNotBlank()) { Text("Save") }
            if (saved) TextButton(onClick = onRemove) { Text("Remove", color = NeonMagenta) }
        }
    }
}
