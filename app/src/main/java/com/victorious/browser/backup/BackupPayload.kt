package com.victorious.browser.backup

import com.victorious.browser.browser.Bookmark
import com.victorious.browser.browser.BookmarkHtmlCodec
import com.victorious.browser.browser.HistoryEntry
import com.victorious.browser.browser.HistoryLogic
import com.victorious.browser.browser.PasswordOriginPolicy
import com.victorious.browser.browser.ReadingListItem
import com.victorious.browser.browser.ReadingListLogic
import com.victorious.browser.browser.PermissionDecision
import com.victorious.browser.browser.SavedCredential
import com.victorious.browser.browser.SitePermission
import com.victorious.browser.panels.Panel
import com.victorious.browser.panels.PanelKind
import com.victorious.browser.userscript.UserScript
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sections a backup can hold. Each section is optional inside the encrypted payload, so new
 * sections (for example a reading list) can be added later without changing the file version;
 * readers skip section names they do not know.
 */
enum class BackupSection(val key: String, val label: String, val defaultSelected: Boolean) {
    BOOKMARKS("bookmarks", "Bookmarks", true),
    SETTINGS("settings", "Browser settings", true),
    FLEET_PANELS("fleetPanels", "Fleet panels", true),
    SITE_PERMISSIONS("sitePermissions", "Site permissions & fireproof sites", true),
    USER_SCRIPTS("userScripts", "User scripts", true),
    READING_LIST("readingList", "Reading list", true),
    HISTORY("history", "Browsing history (optional)", false),
    PASSWORDS("passwords", "Saved passwords", false),
    ;

    companion object {
        fun fromKey(key: String): BackupSection? = entries.firstOrNull { it.key == key }
    }
}

/** One bookmark; [folder] is kept for bookmark folders (empty = top level). */
data class BackupBookmark(val url: String, val title: String, val folder: String = "", val favorite: Boolean = false)

/** Ad-block list subscriptions (never the downloaded list contents). */
data class BackupAdblockLists(
    /** preset id -> enabled */
    val presetEnabled: Map<String, Boolean>,
    /** custom lists: name, url, enabled */
    val custom: List<Triple<String, String, Boolean>>,
)

