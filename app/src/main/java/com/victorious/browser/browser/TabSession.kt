package com.victorious.browser.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One persisted (non-incognito) tab. Back-forward list / JS heap are not saved. */
data class PersistedTab(
    val id: String,
    val url: String,
    val title: String,
    val groupId: String? = null,
)

/** One persisted tab group for normal tabs. */
data class PersistedTabGroup(
    val id: String,
    val name: String,
    val color: String = TabGroupColor.DEFAULT.name,
    val collapsed: Boolean = false,
)

data class TabSessionSnapshot(
    val tabs: List<PersistedTab>,
    val activeId: String?,
    val groups: List<PersistedTabGroup> = emptyList(),
)

/**
 * Encode/decode the open-tab list and tab groups for process-death restore.
 * Incognito tabs are never written. URLs that wouldn't be recorded in history
 * (about:blank, data:, …) are dropped so a restore can't resurrect a blank trap.
 */
internal object TabSessionLogic {
    const val MAX_TABS = 20
    const val MAX_GROUPS = 20

    fun persistable(tab: BrowserTab): Boolean =
        !tab.incognito && HistoryLogic.isRecordable(tab.url)

    fun snapshot(
        tabs: List<BrowserTab>,
        activeId: String?,
        groups: List<TabGroup> = emptyList(),
    ): TabSessionSnapshot {
        val kept = tabs.filter(::persistable).take(MAX_TABS)
        val keptGroups = groups.take(MAX_GROUPS)
        val validGroupIds = keptGroups.map { it.id }.toSet()
        val active = activeId?.takeIf { id -> kept.any { it.id == id } }
            ?: kept.lastOrNull()?.id
        return TabSessionSnapshot(
            tabs = kept.map {
                PersistedTab(
                    id = it.id,
                    url = it.url,
                    title = it.title,
                    groupId = it.groupId?.takeIf { gid -> gid in validGroupIds },
                )
            },
            activeId = active,
            groups = keptGroups.map {
                PersistedTabGroup(
                    id = it.id,
                    name = it.name,
                    color = it.color.name,
                    collapsed = it.collapsed,
                )
            },
        )
    }

    fun encode(snap: TabSessionSnapshot): String {
        val arr = JSONArray()
        snap.tabs.forEach {
            val obj = JSONObject()
                .put("id", it.id)
                .put("url", it.url)
                .put("title", it.title)
            if (it.groupId != null) obj.put("groupId", it.groupId)
            arr.put(obj)
        }
        val groupArr = JSONArray()
        snap.groups.forEach { g ->
            groupArr.put(
                JSONObject()
                    .put("id", g.id)
                    .put("name", g.name)
                    .put("color", g.color)
                    .put("collapsed", g.collapsed),
            )
        }
        return JSONObject()
            .put("tabs", arr)
            .put("activeId", snap.activeId ?: JSONObject.NULL)
            .put("groups", groupArr)
            .toString()
    }

    fun decode(raw: String?): TabSessionSnapshot {
        if (raw.isNullOrBlank()) return TabSessionSnapshot(emptyList(), null)
        return try {
            val root = JSONObject(raw)
            val groupArr = root.optJSONArray("groups") ?: JSONArray()
            val groups = buildList {
                for (i in 0 until minOf(groupArr.length(), MAX_GROUPS)) {
                    val g = groupArr.optJSONObject(i) ?: continue
                    val id = g.optString("id").trim()
                    val name = g.optString("name").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    add(
                        PersistedTabGroup(
                            id = id,
                            name = name,
                            color = TabGroupColor.fromName(g.optString("color")).name,
                            collapsed = g.optBoolean("collapsed", false),
                        ),
                    )
                }
            }
            val validGroupIds = groups.map { it.id }.toSet()
            val arr = root.optJSONArray("tabs") ?: JSONArray()
            val tabs = buildList {
                for (i in 0 until minOf(arr.length(), MAX_TABS)) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url")
                    if (!HistoryLogic.isRecordable(url)) continue
                    val id = o.optString("id").ifBlank { "restored-$i" }
                    val groupId = o.optString("groupId").takeIf { it.isNotBlank() && it in validGroupIds }
                    add(PersistedTab(id, url, o.optString("title"), groupId))
                }
            }
            val active = root.optString("activeId").takeIf { it.isNotBlank() && tabs.any { t -> t.id == it } }
            TabSessionSnapshot(tabs, active ?: tabs.lastOrNull()?.id, groups)
        } catch (_: Exception) {
            TabSessionSnapshot(emptyList(), null)
        }
    }

    fun toBrowserTabs(snap: TabSessionSnapshot): Pair<List<BrowserTab>, String?> {
        val validGroupIds = snap.groups.map { it.id }.toSet()
        val tabs = snap.tabs.map {
            BrowserTab(
                id = it.id,
                title = it.title,
                url = it.url,
                incognito = false,
                groupId = it.groupId?.takeIf { gid -> gid in validGroupIds },
            )
        }
        val active = snap.activeId?.takeIf { id -> tabs.any { it.id == id } } ?: tabs.lastOrNull()?.id
        return tabs to active
    }

    fun toTabGroups(snap: TabSessionSnapshot): List<TabGroup> =
        snap.groups.map {
            TabGroup(
                id = it.id,
                name = it.name,
                color = TabGroupColor.fromName(it.color),
                collapsed = it.collapsed,
            )
        }
}

/** SharedPreferences-backed session of open (non-private) tabs and tab groups. */
class TabSessionStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): TabSessionSnapshot = TabSessionLogic.decode(prefs.getString(KEY, null))

    fun save(tabs: List<BrowserTab>, activeId: String?, groups: List<TabGroup> = emptyList()) {
        val snap = TabSessionLogic.snapshot(tabs, activeId, groups)
        prefs.edit().putString(KEY, TabSessionLogic.encode(snap)).apply()
    }

    /** Forget the saved session (Fire / clear on exit). */
    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    fun restoreInto(store: TabStore) {
        val snap = load()
        val (tabs, active) = TabSessionLogic.toBrowserTabs(snap)
        if (tabs.isEmpty()) return
        store.restore(tabs, active, TabSessionLogic.toTabGroups(snap))
    }

    companion object {
        private const val PREFS = "browser_tabs"
        private const val KEY = "session_json"

        @Volatile private var instance: TabSessionStore? = null
        fun get(context: Context): TabSessionStore =
            instance ?: synchronized(this) {
                instance ?: TabSessionStore(context).also { instance = it }
            }
    }
}
