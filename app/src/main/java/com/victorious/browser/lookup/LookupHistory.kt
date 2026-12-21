package com.victorious.browser.lookup

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class LookupHistoryEntry(
    val id: String,
    val timeMs: Long,
    val type: LookupType,
    val query: String,
    val summary: String,
)

/** Bounded, newest-first local history. Pure (JSON in / out), unit-testable. */
class LookupHistoryLog(initial: List<LookupHistoryEntry> = emptyList(), private val max: Int = 200) {
    private val list = initial.take(max).toMutableList()
    val entries: List<LookupHistoryEntry> get() = list.toList()

    fun add(e: LookupHistoryEntry) {
        list.removeAll { it.type == e.type && it.query.equals(e.query, ignoreCase = true) }
        list.add(0, e)
        while (list.size > max) list.removeAt(list.size - 1)
    }

    fun delete(id: String) { list.removeAll { it.id == id } }
    fun clear() { list.clear() }

    fun toJson(): String = JSONArray().also { arr ->
        list.forEach { e ->
            arr.put(JSONObject().put("id", e.id).put("t", e.timeMs).put("type", e.type.name).put("q", e.query).put("s", e.summary))
        }
    }.toString()

    companion object {
        fun fromJson(json: String?, max: Int = 200): LookupHistoryLog {
            if (json.isNullOrBlank()) return LookupHistoryLog(emptyList(), max)
            val list = runCatching {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val q = o.optString("q").takeIf { it.isNotBlank() } ?: continue
                        val type = runCatching { LookupType.valueOf(o.optString("type")) }.getOrDefault(LookupType.UNKNOWN)
                        add(LookupHistoryEntry(o.optString("id").ifBlank { "h$i" }, o.optLong("t"), type, q, o.optString("s")))
                    }
                }
            }.getOrDefault(emptyList())
            return LookupHistoryLog(list, max)
        }
    }
}

/** App-private file store for lookup history. Not backed up (allowBackup=false). */
class LookupHistoryStore private constructor(context: Context) {
    private val file = File(context.applicationContext.filesDir, "lookup_history.json")
    private val log = LookupHistoryLog.fromJson(runCatching { file.readText() }.getOrNull())
    private val _entries = MutableStateFlow(log.entries)
    val entries: StateFlow<List<LookupHistoryEntry>> = _entries.asStateFlow()

    @Synchronized fun add(e: LookupHistoryEntry) { log.add(e); persist() }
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
        @Volatile private var instance: LookupHistoryStore? = null
        fun get(context: Context): LookupHistoryStore =
            instance ?: synchronized(this) { instance ?: LookupHistoryStore(context).also { instance = it } }
    }
}

/** Hands text from the share sheet, the highlight menu or the browser to the Lookup screen. */
object LookupHandoff {
    data class Request(val text: String, val privateMode: Boolean)

    private val _pending = MutableStateFlow<Request?>(null)
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    fun request(text: String, privateMode: Boolean = false) { _pending.value = Request(text.take(4000), privateMode) }

    fun take(): Request? = _pending.value.also { _pending.value = null }
}

/** Recognizes the "Look up in Victorious" share / highlight targets (activity-aliases). Pure. */
object LookupShare {
    const val SEND_ALIAS = "com.victorious.browser.LookupShareTarget"
    const val PROCESS_TEXT_ALIAS = "com.victorious.browser.LookupProcessTextTarget"
    const val ACTION_SEND = "android.intent.action.SEND"
    const val ACTION_PROCESS_TEXT = "android.intent.action.PROCESS_TEXT"

    fun isLookupIntent(componentClass: String?, action: String?, type: String?): Boolean {
        val text = type?.startsWith("text/") == true
        return when (componentClass) {
            SEND_ALIAS -> action == ACTION_SEND && text
            PROCESS_TEXT_ALIAS -> action == ACTION_PROCESS_TEXT && (text || type == null)
            else -> false
        }
    }
}