data class BackupPayload(
    val createdAt: Long = System.currentTimeMillis(),
    val bookmarks: List<BackupBookmark>? = null,
    /** key -> Boolean | Int | String | List<String> */
    val settings: Map<String, Any>? = null,
    val adblockLists: BackupAdblockLists? = null,
    /** The user's own ad-block rules ("My rules" text). Part of the Browser settings section. */
    val adblockMyRules: String? = null,
    val fleetPanels: List<Panel>? = null,
    val sitePermissions: Map<String, Map<SitePermission, PermissionDecision>>? = null,
    val fireproof: List<String>? = null,
    val userScripts: List<UserScript>? = null,
    /**
     * Userscript extensions (the Extensions / Userscripts manager) as that store's JSON export
     * document. Kept as text so the backup follows the store's own export format.
     */
    val userscriptExtensionsJson: String? = null,
    /** Browsing history, only when the user ticks it (off by default). */
    val history: List<HistoryEntry>? = null,
    /** Reading list entries (address, title, date, read state). Never the offline page files. */
    val readingList: List<ReadingListItem>? = null,
    val passwords: List<SavedCredential>? = null,
    val neverSaveOrigins: List<String>? = null,
    /** Sections found in the file that this app version does not know (skipped on import). */
    val unknownSections: List<String> = emptyList(),
) {
    fun presentSections(): Set<BackupSection> = buildSet {
        if (bookmarks != null) add(BackupSection.BOOKMARKS)
        if (settings != null || adblockLists != null || adblockMyRules != null) add(BackupSection.SETTINGS)
        if (fleetPanels != null) add(BackupSection.FLEET_PANELS)
        if (sitePermissions != null || fireproof != null) add(BackupSection.SITE_PERMISSIONS)
        if (userScripts != null || userscriptExtensionsJson != null) add(BackupSection.USER_SCRIPTS)
        if (history != null) add(BackupSection.HISTORY)
        if (readingList != null) add(BackupSection.READING_LIST)
        if (passwords != null) add(BackupSection.PASSWORDS)
    }

    fun count(section: BackupSection): Int = when (section) {
        BackupSection.BOOKMARKS -> bookmarks?.size ?: 0
        BackupSection.SETTINGS -> (settings?.size ?: 0) + (adblockLists?.let { it.custom.size + it.presetEnabled.size } ?: 0) +
            (adblockMyRules?.let { t -> t.split('\n').count { it.isNotBlank() } } ?: 0)
        BackupSection.FLEET_PANELS -> fleetPanels?.size ?: 0
        BackupSection.SITE_PERMISSIONS -> (sitePermissions?.size ?: 0) + (fireproof?.size ?: 0)
        BackupSection.USER_SCRIPTS -> (userScripts?.size ?: 0) + extensionCount(userscriptExtensionsJson)
        BackupSection.READING_LIST -> readingList?.size ?: 0
        BackupSection.HISTORY -> history?.size ?: 0
        BackupSection.PASSWORDS -> passwords?.size ?: 0
    }

    /** Number of extensions inside a userscript-extensions export document. */
    fun extensionCount(json: String?): Int =
        if (json.isNullOrBlank()) 0 else runCatching { JSONObject(json).optJSONArray("extensions")?.length() ?: 0 }.getOrDefault(0)

    /** Keep only [keep]; used so an export only carries the sections the user ticked. */
    fun only(keep: Set<BackupSection>): BackupPayload = copy(
        bookmarks = bookmarks.takeIf { BackupSection.BOOKMARKS in keep },
        settings = settings.takeIf { BackupSection.SETTINGS in keep },
        adblockLists = adblockLists.takeIf { BackupSection.SETTINGS in keep },
        adblockMyRules = adblockMyRules.takeIf { BackupSection.SETTINGS in keep },
        fleetPanels = fleetPanels.takeIf { BackupSection.FLEET_PANELS in keep },
        sitePermissions = sitePermissions.takeIf { BackupSection.SITE_PERMISSIONS in keep },
        fireproof = fireproof.takeIf { BackupSection.SITE_PERMISSIONS in keep },
        userScripts = userScripts.takeIf { BackupSection.USER_SCRIPTS in keep },
        userscriptExtensionsJson = userscriptExtensionsJson.takeIf { BackupSection.USER_SCRIPTS in keep },
        history = history.takeIf { BackupSection.HISTORY in keep },
        readingList = readingList.takeIf { BackupSection.READING_LIST in keep },
        passwords = passwords.takeIf { BackupSection.PASSWORDS in keep },
        neverSaveOrigins = neverSaveOrigins.takeIf { BackupSection.PASSWORDS in keep },
    )
}

/** Setting keys that may be backed up. Anything else found in a file is ignored. */
object BackupSettingKeys {
    const val SEARCH_ENGINE = "searchEngine"
    const val CUSTOM_SEARCH_TEMPLATE = "customSearchTemplate"
    const val TEXT_ZOOM = "textZoom"
    const val DESKTOP_SITE = "desktopSite"
    const val BOTTOM_ADDRESS_BAR = "bottomAddressBar"
    const val LOCK_PRIVATE_TABS = "lockPrivateTabs"
    const val SEARCH_SUGGESTIONS = "searchSuggestions"
    const val TRANSLATE_LANG = "translateTargetLang"
    const val CUSTOM_TRANSLATE_URL = "customTranslateUrl"
    const val DOH_PROVIDER = "dohProvider"
    const val DOH_CUSTOM_URL = "dohCustomUrl"
    const val AD_BLOCKING = "adBlocking"
    const val ADBLOCK_ALLOWLIST = "adblockAllowlist"
    const val NIGHT_MODE = "nightMode"
    const val SAVE_PASSWORDS_ENABLED = "savePasswordsEnabled"
    // Privacy protections
    const val P_BLOCK_TRACKERS = "privacy.blockTrackers"
    const val P_FORCE_HTTPS = "privacy.forceHttps"
    const val P_GPC = "privacy.gpc"
    const val P_STRIP_PARAMS = "privacy.stripParams"
    const val P_TRIM_REFERRER = "privacy.trimReferrer"
    const val P_COOKIE_POPUPS = "privacy.cookiePopups"
    const val P_CLEAR_ON_EXIT = "privacy.clearOnExit"
    const val P_TRACKER_ALLOWLIST = "privacy.trackerAllowlist"

