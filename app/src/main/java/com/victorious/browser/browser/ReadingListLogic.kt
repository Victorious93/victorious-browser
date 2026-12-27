package com.victorious.browser.browser

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest

/**
 * One entry in the reading list.
 *
 * [offlineArchive] / [offlineText] are file *names* (never paths) inside the app-private
 * offline folder, or null when there is no saved copy. [faviconFile] is an optional small
 * PNG of the site icon captured from the tab that added the entry.
 */
data class ReadingListItem(
    val id: String,
    val url: String,
    val title: String,
    val addedAt: Long,
    val read: Boolean = false,
    val offlineArchive: String? = null,
    val offlineText: String? = null,
    val offlineBytes: Long = 0L,
    val faviconFile: String? = null,
) {
    val hasOfflineCopy: Boolean get() = offlineArchive != null || offlineText != null
}

enum class ReadingFilter { ALL, UNREAD, READ }

/** Why a page can't be saved / added to the reading list. */
enum class OfflineGuard {
    OK,
    /** The app's own pages (new-tab page, about:, data:, file:, reader output, …) are never saved. */
    INTERNAL_PAGE,
    /** Private tab: never saved or listed, so private browsing leaves nothing behind. */
    PRIVATE_TAB,
}

/**
 * Pure, Android-free reading-list + offline-copy logic (unit-tested in ReadingListLogicTest).
 * The persisted store ([ReadingListStore]) is a thin SharedPreferences + JSON wrapper around this,
 * the same pattern as [HistoryLogic] / [HistoryStore].
 */
object ReadingListLogic {
    /** Largest offline copy (archive + text snapshot) kept for one page: 25 MB. */
    const val MAX_OFFLINE_BYTES: Long = 25L * 1024 * 1024

    /** Upper bound on reading-list entries, so the JSON blob stays small. */
    const val MAX_ITEMS = 2000

    /** Export format version, for the future backup/restore feature. */
    const val EXPORT_VERSION = 1

    /** Only real web pages can go on the reading list or be saved offline. */
    fun isWebUrl(url: String?): Boolean {
        val l = url?.trim()?.lowercase() ?: return false
        return l.startsWith("http://") || l.startsWith("https://")
    }

    /** True for the app's own / non-web pages, which are never saved or listed. */
    fun isInternalPage(url: String?): Boolean =
        url.isNullOrBlank() || isNewTabUrl(url) || !isWebUrl(url)

    /**
     * Guard for "Save for offline" and "Add to reading list".
     * Internal / non-http(s) pages and private tabs are refused.
     */
    fun guard(url: String?, isPrivateTab: Boolean): OfflineGuard = when {
        isInternalPage(url) -> OfflineGuard.INTERNAL_PAGE
        isPrivateTab -> OfflineGuard.PRIVATE_TAB
        else -> OfflineGuard.OK
    }

    /** Guard for a long-pressed link: only http(s) links, never from a private tab. */
    fun guardLink(url: String?, isPrivateTab: Boolean): OfflineGuard = guard(url, isPrivateTab)

    fun withinSizeCap(bytes: Long, cap: Long = MAX_OFFLINE_BYTES): Boolean = bytes in 0..cap

    /** Identity key for de-duplication: trimmed, fragment removed, scheme + host lower-cased. */
    fun dedupeKey(url: String): String {
        val t = url.trim().substringBefore('#')
        return try {
            val u = URI(t)
            val scheme = u.scheme?.lowercase() ?: return t
            val host = u.host?.lowercase() ?: return t
            val port = if (u.port == -1 || (scheme == "http" && u.port == 80) || (scheme == "https" && u.port == 443)) "" else ":${u.port}"
            val path = u.rawPath.orEmpty().ifEmpty { "/" }
            val query = u.rawQuery?.let { "?${it}" } ?: ""
            val userInfo = u.rawUserInfo?.let { "${it}@" } ?: ""
            "${scheme}://${userInfo}${host}${port}${path}${query}"
        } catch (_: Exception) {
            t
        }
    }

