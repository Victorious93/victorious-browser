package com.victorious.browser.browser

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Persisted reading list (SharedPreferences + JSON, same pattern as [BookmarkStore] / [HistoryStore])
 * plus the offline page files in app-private storage (`filesDir/offline_pages/`).
 *
 * All list rules live in [ReadingListLogic]; this class only persists and touches files.
 * [exportJson] / [importJson] are the versioned JSON export and import; backup/restore uses
 * [backupEntries] and [restoreBackup] (entries only, never the offline page files).
 */
class ReadingListStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(ReadingListLogic.decode(prefs.getString(KEY, null)))
    val items: StateFlow<List<ReadingListItem>> = _items.asStateFlow()

    private val _saveOfflineToo = MutableStateFlow(prefs.getBoolean(KEY_SAVE_OFFLINE_TOO, false))
    /** "Also save an offline copy when adding to the reading list" toggle. */
    val saveOfflineToo: StateFlow<Boolean> = _saveOfflineToo.asStateFlow()

    val offlineDir: File get() = File(appContext.filesDir, OFFLINE_DIR).apply { mkdirs() }

    fun setSaveOfflineToo(on: Boolean) {
        _saveOfflineToo.value = on
        prefs.edit().putBoolean(KEY_SAVE_OFFLINE_TOO, on).apply()
    }

    fun contains(url: String): Boolean = ReadingListLogic.find(_items.value, url) != null

    /** Adds [url]; returns false if it isn't a web page. */
    fun add(url: String, title: String, favicon: Bitmap? = null): Boolean {
        if (!ReadingListLogic.isWebUrl(url)) return false
        set(ReadingListLogic.add(_items.value, url, title, System.currentTimeMillis()))
        if (favicon != null) saveFavicon(url, favicon)
        return true
    }

    fun setRead(id: String, read: Boolean) = set(ReadingListLogic.setRead(_items.value, id, read))

    fun markReadByUrl(url: String) = set(ReadingListLogic.markReadByUrl(_items.value, url))

    /** Removes the entry and its offline files. */
    fun remove(id: String) {
        val item = _items.value.firstOrNull { it.id == id } ?: return
        deleteFilesOf(item)
        set(ReadingListLogic.remove(_items.value, id))
    }

    fun attachOffline(url: String, title: String, archive: String?, text: String?, bytes: Long) =
        set(ReadingListLogic.attachOffline(_items.value, url, title, archive, text, bytes, System.currentTimeMillis()))

    /** Deletes every offline page file and clears the offline flags; list entries stay. */
    fun deleteAllOfflineCopies() {
        offlineDir.listFiles()?.forEach { f -> if (f.isFile && !f.name.startsWith("fav_")) f.delete() }
        // Keep favicons: they are tiny and belong to the list entries, not the offline copies.
        set(ReadingListLogic.clearOffline(_items.value))
    }

    /** Bytes used by offline copies on disk (archives + text snapshots). */
    fun offlineStorageBytes(): Long =
        offlineDir.listFiles()?.filter { it.isFile && !it.name.startsWith("fav_") }?.sumOf { it.length() } ?: 0L

    fun archiveFile(item: ReadingListItem): File? =
        item.offlineArchive?.let { File(offlineDir, it) }?.takeIf { it.isFile }

    fun textFile(item: ReadingListItem): File? =
        item.offlineText?.let { File(offlineDir, it) }?.takeIf { it.isFile }

    fun faviconFile(item: ReadingListItem): File? =
        item.faviconFile?.let { File(offlineDir, it) }?.takeIf { it.isFile }

    /** Versioned JSON export of the reading list (entries + toggle). See [ReadingListLogic.exportJson]. */
    fun exportJson(): String = ReadingListLogic.exportJson(_items.value, _saveOfflineToo.value)

    /**
     * Versioned JSON import. [replace] = true replaces the list; false merges (adds pages not
     * already listed). Returns false if [raw] is not a reading-list export this version understands.
     */
    fun importJson(raw: String?, replace: Boolean): Boolean {
        val imported = ReadingListLogic.importJson(raw) ?: return false
        val (next, dropped) = ReadingListLogic.restoreFromBackup(_items.value, imported.items, replace)
        dropped.forEach { deleteFilesOf(it) }
        set(next)
        imported.saveOfflineToo?.let { setSaveOfflineToo(it) }
        return true
    }

    /** Backup export: entries only (no offline file names, no icon files). */
    fun backupEntries(): List<ReadingListItem> = ReadingListLogic.forBackup(_items.value)

    /** Backup restore. Merge adds missing pages; Replace swaps the list and deletes dropped copies. */
    fun restoreBackup(incoming: List<ReadingListItem>, replace: Boolean): Int {
        val before = _items.value
        val (next, dropped) = ReadingListLogic.restoreFromBackup(before, incoming, replace)
        dropped.forEach { deleteFilesOf(it) }
        set(next)
        return if (replace) next.size else (next.size - before.size).coerceAtLeast(0)
    }

    /** Removes every entry and every offline file. */
    fun deleteAll() {
        _items.value.forEach { deleteFilesOf(it) }
        offlineDir.listFiles()?.forEach { f -> if (f.isFile) f.delete() }
        set(emptyList())
    }

    private fun saveFavicon(url: String, favicon: Bitmap) {
        runCatching {
            val name = "fav_" + ReadingListLogic.fileBaseFor(url) + ".png"
            val scaled = if (favicon.width > 64 || favicon.height > 64) {
                Bitmap.createScaledBitmap(favicon, 64, 64, true)
            } else {
                favicon
            }
            File(offlineDir, name).outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
            set(ReadingListLogic.setFavicon(_items.value, url, name))
        }
    }

    private fun deleteFilesOf(item: ReadingListItem) {
        listOfNotNull(item.offlineArchive, item.offlineText, item.faviconFile).forEach { n ->
            ReadingListLogic.safeFileName(n)?.let { File(offlineDir, it).delete() }
        }
    }

    private fun set(next: List<ReadingListItem>) {
        if (next == _items.value) return
        _items.value = next
        prefs.edit().putString(KEY, ReadingListLogic.encode(next)).apply()
    }

    companion object {
        private const val PREFS = "browser_reading_list"
        private const val KEY = "reading_list_json"
        private const val KEY_SAVE_OFFLINE_TOO = "save_offline_too"
        const val OFFLINE_DIR = "offline_pages"

        @Volatile private var instance: ReadingListStore? = null
        fun get(context: Context): ReadingListStore =
            instance ?: synchronized(this) { instance ?: ReadingListStore(context).also { instance = it } }
    }
}