    val ALLOWED: Set<String> = setOf(
        SEARCH_ENGINE, CUSTOM_SEARCH_TEMPLATE, TEXT_ZOOM, DESKTOP_SITE, BOTTOM_ADDRESS_BAR,
        LOCK_PRIVATE_TABS, SEARCH_SUGGESTIONS, TRANSLATE_LANG, CUSTOM_TRANSLATE_URL, DOH_PROVIDER,
        DOH_CUSTOM_URL, AD_BLOCKING, ADBLOCK_ALLOWLIST, NIGHT_MODE, SAVE_PASSWORDS_ENABLED,
        P_BLOCK_TRACKERS, P_FORCE_HTTPS, P_GPC, P_STRIP_PARAMS, P_TRIM_REFERRER, P_COOKIE_POPUPS,
        P_CLEAR_ON_EXIT, P_TRACKER_ALLOWLIST,
    )
}

/** JSON codec for the (decrypted) backup payload. */
object BackupPayloadCodec {
    const val PAYLOAD_FORMAT = "victorious-browser-backup-payload"
    const val PAYLOAD_VERSION = 1

    fun encode(p: BackupPayload): ByteArray {
        val sections = JSONObject()
        p.bookmarks?.let { list ->
            val arr = JSONArray()
            list.forEach { b ->
                val o = JSONObject().put("url", b.url).put("title", b.title)
                if (b.folder.isNotEmpty()) o.put("folder", b.folder)
                if (b.favorite) o.put("favorite", true)
                arr.put(o)
            }
            sections.put(BackupSection.BOOKMARKS.key, JSONObject().put("items", arr))
        }
        if (p.settings != null || p.adblockLists != null || p.adblockMyRules != null) {
            val s = JSONObject()
            p.settings?.forEach { (k, v) ->
                if (k in BackupSettingKeys.ALLOWED) {
                    when (v) {
                        is List<*> -> s.put(k, JSONArray(v))
                        else -> s.put(k, v)
                    }
                }
            }
            p.adblockLists?.let { al ->
                val presets = JSONObject()
                al.presetEnabled.forEach { (id, en) -> presets.put(id, en) }
                val custom = JSONArray()
                al.custom.forEach { (name, url, en) ->
                    custom.put(JSONObject().put("name", name).put("url", url).put("enabled", en))
                }
                s.put("adblockLists", JSONObject().put("presets", presets).put("custom", custom))
            }
            p.adblockMyRules?.let { s.put("adblockMyRules", it) }
            sections.put(BackupSection.SETTINGS.key, s)
        }
        p.fleetPanels?.let { list ->
            val arr = JSONArray()
            list.forEach { panel ->
                arr.put(
                    JSONObject().put("id", panel.id).put("name", panel.name).put("url", panel.url)
                        .put("kind", panel.kind.name).put("reachOverMesh", panel.reachOverMesh),
                )
            }
            sections.put(BackupSection.FLEET_PANELS.key, JSONObject().put("items", arr))
        }
        if (p.sitePermissions != null || p.fireproof != null) {
            val s = JSONObject()
            p.sitePermissions?.let { map ->
                val sites = JSONObject()
                for ((host, perms) in map) {
                    val o = JSONObject()
                    for ((perm, dec) in perms) if (dec != PermissionDecision.ASK) o.put(perm.key, dec.name)
                    if (o.length() > 0) sites.put(host, o)
                }
                s.put("sites", sites)
            }
            p.fireproof?.let { s.put("fireproof", JSONArray(it)) }
            sections.put(BackupSection.SITE_PERMISSIONS.key, s)
        }
        if (p.userScripts != null || p.userscriptExtensionsJson != null) {
            val s = JSONObject()
            p.userScripts?.let { list ->
                val arr = JSONArray()
            list.forEach { u ->
                arr.put(
                    JSONObject().put("id", u.id).put("name", u.name).put("hostPattern", u.hostPattern)
                        .put("code", u.code).put("enabled", u.enabled),
                    )
                }
                s.put("items", arr)
            }
            p.userscriptExtensionsJson?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()?.let { s.put("extensionsExport", it) }
            }
            sections.put(BackupSection.USER_SCRIPTS.key, s)
        }
        p.history?.let { list ->
            val arr = JSONArray()
            list.forEach { h ->
                arr.put(JSONObject().put("url", h.url).put("title", h.title).put("t", h.lastVisited).put("n", h.visits))
            }
            sections.put(BackupSection.HISTORY.key, JSONObject().put("items", arr))
        }
        p.readingList?.let { list ->
            val arr = JSONArray()
            ReadingListLogic.forBackup(list).forEach { e ->
                arr.put(
                    JSONObject().put("id", e.id).put("url", e.url).put("title", e.title)
                        .put("added", e.addedAt).put("read", e.read),
                )
            }
            sections.put(
                BackupSection.READING_LIST.key,
                JSONObject().put("version", ReadingListLogic.EXPORT_VERSION).put("items", arr),
            )
        }
        p.passwords?.let { list ->
            val arr = JSONArray()
            list.forEach { c ->
                arr.put(
                    JSONObject().put("id", c.id).put("origin", c.origin).put("host", c.host)
                        .put("username", c.username).put("password", c.password)
                        .put("createdAt", c.createdAt).put("updatedAt", c.updatedAt),
                )
            }
            val s = JSONObject().put("items", arr)
            p.neverSaveOrigins?.let { s.put("neverSave", JSONArray(it)) }
            sections.put(BackupSection.PASSWORDS.key, s)
        }
        return JSONObject()
            .put("format", PAYLOAD_FORMAT)
            .put("version", PAYLOAD_VERSION)
            .put("createdAt", p.createdAt)
            .put("sections", sections)
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray): BackupPayload {
        val root = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException(BackupError.CORRUPT, e)
        }
        if (root.optString("format") != PAYLOAD_FORMAT) throw BackupException(BackupError.CORRUPT)
        val v = root.optInt("version", -1)
        if (v > PAYLOAD_VERSION) throw BackupException(BackupError.NEWER_FORMAT)
        if (v < 1) throw BackupException(BackupError.CORRUPT)
        val sections = root.optJSONObject("sections") ?: throw BackupException(BackupError.CORRUPT)
        val unknown = sections.keys().asSequence().filter { BackupSection.fromKey(it) == null }.toList()

        val bookmarks = sections.optJSONObject(BackupSection.BOOKMARKS.key)?.let { s ->
            val arr = s.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url").trim()
                    if (BookmarkHtmlCodec.normalizeWebUrl(url) == null) continue
                    add(BackupBookmark(url, o.optString("title").ifBlank { url }, o.optString("folder"), o.optBoolean("favorite", false)))
                }
            }
        }

        var settings: Map<String, Any>? = null
        var adblock: BackupAdblockLists? = null
        var myRules: String? = null
        sections.optJSONObject(BackupSection.SETTINGS.key)?.let { s ->
            val map = linkedMapOf<String, Any>()
            for (k in s.keys()) {
                if (k !in BackupSettingKeys.ALLOWED) continue
                when (val v2 = s.opt(k)) {
                    is Boolean -> map[k] = v2
                    is Int -> map[k] = v2
                    is Long -> map[k] = v2.toInt()
                    is String -> map[k] = v2
                    is JSONArray -> map[k] = buildList { for (i in 0 until v2.length()) add(v2.optString(i)) }
                }
            }
            settings = map
            if (s.has("adblockMyRules") && !s.isNull("adblockMyRules")) {
                val t = s.optString("adblockMyRules")
                // Oversized rule text from a file is trimmed to the My rules caps.
                myRules = com.victorious.browser.browser.privacy.MyRulesLogic.capText(t)
            }
            s.optJSONObject("adblockLists")?.let { al ->
                val presets = linkedMapOf<String, Boolean>()
                al.optJSONObject("presets")?.let { po ->
                    for (id in po.keys()) presets[id] = po.optBoolean(id, true)
                }
                val custom = ArrayList<Triple<String, String, Boolean>>()
                al.optJSONArray("custom")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val url = o.optString("url")
                        if (url.isNotBlank()) custom.add(Triple(o.optString("name"), url, o.optBoolean("enabled", true)))
                    }
                }
                adblock = BackupAdblockLists(presets, custom)
            }
        }

        val panels = sections.optJSONObject(BackupSection.FLEET_PANELS.key)?.let { s ->
            val arr = s.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url").trim()
                    if (url.isEmpty()) continue
                    add(
                        Panel(
                            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            name = o.optString("name").ifBlank { url },
                            url = url,
                            kind = runCatching { PanelKind.valueOf(o.optString("kind")) }.getOrDefault(PanelKind.OTHER),
                            reachOverMesh = o.optBoolean("reachOverMesh", false),
                        ),
                    )
                }
            }
        }

        var sitePerms: Map<String, Map<SitePermission, PermissionDecision>>? = null
        var fireproof: List<String>? = null
        sections.optJSONObject(BackupSection.SITE_PERMISSIONS.key)?.let { s ->
            s.optJSONObject("sites")?.let { sites ->
                val out = linkedMapOf<String, Map<SitePermission, PermissionDecision>>()
                for (host in sites.keys()) {
                    val o = sites.optJSONObject(host) ?: continue
                    val perms = linkedMapOf<SitePermission, PermissionDecision>()
                    for (k in o.keys()) {
                        val perm = SitePermission.fromKey(k) ?: continue
                        val dec = runCatching { PermissionDecision.valueOf(o.optString(k)) }.getOrNull() ?: continue
                        if (dec != PermissionDecision.ASK) perms[perm] = dec
                    }
                    if (perms.isNotEmpty() && host.isNotBlank()) out[host.lowercase()] = perms
                }
                sitePerms = out
            }
            s.optJSONArray("fireproof")?.let { arr ->
                fireproof = buildList { for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) } }
            }
        }

        val scriptsSection = sections.optJSONObject(BackupSection.USER_SCRIPTS.key)
        val scripts = scriptsSection?.let { s ->
            val arr = s.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val code = o.optString("code")
                    val pattern = o.optString("hostPattern")
                    if (code.isBlank() || pattern.isBlank()) continue
                    add(
                        UserScript(
                            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            name = o.optString("name").ifBlank { pattern },
                            hostPattern = pattern,
                            code = code,
                            enabled = o.optBoolean("enabled", true),
                        ),
                    )
                }
            }
        }

        val history = sections.optJSONObject(BackupSection.HISTORY.key)?.let { s ->
            val arr = s.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url").trim()
                    if (!HistoryLogic.isRecordable(url)) continue
                    add(HistoryEntry(url, o.optString("title"), o.optLong("t", 0L), o.optInt("n", 1).coerceAtLeast(1)))
                    if (size >= HistoryLogic.MAX_ENTRIES) break
                }
            }
        }

        val extensionsExport = scriptsSection?.optJSONObject("extensionsExport")?.toString()

        var passwords: List<SavedCredential>? = null
        var neverSave: List<String>? = null
        sections.optJSONObject(BackupSection.PASSWORDS.key)?.let { s ->
            val arr = s.optJSONArray("items") ?: JSONArray()
            passwords = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val origin = PasswordOriginPolicy.normalizeOrigin(o.optString("origin")) ?: continue
                    if (!PasswordOriginPolicy.isOriginEligible(origin)) continue
                    val pw = o.optString("password")
                    if (pw.isEmpty()) continue
                    add(
                        SavedCredential(
                            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            origin = origin,
                            host = PasswordOriginPolicy.hostOf(origin).orEmpty(),
                            username = o.optString("username").trim(),
                            password = pw,
                            createdAt = o.optLong("createdAt", 0L),
                            updatedAt = o.optLong("updatedAt", 0L),
                        ),
                    )
                }
            }
            s.optJSONArray("neverSave")?.let { ns ->
                neverSave = buildList {
                    for (i in 0 until ns.length()) PasswordOriginPolicy.normalizeOrigin(ns.optString(i))?.let { add(it) }
                }
            }
        }

        val readingList = sections.optJSONObject(BackupSection.READING_LIST.key)?.let { s ->
            val arr = s.optJSONArray("items") ?: JSONArray()
            ReadingListLogic.forBackup(ReadingListLogic.decode(arr.toString()))
        }

        return BackupPayload(
            createdAt = root.optLong("createdAt", 0L),
            bookmarks = bookmarks,
            settings = settings,
            adblockLists = adblock,
            adblockMyRules = myRules,
            fleetPanels = panels,
            sitePermissions = sitePerms,
            fireproof = fireproof,
            userScripts = scripts,
            userscriptExtensionsJson = extensionsExport,
            history = history,
            readingList = readingList,
            passwords = passwords,
            neverSaveOrigins = neverSave,
            unknownSections = unknown,
        )
    }
}