    /** Stable file base name for a URL's offline files (hex SHA-256 prefix of the dedupe key). */
    fun fileBaseFor(url: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(dedupeKey(url).toByteArray(Charsets.UTF_8))
        return d.take(12).joinToString("") { "%02x".format(it) }
    }

    fun find(list: List<ReadingListItem>, url: String): ReadingListItem? {
        val k = dedupeKey(url)
        return list.firstOrNull { dedupeKey(it.url) == k }
    }

    /**
     * Adds [url] at the top. If the same page is already listed, no duplicate is added: the
     * existing entry is kept (moved to the top, title filled in if it was blank) — except that
     * re-adding a *read* entry marks it unread again, like "save for later" lists usually do.
     * Non-web URLs are ignored. Returns the new list.
     */
    fun add(
        list: List<ReadingListItem>,
        url: String,
        title: String,
        now: Long,
        idGenerator: () -> String = { java.util.UUID.randomUUID().toString() },
    ): List<ReadingListItem> {
        if (!isWebUrl(url)) return list
        val existing = find(list, url)
        if (existing != null) {
            val updated = existing.copy(
                title = existing.title.ifBlank { title.ifBlank { existing.url } },
                read = false,
            )
            return listOf(updated) + list.filterNot { it.id == existing.id }
        }
        val clean = url.trim()
        val item = ReadingListItem(id = idGenerator(), url = clean, title = title.trim().ifBlank { clean }, addedAt = now)
        return (listOf(item) + list).take(MAX_ITEMS)
    }

    fun setRead(list: List<ReadingListItem>, id: String, read: Boolean): List<ReadingListItem> =
        list.map { if (it.id == id) it.copy(read = read) else it }

    /** Marks the entry for [url] read (e.g. when its offline copy is opened). */
    fun markReadByUrl(list: List<ReadingListItem>, url: String): List<ReadingListItem> {
        val k = dedupeKey(url)
        return list.map { if (dedupeKey(it.url) == k && !it.read) it.copy(read = true) else it }
    }

    fun remove(list: List<ReadingListItem>, id: String): List<ReadingListItem> = list.filterNot { it.id == id }

    /** Records a saved offline copy on the entry for [url] (adds the entry if missing). */
    fun attachOffline(
        list: List<ReadingListItem>,
        url: String,
        title: String,
        archive: String?,
        text: String?,
        bytes: Long,
        now: Long,
    ): List<ReadingListItem> {
        if (!isWebUrl(url)) return list
        val base = if (find(list, url) == null) add(list, url, title, now) else list
        val k = dedupeKey(url)
        return base.map {
            if (dedupeKey(it.url) == k) it.copy(offlineArchive = archive, offlineText = text, offlineBytes = bytes) else it
        }
    }

    /** Clears offline-copy info from every entry (after "Delete all offline copies"). */
    fun clearOffline(list: List<ReadingListItem>): List<ReadingListItem> =
        list.map { if (it.hasOfflineCopy || it.offlineBytes != 0L) it.copy(offlineArchive = null, offlineText = null, offlineBytes = 0L) else it }

    fun setFavicon(list: List<ReadingListItem>, url: String, faviconFile: String?): List<ReadingListItem> {
        val k = dedupeKey(url)
        return list.map { if (dedupeKey(it.url) == k && it.faviconFile == null) it.copy(faviconFile = faviconFile) else it }
    }

    fun filter(list: List<ReadingListItem>, filter: ReadingFilter, query: String): List<ReadingListItem> {
        val byState = when (filter) {
            ReadingFilter.ALL -> list
            ReadingFilter.UNREAD -> list.filterNot { it.read }
            ReadingFilter.READ -> list.filter { it.read }
        }
        val q = query.trim()
        if (q.isEmpty()) return byState
        return byState.filter { it.url.contains(q, ignoreCase = true) || it.title.contains(q, ignoreCase = true) }
    }

