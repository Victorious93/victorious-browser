package com.victorious.browser.browser.privacy

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Metadata for one Adblock Plus filter list subscription (built-in preset or user custom URL).
 * Lists are NEVER bundled in the APK — they are downloaded on the device at runtime from their
 * publishers under their own licenses.
 */
data class AdblockListInfo(
    val id: String,
    val name: String,
    val description: String,
    val url: String,
    val isPreset: Boolean,
    val enabled: Boolean,
    val ruleCount: Int = 0,
    val cosmeticCount: Int = 0,
    val lastUpdatedMs: Long = 0L,
    val expiresHours: Int? = null,
    val lastError: String? = null,
) {
    val totalRules: Int get() = ruleCount + cosmeticCount
    val isDownloaded: Boolean get() = lastUpdatedMs > 0L && totalRules > 0
}

/** Pure, Android-free policy helpers for filter-list URLs, refresh intervals, and presets. */
object AdblockListPolicy {
    const val MAX_LIST_BYTES = 10 * 1024 * 1024 // 10 MB per list
    const val MAX_REDIRECTS = 5
    const val MAX_CUSTOM_LISTS = 10
    const val MIN_REFRESH_HOURS = 4 * 24 // 4 days
    const val MAX_REFRESH_HOURS = 7 * 24 // 7 days
    const val DEFAULT_REFRESH_HOURS = 4 * 24 // 4 days

    const val EASYLIST_ID = "easylist"
    const val EASYPRIVACY_ID = "easyprivacy"

    val BUILTIN_PRESETS: List<AdblockListInfo> = listOf(
        AdblockListInfo(
            id = EASYLIST_ID,
            name = "EasyList",
            description = "Blocks ads on most websites",
            url = "https://easylist.to/easylist/easylist.txt",
            isPreset = true,
            enabled = true,
        ),
        AdblockListInfo(
            id = EASYPRIVACY_ID,
            name = "EasyPrivacy",
            description = "Blocks web trackers and analytics",
            url = "https://easylist.to/easylist/easyprivacy.txt",
            isPreset = true,
            enabled = true,
        ),
    )

    /** Only https:// URLs with a non-blank host and no embedded credentials are allowed. */
    fun validateListUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val u = URI(trimmed)
            if (!u.scheme.equals("https", ignoreCase = true)) return null
            if (u.host.isNullOrBlank()) return null
            if (u.userInfo != null) return null
            trimmed
        } catch (_: Exception) {
            null
        }
    }

    /** Effective auto-refresh interval in milliseconds, clamped to [4 days, 7 days]. */
    fun refreshIntervalMs(expiresHours: Int?): Long {
        val hours = (expiresHours ?: DEFAULT_REFRESH_HOURS).coerceIn(MIN_REFRESH_HOURS, MAX_REFRESH_HOURS)
        return hours.toLong() * 3_600_000L
    }

    /** True if this list should auto-refresh on app open. Never true when ad blocking is OFF. */
    fun shouldAutoRefresh(adBlockingEnabled: Boolean, list: AdblockListInfo, nowMs: Long): Boolean {
        if (!adBlockingEnabled || !list.enabled) return false
        if (list.lastUpdatedMs <= 0L) return true
        val elapsed = nowMs - list.lastUpdatedMs
        return elapsed >= refreshIntervalMs(list.expiresHours)
    }

    /** Derive a short display name from a custom list URL. */
    fun deriveListName(url: String): String = try {
        val u = URI(url)
        val file = u.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        val host = u.host ?: "Custom list"
        if (file != null) "$host/$file" else host
    } catch (_: Exception) {
        "Custom list"
    }

    fun formatUpdated(tsMs: Long): String {
        if (tsMs <= 0L) return "Not downloaded yet"
        return SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(Date(tsMs))
    }
}

/**
 * Hardened https-only downloader for filter lists:
 *  - Rejects non-https URLs and any cross-scheme redirect (handles redirects manually).
 *  - Enforces connect/read timeouts and a 10 MB hard byte cap.
 */