enum class RestoreMode { MERGE, REPLACE }

/** Result of planning one list section: the final list plus how many backup items were new. */
data class MergeOutcome<T>(val result: List<T>, val added: Int, val skippedDuplicates: Int)

/** Pure merge / replace planning (dedupe rules), unit-tested without Android. */
object BackupMerge {
    fun bookmarks(existing: List<Bookmark>, incoming: List<BackupBookmark>, mode: RestoreMode): MergeOutcome<Bookmark> {
        val base = if (mode == RestoreMode.REPLACE) emptyList() else existing
        val seen = HashSet<String>()
        base.forEach { seen.add(BookmarkHtmlCodec.normalizeWebUrl(it.url) ?: it.url.trim()) }
        val out = ArrayList(base)
        var dup = 0
        for (b in incoming) {
            val key = BookmarkHtmlCodec.normalizeWebUrl(b.url) ?: continue
            if (!seen.add(key)) { dup++; continue }
            out.add(Bookmark(b.url.trim(), b.title.ifBlank { b.url.trim() }, b.favorite))
        }
        return MergeOutcome(out, out.size - base.size, dup)
    }

    private fun panelKey(p: Panel) = p.url.trim().trimEnd('/').lowercase()

    fun panels(existing: List<Panel>, incoming: List<Panel>, mode: RestoreMode): MergeOutcome<Panel> {
        val base = if (mode == RestoreMode.REPLACE) emptyList() else existing
        val seen = base.map { panelKey(it) }.toHashSet()
        val ids = base.map { it.id }.toHashSet()
        val out = ArrayList(base)
        var dup = 0
        for (p in incoming) {
            if (!seen.add(panelKey(p))) { dup++; continue }
            val id = if (ids.add(p.id)) p.id else java.util.UUID.randomUUID().toString().also { ids.add(it) }
            out.add(p.copy(id = id))
        }
        return MergeOutcome(out, out.size - base.size, dup)
    }

