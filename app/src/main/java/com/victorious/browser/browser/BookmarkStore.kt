package com.victorious.browser.browser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A saved page. Identity is the URL (adding an existing URL is a no-op). */
data class Bookmark(val url: String, val title: String, val favorite: Boolean = false)

/**
 * Persisted browser bookmarks. SharedPreferences + JSON, same singleton pattern
 * as [com.victorious.browser.userscript.UserScriptStore] / PanelStore. The pure
 * JSON codec ([encodeBookmarks] / [decodeBookmarks]) is unit-tested; the
 * Context-bound store itself is not (no other *Store of this shape is either).
 */
class BookmarkStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _bookmarks = MutableStateFlow(decodeBookmarks(prefs.getString(KEY, null)))
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    fun isBookmarked(url: String): Boolean = _bookmarks.value.any { it.url == url }

    /** Add [url] (no-op if already present or blank). */
    fun add(url: String, title: String) {
        if (url.isBlank() || isBookmarked(url)) return
        _bookmarks.value = _bookmarks.value + Bookmark(url, title.ifBlank { url })
        persist()
    }

    fun remove(url: String) {
        _bookmarks.value = _bookmarks.value.filterNot { it.url == url }
        persist()
    }

    /** Pin or unpin an existing saved page without duplicating it. */
    fun toggleFavorite(url: String) {
        val next = _bookmarks.value.map { if (it.url == url) it.copy(favorite = !it.favorite) else it }
        if (next != _bookmarks.value) {
            _bookmarks.value = next
            persist()
        }
    }

    /** Add if absent, remove if present; returns the new bookmarked state. */
    fun toggle(url: String, title: String): Boolean {
        val nowBookmarked = !isBookmarked(url)
        if (nowBookmarked) add(url, title) else remove(url)
        return nowBookmarked
    }

    /**
     * Merges [candidates] into the store, skipping entries whose normalized URL already exists
     * or is not a valid http(s) URL. Persists once.
     */
    fun importBookmarks(candidates: List<Bookmark>): BookmarkImportResult {
        val (merged, result) = mergeImportedBookmarks(_bookmarks.value, candidates)
        if (result.importedCount > 0) {
            _bookmarks.value = merged
            persist()
        }
        return result
    }

    private fun persist() {
        prefs.edit().putString(KEY, encodeBookmarks(_bookmarks.value)).apply()
    }

    /** Replaces every bookmark (used by Backup & restore). */
    fun replaceAll(list: List<Bookmark>) {
        _bookmarks.value = list
        persist()
    }

    companion object {
        private const val PREFS = "browser_bookmarks"
        private const val KEY = "bookmarks_json"

        @Volatile private var instance: BookmarkStore? = null

        fun get(context: Context): BookmarkStore =
            instance ?: synchronized(this) {
                instance ?: BookmarkStore(context).also { instance = it }
            }
    }
}

internal fun mergeImportedBookmarks(
    existing: List<Bookmark>,
    candidates: List<Bookmark>,
): Pair<List<Bookmark>, BookmarkImportResult> {
    val seenKeys = HashSet<String>(existing.size + candidates.size)
    existing.forEach { bm ->
        seenKeys.add(BookmarkHtmlCodec.normalizeWebUrl(bm.url) ?: bm.url.trim())
    }
    val added = ArrayList<Bookmark>()
    var duplicates = 0
    for (bm in candidates) {
        val key = BookmarkHtmlCodec.normalizeWebUrl(bm.url) ?: continue
        if (!seenKeys.add(key)) {
            duplicates++
            continue
        }
        added.add(Bookmark(bm.url.trim(), bm.title.ifBlank { bm.url.trim() }))
    }
    return (existing + added) to BookmarkImportResult(
        importedCount = added.size,
        duplicateCount = duplicates,
    )
}

internal fun encodeBookmarks(list: List<Bookmark>): String {
    val arr = JSONArray()
    list.forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title).put("favorite", it.favorite)) }
    return arr.toString()
}

internal fun decodeBookmarks(raw: String?): List<Bookmark> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val url = o.optString("url")
                if (url.isNotBlank()) add(Bookmark(url, o.optString("title", url), o.optBoolean("favorite", false)))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

/** Home has no current web page: only offer a valid, credential-free saved URL. */
internal fun isShareableBookmarkUrl(url: String): Boolean =
    BookmarkHtmlCodec.normalizeWebUrl(url) != null &&
        runCatching { java.net.URI(url.trim()).rawUserInfo == null }.getOrDefault(false)
