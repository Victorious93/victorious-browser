package com.victorious.browser.browser

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

@Composable
private fun SheetTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = NeonMagenta)
}

@Composable
internal fun FaviconOrLetter(favicon: Bitmap?, label: String, size: Int = 16) {
    if (favicon != null) {
        Image(favicon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size.dp))
    } else {
        Box(
            Modifier.size(size.dp).border(1.dp, NeonCyan.copy(alpha = 0.6f), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•",
                style = MaterialTheme.typography.labelSmall,
                color = NeonCyan,
            )
        }
    }
}

/** Full tab switcher: grouped normal tabs, ungrouped normal tabs, and separate private tabs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabSwitcherSheet(
    tabs: List<BrowserTab>,
    activeId: String?,
    favicons: SnapshotStateMap<String, Bitmap?>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    onNewTab: () -> Unit,
    onNewPrivate: () -> Unit = {},
    onCloseOthers: () -> Unit,
    onCloseAll: () -> Unit,
    groups: List<TabGroup> = emptyList(),
    privateTabsLocked: Boolean = false,
    onUnlockPrivate: () -> Unit = {},
    onCreateGroup: (String, TabGroupColor, List<String>) -> Unit = { _, _, _ -> },
    onRenameGroup: (String, String) -> Unit = { _, _ -> },
    onRecolorGroup: (String, TabGroupColor) -> Unit = { _, _ -> },
    onToggleGroupCollapsed: (String) -> Unit = {},
    onDeleteGroup: (String) -> Unit = {},
    onAssignTabToGroup: (String, String?) -> Unit = { _, _ -> },
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreateGroupForTab by remember { mutableStateOf<String?>(null) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<TabGroup?>(null) }
    var assignGroupTab by remember { mutableStateOf<BrowserTab?>(null) }

    val normalTabs = remember(tabs) { tabs.filterNot { it.incognito } }
    val privateTabs = remember(tabs) { tabs.filter { it.incognito } }
    val validGroupIds = remember(groups) { groups.map { it.id }.toSet() }
    val ungroupedTabs = remember(normalTabs, validGroupIds) {
        normalTabs.filter { it.groupId == null || it.groupId !in validGroupIds }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = Color(0xFF0B0F1A),
    ) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SheetTitle("Tabs (${tabs.size})")
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showCreateGroupForTab = null; showCreateGroupDialog = true }) {
                    Text("＋ Group", color = NeonCyan)
                }
                TextButton(onClick = onNewTab) { Text("＋ Tab", color = NeonCyan) }
                TextButton(onClick = onNewPrivate) { Text("Private", color = NeonMagenta) }
            }
            Row {
                TextButton(onClick = onCloseOthers, enabled = tabs.size > 1) { Text("Close others", color = NeonMagenta) }
                TextButton(onClick = onCloseAll, enabled = tabs.isNotEmpty()) { Text("Close all", color = NeonMagenta) }
            }

            LazyColumn(
                modifier = Modifier.heightIn(max = 540.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 1. Named tab groups (normal tabs only)
                items(groups, key = { "group-${it.id}" }) { group ->
                    val accent = Color(group.color.argb)
                    val groupTabs = normalTabs.filter { it.groupId == group.id }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                            .padding(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleGroupCollapsed(group.id) }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(accent),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${group.name} (${groupTabs.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (group.collapsed) "▸" else "▾",
                                color = accent,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                            Text(
                                text = "Edit",
                                style = MaterialTheme.typography.labelMedium,
                                color = NeonCyan,
                                modifier = Modifier
                                    .clickable { editingGroup = group }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                            Text(
                                text = "✕",
                                color = NeonMagenta,
                                modifier = Modifier
                                    .clickable { onDeleteGroup(group.id) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                        if (!group.collapsed) {
                            Spacer(Modifier.height(6.dp))
                            if (groupTabs.isEmpty()) {
                                Text(
                                    "No tabs in this group yet. Tap “+ Group” on any normal tab to add it.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            } else {
                                TabCardGrid(
                                    tabs = groupTabs,
                                    activeId = activeId,
                                    favicons = favicons,
                                    accentOverride = accent,
                                    onSelect = onSelect,
                                    onClose = onClose,
                                    groupActionLabel = "Ungroup",
                                    onGroupAction = { tab -> onAssignTabToGroup(tab.id, null) },
                                )
                            }
                        }
                    }
                }

                // 2. Ungrouped normal tabs
                if (ungroupedTabs.isNotEmpty()) {
                    if (groups.isNotEmpty() || privateTabs.isNotEmpty()) {
                        item(key = "header-ungrouped") {
                            Text(
                                "Ungrouped tabs (${ungroupedTabs.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp, start = 4.dp),
                            )
                        }
                    }
                    item(key = "grid-ungrouped") {
                        TabCardGrid(
                            tabs = ungroupedTabs,
                            activeId = activeId,
                            favicons = favicons,
                            accentOverride = null,
                            onSelect = onSelect,
                            onClose = onClose,
                            groupActionLabel = "+ Group",
                            onGroupAction = { tab -> assignGroupTab = tab },
                        )
                    }
                }

                // 3. Private tabs (always separate from normal tab groups)
                if (privateTabs.isNotEmpty()) {
                    item(key = "header-private") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        ) {
                            Text(
                                "Private tabs (${privateTabs.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = NeonMagenta,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Not grouped",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (privateTabsLocked) {
                        item(key = "private-locked-banner") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, NeonMagenta.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                    .background(NeonMagenta.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                    .clickable { onUnlockPrivate() }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Private tabs are locked",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = NeonMagenta,
                                    )
                                    Text(
                                        "Tap to unlock ${privateTabs.size} private tab(s) with fingerprint or screen lock.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text("Unlock", color = NeonCyan, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else {
                        item(key = "grid-private") {
                            TabCardGrid(
                                tabs = privateTabs,
                                activeId = activeId,
                                favicons = favicons,
                                accentOverride = NeonMagenta,
                                onSelect = onSelect,
                                onClose = onClose,
                                groupActionLabel = null,
                                onGroupAction = null,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        TabGroupEditorDialog(
            title = "New tab group",
            initialName = "",
            initialColor = TabGroupColor.CYAN,
            confirmLabel = "Create",
            onDismiss = { showCreateGroupDialog = false; showCreateGroupForTab = null },
            onConfirm = { name, color ->
                val tabIds = listOfNotNull(showCreateGroupForTab)
                onCreateGroup(name, color, tabIds)
                showCreateGroupDialog = false
                showCreateGroupForTab = null
            },
        )
    }

    editingGroup?.let { group ->
        TabGroupEditorDialog(
            title = "Edit tab group",
            initialName = group.name,
            initialColor = group.color,
            confirmLabel = "Save",
            onDismiss = { editingGroup = null },
            onConfirm = { name, color ->
                if (name.isNotBlank()) onRenameGroup(group.id, name)
                onRecolorGroup(group.id, color)
                editingGroup = null
            },
        )
    }

    assignGroupTab?.let { tab ->
        AlertDialog(
            onDismissRequest = { assignGroupTab = null },
            containerColor = Color(0xFF0B0F1A),
            title = { Text("Add to tab group", color = NeonCyan) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (groups.isEmpty()) {
                        Text(
                            "No groups yet. Create one for “${tabLabel(tab)}”.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        groups.forEach { g ->
                            val c = Color(g.color.argb)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, c.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .clickable {
                                        onAssignTabToGroup(tab.id, g.id)
                                        assignGroupTab = null
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                                Spacer(Modifier.width(8.dp))
                                Text(g.name, color = c, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showCreateGroupForTab = tab.id
                    assignGroupTab = null
                    showCreateGroupDialog = true
                }) { Text("＋ New group", color = NeonCyan) }
            },
            dismissButton = {
                TextButton(onClick = { assignGroupTab = null }) { Text("Cancel", color = NeonMagenta) }
            },
        )
    }
}

@Composable
private fun TabCardGrid(
    tabs: List<BrowserTab>,
    activeId: String?,
    favicons: SnapshotStateMap<String, Bitmap?>,
    accentOverride: Color?,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    groupActionLabel: String?,
    onGroupAction: ((BrowserTab) -> Unit)?,
) {
    val rows = remember(tabs) { tabs.chunked(2) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { tab ->
                    val active = tab.id == activeId
                    val borderColor = when {
                        active -> NeonCyan
                        accentOverride != null -> accentOverride.copy(alpha = 0.55f)
                        else -> MaterialTheme.colorScheme.outline
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .border(
                                if (active) 2.dp else 1.dp,
                                borderColor,
                                RoundedCornerShape(10.dp),
                            )
                            .background(
                                if (active) NeonCyan.copy(alpha = 0.12f) else Color(0xFF121626),
                                RoundedCornerShape(10.dp),
                            )
                            .clickable { onSelect(tab.id) }
                            .padding(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FaviconOrLetter(favicons[tab.id], tabLabel(tab))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                tabLabel(tab),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (tab.incognito) {
                                Text("P", color = NeonMagenta, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                "✕",
                                color = NeonMagenta,
                                modifier = Modifier.clickable { onClose(tab.id) }.padding(4.dp),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            tab.url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (groupActionLabel != null && onGroupAction != null && !tab.incognito) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = groupActionLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonCyan,
                                modifier = Modifier
                                    .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                    .clickable { onGroupAction(tab) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TabGroupEditorDialog(
    title: String,
    initialName: String,
    initialColor: TabGroupColor,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String, TabGroupColor) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableStateOf(initialColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0B0F1A),
        title = { Text(title, color = NeonCyan) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Group name") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TabGroupColor.entries.forEach { preset ->
                        val c = Color(preset.argb)
                        val selected = preset == color
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) Color.White else c.copy(alpha = 0.5f),
                                    shape = CircleShape,
                                )
                                .clickable { color = preset },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name, color) }) { Text(confirmLabel, color = NeonCyan) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = NeonMagenta) }
        },
    )
}

/** Bookmarks with search, open / new tab / remove, and Netscape HTML import/export. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookmarksSheet(
    bookmarks: List<Bookmark>,
    onDismiss: () -> Unit,
    onOpen: (Bookmark) -> Unit,
    onOpenNewTab: (Bookmark) -> Unit,
    onRemove: (Bookmark) -> Unit,
    onImportBookmarks: (List<Bookmark>) -> BookmarkImportResult = { BookmarkImportResult(0, 0) },
    favoritesOnly: Boolean = false,
    onToggleFavorite: (Bookmark) -> Unit = {},
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var ioStatus by remember { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ioStatus = runCatching {
            val html = context.contentResolver.openInputStream(uri)?.use {
                BookmarkHtmlCodec.readBoundedUtf8(it)
            } ?: return@runCatching "Could not read selected file."
            val parsed = BookmarkHtmlCodec.parse(html)
            if (parsed.tooLarge) {
                "File is larger than 5 MB and was not imported."
            } else {
                val merged = onImportBookmarks(parsed.bookmarks)
                val totalDupes = merged.duplicateCount + parsed.skippedInFileDuplicates
                when {
                    merged.importedCount == 0 && totalDupes > 0 ->
                        "No new bookmarks imported ($totalDupes duplicates skipped)."
                    merged.importedCount == 0 ->
                        "No valid http(s) bookmarks found in that file."
                    totalDupes > 0 ->
                        "Imported ${merged.importedCount} bookmarks ($totalDupes duplicates skipped)."
                    else ->
                        "Imported ${merged.importedCount} bookmarks."
                }
            }
        }.getOrElse { "Import failed: file could not be read." }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ioStatus = runCatching {
            val html = BookmarkHtmlCodec.export(bookmarks)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(html.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@runCatching "Could not write to selected file."
            "Exported ${bookmarks.size} bookmarks."
        }.getOrElse { "Export failed: could not save file." }
    }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(
                if (favoritesOnly) "Favorites" else "Bookmarks",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!favoritesOnly) Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { importLauncher.launch(arrayOf("text/html", "application/xhtml+xml", "text/plain", "*/*")) }) {
                    Text("Import HTML", color = NeonCyan)
                }
                TextButton(
                    onClick = { exportLauncher.launch("victorious-bookmarks.html") },
                    enabled = bookmarks.isNotEmpty(),
                ) {
                    Text("Export HTML", color = NeonCyan)
                }
            }
            if (!ioStatus.isNullOrBlank()) {
                Text(
                    ioStatus!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(query, { query = it }, label = { Text(if (favoritesOnly) "Search favorites" else "Search bookmarks") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            val visible = if (favoritesOnly) bookmarks.filter { it.favorite } else bookmarks
            val filtered = visible.filter {
                query.isBlank() || it.url.contains(query, true) || it.title.contains(query, true)
            }
            if (filtered.isEmpty()) {
                Text(
                    when {
                        favoritesOnly && visible.isEmpty() -> "No favorites yet. Open Bookmarks and tap Favorite on a saved page."
                        visible.isEmpty() -> "No bookmarks yet. Tap the ★ in the toolbar to save the current page."
                        else -> "No matches."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(filtered, key = { it.url }) { bm ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Column(Modifier.fillMaxWidth().clickable { onOpen(bm) }.padding(vertical = 6.dp)) {
                            Text(bm.title.ifBlank { bm.url }, style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(bm.url, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { onToggleFavorite(bm) }) {
                                Text(if (bm.favorite) "Unfavorite" else "Favorite")
                            }
                            TextButton(onClick = { onOpenNewTab(bm) }) { Text("New tab") }
                            if (!favoritesOnly) TextButton(onClick = { onRemove(bm) }) {
                                Text("Remove", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** Only a deliberately selected web bookmark is handed to Android's share chooser. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SavedLinkShareSheet(
    bookmarks: List<Bookmark>,
    onDismiss: () -> Unit,
    onShare: (Bookmark) -> Unit,
) {
    val links = bookmarks.filter { isShareableBookmarkUrl(it.url) }
    var query by remember { mutableStateOf("") }
    val filtered = links.filter { it.title.contains(query, true) || it.url.contains(query, true) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Share a saved link", style = MaterialTheme.typography.titleLarge)
            Text("Choose one bookmark. Android will ask where to share it.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(query, { query = it }, label = { Text("Search saved links") },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            if (filtered.isEmpty()) Text(if (links.isEmpty()) "Save a page as a bookmark first." else "No matches.")
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(filtered, key = { it.url }) { bm ->
                    Column(Modifier.fillMaxWidth().clickable { onShare(bm) }.padding(vertical = 12.dp)) {
                        Text(bm.title.ifBlank { bm.url }, style = MaterialTheme.typography.titleMedium)
                        Text(bm.url, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun UrlRow(
    title: String,
    url: String,
    meta: String?,
    onClick: () -> Unit,
    actions: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onClick)) {
            Text(title.ifBlank { url }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta != null) {
                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        actions()
    }
}

/** Persisted history: search, open, open in new tab, delete one, clear all. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistorySheet(
    history: List<HistoryEntry>,
    onDismiss: () -> Unit,
    onOpen: (HistoryEntry) -> Unit,
    onOpenNewTab: (HistoryEntry) -> Unit,
    onRemove: (HistoryEntry) -> Unit,
    onClearAll: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SheetTitle("History")
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { confirmClear = true }, enabled = history.isNotEmpty()) { Text("Clear all", color = NeonMagenta) }
            }
            OutlinedTextField(query, { query = it }, label = { Text("Search history") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val filtered = HistoryLogic.search(history, query)
            if (filtered.isEmpty()) {
                Text(
                    if (history.isEmpty()) "No history yet." else "No matches.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(filtered, key = { it.url }) { h ->
                    val meta = fmt.format(Date(h.lastVisited)) + if (h.visits > 1) " · ${h.visits} visits" else ""
                    UrlRow(h.title, h.url, meta, onClick = { onOpen(h) }) {
                        TextButton(onClick = { onOpenNewTab(h) }) { Text("New tab", color = NeonCyan) }
                        TextButton(onClick = { onRemove(h) }) { Text("✕", color = NeonMagenta) }
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear browsing history?") },
            text = { Text("Removes the in-app history list. Proxy capture history and cookies are not affected.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; onClearAll() }) { Text("Clear", color = NeonMagenta) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

/** Downloads started from the browser, with live DownloadManager status (polled while open). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadsSheet(
    records: List<DownloadRecord>,
    statusOf: (Long) -> DownloadStatus,
    onDismiss: () -> Unit,
    onOpenFile: (DownloadRecord) -> Unit,
    onRemove: (DownloadRecord, Boolean) -> Unit,
    scanLabel: (Long) -> Pair<String, androidx.compose.ui.graphics.Color>? = { null },
    onScan: ((DownloadRecord) -> Unit)? = null,
    scanHeader: (@androidx.compose.runtime.Composable () -> Unit)? = null,
) {
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { delay(1000); tick++ }
    }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Color(0xFF0B0F1A)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            SheetTitle("Downloads")
            Text(
                "Saved via the system Download Manager to Downloads/. Not routed through the inspection proxy.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            scanHeader?.invoke()
            if (records.isEmpty()) {
                Text("No downloads yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(records, key = { it.downloadId }) { r ->
                    @Suppress("UNUSED_EXPRESSION") tick
                    val st = statusOf(r.downloadId)
                    val label = when (st.state) {
                        DownloadState.DONE -> "Done · " + DownloadLogic.formatBytes(st.totalBytes)
                        DownloadState.RUNNING -> "Downloading " + DownloadLogic.formatBytes(st.bytesSoFar) +
                            (if (st.totalBytes > 0) " / " + DownloadLogic.formatBytes(st.totalBytes) else "")
                        DownloadState.PENDING -> "Pending"
                        DownloadState.PAUSED -> "Paused (waiting for network?)"
                        DownloadState.FAILED -> "Failed"
                        DownloadState.MISSING -> "Removed from system list"
                    }
                    UrlRow(r.fileName, r.url, label, onClick = { if (st.state == DownloadState.DONE) onOpenFile(r) }) {
                        if (st.state == DownloadState.DONE) {
                            TextButton(onClick = { onOpenFile(r) }) { Text("Open", color = NeonCyan) }
                        }
                        TextButton(onClick = { onRemove(r, st.state != DownloadState.DONE) }) {
                            Text(if (st.state == DownloadState.DONE) "✕" else "Cancel", color = NeonMagenta)
                        }
                    }
                    if (st.state == DownloadState.DONE && onScan != null) {
                        val sl = scanLabel(r.downloadId)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (sl != null) {
                                Text(
                                    sl.first,
                                    color = sl.second,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.clickable { onScan(r) }.padding(end = 4.dp),
                                )
                            }
                            TextButton(onClick = { onScan(r) }) { Text(if (sl != null) "Details" else "Scan", color = NeonCyan) }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

/** Long-press menu for a link (or linked image). */
@Composable
internal fun LinkMenuDialog(
    url: String,
    isImage: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onOpenNewTab: () -> Unit,
    onOpenBackground: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onBookmark: () -> Unit,
    onDownload: () -> Unit,
    onPreview: (() -> Unit)? = null,
    onReverseImage: (() -> Unit)? = null,
    onCheckLink: (() -> Unit)? = null,
    onAddToReadingList: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(url, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column {
                @Composable
                fun item(label: String, action: () -> Unit) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onDismiss(); action() }.padding(vertical = 10.dp),
                    )
                }
                item("Open", onOpen)
                item("Open in new tab", onOpenNewTab)
                item("Open in background tab", onOpenBackground)
                if (onPreview != null) item("Preview link · embed · recon", onPreview)
                if (onCheckLink != null) item("Check link", onCheckLink)
                item("Copy link", onCopy)
                item("Share link", onShare)
                item("Bookmark link", onBookmark)
                if (onAddToReadingList != null && !isImage) item("Add to reading list", onAddToReadingList)
                item(if (isImage) "Download image" else "Download link", onDownload)
                if (onReverseImage != null) item("Reverse image search", onReverseImage)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun SearchEngineDialog(
    current: SearchEngine,
    customTemplate: String,
    onPick: (SearchEngine) -> Unit,
    onSetCustom: (String) -> Unit,
    onDismiss: () -> Unit,
    searchSuggestionsEnabled: Boolean = false,
    onToggleSearchSuggestions: (Boolean) -> Unit = {},
) {
    var picked by remember { mutableStateOf(current) }
    var customInput by remember { mutableStateOf(customTemplate) }
    val customValid = CustomSearchEngine.isValid(customInput)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search engine") },
        text = {
            Column {
                SearchEngine.entries.forEach { e ->
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = e }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = e == picked, onClick = { picked = e })
                        Text(e.label)
                    }
                }
                if (picked == SearchEngine.CUSTOM) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customInput,
                        onValueChange = { customInput = it },
                        singleLine = true,
                        isError = customInput.isNotBlank() && !customValid,
                        label = { Text("Search URL template") },
                        placeholder = { Text("https://searx.be/search?q=%s") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Use %s where the query goes, or end with q= to append it. http(s) only.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                var suggestOn by remember(searchSuggestionsEnabled) { mutableStateOf(searchSuggestionsEnabled) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val next = !suggestOn
                            suggestOn = next
                            onToggleSearchSuggestions(next)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Live search suggestions", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Opt-in. Never sent in private tabs or for URLs, IPs, emails, or local/mesh hosts.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = suggestOn,
                        onCheckedChange = {
                            suggestOn = it
                            onToggleSearchSuggestions(it)
                        },
                    )
                }
            }
        },
        confirmButton = {
            val enabled = picked != SearchEngine.CUSTOM || customValid
            TextButton(
                enabled = enabled,
                onClick = {
                    if (picked == SearchEngine.CUSTOM) onSetCustom(customInput.trim()) else onPick(picked)
                },
            ) { Text("Done", color = if (enabled) NeonCyan else MaterialTheme.colorScheme.onSurfaceVariant) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Address-bar suggestion list (shown under the field while editing). */
@Composable
internal fun SuggestionList(
    suggestions: List<Suggestion>,
    typed: String,
    searchLabel: String,
    onPick: (Suggestion) -> Unit,
    onSearch: () -> Unit,
    remoteSuggestions: List<String> = emptyList(),
    onPickRemote: (String) -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp)),
    ) {
        val looksUrl = looksLikeUrl(typed.trim()) || typed.contains("://")
        Text(
            if (looksUrl) "Go to  ${typed.trim()}" else "Search $searchLabel for “${typed.trim()}”",
            style = MaterialTheme.typography.bodyMedium,
            color = NeonCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onSearch).padding(horizontal = 12.dp, vertical = 10.dp),
        )
        suggestions.forEach { s ->
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().clickable { onPick(s) }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when (s.source) {
                        SuggestionSource.OPEN_TAB -> "⧉"
                        SuggestionSource.BOOKMARK -> "★"
                        SuggestionSource.HISTORY -> "⟲"
                    },
                    color = if (s.source == SuggestionSource.BOOKMARK) NeonMagenta else NeonCyan,
                    modifier = Modifier.width(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(s.title.ifBlank { s.url }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        (if (s.source == SuggestionSource.OPEN_TAB) "Switch to tab · " else "") + s.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (remoteSuggestions.isNotEmpty()) {
            HorizontalDivider()
            Text(
                "Search suggestions · $searchLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            remoteSuggestions.forEach { phrase ->
                HorizontalDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPickRemote(phrase) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("⌕", color = NeonCyan, modifier = Modifier.width(22.dp))
                    Text(
                        phrase,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