    private fun scriptKey(s: UserScript) = s.hostPattern.trim().lowercase() + "\u0000" + s.code

    fun userScripts(existing: List<UserScript>, incoming: List<UserScript>, mode: RestoreMode): MergeOutcome<UserScript> {
        val base = if (mode == RestoreMode.REPLACE) emptyList() else existing
        val seen = base.map { scriptKey(it) }.toHashSet()
        val ids = base.map { it.id }.toHashSet()
        val out = ArrayList(base)
        var dup = 0
        for (s in incoming) {
            if (!seen.add(scriptKey(s))) { dup++; continue }
            val id = if (ids.add(s.id)) s.id else java.util.UUID.randomUUID().toString().also { ids.add(it) }
            out.add(s.copy(id = id))
        }
        return MergeOutcome(out, out.size - base.size, dup)
    }

    private fun credKey(c: SavedCredential) = c.origin + "\u0000" + c.username

    /**
     * Merge: add backup logins whose (site, username) is not already saved; an existing saved
     * login is never overwritten by a merge. Replace: the backup list becomes the saved list.
     */
    fun passwords(existing: List<SavedCredential>, incoming: List<SavedCredential>, mode: RestoreMode): MergeOutcome<SavedCredential> {
        val base = if (mode == RestoreMode.REPLACE) emptyList() else existing
        val seen = base.map { credKey(it) }.toHashSet()
        val ids = base.map { it.id }.toHashSet()
        val out = ArrayList(base)
        var dup = 0
        for (c in incoming) {
            if (!seen.add(credKey(c))) { dup++; continue }
            val id = if (ids.add(c.id)) c.id else java.util.UUID.randomUUID().toString().also { ids.add(it) }
            out.add(c.copy(id = id))
        }
        return MergeOutcome(out, out.size - base.size, dup)
    }

