package com.victorious.browser.browser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.victorious.browser.browser.privacy.HostUtil
import kotlinx.coroutines.flow.asStateFlow

/** Address-bar search engines. [queryPrefix] gets the URL-encoded query appended. */
enum class SearchEngine(val label: String, val queryPrefix: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    GOOGLE("Google", "https://www.google.com/search?q="),
    BING("Bing", "https://www.bing.com/search?q="),
    BRAVE("Brave Search", "https://search.brave.com/search?q="),
    STARTPAGE("Startpage", "https://www.startpage.com/do/search?q="),

    /** User-defined engine; the query template lives in [BrowserPrefs.customSearchTemplate]. */
    CUSTOM("Custom", ""),
    ;

    companion object {
        val DEFAULT = DUCKDUCKGO
        fun fromName(name: String?): SearchEngine = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** Persisted browser chrome preferences. */
class BrowserPrefs private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _engine = MutableStateFlow(SearchEngine.fromName(prefs.getString(KEY_ENGINE, null)))
    val searchEngine: StateFlow<SearchEngine> = _engine.asStateFlow()

    private val _textZoom = MutableStateFlow(TextZoom.snap(prefs.getInt(KEY_TEXT_ZOOM, TextZoom.DEFAULT)))
    /** Page text-zoom percent (snapped to a valid [TextZoom] level). */
    val textZoom: StateFlow<Int> = _textZoom.asStateFlow()

    private val _customSearchTemplate = MutableStateFlow(prefs.getString(KEY_CUSTOM_SEARCH, "").orEmpty())
    /** The user's custom search-engine template (empty until set). See [CustomSearchEngine]. */
    val customSearchTemplate: StateFlow<String> = _customSearchTemplate.asStateFlow()

    private val _desktopSite = MutableStateFlow(prefs.getBoolean(KEY_DESKTOP_SITE, false))
    /** Whether the global "Desktop site" user-agent toggle is on (persisted across restarts). */
    val desktopSite: StateFlow<Boolean> = _desktopSite.asStateFlow()

    private val _bottomAddressBar = MutableStateFlow(prefs.getBoolean(KEY_BOTTOM_ADDRESS_BAR, false))
    /** Whether the address bar and nav controls are docked at the bottom of the browser screen. */
    val bottomAddressBar: StateFlow<Boolean> = _bottomAddressBar.asStateFlow()

    private val _lockPrivateTabs = MutableStateFlow(prefs.getBoolean(KEY_LOCK_PRIVATE_TABS, false))
    /** Opt-in biometric / device-credential lock for private tabs (default off). */
    val lockPrivateTabs: StateFlow<Boolean> = _lockPrivateTabs.asStateFlow()

    private val _searchSuggestions = MutableStateFlow(prefs.getBoolean(KEY_SEARCH_SUGGESTIONS, false))
    /** Opt-in live remote search suggestions (default false; never sent in private tabs). */
    val searchSuggestions: StateFlow<Boolean> = _searchSuggestions.asStateFlow()

    private val _translateTargetLang = MutableStateFlow(
        PageTranslateLogic.findLanguage(prefs.getString(KEY_TRANSLATE_LANG, null)).code,
    )
    /** Preferred target language code for Page Translation (default "en"). */
    val translateTargetLang: StateFlow<String> = _translateTargetLang.asStateFlow()

    private val _customTranslateUrl = MutableStateFlow(prefs.getString(KEY_CUSTOM_TRANSLATE_URL, "").orEmpty())
    /** Optional self-hosted LibreTranslate base URL (default empty = off). */
    val customTranslateUrl: StateFlow<String> = _customTranslateUrl.asStateFlow()

    private val _dohProvider = MutableStateFlow(DohProvider.fromName(prefs.getString(KEY_DOH_PROVIDER, null)))
    /** Encrypted DNS (DNS-over-HTTPS) provider (default OFF = System DNS). */
    val dohProvider: StateFlow<DohProvider> = _dohProvider.asStateFlow()

    private val _dohCustomUrl = MutableStateFlow(prefs.getString(KEY_DOH_CUSTOM_URL, "").orEmpty())
    /** Custom https:// DoH endpoint URL when [dohProvider] is [DohProvider.CUSTOM]. */
    val dohCustomUrl: StateFlow<String> = _dohCustomUrl.asStateFlow()

    private val _adBlocking = MutableStateFlow(prefs.getBoolean(KEY_AD_BLOCKING, false))
    /** Opt-in ad & tracker filter-list blocking (default false; no lists download until enabled). */
    val adBlocking: StateFlow<Boolean> = _adBlocking.asStateFlow()

    private val _adblockAllowlist = MutableStateFlow(prefs.getStringSet(KEY_ADBLOCK_ALLOWLIST, emptySet()).orEmpty().toSet())
    /** Per-site allowlist where ad blocking is turned off (suffix-matched hosts). */
    val adblockAllowlist: StateFlow<Set<String>> = _adblockAllowlist.asStateFlow()

    fun setSearchEngine(engine: SearchEngine) {
        _engine.value = engine
        prefs.edit().putString(KEY_ENGINE, engine.name).apply()
    }

    /** Persist a page text-zoom percent; the value is snapped to a valid level first. */
    fun setTextZoom(percent: Int) {
        val snapped = TextZoom.snap(percent)
        _textZoom.value = snapped
        prefs.edit().putInt(KEY_TEXT_ZOOM, snapped).apply()
    }

    /** Persist the custom search-engine template (trimmed). */
    fun setCustomSearchTemplate(template: String) {
        val t = template.trim()
        _customSearchTemplate.value = t
        prefs.edit().putString(KEY_CUSTOM_SEARCH, t).apply()
    }

    /** Persist the global "Desktop site" toggle. */
    fun setDesktopSite(on: Boolean) {
        _desktopSite.value = on
        prefs.edit().putBoolean(KEY_DESKTOP_SITE, on).apply()
    }

    /** Persist the bottom address bar placement option (default false = top). */
    fun setBottomAddressBar(on: Boolean) {
        _bottomAddressBar.value = on
        prefs.edit().putBoolean(KEY_BOTTOM_ADDRESS_BAR, on).apply()
    }

    /** Persist the opt-in private-tab lock toggle (default false = off). */
    fun setLockPrivateTabs(on: Boolean) {
        _lockPrivateTabs.value = on
        prefs.edit().putBoolean(KEY_LOCK_PRIVATE_TABS, on).apply()
    }

    /** Persist opt-in live search suggestions (default false = off). */
    fun setSearchSuggestions(on: Boolean) {
        _searchSuggestions.value = on
        prefs.edit().putBoolean(KEY_SEARCH_SUGGESTIONS, on).apply()
    }

    /** Persist preferred page translation target language code. */
    fun setTranslateTargetLang(langCode: String) {
        val clean = PageTranslateLogic.findLanguage(langCode).code
        _translateTargetLang.value = clean
        prefs.edit().putString(KEY_TRANSLATE_LANG, clean).apply()
    }

    /** Persist optional self-hosted LibreTranslate URL (blank clears). */
    fun setCustomTranslateUrl(url: String) {
        val validated = PageTranslateLogic.validateCustomLibreTranslateUrl(url) ?: return
        _customTranslateUrl.value = validated
        prefs.edit().putString(KEY_CUSTOM_TRANSLATE_URL, validated).apply()
    }

    /** Persist Encrypted DNS (DoH) provider. */
    fun setDohProvider(provider: DohProvider) {
        _dohProvider.value = provider
        prefs.edit().putString(KEY_DOH_PROVIDER, provider.name).apply()
    }

    /** Persist custom https:// DoH URL (blank clears). */
    fun setDohCustomUrl(url: String) {
        val validated = DohLogic.validateCustomDohUrl(url) ?: return
        _dohCustomUrl.value = validated
        prefs.edit().putString(KEY_DOH_CUSTOM_URL, validated).apply()
    }

    /** Persist opt-in ad & tracker filter-list blocking (default false = off). */
    fun setAdBlocking(on: Boolean) {
        _adBlocking.value = on
        prefs.edit().putBoolean(KEY_AD_BLOCKING, on).apply()
    }

    /** Turn ad blocking off ([allowed] = true) or back on ([allowed] = false) for [host]. */
    fun setAdblockAllowed(host: String, allowed: Boolean) {
        val h = HostUtil.normalizeHost(host) ?: return
        val next = if (allowed) _adblockAllowlist.value + h else _adblockAllowlist.value - h
        _adblockAllowlist.value = next
        prefs.edit().putStringSet(KEY_ADBLOCK_ALLOWLIST, next).apply()
    }

    /** Replaces the per-site ad-block allowlist (used by Backup & restore). */
    fun replaceAdblockAllowlist(hosts: Set<String>) {
        val next = hosts.mapNotNull { HostUtil.normalizeHost(it) }.toSet()
        _adblockAllowlist.value = next
        prefs.edit().putStringSet(KEY_ADBLOCK_ALLOWLIST, next).apply()
    }

    fun isAdblockAllowed(host: String?): Boolean =
        host != null && _adblockAllowlist.value.any { HostUtil.matchesSuffix(host.lowercase(), it) }

    companion object {
        internal const val PREFS_NAME = "browser_prefs"
        private const val KEY_ENGINE = "search_engine"
        private const val KEY_TEXT_ZOOM = "text_zoom"
        private const val KEY_CUSTOM_SEARCH = "custom_search_template"
        private const val KEY_DESKTOP_SITE = "desktop_site"
        private const val KEY_BOTTOM_ADDRESS_BAR = "bottom_address_bar"
        private const val KEY_LOCK_PRIVATE_TABS = "lock_private_tabs"
        private const val KEY_SEARCH_SUGGESTIONS = "search_suggestions"
        private const val KEY_TRANSLATE_LANG = "translate_target_lang"
        private const val KEY_CUSTOM_TRANSLATE_URL = "custom_translate_url"
        private const val KEY_DOH_PROVIDER = "doh_provider"
        private const val KEY_DOH_CUSTOM_URL = "doh_custom_url"
        private const val KEY_AD_BLOCKING = "ad_blocking"
        private const val KEY_ADBLOCK_ALLOWLIST = "adblock_allowlist"
        @Volatile private var instance: BrowserPrefs? = null
        fun get(context: Context): BrowserPrefs =
            instance ?: synchronized(this) { instance ?: BrowserPrefs(context).also { instance = it } }

        internal fun resetForTest() {
            synchronized(this) { instance = null }
        }
    }
}
