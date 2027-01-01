package com.victorious.browser.backup

import android.content.Context
import com.victorious.browser.browser.BookmarkStore
import com.victorious.browser.browser.BrowserPrefs
import com.victorious.browser.browser.HistoryStore
import com.victorious.browser.browser.DohLogic
import com.victorious.browser.browser.DohProvider
import com.victorious.browser.browser.NightModeSettings
import com.victorious.browser.browser.PageTranslateLogic
import com.victorious.browser.browser.PasswordStore
import com.victorious.browser.browser.ReadingListStore
import com.victorious.browser.browser.SearchEngine
import com.victorious.browser.browser.SitePermissionStore
import com.victorious.browser.browser.TextZoom
import com.victorious.browser.browser.privacy.AdblockListManager
import com.victorious.browser.browser.privacy.MyRulesStore
import com.victorious.browser.browser.privacy.PrivacySettings
import com.victorious.browser.panels.PanelStore
import com.victorious.browser.userscript.UserScriptStore
import com.victorious.browser.webext.ExtensionStore

/** Summary of one restored section. */
data class SectionRestoreResult(val section: BackupSection, val mode: RestoreMode, val added: Int, val skipped: Int)

/**
 * Reads the app's stores into a [BackupPayload] and writes a restored payload back.
 *
 * Only the listed stores are ever read: bookmarks, browser prefs, privacy toggles and lists,
 * ad-block subscriptions (not downloaded lists), fleet panels, site permissions, user scripts,
 * browsing history (only when the user ticks it), and — only when asked — the password vault.
 * The proxy inspection CA key, intercepted traffic / HTTP history, cookies, and fleet pairing /
 * trust material are never read.
 */
class BackupRepository(context: Context) {
    private val app = context.applicationContext

    fun collect(sections: Set<BackupSection>): BackupPayload {
        val prefs = BrowserPrefs.get(app)
        val privacy = PrivacySettings.get(app)
        var p = BackupPayload()
        if (BackupSection.BOOKMARKS in sections) {
            p = p.copy(
                bookmarks = BookmarkStore.get(app).bookmarks.value.map { BackupBookmark(it.url, it.title, favorite = it.favorite) },
            )
        }
        if (BackupSection.SETTINGS in sections) {
            val k = BackupSettingKeys
            val settings = linkedMapOf<String, Any>(
                k.SEARCH_ENGINE to prefs.searchEngine.value.name,
                k.CUSTOM_SEARCH_TEMPLATE to prefs.customSearchTemplate.value,
                k.TEXT_ZOOM to prefs.textZoom.value,
                k.DESKTOP_SITE to prefs.desktopSite.value,
                k.BOTTOM_ADDRESS_BAR to prefs.bottomAddressBar.value,
                k.LOCK_PRIVATE_TABS to prefs.lockPrivateTabs.value,
                k.SEARCH_SUGGESTIONS to prefs.searchSuggestions.value,
                k.TRANSLATE_LANG to prefs.translateTargetLang.value,
                k.CUSTOM_TRANSLATE_URL to prefs.customTranslateUrl.value,
                k.DOH_PROVIDER to prefs.dohProvider.value.name,
                k.DOH_CUSTOM_URL to prefs.dohCustomUrl.value,
                k.AD_BLOCKING to prefs.adBlocking.value,
                k.ADBLOCK_ALLOWLIST to prefs.adblockAllowlist.value.sorted(),
                k.NIGHT_MODE to NightModeSettings.get(app).enabled.value,
                k.SAVE_PASSWORDS_ENABLED to PasswordStore.get(app).savePasswordsEnabled.value,
                k.P_BLOCK_TRACKERS to privacy.blockTrackers.value,
                k.P_FORCE_HTTPS to privacy.forceHttps.value,
                k.P_GPC to privacy.gpc.value,
                k.P_STRIP_PARAMS to privacy.stripParams.value,
                k.P_TRIM_REFERRER to privacy.trimReferrer.value,
                k.P_COOKIE_POPUPS to privacy.cookiePopups.value,
                k.P_CLEAR_ON_EXIT to privacy.clearOnExit.value,
                k.P_TRACKER_ALLOWLIST to privacy.allowlist.value.sorted(),
            )
            val lists = AdblockListManager.get(app).lists.value
            p = p.copy(
                settings = settings,
                adblockLists = BackupAdblockLists(
                    presetEnabled = lists.filter { it.isPreset }.associate { it.id to it.enabled },
                    custom = lists.filterNot { it.isPreset }.map { Triple(it.name, it.url, it.enabled) },
                ),
                adblockMyRules = MyRulesStore.get(app).current(),
            )
        }
        if (BackupSection.FLEET_PANELS in sections) {
            p = p.copy(fleetPanels = PanelStore.get(app).panels.value)
        }
        if (BackupSection.SITE_PERMISSIONS in sections) {
            p = p.copy(
                sitePermissions = SitePermissionStore.get(app).sites.value,
                fireproof = privacy.fireproof.value.sorted(),
            )
        }
        if (BackupSection.USER_SCRIPTS in sections) {
            p = p.copy(
                userScripts = UserScriptStore.get(app).scripts.value,
                userscriptExtensionsJson = ExtensionStore.get(app).exportJson(),
            )
        }
        if (BackupSection.READING_LIST in sections) {
            // Entries only: the saved offline page files (MHTML) are never backed up.
            p = p.copy(readingList = ReadingListStore.get(app).backupEntries())
        }
        if (BackupSection.HISTORY in sections) {
            p = p.copy(history = HistoryStore.get(app).entries.value)
        }
        if (BackupSection.PASSWORDS in sections) {
            val vault = PasswordStore.get(app)
            p = p.copy(
                passwords = vault.credentials.value,
                neverSaveOrigins = vault.neverSaveOrigins.value.sorted(),
            )
        }
        return p
    }

