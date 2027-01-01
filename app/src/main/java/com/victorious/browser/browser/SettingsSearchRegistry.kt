package com.victorious.browser.browser

/**
 * Central list of everything the settings search can find.
 *
 * To make a new setting or screen searchable, add ONE [SettingsSearchEntry] to
 * [SettingsSearchRegistry.entries] below. If it opens a new screen or sheet, add
 * that destination to [SettingsDestination] and handle it where the browser opens
 * search results (TabbedBrowserScreen). A unit test fails if an entry points at a
 * destination or fleet tool that does not exist.
 *
 * Pure Kotlin (no Android imports) so matching and ranking are unit-tested on the JVM.
 */
enum class SettingsDestination {
    HISTORY,
    BOOKMARKS,
    FAVORITES,
    SHARE_SAVED,
    READING_LIST,
    PASSWORDS,
    BACKUP_RESTORE,
    DOWNLOADS,
    FIND_IN_PAGE,
    TRANSLATE,
    QUICK_SETTINGS,
    FIRE,
    PRIVACY_DASHBOARD,
    ADBLOCK,
    PRIVACY_SETTINGS,
    SITE_SETTINGS,
    SEARCH_ENGINE,
    DOH,
    FLEET_TOOLS,
    PROXY_HISTORY,
    COOKIE_JAR,
    WEB_STORAGE,
    CONSOLE,
    CLEAR_SITE_DATA,
    INJECT,
    URL_TOOLS,
    LINK_PREVIEW,
    FLEET_PANELS,
    /** Opens the fleet tool named by [SettingsSearchEntry.toolId]. */
    TOOL,
}

/** One searchable setting, screen or tool. */
data class SettingsSearchEntry(
    val id: String,
    val title: String,
    val summary: String,
    val keywords: List<String>,
    val destination: SettingsDestination,
    /** Fleet tool id (see [ToolsCatalog]) when [destination] is [SettingsDestination.TOOL]. */
    val toolId: String? = null,
    /** Row inside the destination sheet to scroll to and pulse, when the sheet supports it. */
    val highlight: String? = null,
    /** Short place label shown under the result, e.g. "Privacy protections". */
    val where: String = "",
)

/** Highlight ids understood by the destination sheets. */
object SettingsHighlight {
    const val PRIVACY_TRACKERS = "privacy.trackers"
    const val PRIVACY_HTTPS = "privacy.https"
    const val PRIVACY_GPC = "privacy.gpc"
    const val PRIVACY_STRIP = "privacy.strip"
    const val PRIVACY_REFERRER = "privacy.referrer"
    const val PRIVACY_COOKIE_POPUPS = "privacy.cookie_popups"
    const val PRIVACY_CLEAR_ON_EXIT = "privacy.clear_on_exit"
    const val PRIVACY_LOCK_PRIVATE = "privacy.lock_private"
    const val PRIVACY_FIREPROOF = "privacy.fireproof"
    const val PRIVACY_EXCEPTIONS = "privacy.exceptions"
    const val PRIVACY_TRACKER_LIST = "privacy.tracker_list"
    const val QUICK_DESKTOP = "quick.desktop"
    const val QUICK_READER = "quick.reader"
    const val QUICK_NIGHT = "quick.night"
    const val QUICK_ADDRESS_BAR = "quick.address_bar"
    const val QUICK_ZOOM = "quick.zoom"
    const val QUICK_SUGGESTIONS = "quick.suggestions"
    const val QUICK_LOCK_PRIVATE = "quick.lock_private"
    const val PASSWORDS_SAVE = "passwords.save"

    val all: Set<String> = setOf(
        PRIVACY_TRACKERS, PRIVACY_HTTPS, PRIVACY_GPC, PRIVACY_STRIP, PRIVACY_REFERRER,
        PRIVACY_COOKIE_POPUPS, PRIVACY_CLEAR_ON_EXIT, PRIVACY_LOCK_PRIVATE, PRIVACY_FIREPROOF,
        PRIVACY_EXCEPTIONS, PRIVACY_TRACKER_LIST,
        QUICK_DESKTOP, QUICK_READER, QUICK_NIGHT, QUICK_ADDRESS_BAR, QUICK_ZOOM,
        QUICK_SUGGESTIONS, QUICK_LOCK_PRIVATE,
        PASSWORDS_SAVE,
    )
}

object SettingsSearchRegistry {
    private fun sheet(
        id: String,
        title: String,
        summary: String,
        destination: SettingsDestination,
        keywords: List<String>,
        highlight: String? = null,
        where: String = "",
    ) = SettingsSearchEntry(id, title, summary, keywords, destination, null, highlight, where)

