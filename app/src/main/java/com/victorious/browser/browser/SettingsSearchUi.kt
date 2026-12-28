package com.victorious.browser.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import kotlinx.coroutines.delay

/** Dark charcoal used behind the settings search (never white). */
private val SearchBg = Color(0xFF0B0F1A)

/** The settings search text field, shared by the Fleet tools sheet and the search sheet. */
@Composable
fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(autoFocus) {
        if (autoFocus) runCatching { focus.requestFocus() }
    }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text("Search settings") },
        trailingIcon = {
            if (query.isNotEmpty()) {
                TextButton(onClick = { onQueryChange("") }) { Text("Clear", color = NeonMagenta) }
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = NeonCyan,
            unfocusedBorderColor = NeonCyan.copy(alpha = 0.5f),
            focusedContainerColor = SearchBg,
            unfocusedContainerColor = SearchBg,
            cursorColor = NeonCyan,
        ),
        modifier = modifier.fillMaxWidth().focusRequester(focus),
    )
}

/** Ranked results list, or the "No matching settings" empty state. */
@Composable
fun SettingsSearchResults(
    query: String,
    onPick: (SettingsSearchEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val results = remember(query) { SettingsSearchLogic.search(query) }
    if (results.isEmpty()) {
        Text(
            "No matching settings",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.padding(vertical = 16.dp),
        )
        return
    }
    LazyColumn(modifier.heightIn(max = 480.dp)) {
        items(results, key = { it.id }) { entry ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(entry) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(entry.title, style = MaterialTheme.typography.bodyLarge)
                    val sub = if (entry.where.isNotBlank()) "${entry.where} · ${entry.summary}" else entry.summary
                    if (sub.isNotBlank()) {
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text("›", color = NeonMagenta)
            }
        }
    }
}

/** ⋮ → Search settings: a sheet with the search field focused. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSearchSheet(
    onPick: (SettingsSearchEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SearchBg,
    ) {
        Column(Modifier.fillMaxWidth().background(SearchBg).padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text("Search settings", style = MaterialTheme.typography.titleLarge, color = NeonCyan)
            Spacer(Modifier.height(8.dp))
            SettingsSearchField(query, { query = it }, autoFocus = true)
            if (query.isBlank()) {
                Text(
                    "Type a setting, like ads, dns, backup, password, cookie or proxy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                SettingsSearchResults(query, onPick)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text("Close", color = NeonMagenta)
            }
        }
    }
}

/**
 * Scrolls to this row and pulses a neon cyan outline when [highlightId] names it.
 * Put it on a settings row with `Modifier.settingsHighlight("privacy.https", highlightId)`.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.settingsHighlight(anchor: String, highlightId: String?): Modifier {
    if (highlightId == null || highlightId != anchor) return this
    val requester = remember { BringIntoViewRequester() }
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(highlightId, anchor) {
        delay(350)
        runCatching { requester.bringIntoView() }
        repeat(2) {
            pulse.animateTo(1f, tween(350))
            pulse.animateTo(0.15f, tween(450))
        }
        pulse.animateTo(0f, tween(400))
    }
    val shape = RoundedCornerShape(8.dp)
    return this
        .bringIntoViewRequester(requester)
        .background(NeonCyan.copy(alpha = 0.16f * pulse.value), shape)
        .border(2.dp, NeonCyan.copy(alpha = pulse.value), shape)
        .padding(horizontal = 4.dp)
}

/** State of the display / page toggles shown in [QuickSettingsSheet]. */
data class QuickSettingsState(
    val desktopSite: Boolean,
    val readerMode: Boolean,
    val readerAvailable: Boolean,
    val nightMode: Boolean,
    val bottomAddressBar: Boolean,
    val textZoomLabel: String,
    val canZoomIn: Boolean,
    val canZoomOut: Boolean,
    val searchSuggestions: Boolean,
    val lockPrivateTabs: Boolean,
)

/** Settings that otherwise live only in the ⋮ menu, gathered so search can open them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickSettingsSheet(
    state: QuickSettingsState,
    highlightId: String?,
    onDesktopSite: (Boolean) -> Unit,
    onReaderMode: () -> Unit,
    onNightMode: (Boolean) -> Unit,
    onBottomAddressBar: (Boolean) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetZoom: () -> Unit,
    onSearchSuggestions: (Boolean) -> Unit,
    onLockPrivateTabs: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SearchBg,
    ) {
        Column(Modifier.fillMaxWidth().background(SearchBg).padding(16.dp)) {
            Text("Display & page settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonCyan)
            Spacer(Modifier.height(8.dp))
            QuickToggle("Desktop site", "Ask sites for their desktop version", state.desktopSite, onDesktopSite,
                Modifier.settingsHighlight(SettingsHighlight.QUICK_DESKTOP, highlightId))
            QuickToggle("Reader mode", if (state.readerAvailable) "Clean reading view of an article" else "Open a web page to use reader mode",
                state.readerMode, { onReaderMode() },
                Modifier.settingsHighlight(SettingsHighlight.QUICK_READER, highlightId), enabled = state.readerAvailable)
            QuickToggle("Night mode", "Darken web pages", state.nightMode, onNightMode,
                Modifier.settingsHighlight(SettingsHighlight.QUICK_NIGHT, highlightId))
            QuickToggle("Address bar at the bottom", "Off keeps the address bar at the top", state.bottomAddressBar, onBottomAddressBar,
                Modifier.settingsHighlight(SettingsHighlight.QUICK_ADDRESS_BAR, highlightId))
            Row(
                Modifier.fillMaxWidth().settingsHighlight(SettingsHighlight.QUICK_ZOOM, highlightId).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Text size", style = MaterialTheme.typography.bodyMedium)
                    Text(state.textZoomLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onZoomOut, enabled = state.canZoomOut) { Text("A−", color = NeonCyan) }
                TextButton(onClick = onZoomIn, enabled = state.canZoomIn) { Text("A+", color = NeonCyan) }
                TextButton(onClick = onResetZoom) { Text("Reset", color = NeonMagenta) }
            }
            QuickToggle("Search suggestions", "Show live suggestions while typing", state.searchSuggestions, onSearchSuggestions,
                Modifier.settingsHighlight(SettingsHighlight.QUICK_SUGGESTIONS, highlightId))
            QuickToggle("Lock private tabs", "Require fingerprint or screen lock for private tabs", state.lockPrivateTabs, onLockPrivateTabs,
                Modifier.settingsHighlight(SettingsHighlight.QUICK_LOCK_PRIVATE, highlightId))
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Close", color = NeonMagenta) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun QuickToggle(
    label: String,
    sub: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = NeonCyan, checkedTrackColor = NeonMagenta.copy(alpha = 0.5f)),
        )
    }
}
