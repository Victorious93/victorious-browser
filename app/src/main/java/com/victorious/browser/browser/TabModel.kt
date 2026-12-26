package com.victorious.browser.browser

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** WebView Profile name for private tabs (valid [com.victorious.browser.sandbox.SandboxName]). */
const val INCOGNITO_PROFILE = "incognito"

/** Preset neon accent colors for tab groups (dark-neon fleet palette). */
enum class TabGroupColor(val label: String, val argb: Long) {
    CYAN("Cyan", 0xFF00E5FF),
    MAGENTA("Magenta", 0xFFFF2BD6),
    VIOLET("Violet", 0xFF8A5BFF),
    EMERALD("Emerald", 0xFF28E07B),
    AMBER("Amber", 0xFFFFB020),
    CORAL("Coral", 0xFFFF4D6A),
    ;

    companion object {
        val DEFAULT = CYAN
        fun fromName(name: String?): TabGroupColor =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: DEFAULT
    }
}

/** A named, color-coded group of normal (non-private) tabs. */
data class TabGroup(
    val id: String,
    val name: String,
    val color: TabGroupColor = TabGroupColor.DEFAULT,
    val collapsed: Boolean = false,
)

/**
 * One browser tab's metadata.
 *
 * The live [android.webkit.WebView] instance is NOT held here — it lives in the
 * Compose layer (see TabbedBrowserScreen), keyed by [id]. This keeps [TabStore]
 * a pure, Android-free, unit-testable state container while the WebView (and its
 * full live DOM / back-forward history) is preserved by keeping the instance
 * alive across tab switches.
 */
data class BrowserTab(
    val id: String,
    val title: String,
    val url: String,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    /** Private tab: skipped by history + session restore. Shares an isolated WebView profile when available. */
    val incognito: Boolean = false,
    /** Optional [TabGroup.id] for normal tabs. Always null for private (incognito) tabs. */
    val groupId: String? = null,
)

/** A recently-closed (non-private) tab that can be reopened. */
data class ClosedTab(val url: String, val title: String)

/**
 * StateFlow-based store for the open browser tabs, tab groups, and active tab.
 *
 * Pure Kotlin (no Android types) so the open/close/activate/ordering, tab-group,
 * and active-tab-invariant logic is covered by JVM unit tests (TabStoreTest).
 *
 * Invariants it maintains:
 *  - [activeTabId] is null iff [tabs] is empty.
 *  - Whenever [tabs] is non-empty, [activeTabId] references an existing tab.
 *  - Closing the active tab selects a sensible neighbour (the next tab, or the
 *    previous one if the closed tab was last).
 *  - Insertion order is preserved; new tabs append to the end.
 *  - Private (incognito) tabs can never belong to a [TabGroup].
 */
