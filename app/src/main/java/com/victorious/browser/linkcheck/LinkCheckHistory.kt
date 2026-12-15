package com.victorious.browser.linkcheck

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One saved check. Only on this device. */
data class HistoryEntry(
    val id: String,
    val timeMs: Long,
    val url: String,
    val finalUrl: String?,
    val level: VerdictLevel,
    val score: Int,
    val reasons: List<String>,
    val offlineOnly: Boolean,
)

/**
 * The list logic and JSON format for check history, independent of storage so it can
 * be unit-tested. Newest first, capped at [max] entries.
 */
class HistoryLog(initial: List<HistoryEntry> = emptyList(), private val max: Int = MAX) {
    private val items = ArrayList(initial.take(max))

    val entries: List<HistoryEntry> get() = items.toList()

    /** Adds or replaces (same id) and moves the entry to the top. */
    fun add(e: HistoryEntry) {
        items.removeAll { it.id == e.id }
        items.add(0, e)
        while (items.size > max) items.removeAt(items.size - 1)
    }

    fun delete(id: String): Boolean = items.removeAll { it.id == id }

    fun clear() = items.clear()

    fun toJson(): String = JSONArray().apply {
        items.forEach { e ->
            put(
                JSONObject()
                    .put("id", e.id).put("t", e.timeMs).put("url", e.url)
                    .put("final", e.finalUrl ?: JSONObject.NULL)
                    .put("level", e.level.name).put("score", e.score)
                    .put("reasons", JSONArray(e.reasons)).put("offline", e.offlineOnly),
            )
        }
    }.toString()

    companion object {
        const val MAX = 200

        /** Reads saved JSON; skips broken entries instead of failing. */
        fun fromJson(json: String?, max: Int = MAX): HistoryLog {
            if (json.isNullOrBlank()) return HistoryLog(max = max)
            val arr = runCatching { JSONArray(json) }.getOrNull() ?: return HistoryLog(max = max)
            val list = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val level = runCatching { VerdictLevel.valueOf(o.optString("level")) }.getOrNull() ?: return@mapNotNull null
                val url = o.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val reasons = o.optJSONArray("reasons")?.let { r -> (0 until r.length()).map { r.optString(it) } }.orEmpty()
                HistoryEntry(
                    id = o.optString("id").ifBlank { "h$i" },
                    timeMs = o.optLong("t"),
                    url = url,
                    finalUrl = if (o.isNull("final")) null else o.optString("final").ifBlank { null },
                    level = level,
                    score = o.optInt("score"),
                    reasons = reasons,
                    offlineOnly = o.optBoolean("offline", false),
                )
            }
            return HistoryLog(list, max)
        }
    }
}

/** App-private file store for [HistoryLog]. Not backed up (allowBackup=false). */
class LinkCheckHistoryStore private constructor(context: Context) {
    private val file = File(context.applicationContext.filesDir, "linkcheck_history.json")
    private val log = HistoryLog.fromJson(runCatching { file.readText() }.getOrNull())
    private val _entries = MutableStateFlow(log.entries)
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    @Synchronized fun add(e: HistoryEntry) { log.add(e); persist() }
    @Synchronized fun delete(id: String) { log.delete(id); persist() }
    @Synchronized fun clear() { log.clear(); persist() }

    private fun persist() {
        _entries.value = log.entries
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(log.toJson())
            tmp.renameTo(file)
        }
    }

    companion object {
        @Volatile private var instance: LinkCheckHistoryStore? = null
        fun get(context: Context): LinkCheckHistoryStore =
            instance ?: synchronized(this) { instance ?: LinkCheckHistoryStore(context).also { instance = it } }
    }
}