    fun totalOfflineBytes(list: List<ReadingListItem>): Long = list.sumOf { it.offlineBytes.coerceAtLeast(0L) }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "${bytes} B"
        bytes < 1024 * 1024 -> "%.1f KB".format(java.util.Locale.US, bytes / 1024.0)
        else -> "%.1f MB".format(java.util.Locale.US, bytes / (1024.0 * 1024.0))
    }

    /** Only plain file names are accepted from stored JSON (no path separators / traversal). */
    internal fun safeFileName(name: String?): String? {
        val n = name?.trim().orEmpty()
        if (n.isEmpty() || n == "null") return null
        if (n.contains('/') || n.contains('\\') || n.contains("..")) return null
        return n
    }

    fun encode(list: List<ReadingListItem>): String {
        val arr = JSONArray()
        list.forEach { arr.put(encodeItem(it)) }
        return arr.toString()
    }

    private fun encodeItem(it: ReadingListItem): JSONObject = JSONObject()
        .put("id", it.id)
        .put("url", it.url)
        .put("title", it.title)
        .put("added", it.addedAt)
        .put("read", it.read)
        .put("archive", it.offlineArchive ?: JSONObject.NULL)
        .put("text", it.offlineText ?: JSONObject.NULL)
        .put("bytes", it.offlineBytes)
        .put("favicon", it.faviconFile ?: JSONObject.NULL)

    /**
     * Backup-friendly export: a small JSON object with a format version and the entries.
     * Offline page files themselves live in the app-private offline folder named by
     * [ReadingListItem.offlineArchive] / [ReadingListItem.offlineText].
     */
    fun exportJson(list: List<ReadingListItem>, saveOfflineToo: Boolean): String {
        val arr = JSONArray()
        list.forEach { arr.put(encodeItem(it)) }
        return JSONObject()
            .put("format", "victorious-reading-list")
            .put("version", EXPORT_VERSION)
            .put("saveOfflineToo", saveOfflineToo)
            .put("items", arr)
            .toString()
    }

    /** Result of [importJson]: the entries and the optional "also save offline" switch. */
    data class ImportedReadingList(val items: List<ReadingListItem>, val saveOfflineToo: Boolean?)

    /**
     * Reads a versioned export made by [exportJson]. Returns null if the text is not a reading-list
     * export, or was written by a newer format version this app does not understand.
     * A plain JSON array (the on-disk store format) is accepted too.
     */
    fun importJson(raw: String?): ImportedReadingList? {
        if (raw.isNullOrBlank()) return null
        return try {
            val trimmed = raw.trim()
            if (trimmed.startsWith("{")) {
                val o = JSONObject(trimmed)
                if (o.optString("format") != "victorious-reading-list") return null
                if (o.optInt("version", EXPORT_VERSION) > EXPORT_VERSION) return null
                ImportedReadingList(
                    decode(trimmed),
                    if (o.has("saveOfflineToo")) o.optBoolean("saveOfflineToo") else null,
                )
            } else if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
                ImportedReadingList(decode(trimmed), null)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Entries for a backup file: address, title, date and read state only. Offline copies
     * (MHTML / text files) and site icons stay on the phone and are never put in a backup.
     */
    fun forBackup(list: List<ReadingListItem>): List<ReadingListItem> =
        list.filter { isWebUrl(it.url) }.map {
            it.copy(offlineArchive = null, offlineText = null, offlineBytes = 0L, faviconFile = null)
        }

    /**
     * Plans a backup restore of the reading list.
     * Merge: keep every current entry (with its read state and offline copy); add backup entries
     * whose page is not already listed. Replace: the backup entries become the list; a page that is
     * still listed keeps the offline copy already on this phone.
     * Returns the new list and the current entries that were dropped (Replace only), so the
     * caller can delete their offline files.
     */
    fun restoreFromBackup(
        existing: List<ReadingListItem>,
        incoming: List<ReadingListItem>,
        replace: Boolean,
    ): Pair<List<ReadingListItem>, List<ReadingListItem>> {
        val clean = forBackup(incoming)
        if (replace) {
            val keep = clean.map { dedupeKey(it.url) }.toHashSet()
            val dropped = existing.filter { dedupeKey(it.url) !in keep }
            val byKey = existing.associateBy { dedupeKey(it.url) }
            val out = clean.map { inc ->
                val old = byKey[dedupeKey(inc.url)]
                if (old == null) inc else inc.copy(
                    id = old.id,
                    offlineArchive = old.offlineArchive,
                    offlineText = old.offlineText,
                    offlineBytes = old.offlineBytes,
                    faviconFile = old.faviconFile,
                )
            }
            return out.take(MAX_ITEMS) to dropped
        }
        val seen = existing.map { dedupeKey(it.url) }.toHashSet()
        val ids = existing.map { it.id }.toHashSet()
        val out = ArrayList(existing)
        for (inc in clean) {
            if (!seen.add(dedupeKey(inc.url))) continue
            val id = if (ids.add(inc.id)) inc.id else java.util.UUID.randomUUID().toString().also { ids.add(it) }
            out.add(inc.copy(id = id))
        }
        return out.take(MAX_ITEMS) to emptyList()
    }

    fun decode(raw: String?): List<ReadingListItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val trimmed = raw.trim()
            val arr = if (trimmed.startsWith("{")) JSONObject(trimmed).optJSONArray("items") ?: JSONArray() else JSONArray(trimmed)
            val seen = HashSet<String>()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url")
                    if (!isWebUrl(url)) continue
                    if (!seen.add(dedupeKey(url))) continue
                    val id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }
                    add(
                        ReadingListItem(
                            id = id,
                            url = url,
                            title = o.optString("title").ifBlank { url },
                            addedAt = o.optLong("added"),
                            read = o.optBoolean("read", false),
                            offlineArchive = safeFileName(o.optString("archive", "")),
                            offlineText = safeFileName(o.optString("text", "")),
                            offlineBytes = o.optLong("bytes", 0L).coerceAtLeast(0L),
                            faviconFile = safeFileName(o.optString("favicon", "")),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Plain text from reader-mode article HTML (tags stripped, a few entities decoded). */
    fun htmlToText(html: String): String {
        var s = html
        s = Regex("(?is)<(script|style)[^>]*>.*?</(?:script|style)>").replace(s, "")
        s = Regex("(?i)<br\\s*/?>").replace(s, "\\n")
        s = Regex("(?i)</(p|div|h[1-6]|li|blockquote|tr|section|article)>").replace(s, "\\n\\n")
        s = Regex("(?s)<[^>]+>").replace(s, "")
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        s = Regex("[ \t]+").replace(s, " ")
        s = Regex("\\n\\s*\\n+").replace(s, "\\n\\n")
        return s.trim()
    }

    /** Escapes text for the offline text-snapshot HTML page. */
    fun escapeHtml(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /**
     * A simple dark-neon page showing the saved text snapshot, used when the full archive
     * is missing. Scripts are not needed (and are disabled while viewing offline copies).
     */
    fun textSnapshotDocument(title: String, url: String, text: String): String = """
        <!DOCTYPE html>
        <html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:">
        <style>
            body { background:#0B0F1A; color:#e6e6e6; font-family: sans-serif; line-height:1.55;
                   padding:16px; max-width:720px; margin:0 auto; }
            h1 { color:#00E5FF; font-size:1.4em; }
            .src { color:#FF2BD6; font-size:0.85em; word-break:break-all; }
            pre { white-space: pre-wrap; word-wrap: break-word; font-family: sans-serif; font-size: 1em; }
        </style></head>
        <body>
        <h1>${escapeHtml(title)}</h1>
        <p class="src">Saved text copy · ${escapeHtml(url)}</p>
        <pre>${escapeHtml(text)}</pre>
        </body></html>
    """.trimIndent()
}
