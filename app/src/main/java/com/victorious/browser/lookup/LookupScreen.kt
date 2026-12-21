package com.victorious.browser.lookup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.victorious.browser.osint.research.KV
import com.victorious.browser.osint.research.RCard
import com.victorious.browser.osint.research.copyToClipboard
import com.victorious.browser.ui.components.NeonButton
import com.victorious.browser.ui.components.ToolScaffold
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.ui.theme.StatusWarn
import java.text.DateFormat
import java.util.Date

private val Soft = Color(0xFF93A4C8)

/**
 * Lookup & Reverse Lookup: phone, address/ZIP, email, IP and domain. Offline checks show at
 * once; online checks only run when the user taps. Shortcuts open in a private tab.
 */
@Composable
fun LookupScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onOpenPrivate: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { LookupSession(context, scope) }
    val state by session.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var input by remember { mutableStateOf("") }
    var override by remember { mutableStateOf<LookupType?>(null) }
    var privateMode by remember { mutableStateOf(false) }

    val pending by LookupHandoff.pending.collectAsState()
    LaunchedEffect(pending) {
        val req = LookupHandoff.take() ?: return@LaunchedEffect
        input = req.text
        override = null
        privateMode = req.privateMode
        tab = 0
        session.prepare(req.text, null, req.privateMode)
    }

    ToolScaffold(
        title = "Lookup & Reverse Lookup",
        subtitle = if (privateMode) "Private: not saved to history" else "Phone, address, email, IP, domain",
        modifier = modifier,
        onBack = onBack,
    ) {
        Column(Modifier.fillMaxSize()) {
            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface, contentColor = NeonCyan) {
                listOf("Look up", "History", "Settings").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                }
            }
            when (tab) {
                0 -> LookupTab(
                    state = state,
                    input = input,
                    onInput = { input = it },
                    override = override,
                    onOverride = { o ->
                        override = o
                        if (input.isNotBlank()) session.prepare(input, o, privateMode)
                    },
                    onLookup = { session.prepare(input, override, privateMode) },
                    onRunOnline = { session.runOnline() },
                    onlineServices = session.onlineServices(state.type),
                    viaProxy = session.viaProxy,
                    onOpenPrivate = onOpenPrivate,
                    onPickAlternative = { t, v ->
                        override = t
                        input = v
                        session.prepare(v, t, privateMode)
                    },
                )
                1 -> HistoryTab(onPick = { e ->
                    input = e.query
                    override = e.type
                    tab = 0
                    session.prepare(e.query, e.type, privateMode)
                })
                else -> SettingsTab()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookupTab(
    state: LookupState,
    input: String,
    onInput: (String) -> Unit,
    override: LookupType?,
    onOverride: (LookupType?) -> Unit,
    onLookup: () -> Unit,
    onRunOnline: () -> Unit,
    onlineServices: List<String>,
    viaProxy: Boolean,
    onOpenPrivate: (String) -> Unit,
    onPickAlternative: (LookupType, String) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = input,
                onValueChange = onInput,
                label = { Text("Phone, address, ZIP, email, IP or domain") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 4,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = override == null, onClick = { onOverride(null) }, label = { Text("Auto") })
                LookupType.selectable.forEach { t ->
                    FilterChip(selected = override == t, onClick = { onOverride(t) }, label = { Text(t.label) })
                }
            }
            Spacer(Modifier.height(8.dp))
            NeonButton(text = "Look up", onClick = onLookup, enabled = input.isNotBlank())
        }

        if (state.hasResult) {
            item {
                RCard(title = "Detected: " + state.type.label + if (state.detected?.manual == true) " (manual)" else "", accent = NeonMagenta) {
                    KV("Target", state.value, mono = true)
                    state.error?.let { Text(it, color = StatusWarn, style = MaterialTheme.typography.bodySmall) }
                    val alts = state.detected?.alternatives.orEmpty()
                    if (alts.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Also found:", style = MaterialTheme.typography.labelSmall, color = Soft)
                        alts.forEach { (t, v) ->
                            Text(
                                t.label + ": " + v,
                                color = NeonCyan,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().clickable { onPickAlternative(t, v) }.padding(vertical = 3.dp),
                            )
                        }
                    }
                }
            }
            item { OfflineResults(state) }
            if (onlineServices.isNotEmpty() && state.error == null) {
                item {
                    RCard(title = "Online checks") {
                        if (state.onlineRunning) LinearProgressIndicator(Modifier.fillMaxWidth(), color = NeonCyan)
                        if (!state.onlineDone) {
                            Text("Nothing is sent until you tap. This will contact:", style = MaterialTheme.typography.bodySmall, color = Soft)
                            onlineServices.forEach { Text("• " + it, style = MaterialTheme.typography.bodySmall) }
                            if (viaProxy) Text("Requests go through the local inspection proxy.", style = MaterialTheme.typography.labelSmall, color = Soft)
                            Spacer(Modifier.height(6.dp))
                        }
                        NeonButton(
                            text = if (state.onlineDone) "Refresh online checks" else "Look up online",
                            onClick = onRunOnline,
                            enabled = !state.onlineRunning,
                        )
                        state.onlineNote?.let { Text(it, color = StatusWarn, style = MaterialTheme.typography.bodySmall) }
                        OnlineResults(state)
                    }
                }
            }
            item { ShortcutsCard(state, onOpenPrivate) }
        } else if (state.input.isNotBlank()) {
            item { Text("Nothing to look up.", color = Soft) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun OfflineResults(state: LookupState) {
    when (state.type) {
        LookupType.PHONE -> RCard(title = "Phone (offline)") {
            state.phoneError?.let { Text(it, color = StatusWarn) }
            state.phone?.let { p ->
                KV("E.164", p.e164, mono = true)
                KV("International", p.international, mono = true)
                KV("National", p.national, mono = true)
                KV("Country code", "+" + p.countryCallingCode + (p.regionCode?.let { " (" + it + ")" } ?: ""))
                KV("Country / region", p.countryName)
                KV("Location", p.location)
                KV("Line type", p.lineType)
                KV("Carrier (original)", p.carrierHint)
                KV("Time zones", p.timeZones.joinToString(", ").ifBlank { null })
                KV("Valid", if (p.valid) "Yes" else "No")
                p.nanp?.let { n -> KV("Area code", n.areaCode + " · " + n.kind) }
                p.notes.forEach { Text("• " + it, style = MaterialTheme.typography.bodySmall, color = Soft) }
            }
        }
        LookupType.IP -> RCard(title = "IP (offline)") {
            state.ip?.let { c ->
                KV("Address", c.ip, mono = true)
                KV("Version", "IPv" + c.version)
                KV("Scope", c.scope)
                KV("Public", if (c.isPublic) "Yes" else "No")
                KV("Reverse DNS name", c.reverseDnsName, mono = true)
                c.notes.forEach { Text("• " + it, style = MaterialTheme.typography.bodySmall, color = Soft) }
            }
        }
        LookupType.EMAIL -> RCard(title = "Email (offline)") {
            state.email?.let { e ->
                KV("Address", e.email, mono = true)
                KV("Syntax", if (e.validSyntax) "Valid" else "Invalid")
                KV("Domain", e.domain, mono = true)
                KV("Disposable domain", if (e.disposable) "Yes" else "No")
                KV("Free mail provider", if (e.freeProvider) "Yes" else "No")
                e.problems.forEach { Text("• " + it, style = MaterialTheme.typography.bodySmall, color = StatusWarn) }
                e.notes.forEach { Text("• " + it, style = MaterialTheme.typography.bodySmall, color = Soft) }
            }
        }
        LookupType.DOMAIN -> RCard(title = "Domain (offline)") {
            state.domain?.let { dm ->
                KV("Host", dm.domain, mono = true)
                dm.punycodeNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Soft) }
                Text("Tap Look up online for DNS records and registration.", style = MaterialTheme.typography.bodySmall, color = Soft)
            }
        }
        LookupType.ADDRESS -> RCard(title = "Address / ZIP (offline)") {
            state.address?.let { a ->
                KV("Input", a.input)
                KV("Kind", a.kind)
                KV("ZIP", a.zip)
                KV("ZIP+4", a.zip4)
                KV("State", a.state)
                a.notes.forEach { Text("• " + it, style = MaterialTheme.typography.bodySmall, color = Soft) }
            }
        }
        LookupType.UNKNOWN -> RCard(title = "Not recognized") {
            Text("Could not tell what this is. Pick a type above to look it up anyway.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun OnlineResults(state: LookupState) {
    state.ipRdap?.let { r ->
        Spacer(Modifier.height(6.dp))
        KV("Network name", r.name)
        KV("Handle", r.handle, mono = true)
        KV("Range", r.range, mono = true)
        KV("CIDR", r.cidrs.joinToString(", ").ifBlank { null }, mono = true)
        KV("Type", r.type)
        KV("Country", r.country)
        KV("Status", r.status.joinToString(", ").ifBlank { null })
        KV("Registered", r.registered)
        KV("Last changed", r.lastChanged)
        r.entities.take(8).forEach { (role, name) -> KV(role, name) }
        KV("Abuse contact", r.abuseContacts.joinToString(", ").ifBlank { null })
        KV("Registry", r.registry)
    }
    if (state.ipReverseDns.isNotEmpty()) KV("Reverse DNS", state.ipReverseDns.joinToString(", "), mono = true)
    state.email?.takeIf { it.dnsChecked }?.let { e ->
        Spacer(Modifier.height(6.dp))
        KV("MX", e.mx.joinToString(", ").ifBlank { "None" }, mono = true)
        KV("Mail provider", e.mailProvider)
        KV("SPF", e.spf)
        KV("DMARC", e.dmarc)
        e.dnsError?.let { Text(it, color = StatusWarn, style = MaterialTheme.typography.bodySmall) }
    }
    state.domain?.takeIf { state.onlineDone && state.type == LookupType.DOMAIN }?.let { dm ->
        Spacer(Modifier.height(6.dp))
        KV("A", dm.a.joinToString(", ").ifBlank { null }, mono = true)
        KV("AAAA", dm.aaaa.joinToString(", ").ifBlank { null }, mono = true)
        KV("CNAME", dm.cname.joinToString(", ").ifBlank { null }, mono = true)
        KV("MX", dm.mx.joinToString(", ").ifBlank { null }, mono = true)
        KV("NS", (dm.ns.ifEmpty { dm.rdapNameservers }).joinToString(", ").ifBlank { null }, mono = true)
        dm.txt.take(6).forEach { KV("TXT", it, mono = true) }
        KV("Registrar", dm.registrar)
        KV("Registered", dm.registered)
        KV("Expires", dm.expires)
        KV("Updated", dm.updated)
        KV("Status", dm.status.joinToString(", ").ifBlank { null })
        dm.dnsError?.let { Text("DNS: " + it, color = StatusWarn, style = MaterialTheme.typography.bodySmall) }
        dm.rdapError?.let { Text("RDAP: " + it, color = StatusWarn, style = MaterialTheme.typography.bodySmall) }
    }
    state.places?.forEach { p ->
        Spacer(Modifier.height(6.dp))
        HorizontalDivider()
        Text(p.displayName, style = MaterialTheme.typography.bodyMedium)
        p.components.forEach { (k, v) -> KV(k, v) }
        KV("Coordinates", p.lat.toString() + ", " + p.lon.toString(), mono = true)
        Text(
            "Map: " + p.osmLink,
            color = NeonCyan,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ShortcutsCard(state: LookupState, onOpenPrivate: (String) -> Unit) {
    val context = LocalContext.current
    val shortcuts = LookupShortcuts.forTarget(state.type, state.value) +
        (state.places?.firstOrNull()?.let { listOf(LookupShortcuts.Shortcut("OpenStreetMap: this match", it.osmLink)) } ?: emptyList())
    RCard(title = "Reverse-lookup shortcuts (open in a private tab)", accent = NeonMagenta) {
        Text(
            "Public sites only. Some may ask you to sign in or show a captcha; the app never gets around that.",
            style = MaterialTheme.typography.labelSmall,
            color = Soft,
        )
        shortcuts.forEach { s ->
            val target = LookupShortcuts.privateTabTarget(s)
            Row(
                Modifier.fillMaxWidth().clickable(enabled = target != null) { target?.let { onOpenPrivate(it.url) } }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("↗ ", color = NeonMagenta)
                Column(Modifier.weight(1f)) {
                    Text(s.label, style = MaterialTheme.typography.bodyMedium)
                    Text(s.url, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Soft)
                    s.note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Soft) }
                }
                TextButton(onClick = { context.copyToClipboard(s.url) }) { Text("Copy", color = NeonCyan) }
            }
        }
    }
}

@Composable
private fun HistoryTab(onPick: (LookupHistoryEntry) -> Unit) {
    val context = LocalContext.current
    val store = remember { LookupHistoryStore.get(context) }
    val entries by store.entries.collectAsState()
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Saved on this phone only", color = Soft, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (entries.isNotEmpty()) TextButton(onClick = { store.clear() }) { Text("Clear all", color = NeonMagenta) }
            }
        }
        if (entries.isEmpty()) item { Text("No lookups yet.", color = Soft) }
        items(entries, key = { it.id }) { e ->
            Row(Modifier.fillMaxWidth().clickable { onPick(e) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(e.query, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace)
                    Text(
                        e.type.label + " · " + fmt.format(Date(e.timeMs)) + if (e.summary.isNotBlank()) " · " + e.summary else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = Soft,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { store.delete(e.id) }) { Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = NeonMagenta) }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun SettingsTab() {
    val context = LocalContext.current
    val settings = remember { LookupApiSettings.get(context) }
    val enabled by settings.enabled.collectAsState()
    val hasKey by settings.hasKey.collectAsState()
    var keyInput by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var masked by remember(hasKey) { mutableStateOf(settings.maskedKey()) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            RCard(title = "Your own API key (optional)") {
                Text(
                    "All free checks work without any key. You can save your own Melissa (or compatible) key here. " +
                        "It is encrypted on this phone, never shown in full, never logged, and never required.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Soft,
                )
                Spacer(Modifier.height(6.dp))
                KV("Saved key", if (hasKey) masked ?: "Saved" else "None")
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    label = { Text("Paste API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    TextButton(onClick = {
                        message = if (settings.saveKey(keyInput)) "Saved" else "That doesn't look like a valid key"
                        masked = settings.maskedKey()
                        keyInput = ""
                    }, enabled = keyInput.isNotBlank()) { Text("Save", color = NeonCyan) }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { settings.clearKey(); masked = null; message = "Key removed" }, enabled = hasKey) {
                        Text("Remove key", color = NeonMagenta)
                    }
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Soft) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = enabled, onCheckedChange = { settings.setEnabled(it) }, enabled = hasKey)
                    Spacer(Modifier.width(8.dp))
                    Text(if (enabled) "Use my key: on" else "Use my key: off", style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    "This version stores the key for later use; lookups use only the free sources listed below.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Soft,
                )
            }
        }
        item {
            RCard(title = "What goes online, and when") {
                Text("Offline checks (phone details, IP type, email syntax, address format) never leave the phone.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Text("Only when you tap Look up online:", style = MaterialTheme.typography.bodySmall)
                Text("• IP: rdap.org and Cloudflare DNS-over-HTTPS (the IP is sent)", style = MaterialTheme.typography.bodySmall)
                Text("• Domain: Cloudflare DNS-over-HTTPS and rdap.org (the domain is sent)", style = MaterialTheme.typography.bodySmall)
                Text("• Email: Cloudflare DNS-over-HTTPS, only the email's domain is sent, not the part before @", style = MaterialTheme.typography.bodySmall)
                Text("• Address / ZIP: OpenStreetMap Nominatim (the address is sent)", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Text("Shortcut buttons open a public site in a private tab; that site then sees your query.", style = MaterialTheme.typography.bodySmall)
                Text("History stays on this phone. Lookups started from a private tab are not saved.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