class TabStore(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private val _tabs = MutableStateFlow<List<BrowserTab>>(emptyList())
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _groups = MutableStateFlow<List<TabGroup>>(emptyList())
    val groups: StateFlow<List<TabGroup>> = _groups.asStateFlow()

    private val _activeTabId = MutableStateFlow<String?>(null)
    val activeTabId: StateFlow<String?> = _activeTabId.asStateFlow()

    private val _recentlyClosed = MutableStateFlow<List<ClosedTab>>(emptyList())
    val recentlyClosed: StateFlow<List<ClosedTab>> = _recentlyClosed.asStateFlow()

    /** True when at least one closed tab can be reopened. */
    val hasRecentlyClosed: Boolean get() = _recentlyClosed.value.isNotEmpty()

    /** Current number of open tabs. */
    val count: Int get() = _tabs.value.size

    /** The active tab, or null when there are no tabs. */
    fun activeTab(): BrowserTab? {
        val id = _activeTabId.value ?: return null
        return _tabs.value.firstOrNull { it.id == id }
    }

    fun get(id: String): BrowserTab? = _tabs.value.firstOrNull { it.id == id }

    fun getGroup(groupId: String): TabGroup? = _groups.value.firstOrNull { it.id == groupId }

    fun indexOf(id: String): Int = _tabs.value.indexOfFirst { it.id == id }

    /**
     * Open a new tab for [url]. Appends to the end. When [activate] is true (the
     * default) the new tab becomes active. Returns the new tab's id.
     *
     * [groupId] is applied only to normal (non-incognito) tabs when the group exists.
     */
    fun openTab(
        url: String,
        title: String = "",
        activate: Boolean = true,
        incognito: Boolean = false,
        groupId: String? = null,
    ): String {
        val validGroupId = if (!incognito && groupId != null && _groups.value.any { it.id == groupId }) {
            groupId
        } else {
            null
        }
        val tab = BrowserTab(
            id = idGenerator(),
            title = title,
            url = url,
            incognito = incognito,
            groupId = validGroupId,
        )
        _tabs.value = _tabs.value + tab
        if (activate || _activeTabId.value == null) {
            _activeTabId.value = tab.id
        }
        return tab.id
    }

    /**
     * Replace the tab list and optional tab groups (process-death session restore).
     * [activeId] must refer to a restored tab; otherwise the last tab is selected.
     */
    fun restore(
        tabs: List<BrowserTab>,
        activeId: String?,
        groups: List<TabGroup> = emptyList(),
    ) {
        val validGroups = if (tabs.isEmpty()) emptyList() else groups.distinctBy { it.id }
        val groupIds = validGroups.map { it.id }.toSet()
        val sanitizedTabs = tabs.map { t ->
            val gid = if (!t.incognito && t.groupId != null && t.groupId in groupIds) t.groupId else null
            if (gid == t.groupId) t else t.copy(groupId = gid)
        }
        _groups.value = validGroups
        _tabs.value = sanitizedTabs
        _activeTabId.value = when {
            sanitizedTabs.isEmpty() -> null
            activeId != null && sanitizedTabs.any { it.id == activeId } -> activeId
            else -> sanitizedTabs.last().id
        }
    }

    /**
     * Create a new tab group with [name] and [color], optionally assigning any
     * normal (non-incognito) tabs in [initialTabIds] to it.
     */
    fun createGroup(
        name: String,
        color: TabGroupColor = TabGroupColor.DEFAULT,
        initialTabIds: List<String> = emptyList(),
    ): TabGroup {
        val cleanName = name.trim().ifEmpty { "Group ${_groups.value.size + 1}" }
        val group = TabGroup(id = idGenerator(), name = cleanName, color = color, collapsed = false)
        _groups.value = _groups.value + group
        if (initialTabIds.isNotEmpty()) {
            val wanted = initialTabIds.toSet()
            _tabs.value = _tabs.value.map { t ->
                if (t.id in wanted && !t.incognito) t.copy(groupId = group.id) else t
            }
        }
        return group
    }

    /**
     * Assign or move a normal tab into [groupId], or pass null to ungroup it.
     * Returns false if the tab does not exist, the tab is private (incognito),
     * or a non-null [groupId] does not refer to an existing group.
     */
    fun assignTabToGroup(tabId: String, groupId: String?): Boolean {
        val tab = get(tabId) ?: return false
        if (groupId == null) {
            if (tab.groupId != null) mutate(tabId) { it.copy(groupId = null) }
            return true
        }
        if (tab.incognito) return false
        if (_groups.value.none { it.id == groupId }) return false
        mutate(tabId) { it.copy(groupId = groupId) }
        return true
    }

    /** Remove a tab from its group (if any), leaving the tab open. */
    fun ungroupTab(tabId: String): Boolean = assignTabToGroup(tabId, null)

    /** Rename an existing group. Blank names are rejected. */
    fun renameGroup(groupId: String, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isEmpty()) return false
        var changed = false
        val next = _groups.value.map { g ->
            if (g.id == groupId) { changed = true; g.copy(name = clean) } else g
        }
        if (changed) _groups.value = next
        return changed
    }

    /** Change an existing group's neon accent color. */
    fun recolorGroup(groupId: String, color: TabGroupColor): Boolean {
        var changed = false
        val next = _groups.value.map { g ->
            if (g.id == groupId) { changed = true; g.copy(color = color) } else g
        }
        if (changed) _groups.value = next
        return changed
    }

    /** Toggle a group's collapsed/expanded state in the tab switcher. */
    fun toggleGroupCollapsed(groupId: String): Boolean {
        var changed = false
        val next = _groups.value.map { g ->
            if (g.id == groupId) { changed = true; g.copy(collapsed = !g.collapsed) } else g
        }
        if (changed) _groups.value = next
        return changed
    }

    /**
     * Delete a tab group. All tabs in that group remain open and become ungrouped
     * rather than being silently destroyed.
     */
    fun deleteGroup(groupId: String): Boolean {
        if (_groups.value.none { it.id == groupId }) return false
        _groups.value = _groups.value.filterNot { it.id == groupId }
        _tabs.value = _tabs.value.map { t ->
            if (t.groupId == groupId) t.copy(groupId = null) else t
        }
        return true
    }

    /** Normal tabs currently assigned to [groupId], in tab order. */
    fun tabsInGroup(groupId: String): List<BrowserTab> =
        _tabs.value.filter { !it.incognito && it.groupId == groupId }

    /**
     * Close the tab [id]. If it was the active tab, the next tab becomes active
     * (or the previous one if the closed tab was last). When the last tab is
     * closed, [activeTabId] becomes null.
     */
    fun closeTab(id: String) {
        val current = _tabs.value
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return

        val closed = current[idx]
        val wasActive = _activeTabId.value == id
        val remaining = current.filterNot { it.id == id }
        _tabs.value = remaining

        if (!closed.incognito && closed.url.isNotBlank()) {
            _recentlyClosed.value =
                (listOf(ClosedTab(closed.url, closed.title)) + _recentlyClosed.value).take(MAX_RECENTLY_CLOSED)
        }

        if (remaining.isEmpty()) {
            _activeTabId.value = null
            return
        }
        if (wasActive) {
            val newIdx = idx.coerceAtMost(remaining.size - 1)
            _activeTabId.value = remaining[newIdx].id
        }
    }

    fun otherTabIds(keepId: String): List<String> =
        if (_tabs.value.any { it.id == keepId }) _tabs.value.filterNot { it.id == keepId }.map { it.id }
        else emptyList()

    fun tabIdsAfter(id: String): List<String> {
        val idx = indexOf(id)
        return if (idx < 0) emptyList() else _tabs.value.drop(idx + 1).map { it.id }
    }

    fun activate(id: String) {
        if (_tabs.value.any { it.id == id }) {
            _activeTabId.value = id
        }
    }

    fun reopenLastClosed(): String? {
        val top = _recentlyClosed.value.firstOrNull() ?: return null
        _recentlyClosed.value = _recentlyClosed.value.drop(1)
        return openTab(top.url, title = top.title, activate = true)
    }

    fun clearRecentlyClosed() {
        _recentlyClosed.value = emptyList()
    }

    fun closeAll() {
        _tabs.value = emptyList()
        _groups.value = emptyList()
        _activeTabId.value = null
        _recentlyClosed.value = emptyList()
    }

    fun updateUrl(id: String, url: String) = mutate(id) { it.copy(url = url) }

    fun updateTitle(id: String, title: String) = mutate(id) { it.copy(title = title) }

    fun updateNav(id: String, canGoBack: Boolean, canGoForward: Boolean) =
        mutate(id) { it.copy(canGoBack = canGoBack, canGoForward = canGoForward) }

    private inline fun mutate(id: String, transform: (BrowserTab) -> BrowserTab) {
        var changed = false
        val next = _tabs.value.map { t ->
            if (t.id == id) { changed = true; transform(t) } else t
        }
        if (changed) _tabs.value = next
    }

    companion object {
        const val MAX_RECENTLY_CLOSED = 10
    }
}