    private fun tool(toolId: String, keywords: List<String>): SettingsSearchEntry {
        val t = ToolsCatalog.find(toolId)
        return SettingsSearchEntry(
            id = "tool.$toolId",
            title = t?.title ?: toolId,
            summary = t?.blurb ?: "",
            keywords = keywords,
            destination = SettingsDestination.TOOL,
            toolId = toolId,
            where = "Fleet tools",
        )
    }

    val entries: List<SettingsSearchEntry> = listOf(
        // ── Pages and lists ──
        sheet("history", "History", "Pages you visited", SettingsDestination.HISTORY,
            listOf("history", "visited", "recent", "past pages")),
        sheet("bookmarks", "Bookmarks", "Saved pages, folders, import and export", SettingsDestination.BOOKMARKS,
            listOf("bookmark", "bookmarks", "saved pages", "import", "export")),
        sheet("favorites", "Favorites", "Pinned bookmarks", SettingsDestination.FAVORITES,
            listOf("favorites", "favourites", "pins", "pinned", "starred")),
        sheet("share_saved", "Share saved link", "Select one saved page and open Android share", SettingsDestination.SHARE_SAVED,
            listOf("share", "send link", "share bookmark")),
        sheet("reading_list", "Reading list", "Pages saved to read later, with offline copies", SettingsDestination.READING_LIST,
            listOf("reading list", "read later", "offline", "offline pages", "save page", "saved pages")),
        sheet("downloads", "Downloads", "Files you downloaded", SettingsDestination.DOWNLOADS,
            listOf("download", "downloads", "files")),
        sheet("find", "Find in page", "Search for text on the current page", SettingsDestination.FIND_IN_PAGE,
            listOf("find", "find in page", "search page", "text")),
        sheet("translate", "Translate page", "Translate the current page", SettingsDestination.TRANSLATE,
            listOf("translate", "translation", "language")),

        // ── Passwords and backup ──
        sheet("passwords", "Passwords", "Saved logins, add, edit, export", SettingsDestination.PASSWORDS,
            listOf("password", "passwords", "login", "logins", "vault", "credentials", "autofill")),
        sheet("passwords_save", "Offer to save passwords", "Ask to save a login after you sign in", SettingsDestination.PASSWORDS,
            listOf("save password", "save passwords", "remember password", "password prompt"),
            highlight = SettingsHighlight.PASSWORDS_SAVE, where = "Passwords"),
        sheet("backup", "Backup & restore", "Save or restore your data in a password-locked file", SettingsDestination.BACKUP_RESTORE,
            listOf("backup", "back up", "restore", "export", "import", "vbbackup", "transfer")),

        // ── Privacy ──
        sheet("adblock", "Ad blocking", "Block ads and trackers with filter lists", SettingsDestination.ADBLOCK,
            listOf("ads", "ad", "adblock", "ad blocker", "advert", "advertisements", "easylist", "easyprivacy", "filter list", "filters", "trackers", "allowlist")),
        sheet("privacy", "Privacy protections", "Tracker blocking, HTTPS, referrer and more", SettingsDestination.PRIVACY_SETTINGS,
            listOf("privacy", "protection", "protections", "tracking")),
        sheet("privacy_trackers", "Tracker & ad loading protection", "Block known third-party tracker and ad hosts", SettingsDestination.PRIVACY_SETTINGS,
            listOf("trackers", "tracker", "tracking", "block trackers", "ads"),
            highlight = SettingsHighlight.PRIVACY_TRACKERS, where = "Privacy protections"),
        sheet("privacy_https", "Force HTTPS", "Upgrade http pages to https", SettingsDestination.PRIVACY_SETTINGS,
            listOf("https", "https only", "secure", "ssl", "tls", "upgrade"),
            highlight = SettingsHighlight.PRIVACY_HTTPS, where = "Privacy protections"),
        sheet("privacy_gpc", "Global Privacy Control", "Tell sites not to sell or share your data", SettingsDestination.PRIVACY_SETTINGS,
            listOf("gpc", "global privacy control", "do not sell", "privacy signal"),
            highlight = SettingsHighlight.PRIVACY_GPC, where = "Privacy protections"),
        sheet("privacy_strip", "Strip link tracking", "Remove tracking bits like utm_ from links", SettingsDestination.PRIVACY_SETTINGS,
            listOf("utm", "tracking parameters", "fbclid", "gclid", "clean links", "strip"),
            highlight = SettingsHighlight.PRIVACY_STRIP, where = "Privacy protections"),
        sheet("privacy_referrer", "Trim referrer", "Send only the site name to other sites", SettingsDestination.PRIVACY_SETTINGS,
            listOf("referrer", "referer", "referrer policy"),
            highlight = SettingsHighlight.PRIVACY_REFERRER, where = "Privacy protections"),
        sheet("privacy_cookie_popups", "Cookie pop-up protection", "Try to reject or hide cookie banners", SettingsDestination.PRIVACY_SETTINGS,
            listOf("cookie", "cookies", "cookie banner", "consent", "pop-up", "popup", "gdpr"),
            highlight = SettingsHighlight.PRIVACY_COOKIE_POPUPS, where = "Privacy protections"),
        sheet("privacy_clear_exit", "Clear on exit", "Run Fire when the app closes or goes to the background", SettingsDestination.PRIVACY_SETTINGS,
            listOf("clear on exit", "clear on close", "wipe", "auto clear"),
            highlight = SettingsHighlight.PRIVACY_CLEAR_ON_EXIT, where = "Privacy protections"),
        sheet("privacy_lock_private", "Lock private tabs", "Require fingerprint or screen lock for private tabs", SettingsDestination.PRIVACY_SETTINGS,
            listOf("lock", "private", "incognito", "fingerprint", "biometric", "screen lock", "pin"),
            highlight = SettingsHighlight.PRIVACY_LOCK_PRIVATE, where = "Privacy protections"),
        sheet("privacy_fireproof", "Fireproof sites", "Sites that Fire does not clear", SettingsDestination.PRIVACY_SETTINGS,
            listOf("fireproof", "keep site data", "exceptions"),
            highlight = SettingsHighlight.PRIVACY_FIREPROOF, where = "Privacy protections"),
        sheet("privacy_exceptions", "Tracker blocking exceptions", "Sites where tracker blocking is turned off", SettingsDestination.PRIVACY_SETTINGS,
            listOf("allowlist", "whitelist", "exceptions", "trackers"),
            highlight = SettingsHighlight.PRIVACY_EXCEPTIONS, where = "Privacy protections"),
        sheet("privacy_tracker_list", "Tracker list update", "Update the tracker list from your own https link", SettingsDestination.PRIVACY_SETTINGS,
            listOf("tracker list", "update trackers", "blocklist"),
            highlight = SettingsHighlight.PRIVACY_TRACKER_LIST, where = "Privacy protections"),
        sheet("fire", "Fire", "Clear history, cookies and site data", SettingsDestination.FIRE,
            listOf("fire", "clear", "wipe", "erase", "burn", "clear data", "cookies", "history")),
        sheet("privacy_dashboard", "Privacy dashboard", "What was blocked on this page", SettingsDestination.PRIVACY_DASHBOARD,
            listOf("dashboard", "shield", "blocked", "stats", "privacy")),
        sheet("site_settings", "Site settings", "Camera, microphone, location, pop-ups and JavaScript for this site", SettingsDestination.SITE_SETTINGS,
            listOf("site settings", "permissions", "camera", "microphone", "mic", "location", "popups", "pop-ups", "javascript", "js")),

        // ── Search, DNS, look ──
        sheet("search_engine", "Search engine", "Pick the search engine or set your own", SettingsDestination.SEARCH_ENGINE,
            listOf("search engine", "search", "google", "duckduckgo", "bing", "custom search")),
        sheet("search_suggestions", "Search suggestions", "Show live suggestions while typing", SettingsDestination.SEARCH_ENGINE,
            listOf("suggestions", "autocomplete", "search suggestions"),
            highlight = SettingsHighlight.QUICK_SUGGESTIONS, where = "Search engine"),
        sheet("doh", "Encrypted DNS", "DNS-over-HTTPS provider", SettingsDestination.DOH,
            listOf("dns", "doh", "dns-over-https", "encrypted dns", "resolver", "cloudflare", "quad9")),
        sheet("quick_settings", "Display & page settings", "Desktop site, reader, night mode, address bar, text size", SettingsDestination.QUICK_SETTINGS,
            listOf("display", "appearance", "look", "page settings")),
        sheet("desktop_site", "Desktop site", "Ask sites for their desktop version", SettingsDestination.QUICK_SETTINGS,
            listOf("desktop", "desktop mode", "user agent", "mobile"),
            highlight = SettingsHighlight.QUICK_DESKTOP, where = "Display & page settings"),
        sheet("reader_mode", "Reader mode", "Show a clean reading view of an article", SettingsDestination.QUICK_SETTINGS,
            listOf("reader", "reader mode", "reading view", "article"),
            highlight = SettingsHighlight.QUICK_READER, where = "Display & page settings"),
        sheet("night_mode", "Night mode", "Darken web pages", SettingsDestination.QUICK_SETTINGS,
            listOf("night", "dark", "dark mode", "night mode", "theme"),
            highlight = SettingsHighlight.QUICK_NIGHT, where = "Display & page settings"),
        sheet("address_bar", "Address bar position", "Put the address bar at the top or bottom", SettingsDestination.QUICK_SETTINGS,
            listOf("address bar", "bottom bar", "toolbar", "url bar", "omnibox"),
            highlight = SettingsHighlight.QUICK_ADDRESS_BAR, where = "Display & page settings"),
        sheet("text_zoom", "Text size", "Make page text bigger or smaller", SettingsDestination.QUICK_SETTINGS,
            listOf("zoom", "text size", "font size", "bigger text", "smaller text"),
            highlight = SettingsHighlight.QUICK_ZOOM, where = "Display & page settings"),

        // ── Recon tools in the browser ──
        sheet("fleet_tools", "Fleet tools", "All fleet tools in one list", SettingsDestination.FLEET_TOOLS,
            listOf("tools", "fleet tools", "menu")),
        sheet("proxy_history", "Proxy history", "HTTP history from the intercepting proxy", SettingsDestination.PROXY_HISTORY,
            listOf("proxy", "http history", "intercept", "mitm", "traffic", "requests", "har")),
        sheet("cookie_jar", "Cookie jar", "See and manage cookies for this site", SettingsDestination.COOKIE_JAR,
            listOf("cookie", "cookies", "cookie jar", "session")),
        sheet("web_storage", "Web storage", "Local storage and session storage for this site", SettingsDestination.WEB_STORAGE,
            listOf("storage", "local storage", "localstorage", "session storage", "web storage")),
        sheet("console", "Console", "JavaScript console messages and errors", SettingsDestination.CONSOLE,
            listOf("console", "logs", "errors", "javascript")),
        sheet("clear_site_data", "Clear site data", "Clear cookies and storage for this site", SettingsDestination.CLEAR_SITE_DATA,
            listOf("clear site data", "site data", "cookies", "cache")),
        sheet("inject", "Inject JS / HTML", "Run your own JavaScript or HTML on the page", SettingsDestination.INJECT,
            listOf("inject", "javascript", "html", "script")),
        sheet("url_tools", "URL tools", "Decode, shorten and scan links", SettingsDestination.URL_TOOLS,
            listOf("url", "url tools", "decode", "shortener", "scan url")),
        sheet("link_preview", "Link preview & embed recon", "Preview a link and see its embed details", SettingsDestination.LINK_PREVIEW,
            listOf("preview", "embed", "link preview", "metadata")),
        sheet("fleet_panels", "Fleet panels", "Switch between fleet panel pages", SettingsDestination.FLEET_PANELS,
            listOf("panels", "fleet panels", "switcher", "dashboards")),

        // ── Fleet tools (ToolsCatalog) ──
        tool("panels", listOf("panels", "dashboards", "fleet home")),
        tool("home", listOf("home", "start page", "quick links")),
        tool("sandboxes", listOf("sandbox", "sandboxes", "profiles", "isolated")),
        tool("extensions", listOf("userscripts", "userscript", "scripts", "extensions", "tampermonkey", "greasemonkey")),
        tool("scripts", listOf("user scripts", "scripts", "userscripts")),
        tool("network", listOf("proxy", "http history", "intercept", "repeater", "mitm", "traffic")),
        tool("recon", listOf("recon", "encoder", "decode", "hash", "base64", "url tools")),
        tool("linkcheck", listOf("check link", "link checker", "safe link", "phishing", "redirects")),
        tool("lookup", listOf("lookup", "reverse lookup", "phone", "email", "ip", "address")),
        tool("research", listOf("deep research", "osint", "dorks", "username", "reverse image")),
        tool("osint", listOf("osint", "sources", "dorks", "fingerprint")),
        tool("antiphish", listOf("anti-phish", "antiphish", "phishing", "warnings")),
        tool("scanner", listOf("scanner", "vulnerability", "scan")),
        tool("fuzz", listOf("fuzz", "fuzzing", "brute force", "templates", "directories")),
        tool("msf", listOf("metasploit", "msf", "rpc", "console")),
        tool("netid", listOf("net id", "spoof", "user agent", "mac", "geo", "identity", "fingerprint")),
        tool("wireguard", listOf("wireguard", "vpn", "tunnel")),
        tool("headscale", listOf("headscale", "tailscale", "mesh", "control plane")),
        tool("victorlinux", listOf("victorlinux", "victorlinux pc", "pc", "computer", "desktop", "gateway")),
        tool("fleet", listOf("fleet control", "bridge", "controller", "droidcommand")),
        tool("certs", listOf("certificates", "certificate", "ca", "cert", "ssl", "tls")),
        tool("evidence", listOf("evidence", "screenshots", "captures")),
        tool("export", listOf("export", "findings", "fleet export")),
        tool("help", listOf("help", "manual", "guide", "about")),
    )

    fun find(id: String): SettingsSearchEntry? = entries.firstOrNull { it.id == id }
}
