package com.victorious.browser.browser

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import java.text.DateFormat
import java.util.Date

/** Reading list: unread/read filters, search, per-item menu, offline copies and storage used. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingListSheet(
    items: List<ReadingListItem>,
    saveOfflineToo: Boolean,
    storageBytes: Long,
    faviconPath: (ReadingListItem) -> String?,
    hasOfflineCopy: (ReadingListItem) -> Boolean,
    onToggleSaveOfflineToo: (Boolean) -> Unit,
    onOpenOnline: (ReadingListItem) -> Unit,
    onOpenOffline: (ReadingListItem) -> Unit,
    onSetRead: (ReadingListItem, Boolean) -> Unit,
    onShare: (ReadingListItem) -> Unit,
    onDelete: (ReadingListItem) -> Unit,
    onDeleteAllOffline: () -> Unit,
    onDeleteAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ReadingFilter.UNREAD) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var confirmDeleteAllEntries by remember { mutableStateOf(false) }
    val fmt = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val shown = ReadingListLogic.filter(items, filter, query)
    val unreadCount = items.count { !it.read }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Reading list", style = MaterialTheme.typography.titleLarge, color = NeonCyan)
                Spacer(Modifier.weight(1f))
                Text("$unreadCount unread", style = MaterialTheme.typography.labelMedium, color = NeonMagenta)
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                query,
                { query = it },
                label = { Text("Search reading list") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ReadingFilter.UNREAD to "Unread",
                    ReadingFilter.READ to "Read",
                    ReadingFilter.ALL to "All",
                ).forEach { (f, label) ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = NeonCyan.copy(alpha = 0.10f),
                            labelColor = NeonCyan,
                            selectedContainerColor = NeonMagenta.copy(alpha = 0.25f),
                            selectedLabelColor = NeonMagenta,
                        ),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Also save an offline copy when adding",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = saveOfflineToo, onCheckedChange = onToggleSaveOfflineToo)
            }
            if (shown.isEmpty()) {
                Text(
                    when {
                        items.isEmpty() -> "Nothing saved yet. Use ⋮ → Add to reading list, or long-press a link."
                        query.isNotBlank() -> "No matches."
                        filter == ReadingFilter.UNREAD -> "No unread pages."
                        filter == ReadingFilter.READ -> "No read pages."
                        else -> "No matches."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
            }
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(shown, key = { it.id }) { item ->
                    ReadingRow(
                        item = item,
                        date = fmt.format(Date(item.addedAt)),
                        faviconPath = faviconPath(item),
                        offline = hasOfflineCopy(item),
                        onOpen = { if (hasOfflineCopy(item)) onOpenOffline(item) else onOpenOnline(item) },
                        onOpenOnline = { onOpenOnline(item) },
                        onOpenOffline = { onOpenOffline(item) },
                        onSetRead = { onSetRead(item, it) },
                        onShare = { onShare(item) },
                        onDelete = { onDelete(item) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Offline copies use " + ReadingListLogic.formatBytes(storageBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { confirmDeleteAll = true }, enabled = storageBytes > 0L) {
                    Text("Delete all offline copies", color = NeonMagenta)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { confirmDeleteAllEntries = true }, enabled = items.isNotEmpty()) {
                    Text("Delete all", color = NeonMagenta)
                }
            }
        }
    }
    if (confirmDeleteAllEntries) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAllEntries = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete the whole reading list?") },
            text = { Text("Removes every page from the reading list and every saved offline copy from this phone.") },
            confirmButton = {
                TextButton(onClick = { confirmDeleteAllEntries = false; onDeleteAll() }) { Text("Delete all", color = NeonMagenta) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAllEntries = false }) { Text("Cancel", color = NeonCyan) } },
        )
    }
    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete all offline copies?") },
            text = { Text("Removes every saved offline page from this phone. The reading list entries stay, and you can still open them online.") },
            confirmButton = {
                TextButton(onClick = { confirmDeleteAll = false; onDeleteAllOffline() }) { Text("Delete", color = NeonMagenta) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancel", color = NeonCyan) } },
        )
    }
}

@Composable
private fun ReadingRow(
    item: ReadingListItem,
    date: String,
    faviconPath: String?,
    offline: Boolean,
    onOpen: () -> Unit,
    onOpenOnline: () -> Unit,
    onOpenOffline: () -> Unit,
    onSetRead: (Boolean) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val icon = remember(faviconPath) { faviconPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() } }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpen() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(NeonCyan.copy(alpha = if (item.read) 0.08f else 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(icon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(20.dp))
            } else {
                Text(
                    (item.title.ifBlank { item.url }).trim().take(1).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = NeonCyan,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title.ifBlank { item.url },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (item.read) FontWeight.Normal else FontWeight.Bold,
                color = if (item.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.url,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (offline) {
                    Text(
                        "Offline copy · " + ReadingListLogic.formatBytes(item.offlineBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonMagenta,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(NeonMagenta.copy(alpha = 0.12f))
                            .padding(horizontal = 4.dp),
                    )
                }
            }
        }
        Box {
            TextButton(onClick = { menu = true }) { Text("⋮", color = NeonCyan) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Open online") }, onClick = { menu = false; onOpenOnline() })
                if (offline) {
                    DropdownMenuItem(text = { Text("Open offline copy") }, onClick = { menu = false; onOpenOffline() })
                }
                DropdownMenuItem(
                    text = { Text(if (item.read) "Mark as unread" else "Mark as read") },
                    onClick = { menu = false; onSetRead(!item.read) },
                )
                DropdownMenuItem(text = { Text("Share") }, onClick = { menu = false; onShare() })
                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
            }
        }
    }
}
