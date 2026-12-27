package com.victorious.browser.webext

/**
 * Pure, in-memory extension registry with all install/enable/delete/value rules.
 * [ExtensionStore] wraps it with on-disk persistence; tests exercise it directly.
 */
class ExtensionRegistry(
    initial: ExtensionCodec.Decoded = ExtensionCodec.Decoded(emptyList(), emptyMap()),
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
) {
    var extensions: List<Extension> = initial.extensions
        private set
    private val values: MutableMap<String, MutableMap<String, String>> =
        initial.values.mapValues { it.value.toMutableMap() }.toMutableMap()
    var pausedHosts: Set<String> = emptySet()

    sealed class InstallResult {
        data class Installed(val extension: Extension, val warnings: List<String>, val replaced: Boolean) : InstallResult()
        data class Rejected(val reason: String) : InstallResult()
    }

    /**
     * Install from source text. Same name+namespace replaces in place (keeps id,
     * enabled flag, createdAt and stored values) — that is an update, not a duplicate.
     */
    fun install(source: String, bundled: Boolean = false): InstallResult {
        val bytes = source.toByteArray(Charsets.UTF_8).size
        if (bytes > MAX_SOURCE_BYTES) {
            return InstallResult.Rejected("Script is ${bytes / 1024} KB; cap is ${MAX_SOURCE_BYTES / 1024} KB")
        }
        return when (val r = UserscriptParser.parse(source)) {
            is ParseResult.Error -> InstallResult.Rejected(r.message)
            is ParseResult.Ok -> {
                val existing = extensions.firstOrNull { it.name == r.meta.name && it.namespace == r.meta.namespace }
                if (existing == null && extensions.size >= MAX_EXTENSIONS) {
                    return InstallResult.Rejected("Too many extensions installed (max $MAX_EXTENSIONS)")
                }
                val ext = Extension.fromMeta(
                    id = existing?.id ?: newId(), meta = r.meta, source = source,
                    createdAt = existing?.createdAt ?: clock(), bundled = bundled || existing?.bundled == true,
                // New scripts start OFF until the user turns them on. An update keeps the old choice.
                ).copy(
                    enabled = existing?.enabled ?: false,
                    allowInPrivate = existing?.allowInPrivate ?: false,
                )
                extensions = if (existing != null) extensions.map { if (it.id == ext.id) ext else it } else extensions + ext
                InstallResult.Installed(ext, r.warnings, existing != null)
            }
        }
    }

    fun setEnabled(id: String, enabled: Boolean): Boolean {
        if (extensions.none { it.id == id }) return false
        extensions = extensions.map { if (it.id == id) it.copy(enabled = enabled) else it }
        return true
    }

    fun setAllowInPrivate(id: String, allow: Boolean): Boolean {
        if (extensions.none { it.id == id }) return false
        extensions = extensions.map { if (it.id == id) it.copy(allowInPrivate = allow) else it }
        return true
    }

    /**
     * Replace a script's source (edit). Keeps id, enabled flag, private-tab choice,
     * createdAt and stored values. Rejected edits leave the old script untouched.
     */
    fun updateSource(id: String, source: String): InstallResult {
        val old = get(id) ?: return InstallResult.Rejected("Script not found")
        val bytes = source.toByteArray(Charsets.UTF_8).size
        if (bytes > MAX_SOURCE_BYTES) {
            return InstallResult.Rejected("Script is ${bytes / 1024} KB; cap is ${MAX_SOURCE_BYTES / 1024} KB")
        }
        return when (val r = UserscriptParser.parse(source)) {
            is ParseResult.Error -> InstallResult.Rejected(r.message)
            is ParseResult.Ok -> {
                val clash = extensions.firstOrNull {
                    it.id != id && it.name == r.meta.name && it.namespace == r.meta.namespace
                }
                if (clash != null) return InstallResult.Rejected("Another script already uses this name")
                val ext = Extension.fromMeta(
                    id = id, meta = r.meta, source = source, createdAt = old.createdAt, bundled = old.bundled,
                ).copy(enabled = old.enabled, allowInPrivate = old.allowInPrivate)
                extensions = extensions.map { if (it.id == id) ext else it }
                InstallResult.Installed(ext, r.warnings, true)
            }
        }
    }

    fun delete(id: String): Boolean {
        val before = extensions.size
        extensions = extensions.filterNot { it.id == id }
        values.remove(id)
        return extensions.size != before
    }

    fun get(id: String): Extension? = extensions.firstOrNull { it.id == id }

    /**
     * Enabled extensions for [url] at [runAt], unless the host is paused or
     * [UserscriptSafety] blocks the page (non-web scheme, internal page, private tab
     * without the per-script "allow in private tabs" choice).
     */
    fun forPage(url: String?, runAt: RunAt, privateTab: Boolean = false): List<Extension> =
        runningOn(url, privateTab).filter { it.runAt == runAt }

    /** Every enabled script that would run on [url] (any run-at), after all safety gates. */
    fun runningOn(url: String?, privateTab: Boolean = false): List<Extension> {
        if (!UserscriptSafety.isAllowedPage(url)) return emptyList()
        val host = url?.let { UrlParts.parse(it)?.host }
        if (host != null && host in pausedHosts) return emptyList()
        return extensions.filter { it.appliesTo(url) && UserscriptSafety.allowedInTab(it.allowInPrivate, privateTab) }
    }

    fun isHostPaused(host: String?): Boolean = host != null && host.lowercase() in pausedHosts

    private fun granted(id: String, grant: String): Boolean =
        get(id)?.let { it.enabled && grant in it.grants } == true

    fun getValue(id: String, key: String): String? =
        if (granted(id, "GM_getValue")) values[id]?.get(key) else null

    fun setValue(id: String, key: String, value: String): Boolean {
        if (!granted(id, "GM_setValue")) return false
        if (key.length > MAX_KEY_CHARS || value.length > MAX_VALUE_CHARS) return false
        val m = values.getOrPut(id) { mutableMapOf() }
        if (key !in m && m.size >= MAX_KEYS) return false
        m[key] = value
        return true
    }

    fun deleteValue(id: String, key: String): Boolean =
        granted(id, "GM_deleteValue") && values[id]?.remove(key) != null

    fun listValues(id: String): List<String> =
        if (granted(id, "GM_listValues")) values[id]?.keys?.sorted().orEmpty() else emptyList()

    fun snapshotValues(): Map<String, Map<String, String>> = values.mapValues { it.value.toMap() }

    /** The store as its on-disk JSON document (used by Backup & restore). */
    fun exportJson(): String = ExtensionCodec.encode(extensions, snapshotValues())

    private fun nameKey(e: Extension) = e.name.trim().lowercase() + "\u0000" + e.namespace.trim().lowercase()

    /**
     * Restores userscript extensions from a backup document (used by Backup & restore).
     * Merge: keep installed scripts; add backup scripts whose name + namespace is not installed.
     * Replace: the backup's scripts and their saved values become the installed set.
     * Returns how many scripts were added.
     */
    fun restoreBackup(json: String, replace: Boolean): Int {
        val decoded = ExtensionCodec.decode(json)
        if (replace) {
            extensions = decoded.extensions
            values.clear()
            decoded.values.forEach { (id, kv) -> if (extensions.any { it.id == id }) values[id] = kv.toMutableMap() }
            return extensions.size
        }
        val seen = extensions.map { nameKey(it) }.toHashSet()
        val ids = extensions.map { it.id }.toHashSet()
        var added = 0
        for (e in decoded.extensions) {
            if (!seen.add(nameKey(e))) continue
            val id = if (ids.add(e.id)) e.id else java.util.UUID.randomUUID().toString().also { ids.add(it) }
            extensions = extensions + e.copy(id = id)
            decoded.values[e.id]?.let { values[id] = it.toMutableMap() }
            added++
        }
        return added
    }

    companion object {
        const val MAX_SOURCE_BYTES = 2 * 1024 * 1024
        const val MAX_EXTENSIONS = 100
        const val MAX_KEYS = 256
        const val MAX_KEY_CHARS = 256
        const val MAX_VALUE_CHARS = 64 * 1024
    }
}