    fun sitePermissions(
        existing: Map<String, Map<SitePermission, PermissionDecision>>,
        incoming: Map<String, Map<SitePermission, PermissionDecision>>,
        mode: RestoreMode,
    ): Map<String, Map<SitePermission, PermissionDecision>> {
        if (mode == RestoreMode.REPLACE) return incoming
        // Merge: keep current decisions; fill in decisions for (site, permission) pairs not set here.
        val out = existing.mapValues { it.value.toMutableMap() }.toMutableMap()
        for ((host, perms) in incoming) {
            val cur = out.getOrPut(host) { mutableMapOf() }
            for ((perm, dec) in perms) if (perm !in cur) cur[perm] = dec
        }
        return out
    }

    /** Merge: keep current entries, add backup pages not already present (by URL). Replace: backup list. */
    fun history(existing: List<HistoryEntry>, incoming: List<HistoryEntry>, mode: RestoreMode): MergeOutcome<HistoryEntry> {
        val base = if (mode == RestoreMode.REPLACE) emptyList() else existing
        val seen = base.map { it.url.trim() }.toHashSet()
        val out = ArrayList(base)
        var dup = 0
        for (h in incoming) {
            if (!seen.add(h.url.trim())) { dup++; continue }
            out.add(h)
        }
        val sorted = out.sortedByDescending { it.lastVisited }.take(HistoryLogic.MAX_ENTRIES)
        return MergeOutcome(sorted, (sorted.size - base.size).coerceAtLeast(0), dup)
    }

    /** Merge: keep current entries, add backup pages not already listed (by URL). Replace: backup list. */
    fun readingList(existing: List<ReadingListItem>, incoming: List<ReadingListItem>, mode: RestoreMode): MergeOutcome<ReadingListItem> {
        val (out, _) = ReadingListLogic.restoreFromBackup(existing, incoming, mode == RestoreMode.REPLACE)
        val baseKeys = if (mode == RestoreMode.REPLACE) emptySet() else existing.map { ReadingListLogic.dedupeKey(it.url) }.toSet()
        val added = out.count { ReadingListLogic.dedupeKey(it.url) !in baseKeys }
        val dup = if (mode == RestoreMode.REPLACE) 0 else incoming.count { ReadingListLogic.dedupeKey(it.url) in baseKeys }
        return MergeOutcome(out, added, dup)
    }

    fun stringSet(existing: Collection<String>, incoming: Collection<String>, mode: RestoreMode): Set<String> =
        if (mode == RestoreMode.REPLACE) incoming.toSet() else (existing + incoming).toSet()
}