    /** Current counts, for the export screen. */
    fun currentCounts(): Map<BackupSection, Int> {
        val all = collect(BackupSection.entries.toSet())
        return BackupSection.entries.associateWith { all.count(it) }
    }

    /**
     * Applies [payload] sections chosen in [modes]. All sections are planned first; a snapshot of
     * the current data is taken, and if any write fails every touched section is put back.
     */
    fun restore(payload: BackupPayload, modes: Map<BackupSection, RestoreMode>): List<SectionRestoreResult> {
        val snapshot = collect(modes.keys)
        val results = ArrayList<SectionRestoreResult>()
        try {
            for ((section, mode) in modes) {
                val r = applySection(payload, section, mode) ?: continue
                results.add(r)
            }
        } catch (e: Exception) {
            runCatching {
                for (section in modes.keys) applySection(snapshot, section, RestoreMode.REPLACE)
            }
            throw e
        }
        return results
    }

    private fun applySection(p: BackupPayload, section: BackupSection, mode: RestoreMode): SectionRestoreResult? {
        val replace = mode == RestoreMode.REPLACE
        when (section) {
            BackupSection.BOOKMARKS -> {
                val incoming = p.bookmarks ?: return null
                val store = BookmarkStore.get(app)
                val out = BackupMerge.bookmarks(store.bookmarks.value, incoming, mode)
                store.replaceAll(out.result)
                return SectionRestoreResult(section, mode, out.added, out.skippedDuplicates)
            }
            BackupSection.SETTINGS -> {
                if (p.settings == null && p.adblockLists == null && p.adblockMyRules == null) return null
                // Merge keeps every setting already on this phone (the label says "keep mine");
                // Replace uses the backup's settings.
                if (replace) applySettings(p.settings.orEmpty())
                p.adblockLists?.let { al ->
                    AdblockListManager.get(app).restoreSubscriptions(al.presetEnabled, al.custom, replace)
                }
                // My rules: Merge appends backup lines not already present; Replace overwrites.
                // A backup without My rules (older file) never clears the rules on this phone.
                var myAdded = 0
                p.adblockMyRules?.let { incoming ->
                    myAdded = MyRulesStore.get(app).restoreBackup(incoming, replace, app)
                }
                val n = (p.settings?.size ?: 0) + (p.adblockLists?.custom?.size ?: 0) + myAdded
                return SectionRestoreResult(section, mode, n, 0)
            }
            BackupSection.FLEET_PANELS -> {
                val incoming = p.fleetPanels ?: return null
                val store = PanelStore.get(app)
                val out = BackupMerge.panels(store.panels.value, incoming, mode)
                store.replaceAll(out.result)
                return SectionRestoreResult(section, mode, out.added, out.skippedDuplicates)
            }
            BackupSection.SITE_PERMISSIONS -> {
                if (p.sitePermissions == null && p.fireproof == null) return null
                var added = 0
                p.sitePermissions?.let { incoming ->
                    val store = SitePermissionStore.get(app)
                    val before = store.sites.value.values.sumOf { it.size }
                    store.replaceAll(BackupMerge.sitePermissions(store.sites.value, incoming, mode))
                    added += (store.sites.value.values.sumOf { it.size } - before).coerceAtLeast(0)
                }
                p.fireproof?.let { incoming ->
                    val privacy = PrivacySettings.get(app)
                    privacy.replaceFireproof(BackupMerge.stringSet(privacy.fireproof.value, incoming, mode))
                    added += incoming.size
                }
                return SectionRestoreResult(section, mode, added, 0)
            }
            BackupSection.USER_SCRIPTS -> {
                if (p.userScripts == null && p.userscriptExtensionsJson == null) return null
                var added = 0
                var skipped = 0
                p.userScripts?.let { incoming ->
                    val store = UserScriptStore.get(app)
                    val out = BackupMerge.userScripts(store.scripts.value, incoming, mode)
                    store.replaceAll(out.result)
                    added += out.added
                    skipped += out.skippedDuplicates
                }
                p.userscriptExtensionsJson?.let { json ->
                    added += ExtensionStore.get(app).restoreBackup(json, replace)
                }
                return SectionRestoreResult(section, mode, added, skipped)
            }
            BackupSection.READING_LIST -> {
                val incoming = p.readingList ?: return null
                val added = ReadingListStore.get(app).restoreBackup(incoming, replace)
                return SectionRestoreResult(section, mode, added, (incoming.size - added).coerceAtLeast(0).takeIf { !replace } ?: 0)
            }
            BackupSection.HISTORY -> {
                val incoming = p.history ?: return null
                val store = HistoryStore.get(app)
                val out = BackupMerge.history(store.entries.value, incoming, mode)
                store.replaceAll(out.result)
                return SectionRestoreResult(section, mode, out.added, out.skippedDuplicates)
            }
            BackupSection.PASSWORDS -> {
                val incoming = p.passwords ?: return null
                val vault = PasswordStore.get(app)
                val out = BackupMerge.passwords(vault.credentials.value, incoming, mode)
                vault.replaceAll(out.result)
                p.neverSaveOrigins?.let { ns ->
                    vault.replaceNeverSave(BackupMerge.stringSet(vault.neverSaveOrigins.value, ns, mode))
                }
                return SectionRestoreResult(section, mode, out.added, out.skippedDuplicates)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun applySettings(s: Map<String, Any>) {
        val prefs = BrowserPrefs.get(app)
        val privacy = PrivacySettings.get(app)
        val k = BackupSettingKeys
        fun bool(key: String) = s[key] as? Boolean
        fun str(key: String) = s[key] as? String
        fun list(key: String) = (s[key] as? List<*>)?.mapNotNull { it as? String }

        str(k.SEARCH_ENGINE)?.let { name ->
            SearchEngine.entries.firstOrNull { it.name == name }?.let { prefs.setSearchEngine(it) }
        }
        str(k.CUSTOM_SEARCH_TEMPLATE)?.let { prefs.setCustomSearchTemplate(it) }
        (s[k.TEXT_ZOOM] as? Int)?.let { prefs.setTextZoom(TextZoom.snap(it)) }
        bool(k.DESKTOP_SITE)?.let { prefs.setDesktopSite(it) }
        bool(k.BOTTOM_ADDRESS_BAR)?.let { prefs.setBottomAddressBar(it) }
        bool(k.LOCK_PRIVATE_TABS)?.let { prefs.setLockPrivateTabs(it) }
        bool(k.SEARCH_SUGGESTIONS)?.let { prefs.setSearchSuggestions(it) }
        str(k.TRANSLATE_LANG)?.let { prefs.setTranslateTargetLang(it) }
        str(k.CUSTOM_TRANSLATE_URL)?.let {
            if (it.isBlank()) prefs.setCustomTranslateUrl("") else prefs.setCustomTranslateUrl(it)
        }
        str(k.DOH_PROVIDER)?.let { name ->
            DohProvider.entries.firstOrNull { it.name == name }?.let { prefs.setDohProvider(it) }
        }
        str(k.DOH_CUSTOM_URL)?.let { url ->
            if (url.isBlank() || DohLogic.validateCustomDohUrl(url) != null) prefs.setDohCustomUrl(url)
        }
        bool(k.AD_BLOCKING)?.let { prefs.setAdBlocking(it) }
        list(k.ADBLOCK_ALLOWLIST)?.let { prefs.replaceAdblockAllowlist(it.toSet()) }
        bool(k.NIGHT_MODE)?.let { NightModeSettings.get(app).setEnabled(it) }
        bool(k.SAVE_PASSWORDS_ENABLED)?.let { PasswordStore.get(app).setSavePasswordsEnabled(it) }
        bool(k.P_BLOCK_TRACKERS)?.let { privacy.setBlockTrackers(it) }
        bool(k.P_FORCE_HTTPS)?.let { privacy.setForceHttps(it) }
        bool(k.P_GPC)?.let { privacy.setGpc(it) }
        bool(k.P_STRIP_PARAMS)?.let { privacy.setStripParams(it) }
        bool(k.P_TRIM_REFERRER)?.let { privacy.setTrimReferrer(it) }
        bool(k.P_COOKIE_POPUPS)?.let { privacy.setCookiePopups(it) }
        bool(k.P_CLEAR_ON_EXIT)?.let { privacy.setClearOnExit(it) }
        list(k.P_TRACKER_ALLOWLIST)?.let { privacy.replaceAllowlist(it.toSet()) }
    }
}
