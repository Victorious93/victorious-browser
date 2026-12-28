package com.victorious.browser.browser.privacy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.victorious.browser.browser.BrowserPrefs
import com.victorious.browser.ui.components.NeonButton
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import kotlinx.coroutines.launch

private val AdblockBg = Color(0xFF0B0F1A)
private val AdblockCard = Color(0xFF121829)

/**
 * Dark-neon Ad & Tracker Blocking sheet (EasyList, EasyPrivacy, custom https:// filter lists,
 * live stats, and per-site allowlist).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdblockSheet(
    host: String?,
    pageAdBlocked: Int,
    sessionAdBlocked: Int,
    browserPrefs: BrowserPrefs,
    onDismiss: () -> Unit,
    onHideElement: (() -> Unit)? = null,
    canHideElement: Boolean = false,
) {
    val ctx = LocalContext.current
    val manager = remember { AdblockListManager.get(ctx) }
    val scope = rememberCoroutineScope()

    val enabled by browserPrefs.adBlocking.collectAsState()
    val allowlist by browserPrefs.adblockAllowlist.collectAsState()
    val lists by manager.lists.collectAsState()
    val updating by manager.updating.collectAsState()
    val loadedNet by AdblockEngine.loadedRuleCount.collectAsState()
    val loadedCosmetic by AdblockEngine.loadedCosmeticCount.collectAsState()

    var customUrl by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val hasAnyDownloaded = lists.any { it.isDownloaded }
    val isBypassedHost = host != null && AdblockSafety.isBypassedHost(host)
    val siteAllowlisted = host != null && !isBypassedHost && allowlist.any { HostUtil.matchesSuffix(host.lowercase(), it) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AdblockBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrivacyShieldIcon(active = enabled && !siteAllowlisted, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Ad & tracker blocking",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = NeonCyan,
                    )
                    Text(
                        if (enabled) "Blocking ads & trackers with filter lists" else "Off — no filter lists downloaded until enabled",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { on -> browserPrefs.setAdBlocking(on) },
                    colors = SwitchDefaults.colors(checkedThumbColor = NeonCyan, checkedTrackColor = NeonCyan.copy(alpha = 0.35f)),
                )
            }

            // First-time opt-in download prompt.
            if (enabled && !hasAnyDownloaded) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = AdblockCard,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "Download filter lists (~4–5 MB from easylist.to) to start blocking ads and trackers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        NeonButton(
                            text = if (updating) "Downloading lists…" else "Download EasyList & EasyPrivacy",
                            enabled = !updating,
                            onClick = {
                                statusMsg = null
                                scope.launch {
                                    val ok = manager.updateAllEnabled()
                                    statusMsg = if (ok > 0) "Downloaded $ok filter list(s)." else "Download failed — check connection and try again."
                                }
                            },
                        )
                    }
                }
            }

            // Stats summary card.
            Spacer(Modifier.height(12.dp))
            Surface(
                color = AdblockCard,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, NeonMagenta.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    StatCol("Rules loaded", "${loadedNet + loadedCosmetic}", NeonCyan)
                    StatCol("This page", "$pageAdBlocked", NeonMagenta)
                    StatCol("This session", "$sessionAdBlocked", NeonCyan)
                }
            }

            // Current site allowlist control.
            if (host != null) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                if (isBypassedHost) {
                    Text(
                        "Local / mesh host ($host): ad blocking is automatically paused so fleet panels keep working.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NeonCyan,
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Turn off ad blocking for this site", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                host,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = siteAllowlisted,
                            onCheckedChange = { off -> browserPrefs.setAdblockAllowed(host, off) },
                            colors = SwitchDefaults.colors(checkedThumbColor = NeonMagenta, checkedTrackColor = NeonMagenta.copy(alpha = 0.35f)),
                        )
                    }
                }
            }

            // Filter lists section.
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Filter lists",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = NeonCyan,
                    modifier = Modifier.weight(1f),
                )
                if (updating) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = NeonCyan)
                    Spacer(Modifier.width(8.dp))
                }
                TextButton(
                    enabled = !updating,
                    onClick = {
                        statusMsg = null
                        scope.launch {
                            val ok = manager.updateAllEnabled()
                            statusMsg = if (ok > 0) "Updated $ok filter list(s)." else "Update failed — previous lists kept."
                        }
                    },
                ) { Text("Update now", color = NeonCyan) }
            }
            statusMsg?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = NeonCyan)
                Spacer(Modifier.height(4.dp))
            }

            lists.forEach { info ->
                FilterListRow(
                    info = info,
                    onToggle = { on -> manager.setListEnabled(info.id, on) },
                    onRemove = if (info.isPreset) null else ({ manager.removeCustomList(info.id) }),
                )
            }

            // Add custom https:// list URL.
            Spacer(Modifier.height(10.dp))
            Text("Add custom list (https://)", style = MaterialTheme.typography.labelLarge, color = NeonCyan)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it; customError = null },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    label = { Text("https://example.com/filters.txt") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        val err = manager.addCustomList(customUrl)
                        if (err == null) { customUrl = ""; customError = null } else customError = err
                    }),
                )
                TextButton(onClick = {
                    val err = manager.addCustomList(customUrl)
                    if (err == null) { customUrl = ""; customError = null } else customError = err
                }) { Text("Add", color = NeonCyan) }
            }
            customError?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = NeonMagenta)
            }

            // Saved per-site allowlist.
            if (allowlist.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Sites with ad blocking off", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = NeonCyan)
                Spacer(Modifier.height(4.dp))
                allowlist.sorted().forEach { h ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(h, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { browserPrefs.setAdblockAllowed(h, false) }) {
                            Text("Remove", color = NeonMagenta)
                        }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            MyRulesEditor(onHideElement = onHideElement, canHideElement = canHideElement)

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(
                "Filter lists are downloaded on your device from their publishers under their own licenses and are not bundled with the app. Auto-refreshes every 4–7 days when enabled.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StatCol(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FilterListRow(
    info: AdblockListInfo,
    onToggle: (Boolean) -> Unit,
    onRemove: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(info.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${info.totalRules} rules · ${AdblockListPolicy.formatUpdated(info.lastUpdatedMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            info.lastError?.let { err ->
                Text("Last update failed: $err", style = MaterialTheme.typography.bodySmall, color = NeonMagenta)
            }
        }
        if (onRemove != null) {
            TextButton(onClick = onRemove) { Text("Remove", color = NeonMagenta) }
        }
        Switch(
            checked = info.enabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(checkedThumbColor = NeonCyan, checkedTrackColor = NeonCyan.copy(alpha = 0.35f)),
        )
    }
}