object AdblockListDownloader {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    fun download(url: String, maxBytes: Int = AdblockListPolicy.MAX_LIST_BYTES): Result<String> = runCatching {
        var current = AdblockListPolicy.validateListUrl(url)
            ?: error("Only https:// list URLs are allowed")
        var hops = 0
        while (true) {
            val conn = (URL(current).openConnection() as HttpURLConnection)
            try {
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Accept", "text/plain, */*;q=0.5")
                conn.setRequestProperty("User-Agent", "VictoriousBrowser/1.0")
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    hops++
                    check(hops <= AdblockListPolicy.MAX_REDIRECTS) { "Too many redirects" }
                    val loc = conn.getHeaderField("Location") ?: error("Redirect without Location")
                    val resolved = URI(current).resolve(loc).toString()
                    current = AdblockListPolicy.validateListUrl(resolved)
                        ?: error("Blocked non-https redirect")
                    continue
                }
                check(code in 200..299) { "HTTP $code" }
                val declaredLen = conn.contentLengthLong
                val limitMb = (maxBytes / (1024 * 1024)).coerceAtLeast(1)
                if (declaredLen > maxBytes) {
                    error("List exceeds $limitMb MB limit")
                }
                return@runCatching conn.inputStream.use { ins ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val r = ins.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        check(out.size() <= maxBytes) { "List exceeds $limitMb MB limit" }
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }
}

/**
 * Manages runtime-downloaded Adblock Plus filter lists (EasyList, EasyPrivacy, custom https:// URLs),
 * stores them in app-private storage, preserves the last good copy on fetch/parse failures,
 * and rebuilds [AdblockEngine] on background dispatchers.
 */
class AdblockListManager internal constructor(
    private val listsDir: File,
    private val prefs: SharedPreferences,
    private val fetcher: (String) -> Result<String> = { AdblockListDownloader.download(it) },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _lists = MutableStateFlow<List<AdblockListInfo>>(loadMetadata())
    val lists: StateFlow<List<AdblockListInfo>> = _lists.asStateFlow()

    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating.asStateFlow()

    /** Any list has been downloaded to disk at least once. */
    fun hasAnyDownloaded(): Boolean = _lists.value.any { it.isDownloaded }

    /** Toggle a list on/off and rebuild the active matcher from saved files. */
    fun setListEnabled(id: String, enabled: Boolean) {
        val updated = _lists.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveMetadata(updated)
        rebuildMatcherSync(updated)
    }

    /** Add a custom https:// list URL. Returns an error message on failure, or null on success. */
    fun addCustomList(rawUrl: String, customName: String = ""): String? {
        val validUrl = AdblockListPolicy.validateListUrl(rawUrl)
            ?: return "Enter a valid https:// filter list URL"
        val current = _lists.value
        if (current.any { it.url.equals(validUrl, ignoreCase = true) }) {
            return "This list URL is already added"
        }
        val maxCustom = AdblockListPolicy.MAX_CUSTOM_LISTS
        if (current.count { !it.isPreset } >= maxCustom) {
            return "Maximum $maxCustom custom lists reached"
        }
        val id = "custom_" + java.util.UUID.randomUUID().toString().take(8)
        val name = customName.trim().ifEmpty { AdblockListPolicy.deriveListName(validUrl) }
        val entry = AdblockListInfo(
            id = id,
            name = name,
            description = validUrl,
            url = validUrl,
            isPreset = false,
            enabled = true,
        )
        val updated = current + entry
        saveMetadata(updated)
        return null
    }

    /** Remove a user-added custom list and its cached file. Presets cannot be removed. */
    fun removeCustomList(id: String) {
        val target = _lists.value.firstOrNull { it.id == id } ?: return
        if (target.isPreset) return
        listFile(id).delete()
        val updated = _lists.value.filterNot { it.id == id }
        saveMetadata(updated)
        rebuildMatcherSync(updated)
    }

    /**
     * Restores ad-block list subscriptions from a backup (used by Backup & restore): preset
     * on/off flags and custom https:// list URLs. Downloaded list contents are never part of a
     * backup; restored custom lists download on the next update.
     *
     * Merge keeps existing custom lists and adds missing backup ones (matched by URL); Replace
     * removes custom lists that are not in the backup. On Replace, preset flags follow the backup; on Merge they keep the current choice.
     */
    fun restoreSubscriptions(
        presetEnabled: Map<String, Boolean>,
        custom: List<Triple<String, String, Boolean>>,
        replace: Boolean,
    ) {
        val current = _lists.value
        // Merge keeps the preset on/off choices already on this phone; Replace follows the backup.
        val presets = current.filter { it.isPreset }.map { p ->
            if (replace) presetEnabled[p.id]?.let { p.copy(enabled = it) } ?: p else p
        }
        val existingCustom = current.filterNot { it.isPreset }
        val backupCustom = ArrayList<AdblockListInfo>()
        for ((name, rawUrl, enabled) in custom) {
            val url = AdblockListPolicy.validateListUrl(rawUrl) ?: continue
            if (backupCustom.any { it.url.equals(url, ignoreCase = true) }) continue
            if (backupCustom.size >= AdblockListPolicy.MAX_CUSTOM_LISTS) break
            val prior = existingCustom.firstOrNull { it.url.equals(url, ignoreCase = true) }
            backupCustom.add(
                prior?.copy(enabled = enabled)
                    ?: AdblockListInfo(
                        id = "custom_" + java.util.UUID.randomUUID().toString().take(8),
                        name = name.trim().ifEmpty { AdblockListPolicy.deriveListName(url) },
                        description = url,
                        url = url,
                        isPreset = false,
                        enabled = enabled,
                    ),
            )
        }
        val customOut = if (replace) {
            backupCustom
        } else {
            (existingCustom + backupCustom.filter { b -> existingCustom.none { it.url.equals(b.url, ignoreCase = true) } })
                .take(AdblockListPolicy.MAX_CUSTOM_LISTS)
        }
        if (replace) {
            val keptIds = customOut.map { it.id }.toSet()
            existingCustom.filter { it.id !in keptIds }.forEach { listFile(it.id).delete() }
        }
        val updated = presets + customOut
        saveMetadata(updated)
        rebuildMatcherSync(updated)
    }

    /** Load previously saved filter lists from disk and populate [AdblockEngine]. */
    fun loadSavedSync() {
        rebuildMatcherSync(_lists.value)
    }

    /** Background load of previously saved lists on app start. */
    suspend fun loadSaved() = withContext(Dispatchers.IO) {
        val listsSnapshot = _lists.value
        val parsed = readEnabledListsFromDisk(listsSnapshot)
        val matcher = withContext(Dispatchers.Default) { AdblockMatcher.build(parsed) }
        AdblockEngine.update(matcher)
    }

    /**
     * Auto-refresh enabled lists that are due (every 4–7 days, respecting ! Expires:).
     * Performs ZERO network activity if [adBlockingEnabled] is false.
     */
    suspend fun refreshDueIfEnabled(adBlockingEnabled: Boolean): Int {
        if (!adBlockingEnabled) return 0
        val now = clockMs()
        val due = _lists.value.filter { AdblockListPolicy.shouldAutoRefresh(true, it, now) }
        if (due.isEmpty()) return 0
        return updateListsByIds(due.map { it.id }.toSet())
    }

    /** Manually update all enabled lists (triggered by user tapping "Update now" or opt-in download). */
    suspend fun updateAllEnabled(): Int {
        val enabledIds = _lists.value.filter { it.enabled }.map { it.id }.toSet()
        if (enabledIds.isEmpty()) return 0
        return updateListsByIds(enabledIds)
    }

    /** Update one specific list by id. Returns true if download + parse succeeded. */
    suspend fun updateSingle(id: String): Boolean = updateListsByIds(setOf(id)) > 0

    internal suspend fun updateListsByIds(ids: Set<String>): Int {
        if (ids.isEmpty()) return 0
        _updating.value = true
        var succeeded = 0
        try {
            val current = _lists.value.toMutableList()
            for (i in current.indices) {
                val info = current[i]
                if (info.id !in ids) continue
                val res = withContext(Dispatchers.IO) { fetcher(info.url) }
                if (res.isFailure) {
                    val msg = res.exceptionOrNull()?.message ?: "Download failed"
                    current[i] = info.copy(lastError = msg)
                    continue
                }
                val text = res.getOrThrow()
                if (text.toByteArray(Charsets.UTF_8).size > AdblockListPolicy.MAX_LIST_BYTES) {
                    current[i] = info.copy(lastError = "List exceeds 10 MB limit")
                    continue
                }
                val parsed = withContext(Dispatchers.Default) { AdblockFilterParser.parse(text) }
                if (parsed.totalRules == 0) {
                    current[i] = info.copy(lastError = "No valid filter rules found")
                    continue
                }
                // Write atomically so the last good copy is preserved if anything fails.
                val savedOk = withContext(Dispatchers.IO) { writeAtomically(listFile(info.id), text) }
                if (!savedOk) {
                    current[i] = info.copy(lastError = "Could not save list to storage")
                    continue
                }
                succeeded++
                current[i] = info.copy(
                    ruleCount = parsed.networkRules.size,
                    cosmeticCount = parsed.cosmeticRules.size,
                    lastUpdatedMs = clockMs(),
                    expiresHours = parsed.expiresHours,
                    lastError = null,
                )
            }
            saveMetadata(current)
            val parsedLists = withContext(Dispatchers.IO) { readEnabledListsFromDisk(current) }
            val matcher = withContext(Dispatchers.Default) { AdblockMatcher.build(parsedLists) }
            AdblockEngine.update(matcher)
        } finally {
            _updating.value = false
        }
        return succeeded
    }

    private fun rebuildMatcherSync(listsSnapshot: List<AdblockListInfo>) {
        val parsed = readEnabledListsFromDisk(listsSnapshot)
        AdblockEngine.update(AdblockMatcher.build(parsed))
    }

    /** Rebuilds the matcher from saved lists plus My rules (called after My rules change). */
    fun rebuildNow() {
        rebuildMatcherSync(_lists.value)
    }

    private fun readEnabledListsFromDisk(listsSnapshot: List<AdblockListInfo>): List<ParsedFilterList> {
        val out = ArrayList<ParsedFilterList>()
        // My rules go first so the user's own hide rules are never crowded out by the cosmetic cap.
        runCatching {
            val f = myRulesFile()
            if (f.isFile && f.length() <= MyRulesLogic.MAX_BYTES) MyRulesStore.parseStored(f.readText(Charsets.UTF_8)) else null
        }.getOrNull()?.let { out.add(it) }
        for (info in listsSnapshot) {
            if (!info.enabled) continue
            val f = listFile(info.id)
            if (!f.exists() || !f.isFile) continue
            runCatching {
                if (f.length() <= AdblockListPolicy.MAX_LIST_BYTES) {
                    AdblockFilterParser.parse(f.readText(Charsets.UTF_8))
                } else {
                    null
                }
            }.getOrNull()?.let { out.add(it) }
        }
        return out
    }

    private fun myRulesFile(): File = File(listsDir.parentFile ?: listsDir, MyRulesStore.FILE_NAME)

    private fun listFile(id: String): File {
        val safe = id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(listsDir, "$safe.txt")
    }

    private fun writeAtomically(target: File, text: String): Boolean = runCatching {
        listsDir.mkdirs()
        val tmp = File(listsDir, target.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        tmp.renameTo(target) || (target.delete() && tmp.renameTo(target))
    }.getOrDefault(false)

    private fun loadMetadata(): List<AdblockListInfo> {
        val raw = prefs.getString(KEY_META_JSON, null)
        val savedById = HashMap<String, AdblockListInfo>()
        val customOrder = ArrayList<AdblockListInfo>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val info = AdblockListInfo(
                        id = o.getString("id"),
                        name = o.optString("name", ""),
                        description = o.optString("description", ""),
                        url = o.getString("url"),
                        isPreset = o.optBoolean("isPreset", false),
                        enabled = o.optBoolean("enabled", true),
                        ruleCount = o.optInt("ruleCount", 0),
                        cosmeticCount = o.optInt("cosmeticCount", 0),
                        lastUpdatedMs = o.optLong("lastUpdatedMs", 0L),
                        expiresHours = if (o.has("expiresHours") && !o.isNull("expiresHours")) o.optInt("expiresHours") else null,
                        lastError = if (o.has("lastError") && !o.isNull("lastError")) o.optString("lastError") else null,
                    )
                    savedById[info.id] = info
                    if (!info.isPreset) customOrder.add(info)
                }
            }
        }
        val presets = AdblockListPolicy.BUILTIN_PRESETS.map { preset ->
            val saved = savedById[preset.id]
            if (saved != null) {
                preset.copy(
                    enabled = saved.enabled,
                    ruleCount = saved.ruleCount,
                    cosmeticCount = saved.cosmeticCount,
                    lastUpdatedMs = saved.lastUpdatedMs,
                    expiresHours = saved.expiresHours,
                    lastError = saved.lastError,
                )
            } else {
                preset
            }
        }
        return presets + customOrder
    }

    private fun saveMetadata(list: List<AdblockListInfo>) {
        _lists.value = list
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("description", item.description)
                    .put("url", item.url)
                    .put("isPreset", item.isPreset)
                    .put("enabled", item.enabled)
                    .put("ruleCount", item.ruleCount)
                    .put("cosmeticCount", item.cosmeticCount)
                    .put("lastUpdatedMs", item.lastUpdatedMs)
                    .put("expiresHours", item.expiresHours ?: JSONObject.NULL)
                    .put("lastError", item.lastError ?: JSONObject.NULL),
            )
        }
        prefs.edit().putString(KEY_META_JSON, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "adblock_lists"
        private const val DIR_NAME = "adblock_lists"
        private const val KEY_META_JSON = "meta_v1"

        @Volatile
        private var instance: AdblockListManager? = null

        fun get(context: Context): AdblockListManager =
            instance ?: synchronized(this) {
                instance ?: AdblockListManager(
                    listsDir = File(context.applicationContext.filesDir, DIR_NAME),
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                ).also { instance = it }
            }

        internal fun resetForTest() {
            synchronized(this) { instance = null }
        }
    }
}
