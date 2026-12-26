package com.victorious.browser.browser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    companion object {
        internal const val PREFS_NAME = "browser_prefs"
        private const val KEY_ENGINE = "search_engine"
        private const val KEY_TEXT_ZOOM = "text_zoom"
        private const val KEY_CUSTOM_SEARCH = "custom_search_template"
        private const val KEY_DESKTOP_SITE = "desktop_site"
        private const val KEY_BOTTOM_ADDRESS_BAR = "bottom_address_bar"
        private const val KEY_LOCK_PRIVATE_TABS = "lock_private_tabs"
        private const val KEY_SEARCH_SUGGESTIONS = "search_suggestions"
        @Volatile private var instance: BrowserPrefs? = null
        fun get(context: Context): BrowserPrefs =
            instance ?: synchronized(this) { instance ?: BrowserPrefs(context).also { instance = it } }

        internal fun resetForTest() {
            synchronized(this) { instance = null }
        }
    }
}
