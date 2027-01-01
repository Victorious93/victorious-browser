package com.victorious.browser.browser

import com.victorious.browser.bridge.BrowserPageBridge
import com.victorious.browser.bridge.WebViewPageController

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.victorious.browser.evidence.EvidenceStore
import com.victorious.browser.evidence.WebViewCapture
import android.widget.FrameLayout
import android.widget.Toast

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.victorious.browser.linkembed.FullscreenSession
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberUpdatedState
import androidx.fragment.app.FragmentActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.viewinterop.AndroidView
import com.victorious.browser.inject.InjectionDialog
import com.victorious.browser.reader.ReaderModeController
import com.victorious.browser.urltools.UrlToolsDialog
import com.victorious.browser.userscript.UserScriptInjector
import com.victorious.browser.userscript.UserScriptStore
import com.victorious.browser.webext.ExtensionEngine
import com.victorious.browser.webext.ExtensionStore
import com.victorious.browser.netid.NetIdSettings
import com.victorious.browser.netid.SpoofInjector
import com.victorious.browser.panels.MeshBlockReason
import com.victorious.browser.panels.MeshOpenDecision
import com.victorious.browser.panels.MeshReachability
import com.victorious.browser.panels.Panel
import com.victorious.browser.panels.PanelStore
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.antiphish.AntiPhishController
import com.victorious.browser.antiphish.AntiPhishWarningBanner
import kotlinx.coroutines.launch
import android.net.http.SslCertificate
import android.os.Handler
import android.os.Looper
import android.webkit.URLUtil
import androidx.compose.ui.focus.onFocusChanged
import com.victorious.browser.inspect.CaptureLookup
import com.victorious.browser.inspect.CaptureStore
import com.victorious.browser.inspect.CapturedExchange
import com.victorious.browser.inspect.LocalProxyService
import com.victorious.browser.sandbox.SandboxManager
import java.net.URI
import com.victorious.browser.browser.privacy.Bangs
import com.victorious.browser.browser.privacy.FireBurner
import com.victorious.browser.browser.privacy.FireOptions
import com.victorious.browser.browser.privacy.FireScope
import com.victorious.browser.browser.privacy.FireSheet
import com.victorious.browser.browser.privacy.PrivacyDashboardSheet
import com.victorious.browser.browser.privacy.PrivacyInjector
import com.victorious.browser.browser.privacy.PrivacySettings
import com.victorious.browser.browser.privacy.AdblockSafety
import com.victorious.browser.browser.privacy.AdblockSheet
import com.victorious.browser.browser.privacy.ElementPickerBar
import com.victorious.browser.browser.privacy.ElementPickerController
import com.victorious.browser.browser.privacy.HostUtil
import com.victorious.browser.browser.privacy.MyRulesLogic
import com.victorious.browser.browser.privacy.MyRulesStore
import com.victorious.browser.browser.privacy.PrivacySettingsSheet
import com.victorious.browser.browser.privacy.PrivacyShieldIcon
import com.victorious.browser.browser.privacy.PrivacyStats

// Fresh tabs show the neon new-tab page (Compose), not example.com.
private const val HOME_URL = NEW_TAB_URL

/**
 * Multi-tab browsing host.
 *
 * WebView-state preservation: each tab keeps its OWN live [WebView] instance,
 * held in a composable-scoped map keyed by tab id. Switching tabs detaches the
 * previous WebView from the container and attaches the selected one — the
 * instances are never destroyed on switch, so each tab's full in-memory state
 * (DOM, scroll, JS heap, and WebBackForwardList) is preserved exactly. WebViews
 * are destroyed only when their tab is closed or the screen leaves composition.
 * (This is the most faithful approach; the saveState/restoreState Bundle route is
 * lossy — it drops JS heap and often the full back/forward list — so it is used
 * only as a fallback by other hosts, not here.)
 *
 * All tabs share the one process-wide WebView proxy override that
 * [LocalProxyService] installs via androidx.webkit ProxyController, so every tab
 * routes through the localhost inspector just like the single-tab screen did.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabbedBrowserScreen(
    tabStore: TabStore,
    modifier: Modifier = Modifier,
    onOpenNetwork: () -> Unit = {},
    onOpenScripts: () -> Unit = {},
    onOpenExtensions: () -> Unit = {},
    onOpenTool: ((String) -> Unit)? = null,
    onOpenAntiPhish: (() -> Unit)? = null,
    onSendToRepeater: (CapturedExchange?) -> Unit = {},
    /** Links shared into the app (ACTION_SEND): one → preview sheet, several → picker. */
    externalPreviewUrls: List<String>? = null,
    onExternalPreviewConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val tabs by tabStore.tabs.collectAsState()
    val activeId by tabStore.activeTabId.collectAsState()

    // Live WebView instances + per-tab transient UI state (kept out of TabStore so
    // the store stays pure/testable).
    val webViews = remember { mutableStateMapOf<String, WebView>() }
    val favicons = remember { mutableStateMapOf<String, Bitmap?>() }
    val progressMap = remember { mutableStateMapOf<String, Int>() }
    val loadingMap = remember { mutableStateMapOf<String, Boolean>() }

    // Seeded from the persisted global "Desktop site" toggle so it survives restarts.
    var desktopUa by remember { mutableStateOf(BrowserPrefs.get(appContext).desktopSite.value) }
    var urlBarText by remember { mutableStateOf("") }

    // Parity with single-tab BrowserScreen: Night (global setting, applied to every
    // tab's WebView), Reader (per-tab), URL tools + Inject (act on the active tab).
    val nightSettings = NightModeSettings.get(appContext)
    val nightMode by nightSettings.enabled.collectAsState()
    val extStore = remember { ExtensionStore.get(appContext) }
    val pausedHosts by extStore.pausedHosts.collectAsState()
    val installedUserscripts by extStore.extensions.collectAsState()
    val readerTabs = remember { ReaderTabState() }
    var readerVersion by remember { mutableStateOf(0) }
    var showUrlTools by remember { mutableStateOf(false) }
    var showInject by remember { mutableStateOf(false) }

    val antiPhish = remember { AntiPhishController.get(appContext) }
    val phishResult by antiPhish.lastResult.collectAsState()
    val phishBanner by antiPhish.bannerVisible.collectAsState()

    val panelStore = remember { PanelStore.get(context) }
    val panels by panelStore.panels.collectAsState()
    var showSwitcher by remember { mutableStateOf(false) }

    // Regular-browser chrome: bookmarks, overflow menu, find-in-page.
    val bookmarkStore = remember { BookmarkStore.get(appContext) }
    val bookmarks by bookmarkStore.bookmarks.collectAsState()
    val passwordStore = remember { PasswordStore.get(appContext) }
    val savedCredentials by passwordStore.credentials.collectAsState()
    val neverSaveOrigins by passwordStore.neverSaveOrigins.collectAsState()
    val savePasswordsEnabled by passwordStore.savePasswordsEnabled.collectAsState()
    var showPasswords by remember { mutableStateOf(false) }
    var showBackupRestore by remember { mutableStateOf(false) }
    var pendingSaveProposal by remember { mutableStateOf<SavePromptProposal?>(null) }
    var showFillPicker by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var showHomeShare by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findMatches by remember { mutableStateOf(0) }
    var findOrdinal by remember { mutableStateOf(0) }

    // Mesh gating (same contract as FleetPanelScreen).
    // History, downloads, search engine, long-press menu, recon chrome.
    val historyStore = remember { HistoryStore.get(appContext) }
    val history by historyStore.entries.collectAsState()
    val downloadStore = remember { DownloadStore.get(appContext) }
    val downloads by downloadStore.records.collectAsState()
    val browserPrefs = remember { BrowserPrefs.get(appContext) }
    val searchEngine by browserPrefs.searchEngine.collectAsState()
    val customSearchTemplate by browserPrefs.customSearchTemplate.collectAsState()
    val textZoom by browserPrefs.textZoom.collectAsState()
    val bottomAddressBar by browserPrefs.bottomAddressBar.collectAsState()
    val lockPrivateTabs by browserPrefs.lockPrivateTabs.collectAsState()
    val searchSuggestionsEnabled by browserPrefs.searchSuggestions.collectAsState()
    var showQrScanner by remember { mutableStateOf(false) }
    val translateTargetLang by browserPrefs.translateTargetLang.collectAsState()
    val customTranslateUrl by browserPrefs.customTranslateUrl.collectAsState()
    val dohProvider by browserPrefs.dohProvider.collectAsState()
    val dohCustomUrl by browserPrefs.dohCustomUrl.collectAsState()
    var activePdfSource by remember { mutableStateOf<PdfSource?>(null) }
    var pendingPdfDownload by remember { mutableStateOf<Triple<String, String?, String?>?>(null) }
    var showTranslateDialog by remember { mutableStateOf(false) }
    var showDohDialog by remember { mutableStateOf(false) }

    val pdfPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = PdfViewerLogic.safeFileName(uri.lastPathSegment, fallback = "document.pdf")
            activePdfSource = PdfSource.LocalUri(uri = uri, displayName = name)
        }
    }
    val privateUnlocked by PrivateTabLockManager.unlocked.collectAsState()
    val privateLockError by PrivateTabLockManager.lastError.collectAsState()
    val groups by tabStore.groups.collectAsState()
    var pullRefreshing by remember { mutableStateOf(false) }
    val recentlyClosed by tabStore.recentlyClosed.collectAsState()
    val proxyOn by LocalProxyService.isRunning.collectAsState()
    var showHistory by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    // Download file scan.
    val downloadScanner = remember { com.victorious.browser.filescan.DownloadScanner.get(appContext) }
    val scanSettings = remember { com.victorious.browser.filescan.DownloadScanSettings.get(appContext) }
    val scanResultsVersion by com.victorious.browser.filescan.DownloadScanner.version.collectAsState()
    var scanSheetOpen by remember { mutableStateOf(false) }
    var scanRunning by remember { mutableStateOf(false) }
    var scanShown by remember { mutableStateOf<com.victorious.browser.filescan.StoredScan?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanTargetDownload by remember { mutableStateOf<DownloadRecord?>(null) }
    var scanTargetUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var showTabSwitcher by remember { mutableStateOf(false) }
    var showEngineDialog by remember { mutableStateOf(false) }
    var showCertInfo by remember { mutableStateOf(false) }
    var menuRecon by remember { mutableStateOf(false) }
    var linkMenu by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    // Image src of the last long-pressed image (for "Reverse image search"); null for plain links.
    var longPressImage by remember { mutableStateOf<String?>(null) }
    // Link preview / embed recon / copy-as-embed sheet target (null = closed).
    var previewUrl by remember { mutableStateOf<String?>(null) }
    var showTools by remember { mutableStateOf(false) }
    // Settings search (⋮ → Search settings, or the search box at the top of Fleet tools).
    var showSettingsSearch by remember { mutableStateOf(false) }
    var showQuickSettings by remember { mutableStateOf(false) }
    var settingsHighlight by remember { mutableStateOf<String?>(null) }
    // Several links shared at once: picker list (stays until dismissed; hidden while a preview is open).
    var sharedPick by remember { mutableStateOf<List<String>?>(null) }
    var urlFocused by remember { mutableStateOf(false) }
    // Per-tab TLS certificate as reported by WebView (null for http / not loaded).
    val certs = remember { mutableStateMapOf<String, SslCertificate?>() }
    val consoleLogs = remember { mutableStateMapOf<String, List<ConsoleEntry>>() }
    val sessionStore = remember { TabSessionStore.get(appContext) }

    var showCookies by remember { mutableStateOf(false) }
    var cookieRows by remember { mutableStateOf<List<CookieJarLogic.JarCookie>>(emptyList()) }
    var showStorage by remember { mutableStateOf(false) }
    var storageDump by remember { mutableStateOf<StorageInspector.Dump?>(null) }
    var storageLoading by remember { mutableStateOf(false) }
    var showConsole by remember { mutableStateOf(false) }
    var showClearSite by remember { mutableStateOf(false) }

    // Privacy protections (all toggles default OFF) + Fire.
    val privacy = remember { PrivacySettings.get(appContext) }
    val privacyBlocking by privacy.blockTrackers.collectAsState()
    val fireproofHosts by privacy.fireproof.collectAsState()
    val privacyPages by PrivacyStats.pages.collectAsState()
    val sessionBlocked by PrivacyStats.sessionBlocked.collectAsState()
    val sessionAdBlocked by PrivacyStats.sessionAdBlocked.collectAsState()
    val adBlocking by browserPrefs.adBlocking.collectAsState()
    val adblockAllowlist by browserPrefs.adblockAllowlist.collectAsState()
    var showDashboard by remember { mutableStateOf(false) }
    var showFire by remember { mutableStateOf(false) }
    var showPrivacySettings by remember { mutableStateOf(false) }
    var showAdblockSheet by remember { mutableStateOf(false) }
    // Element picker (tap-to-hide).
    val elementPicker = remember { ElementPickerController(appContext) }
    var pickerActive by remember { mutableStateOf(false) }
    var pickerSelector by remember { mutableStateOf<String?>(null) }
    var pickerPreviewing by remember { mutableStateOf(false) }

    // Reading list + offline pages.
    val readingListStore = remember { ReadingListStore.get(appContext) }
    val readingList by readingListStore.items.collectAsState()
    val saveOfflineToo by readingListStore.saveOfflineToo.collectAsState()
    var showReadingList by remember { mutableStateOf(false) }
    // Page screenshots (⋮ → Screenshot): choice, progress, preview, private-tab confirm.
    var showScreenshotChoice by remember { mutableStateOf(false) }
    var screenshotProgress by remember { mutableStateOf<Float?>(null) }
    var screenshotJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var screenshotPreview by remember { mutableStateOf<com.victorious.browser.screenshot.ScreenshotPreview?>(null) }
    var screenshotPrivateAction by remember { mutableStateOf<String?>(null) }
    var screenshotPendingLegacySave by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var readingStorageBytes by remember { mutableStateOf(0L) }
    var offlineViewVersion by remember { mutableStateOf(0) }
    // tabId -> (original page URL, file:// URL of the saved copy) while a tab shows an offline copy.
    val offlineViews = remember { mutableStateMapOf<String, Pair<String, String>>() }

    // Round 1 "sites just work": uploads, fullscreen, external schemes, site perms, pop-ups, crash recovery.
    val activity = context as? Activity
    val sitePerms = remember { SitePermissionStore.get(appContext) }
    val sitePermMap by sitePerms.sites.collectAsState()
    var showSiteSettings by remember { mutableStateOf(false) }
    var filePathCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val pickOneFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        filePathCallback?.onReceiveValue(uri?.let { arrayOf(it) })
        filePathCallback = null
    }
    val pickManyFiles = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        filePathCallback?.onReceiveValue(uris.takeIf { it.isNotEmpty() }?.toTypedArray())
        filePathCallback = null
    }
    val requestRuntimePerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { /* continued by pending prompt */ }
    val fullscreenSession = remember {
        FullscreenSession<View, WebChromeClient.CustomViewCallback> { cb -> cb.onCustomViewHidden() }
    }
    var fullscreenView by remember { mutableStateOf<View?>(null) }
    var pendingSitePrompt by remember { mutableStateOf<PendingSitePrompt?>(null) }
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
    var popupBlockedHost by remember { mutableStateOf<String?>(null) }
    var showPopupBlockedDialog by remember { mutableStateOf(false) }
    val allowOncePopups = remember { mutableStateOf(setOf<String>()) }
    // Private-tab grants: never persisted. Keyed by host → permission → decision.
    val privateGrants = remember { mutableStateMapOf<String, MutableMap<SitePermission, PermissionDecision>>() }
    // Renderer-crash recovery: tab id → user-facing message. WebView for that tab is destroyed.
    val crashedTabs = remember { mutableStateMapOf<String, String>() }

    var meshChecking by remember { mutableStateOf(false) }
    var meshBlock by remember { mutableStateOf<MeshOpenDecision.Blocked?>(null) }
    var pendingMeshPanel by remember { mutableStateOf<Panel?>(null) }
    var pendingMeshNewTab by remember { mutableStateOf(true) }

    // Ensure there is always at least one tab while this screen is shown.
    LaunchedEffect(tabs.isEmpty()) {
        if (tabStore.count == 0) tabStore.openTab(HOME_URL)
    }

    // Persist non-private tabs and tab groups so a process kill restores URLs & groups.
    LaunchedEffect(tabs, activeId, groups) {
        sessionStore.save(tabs, activeId, groups)
    }

    LaunchedEffect(lockPrivateTabs) {
        PrivateTabLockManager.setEnabled(lockPrivateTabs)
    }

    val activeTab = tabs.firstOrNull { it.id == activeId }

    // Leaving the page (navigation, reload to another address, or switching tabs) ends picking and removes the picker script.
    val pickerWatchUrl = activeTab?.url
    LaunchedEffect(pickerWatchUrl, activeId) {
        if (pickerActive && (elementPicker.activeTabId != activeId || pickerWatchUrl != elementPicker.sessionUrl)) {
            elementPicker.stop()
            pickerActive = false
            pickerSelector = null
            pickerPreviewing = false
        }
    }

    // Links shared into the app (ACTION_SEND) open the preview sheet.
    LaunchedEffect(externalPreviewUrls) {
        val urls = externalPreviewUrls ?: return@LaunchedEffect
        when (val a = com.victorious.browser.linkembed.SharedLinks.actionFor(urls)) {
            is com.victorious.browser.linkembed.SharedLinks.ShareAction.PreviewOne -> { sharedPick = null; previewUrl = a.url }
            is com.victorious.browser.linkembed.SharedLinks.ShareAction.Pick -> { previewUrl = null; sharedPick = a.urls }
            com.victorious.browser.linkembed.SharedLinks.ShareAction.NoLinks -> Unit
        }
        onExternalPreviewConsumed()
    }

    // Keep the URL bar in sync with the active tab (follows navigation, like the
    // single-tab screen did).
    fun displayUrl(url: String?): String = if (isNewTabUrl(url)) "" else (url ?: "")
    LaunchedEffect(activeId, activeTab?.url) {
        if (!urlFocused) urlBarText = displayUrl(activeTab?.url)
    }
    LaunchedEffect(activeId) {
        // Switching tabs always shows the new tab's URL (blank on the new-tab page).
        urlBarText = displayUrl(activeTab?.url)
    }

    fun startDownloadImpl(url: String, ua: String?, disposition: String?, mime: String?, fromPrivateTab: Boolean = activeTab?.incognito == true) {
        if (!URLUtil.isNetworkUrl(url)) {
            Toast.makeText(appContext, "Can't download this link type (only http/https)", Toast.LENGTH_SHORT).show()
            return
        }
        val idsBefore = downloadStore.records.value.map { it.downloadId }.toSet()
        runCatching { downloadStore.enqueue(url, ua, disposition, mime) }
            .onSuccess {
                if (fromPrivateTab) {
                    downloadStore.records.value.firstOrNull { it.downloadId !in idsBefore }?.let {
                        com.victorious.browser.filescan.DownloadScanner.get(appContext).markPrivateDownload(it.downloadId)
                    }
                }
            }
            .onSuccess { Toast.makeText(appContext, "Downloading $it", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(appContext, "Download failed: ${it.message}", Toast.LENGTH_SHORT).show() }
    }

    /**
     * Scans one file. [manual] true when the user tapped Scan: online fingerprint checks may run
     * (if turned on) even for private-tab downloads. Automatic scans of private-tab downloads
     * never go online.
     */
    fun runFileScan(download: DownloadRecord?, uri: android.net.Uri?, manual: Boolean, showSheet: Boolean) {
        val target = uri ?: download?.let { downloadScanner.downloadUri(it.downloadId) }
        scanTargetDownload = download
        scanTargetUri = target
        if (showSheet) {
            scanSheetOpen = true
            scanShown = null
            scanError = null
        }
        if (target == null) {
            scanError = "File not available"
            scanRunning = false
            return
        }
        val name = download?.fileName ?: downloadScanner.displayName(target)
        val privateDl = download != null && downloadScanner.isPrivateDownload(download.downloadId)
        val allowOnline = manual || !privateDl
        val note = if (!allowOnline) "Online fingerprint checks were skipped because this download came from a private tab. Tap Scan to check online." else null
        scanRunning = true
        scope.launch {
            val outcome = runCatching { downloadScanner.scan(target, name, allowOnline, note) }
            scanRunning = false
            outcome.onSuccess { (_, result) ->
                val stored = com.victorious.browser.filescan.StoredScan(
                    key = download?.let { com.victorious.browser.filescan.DownloadScanner.downloadKey(it.downloadId) } ?: ("uri:" + target.toString()),
                    fileName = name,
                    sha256 = result.let { outcome.getOrThrow().first.sha256 },
                    sizeBytes = outcome.getOrThrow().first.sizeBytes,
                    verdict = result.verdict,
                    summary = result.summary,
                    findings = result.findings,
                    apk = outcome.getOrThrow().first.apk,
                    scannedAt = System.currentTimeMillis(),
                    downloadId = download?.downloadId,
                    fileUri = target.toString(),
                )
                downloadScanner.save(stored)
                if (showSheet || scanSheetOpen && scanTargetUri == target) scanShown = stored
                if (!manual) com.victorious.browser.filescan.ScanNotifier.warn(appContext, stored)
            }.onFailure {
                if (showSheet) scanError = "Couldn't read this file: " + (it.message ?: "unknown error")
            }
        }
    }

    val scanFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            showDownloads = false
            runFileScan(null, uri, manual = true, showSheet = true)
        }
    }

    // Automatic local scan when a browser download finishes (while the browser is open).
    val autoScanEnabled by scanSettings.autoScan.collectAsState()
    LaunchedEffect(autoScanEnabled) {
        val attempted = HashSet<Long>()
        while (true) {
            if (autoScanEnabled) {
                downloadStore.records.value.forEach { r ->
                    if (r.downloadId !in attempted &&
                        downloadStore.status(r.downloadId).state == DownloadState.DONE &&
                        downloadScanner.find(com.victorious.browser.filescan.DownloadScanner.downloadKey(r.downloadId)) == null
                    ) {
                        attempted.add(r.downloadId)
                        runFileScan(r, null, manual = false, showSheet = false)
                    }
                }
            }
            delay(3000)
        }
    }

    fun appendConsole(tabId: String, level: String, message: String, source: String, line: Int) {
        val next = ConsoleLog.append(
            consoleLogs[tabId].orEmpty(),
            ConsoleEntry(level, message, source, line, System.currentTimeMillis()),
        )
        consoleLogs[tabId] = next
    }

    fun refreshCookies() {
        val url = tabStore.activeTab()?.url?.takeIf { it.isNotBlank() } ?: urlBarText
        cookieRows = BrowserRecon.cookiesForUrl(activeId?.let { webViews[it] }, url)
    }

    fun refreshStorage() {
        val wv = activeId?.let { webViews[it] }
        if (wv == null) {
            storageDump = StorageInspector.Dump("", emptyList(), emptyList(), error = "No active page")
            return
        }
        storageLoading = true
        wv.evaluateJavascript(StorageInspector.dumpScript()) { raw ->
            storageDump = StorageInspector.parseDump(raw)
            storageLoading = false
        }
    }

    fun evalStorage(script: String, thenRefresh: Boolean = true) {
        val wv = activeId?.let { webViews[it] } ?: return
        wv.evaluateJavascript(script) {
            if (thenRefresh) refreshStorage()
        }
    }


    fun hostDecision(host: String?, perm: SitePermission, isPrivate: Boolean): PermissionDecision {
        if (host == null) return PermissionDecision.ASK
        return if (isPrivate) privateGrants[host]?.get(perm) ?: PermissionDecision.ASK
        else sitePerms.decision(host, perm)
    }

    fun setHostDecision(host: String, perm: SitePermission, decision: PermissionDecision, isPrivate: Boolean) {
        if (isPrivate) {
            val map = privateGrants.getOrPut(host) { mutableMapOf() }
            if (decision == PermissionDecision.ASK) map.remove(perm) else map[perm] = decision
            if (map.isEmpty()) privateGrants.remove(host)
        } else {
            sitePerms.set(host, perm, decision)
        }
    }

    fun applyJsForHost(wv: WebView, host: String?, isPrivate: Boolean) {
        val decision = SitePermissionLogic.effective(
            SitePermission.JAVASCRIPT,
            hostDecision(host, SitePermission.JAVASCRIPT, isPrivate),
        )
        wv.settings.javaScriptEnabled = decision != PermissionDecision.BLOCK
    }

    fun handleExternalUri(url: String): Boolean {
        when (val d = ExternalScheme.route(url)) {
            ExternalScheme.Decision.InApp -> return false
            is ExternalScheme.Decision.Blocked -> {
                Toast.makeText(appContext, d.reason, Toast.LENGTH_SHORT).show()
                return true
            }
            is ExternalScheme.Decision.External -> {
                when (val r = ExternalLaunch.launch(context, url)) {
                    ExternalLaunch.Result.Launched -> Unit
                    ExternalLaunch.Result.Failed ->
                        Toast.makeText(appContext, "No app can open this link", Toast.LENGTH_SHORT).show()
                    is ExternalLaunch.Result.Fallback -> {
                        val id = activeId
                        if (id != null) {
                            webViews[id]?.let { VictoriousWebViewClient.privacyLoad(it, r.url, id, privacy) }
                                ?: run { tabStore.updateUrl(id, r.url) }
                        } else {
                            tabStore.openTab(r.url)
                        }
                    }
                }
                return true
            }
            is ExternalScheme.Decision.Confirm -> {
                pendingExternalUrl = url
                return true
            }
        }
    }

    fun handleFileChooser(
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams?,
    ): Boolean {
        // Cancel any previous outstanding picker first (WebView contract).
        filePathCallback?.onReceiveValue(null)
        filePathCallback = callback
        val req = FileChooserLogic.interpret(
            params?.acceptTypes,
            params?.mode ?: 0,
            params?.isCaptureEnabled == true,
        )
        return try {
            if (req.allowMultiple) pickManyFiles.launch(req.mimeType) else pickOneFile.launch(req.mimeType)
            true
        } catch (t: Throwable) {
            filePathCallback = null
            callback?.onReceiveValue(null)
            Toast.makeText(appContext, "Can't open file picker: ${t.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun enterFullscreen(view: View?, callback: WebChromeClient.CustomViewCallback?) {
        if (view == null || callback == null) {
            callback?.onCustomViewHidden()
            return
        }
        if (!fullscreenSession.enter(view, callback)) return
        fullscreenView = view
        activity?.let { SitesJustWork.enterImmersive(it) }
    }

    fun exitFullscreen(fromPage: Boolean = false) {
        if (fromPage) fullscreenSession.onHiddenByPage() else fullscreenSession.exit()
        fullscreenView = null
        activity?.let { SitesJustWork.exitImmersive(it) }
    }

    fun handlePermissionRequest(request: PermissionRequest?) {
        if (request == null) return
        val host = SitePermissionLogic.hostKey(request.origin?.toString())
            ?: run { request.deny(); return }
        val isPrivate = tabStore.activeTab()?.incognito == true
        val resolved = SitesJustWork.resolvePermissionRequest(
            host = host,
            resources = request.resources,
            isPrivate = isPrivate,
            persisted = { sitePerms.decision(host, it) },
            transient = { privateGrants[host]?.get(it) ?: PermissionDecision.ASK },
        )
        if (resolved != null) {
            if (resolved.isEmpty()) request.deny() else request.grant(resolved)
            return
        }
        val asked = SitePermissionLogic.permissionsForResources(request.resources).toList()
        // Need Android runtime perms before we can grant.
        val needed = SitesJustWork.androidPermissionsFor(asked)
        if (activity != null && needed.isNotEmpty() && !SitesJustWork.hasAll(activity, needed)) {
            requestRuntimePerms.launch(needed)
        }
        pendingSitePrompt = PendingSitePrompt.Media(host, asked, request, isPrivate)
    }

    fun handleGeoPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
        if (callback == null) return
        val host = SitePermissionLogic.hostKey(origin) ?: run {
            callback.invoke(origin, false, false); return
        }
        val isPrivate = tabStore.activeTab()?.incognito == true
        when (SitesJustWork.resolveGeo(
            host, isPrivate,
            persisted = { sitePerms.decision(host, it) },
            transient = { privateGrants[host]?.get(it) ?: PermissionDecision.ASK },
        )) {
            true -> callback.invoke(origin, true, false)
            false -> callback.invoke(origin, false, false)
            null -> {
                val needed = SitesJustWork.androidPermissionsFor(listOf(SitePermission.LOCATION))
                if (activity != null && !SitesJustWork.hasAll(activity, needed)) {
                    requestRuntimePerms.launch(needed)
                }
                pendingSitePrompt = PendingSitePrompt.Geo(host, origin, callback, isPrivate)
            }
        }
    }

    fun handleRenderGone(tabId: String, crashed: Boolean) {
        // Destroy the dead WebView; keep the tab metadata so the user can Reload.
        webViews.remove(tabId)?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            runCatching { wv.destroy() }
        }
        favicons.remove(tabId); progressMap.remove(tabId); loadingMap.remove(tabId); certs.remove(tabId)
        crashedTabs[tabId] = RenderGoneLogic.message(crashed)
    }


    // Mutable so buildWebView (which needs the callback) and the implementation
    // (which needs buildWebView) can close over each other.
    var handleCreateWindow: (Boolean, Message?) -> Boolean = { _, _ -> false }

    fun buildWebView(tabId: String, initialUrl: String): WebView =
        WebView(appContext).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            val privateTab = tabStore.get(tabId)?.incognito == true
            if (privateTab) SandboxManager.applyToNewWebView(this, INCOGNITO_PROFILE)
            applyVictoriousWebSettings(this, desktopUa, textZoom)
            applyNightMode(this, nightMode)
            // Document-start user scripts, per tab (same as BrowserScreen). The
            // onPageStarted fallback in VictoriousWebViewClient covers the rest.
            UserScriptInjector.installAll(this, UserScriptStore.get(appContext).scripts.value)
            ExtensionEngine.attach(this, privateTab)
            if (!privateTab) {
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onCredentialsSubmitted(pageUrl: String?, username: String?, password: String?) {
                            val pw = password.orEmpty()
                            if (pw.isEmpty()) return
                            post {
                                val tab = tabStore.get(tabId) ?: return@post
                                if (tab.incognito) return@post
                                val activeOrigin = PasswordOriginPolicy.normalizeOrigin(tab.url)
                                val submittedOrigin = PasswordOriginPolicy.normalizeOrigin(pageUrl)
                                if (activeOrigin == null || activeOrigin != submittedOrigin) return@post
                                val proposal = passwordStore.shouldOfferSave(
                                    url = pageUrl,
                                    username = username.orEmpty(),
                                    password = pw,
                                    isPrivateTab = false,
                                )
                                if (proposal != null) {
                                    pendingSaveProposal = proposal
                                }
                            }
                        }
                    },
                    PasswordFormScripts.BRIDGE_NAME,
                )
            }
            val netId = NetIdSettings.get(appContext)
            SpoofInjector.installDocumentStart(this, netId)
            SpoofInjector.applyUserAgent(this, netId.fingerprint.value)
            val privacyStartJs = PrivacyInjector.installDocumentStart(this, privacy)
            webViewClient = VictoriousWebViewClient(
                onUrlChanged = { url ->
                    if (readerTabs.onUrlChanged(tabId, url)) readerVersion++
                    val offlineView = offlineViews[tabId]
                    val stillOffline = offlineView != null && url.startsWith("file://", ignoreCase = true)
                    if (offlineView != null && !stillOffline && !url.equals("about:blank", ignoreCase = true)) {
                        // The user followed a link out of the offline copy: back to normal browsing.
                        offlineViews.remove(tabId)
                        offlineViewVersion++
                        settings.allowFileAccess = false
                        applyJsForHost(this, SitePermissionLogic.hostKey(url), tabStore.get(tabId)?.incognito == true)
                    }
                    val keepNewTab = isNewTabUrl(tabStore.get(tabId)?.url) &&
                        (url.equals("about:blank", ignoreCase = true) || url.isBlank())
                    if (stillOffline) {
                        // Keep showing the original page address instead of the local file path.
                        tabStore.updateUrl(tabId, offlineView!!.first)
                    } else if (!keepNewTab) tabStore.updateUrl(tabId, url)
                    tabStore.updateNav(tabId, canGoBack(), canGoForward())
                    // Per-site JavaScript on/off. Offline copies always keep JavaScript off.
                    if (stillOffline) {
                        settings.javaScriptEnabled = false
                    } else {
                        applyJsForHost(this, SitePermissionLogic.hostKey(url), tabStore.get(tabId)?.incognito == true)
                    }
                    // A successful navigation clears any crash banner for this tab.
                    crashedTabs.remove(tabId)
                },
                onLoadingChanged = { loading ->
                    loadingMap[tabId] = loading
                    tabStore.updateNav(tabId, canGoBack(), canGoForward())
                    if (!loading) {
                        certs[tabId] = certificate
                        val u = url.orEmpty()
                        val skipHistory = readerTabs.isActive(tabId) ||
                            offlineViews.containsKey(tabId) ||
                            tabStore.get(tabId)?.incognito == true ||
                            isNewTabUrl(u) || u.equals("about:blank", ignoreCase = true)
                        if (!skipHistory) historyStore.record(u, title.orEmpty())
                        val isPrivate = tabStore.get(tabId)?.incognito == true
                        if (!isPrivate && passwordStore.savePasswordsEnabled.value && PasswordOriginPolicy.isOriginEligible(u)) {
                            evaluateJavascript(PasswordFormScripts.formSubmitObserverScript(), null)
                        }
                    }
                },
                onPageError = { errUrl, desc, code ->
                    appendConsole(tabId, "ERROR", "Page error $code: $desc", errUrl, 0)
                },
                tabId = tabId,
                privacy = privacy,
                browserPrefs = browserPrefs,
                privacyStartJs = privacyStartJs,
                onExternalUri = { u -> handleExternalUri(u) },
                onRenderGone = { crashed -> handleRenderGone(tabId, crashed) },
                isPrivateTab = { tabStore.get(tabId)?.incognito == true },
            )
            webChromeClient = VictoriousWebChromeClient(
                onProgressChanged = { p ->
                    progressMap[tabId] = p
                    if (p >= 100) loadingMap[tabId] = false
                },
                onTitleChanged = { t ->
                    tabStore.updateTitle(tabId, t)
                    if (tabStore.get(tabId)?.incognito != true) {
                        url?.let { historyStore.retitle(it, t) }
                    }
                },
                onIconChanged = { icon -> favicons[tabId] = icon },
                onConsoleMessage = { level, message, source, line ->
                    appendConsole(tabId, level, message, source, line)
                },
                fileChooser = { cb, params -> handleFileChooser(cb, params) },
                showCustomView = { v, cb -> enterFullscreen(v, cb) },
                hideCustomView = { exitFullscreen(fromPage = true) },
                permissionRequest = { req -> handlePermissionRequest(req) },
                geoPrompt = { origin, cb -> handleGeoPrompt(origin, cb) },
                createWindow = { gesture, msg -> handleCreateWindow(gesture, msg) },
            )
            setDownloadListener { dUrl, ua, disposition, mime, _ ->
                if (URLUtil.isNetworkUrl(dUrl) && PdfViewerLogic.isPdfMimeOrUrl(dUrl, mime, disposition)) {
                    pendingPdfDownload = Triple(dUrl, ua, disposition)
                } else {
                    startDownloadImpl(dUrl, ua, disposition, mime, fromPrivateTab = privateTab)
                }
            }
            setOnLongClickListener { v ->
                val wv = v as WebView
                val hit = wv.hitTestResult
                when (hit.type) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                        longPressImage = null
                        hit.extra?.let { linkMenu = it to false }
                        hit.extra != null
                    }
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        // hit.extra is the IMAGE src; ask WebView for the enclosing href.
                        val msg = Handler(Looper.getMainLooper()).obtainMessage()
                        wv.requestFocusNodeHref(msg)
                        val href = msg.data.getString("url")?.takeIf { it.isNotBlank() }
                        longPressImage = hit.extra
                        (href ?: hit.extra)?.let { linkMenu = it to (href == null) }
                        true
                    }
                    WebView.HitTestResult.IMAGE_TYPE -> {
                        // A plain (un-linked) image: offer the image menu with reverse search.
                        longPressImage = hit.extra
                        hit.extra?.let { linkMenu = it to true }
                        hit.extra != null
                    }
                    else -> false // let WebView handle text selection etc.
                }
            }
            val offlineStart = offlineViews[tabId]
            if (offlineStart != null) {
                settings.allowFileAccess = true
                settings.javaScriptEnabled = false
                loadUrl(offlineStart.second)
                return@apply
            }
            val loadUrl = if (isNewTabUrl(initialUrl)) "about:blank" else initialUrl
            applyJsForHost(this, SitePermissionLogic.hostKey(loadUrl), privateTab)
            VictoriousWebViewClient.privacyLoad(this, loadUrl, tabId, privacy)
        }




    handleCreateWindow = fun(isUserGesture: Boolean, resultMsg: Message?): Boolean {
        val openerId = activeId
        val openerUrl = openerId?.let { tabStore.get(it)?.url }
        val host = SitePermissionLogic.hostKey(openerUrl)
        val siteSetting = hostDecision(host, SitePermission.POPUPS, tabStore.activeTab()?.incognito == true)
        val once = host != null && host in allowOncePopups.value
        return when (val d = PopupPolicy.decide(isUserGesture, siteSetting, once, host)) {
            PopupPolicy.Decision.Allow -> {
                if (host != null) allowOncePopups.value = allowOncePopups.value - host
                val newId = tabStore.openTab(url = "about:blank", activate = true, incognito = tabStore.activeTab()?.incognito == true)
                val wv = webViews.getOrPut(newId) { buildWebView(newId, "about:blank") }
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                transport.webView = wv
                resultMsg.sendToTarget()
                true
            }
            is PopupPolicy.Decision.Block -> {
                popupBlockedHost = d.host
                false
            }
        }
    }

    fun destroyTab(id: String) {
        webViews.remove(id)?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        favicons.remove(id); progressMap.remove(id); loadingMap.remove(id); certs.remove(id)
        consoleLogs.remove(id)
        PrivacyStats.remove(id)
        if (readerTabs.remove(id)) readerVersion++
        if (offlineViews.remove(id) != null) offlineViewVersion++
        val wasPrivate = tabStore.get(id)?.incognito == true
        tabStore.closeTab(id)
        if (wasPrivate && tabStore.tabs.value.none { it.incognito }) {
            // Last private tab gone — drop the isolated profile (cookies/storage) when supported.
            SandboxManager.delete(INCOGNITO_PROFILE)
        }
    }

    // Turn address-bar input into a URL, honoring a valid custom search engine.
    fun searchNormalize(input: String): String =
        if (searchEngine == SearchEngine.CUSTOM && CustomSearchEngine.isValid(customSearchTemplate)) {
            normalizeUrlWith(input) { q -> CustomSearchEngine.buildUrl(customSearchTemplate, q) ?: q }
        } else {
            normalizeUrl(input, searchEngine.queryPrefix)
        }

    fun navigateTo(raw: String) {
        val id = activeId ?: return
        val target = Bangs.resolve(raw) ?: searchNormalize(raw)
        urlBarText = target
        webViews[id]?.let { urlBarText = VictoriousWebViewClient.privacyLoad(it, target, id, privacy) }
        focusManager.clearFocus()
    }


    fun doOpenUrl(url: String, newTab: Boolean, incognito: Boolean = activeTab?.incognito == true) {
        val target = searchNormalize(url)
        if (newTab || tabStore.count == 0 || activeId == null) {
            tabStore.openTab(target, incognito = incognito)
        } else {
            val id = activeId!!
            tabStore.updateUrl(id, target)
            webViews[id]?.let { VictoriousWebViewClient.privacyLoad(it, target, id, privacy) }
        }
    }

    fun sendCurrentToRepeater() {
        val page = tabStore.activeTab()?.url?.takeIf { it.isNotBlank() } ?: urlBarText
        val seed = CaptureLookup.latestForPage(CaptureStore.exchanges.value, page)
        if (seed == null) {
            Toast.makeText(
                appContext,
                "No captured request for this origin. Enable PROXY, reload, then retry — or open an empty editor.",
                Toast.LENGTH_LONG,
            ).show()
        }
        onSendToRepeater(seed)
    }

    fun openPanelInTab(panel: Panel, newTab: Boolean) {
        showSwitcher = false
        if (!panel.reachOverMesh) {
            doOpenUrl(panel.url, newTab)
            return
        }
        meshChecking = true
        scope.launch {
            val decision = MeshReachability.resolveAndDecide(panel, appContext)
            meshChecking = false
            when (decision) {
                is MeshOpenDecision.Open -> doOpenUrl(panel.url, newTab)
                is MeshOpenDecision.Blocked -> {
                    pendingMeshPanel = panel
                    pendingMeshNewTab = newTab
                    meshBlock = decision
                }
            }
        }
    }


    fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { context.startActivity(Intent.createChooser(send, "Share link")) }
            .onFailure { Toast.makeText(appContext, "No app available to share", Toast.LENGTH_SHORT).show() }
    }

    fun copyText(text: String, toast: String = "Copied") {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("recon", text))
        Toast.makeText(appContext, toast, Toast.LENGTH_SHORT).show()
    }

    fun currentUrl(): String = activeTab?.url?.takeIf { it.isNotBlank() && !isNewTabUrl(it) } ?: urlBarText

    fun shareUrl() {
        val url = currentUrl()
        if (url.isBlank()) {
            Toast.makeText(appContext, "No URL to share", Toast.LENGTH_SHORT).show()
            return
        }
        shareText(url)
    }

    fun copyUrl() {
        val url = currentUrl()
        if (url.isBlank()) return
        copyText(url, "Link copied")
    }

    fun toast(msg: String) = Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()

    fun stopElementPicker() {
        elementPicker.stop()
        pickerActive = false
        pickerSelector = null
        pickerPreviewing = false
    }

    fun startElementPicker() {
        val id = activeId
        val wv = id?.let { webViews[it] }
        val url = activeTab?.url
        if (id == null || wv == null || !ReadingListLogic.isWebUrl(url) || offlineViews.containsKey(id)) {
            toast("Hide an element works only on web pages (http or https).")
            return
        }
        if (!browserPrefs.adBlocking.value) {
            toast("Turn on ad blocking first (⋮ → Ad blocking) so hidden elements stay hidden.")
        }
        pickerSelector = null
        pickerPreviewing = false
        pickerActive = elementPicker.start(wv, id, url!!) { sel -> pickerSelector = sel }
        if (!pickerActive) toast("Couldn't start the element picker on this page.")
    }

    fun hidePickedElement() {
        val sel = pickerSelector ?: return
        val url = elementPicker.sessionUrl ?: activeTab?.url
        val host = HostUtil.hostOf(url)
        val rule = MyRulesLogic.siteHideRule(host, sel)
        stopElementPicker()
        if (rule == null) {
            toast("Couldn't make a hide rule for that element.")
            return
        }
        val err = MyRulesStore.get(appContext).addRule(rule, appContext)
        if (err != null) { toast(err); return }
        // Re-apply cosmetic hiding on the current page right away.
        activeId?.let { tid ->
            webViews[tid]?.let { wv ->
                val pageUrl = wv.url
                if (browserPrefs.adBlocking.value && !pageUrl.isNullOrBlank() && pageUrl.startsWith("http")) {
                    val allow = browserPrefs.adblockAllowlist.value + privacy.allowlist.value
                    val css = com.victorious.browser.browser.privacy.AdblockEngine.matcher.cosmeticCssFor(pageUrl, allow)
                    val quoted = org.json.JSONObject.quote(css ?: "")
                    wv.evaluateJavascript(
                        "(function(){var id='vb-adblock-cosmetic';var s=document.getElementById(id);" +
                            "if(!s){s=document.createElement('style');s.id=id;(document.head||document.documentElement).appendChild(s);}" +
                            "s.textContent=" + quoted + ";})();",
                        null,
                    )
                }
            }
        }
        toast(if (browserPrefs.adBlocking.value) "Hidden on this site. Rule added to My rules." else "Rule added to My rules. Turn on ad blocking to apply it.")
    }

    /** Runs [action] if allowed; refuses internal / non-web pages and private tabs. */
    fun guardedOfflineAction(url: String?, isPrivate: Boolean, action: () -> Unit) {
        when (ReadingListLogic.guard(url, isPrivate)) {
            OfflineGuard.INTERNAL_PAGE -> toast("This page can't be saved. Only web pages can go on the reading list.")
            OfflineGuard.PRIVATE_TAB -> toast("Not available in private tabs, so private browsing leaves nothing saved.")
            OfflineGuard.OK -> action()
        }
    }

    fun saveOfflineNow(url: String, title: String, tabId: String?) {
        val wv = tabId?.let { webViews[it] }
        if (wv == null) {
            toast("No page to save")
            return
        }
        toast("Saving page for offline…")
        OfflinePageSaver.save(appContext, wv, url) { result ->
            when (result) {
                is OfflinePageSaver.Result.Saved -> {
                    readingListStore.attachOffline(url, title, result.archive, result.text, result.bytes)
                    readingStorageBytes = readingListStore.offlineStorageBytes()
                    val extra = if (result.text != null) " with a text copy" else ""
                    toast("Saved for offline$extra (" + ReadingListLogic.formatBytes(result.bytes) + ")")
                }
                OfflinePageSaver.Result.TooLarge ->
                    toast("This page is too big to save offline (limit " + ReadingListLogic.formatBytes(ReadingListLogic.MAX_OFFLINE_BYTES) + ")")
                OfflinePageSaver.Result.Failed -> toast("Couldn't save this page for offline")
            }
        }
    }

    fun saveCurrentForOffline() {
        val id = activeId
        val url = currentUrl()
        val title = activeTab?.title.orEmpty()
        if (id != null && offlineViews.containsKey(id)) {
            toast("This tab is already showing an offline copy")
            return
        }
        guardedOfflineAction(url, activeTab?.incognito == true) {
            saveOfflineNow(url, title, id)
        }
    }

    fun addToReadingList(url: String, title: String, favicon: Bitmap?, tabIdForOffline: String?) {
        if (!readingListStore.add(url, title, favicon)) {
            toast("Only web pages can go on the reading list")
            return
        }
        if (saveOfflineToo && tabIdForOffline != null) {
            saveOfflineNow(url, title, tabIdForOffline)
        } else if (saveOfflineToo) {
            toast("Added to reading list. Open the page and use ⋮ → Save for offline to keep a copy.")
        } else {
            toast("Added to reading list")
        }
    }

    fun addCurrentToReadingList() {
        val id = activeId
        val url = currentUrl()
        val title = activeTab?.title.orEmpty()
        val icon = id?.let { favicons[it] }
        guardedOfflineAction(url, activeTab?.incognito == true) {
            addToReadingList(url, title, icon, id)
        }
    }

    fun addLinkToReadingList(url: String) {
        guardedOfflineAction(url, activeTab?.incognito == true) {
            val samePage = ReadingListLogic.dedupeKey(url) == ReadingListLogic.dedupeKey(currentUrl())
            addToReadingList(url, "", null, if (samePage) activeId else null)
        }
    }

    /** Opens a saved offline copy in a new tab, marked "Offline copy", with JavaScript off. */
    fun openOfflineCopy(item: ReadingListItem) {
        val archive = readingListStore.archiveFile(item)
        val text = readingListStore.textFile(item)
        val target: java.io.File? = when {
            archive != null -> archive
            text != null -> {
                val html = java.io.File(readingListStore.offlineDir, ReadingListLogic.fileBaseFor(item.url) + ".snapshot.html")
                runCatching {
                    html.writeText(ReadingListLogic.textSnapshotDocument(item.title, item.url, text.readText(Charsets.UTF_8)), Charsets.UTF_8)
                }.getOrNull()?.let { html }
            }
            else -> null
        }
        if (target == null) {
            toast("The offline copy is missing. Opening the page online.")
            doOpenUrl(item.url, newTab = true, incognito = false)
            return
        }
        val fileUrl = Uri.fromFile(target).toString()
        val newId = tabStore.openTab(item.url, activate = true, incognito = false)
        offlineViews[newId] = item.url to fileUrl
        offlineViewVersion++
        val wv = webViews.getOrPut(newId) { buildWebView(newId, item.url) }
        wv.settings.allowFileAccess = true
        wv.settings.javaScriptEnabled = false
        wv.loadUrl(fileUrl)
        readingListStore.markReadByUrl(item.url)
    }

    fun toggleReader() {
        val id = activeId ?: return
        val wv = webViews[id] ?: return
        if (readerTabs.isActive(id)) {
            val url = readerTabs.exit(id) ?: tabStore.get(id)?.url
            readerVersion++
            url?.let { wv.loadUrl(it) }
        } else {
            val url = tabStore.get(id)?.url ?: wv.url.orEmpty()
            ReaderModeController.enter(wv, nightMode) { found ->
                if (found) {
                    readerTabs.enter(id, url)
                    readerVersion++
                } else {
                    Toast.makeText(appContext, "Reader mode isn't available for this page", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun captureShot() {
        val id = activeId
        val wv = id?.let { webViews[it] }
        if (wv == null) {
            Toast.makeText(appContext, "No active page to capture", Toast.LENGTH_SHORT).show()
            return
        }
        val bmp = WebViewCapture.capture(wv)
        if (bmp == null) {
            Toast.makeText(appContext, "Capture failed", Toast.LENGTH_SHORT).show()
            return
        }
        val store = EvidenceStore.get(appContext)
        val case = store.ensureActiveCase()
        val host = hostOf(tabStore.get(id)?.url ?: wv.url.orEmpty()).orEmpty()
        store.addScreenshot(case.id, bmp, host = host, title = host.ifEmpty { "screenshot" })
        Toast.makeText(appContext, "Saved to evidence: " + case.name, Toast.LENGTH_SHORT).show()
    }

    fun screenshotBlockedBySecureWindow(): Boolean {
        var ctx: android.content.Context? = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is android.app.Activity) {
                return (ctx.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0
            }
            ctx = ctx.baseContext
        }
        return false
    }

    fun screenshotTarget(): Pair<String, WebView>? {
        val id = activeId ?: return null
        val wv = webViews[id] ?: return null
        val url = tabStore.get(id)?.url ?: wv.url
        if (com.victorious.browser.screenshot.ScreenshotLogic.isBlankPage(url) ||
            com.victorious.browser.screenshot.ScreenshotLogic.isBlankPage(wv.url)
        ) {
            return null
        }
        return id to wv
    }

    fun openScreenshotChoice() {
        if (screenshotBlockedBySecureWindow()) {
            toast("Screenshots are blocked while the screen is protected")
            return
        }
        if (screenshotTarget() == null) {
            toast("Open a page to take a screenshot")
            return
        }
        showScreenshotChoice = true
    }

    fun finishScreenshot(
        id: String,
        wv: WebView,
        mode: com.victorious.browser.screenshot.ScreenshotLogic.Mode,
        result: com.victorious.browser.screenshot.PageScreenshotCapture.Result?,
    ) {
        if (result == null) {
            toast("Screenshot failed")
            return
        }
        val host = hostOf(tabStore.get(id)?.url ?: wv.url.orEmpty()).orEmpty()
        screenshotPreview = com.victorious.browser.screenshot.ScreenshotPreview(
            bitmap = result.bitmap,
            mode = mode,
            host = host,
            isPrivateTab = tabStore.get(id)?.incognito == true,
            downscaled = result.downscaled,
            capturedAtMs = System.currentTimeMillis(),
        )
    }

    fun takeScreenshot(mode: com.victorious.browser.screenshot.ScreenshotLogic.Mode) {
        showScreenshotChoice = false
        val target = screenshotTarget()
        if (target == null) {
            toast("Open a page to take a screenshot")
            return
        }
        val (id, wv) = target
        if (mode == com.victorious.browser.screenshot.ScreenshotLogic.Mode.VISIBLE) {
            finishScreenshot(id, wv, mode, com.victorious.browser.screenshot.PageScreenshotCapture.captureVisible(wv))
            return
        }
        screenshotProgress = 0f
        screenshotJob = scope.launch {
            val result = try {
                com.victorious.browser.screenshot.PageScreenshotCapture.captureFullPage(wv) { p -> screenshotProgress = p }
            } catch (e: kotlinx.coroutines.CancellationException) {
                null
            }
            val cancelled = screenshotJob?.isCancelled == true
            screenshotProgress = null
            screenshotJob = null
            if (cancelled) {
                result?.bitmap?.recycle()
                toast("Screenshot cancelled")
            } else {
                finishScreenshot(id, wv, mode, result)
            }
        }
    }

    fun croppedScreenshotBytes(preview: com.victorious.browser.screenshot.ScreenshotPreview, top: Float, bottom: Float):
        Pair<ByteArray, com.victorious.browser.screenshot.ScreenshotLogic.Format> {
        val src = preview.bitmap
        val range = com.victorious.browser.screenshot.ScreenshotLogic.cropRange(src.height, top, bottom)
        val cropped = if (range.top == 0 && range.bottom == src.height) src
        else Bitmap.createBitmap(src, 0, range.top, src.width, range.height)
        val format = com.victorious.browser.screenshot.ScreenshotLogic.chooseFormat(cropped.width, cropped.height)
        val bytes = com.victorious.browser.screenshot.ScreenshotSaver.encode(cropped, format)
        if (cropped !== src) cropped.recycle()
        return bytes to format
    }

    fun saveScreenshotToGallery(top: Float, bottom: Float) {
        val preview = screenshotPreview ?: return
        try {
            val (bytes, format) = croppedScreenshotBytes(preview, top, bottom)
            val name = com.victorious.browser.screenshot.ScreenshotLogic.fileName(preview.host, preview.capturedAtMs, preview.mode, format)
            val loc = com.victorious.browser.screenshot.ScreenshotSaver.saveToGallery(appContext, bytes, name, format.mimeType)
            if (loc != null) {
                toast("Saved to $loc")
                screenshotPreview = null
            } else {
                toast("Couldn't save the screenshot")
            }
        } catch (t: Throwable) {
            toast("Couldn't save the screenshot")
        }
    }

    fun shareScreenshot(top: Float, bottom: Float) {
        val preview = screenshotPreview ?: return
        try {
            val (bytes, format) = croppedScreenshotBytes(preview, top, bottom)
            val name = com.victorious.browser.screenshot.ScreenshotLogic.fileName(preview.host, preview.capturedAtMs, preview.mode, format)
            if (com.victorious.browser.screenshot.ScreenshotSaver.share(appContext, bytes, name, format.mimeType)) {
                screenshotPreview = null
            } else {
                toast("Couldn't share the screenshot")
            }
        } catch (t: Throwable) {
            toast("Couldn't share the screenshot")
        }
    }

    fun runFind(q: String) {
        val wv = activeId?.let { webViews[it] } ?: return
        wv.setFindListener { active, count, done ->
            if (done) {
                findMatches = count
                findOrdinal = if (count > 0) active + 1 else 0
            }
        }
        if (q.isBlank()) {
            wv.clearMatches()
            findMatches = 0
            findOrdinal = 0
        } else {
            wv.findAllAsync(q)
        }
    }

    fun closeFind() {
        showFind = false
        findQuery = ""
        findMatches = 0
        findOrdinal = 0
        activeId?.let { webViews[it]?.clearMatches() }
    }

    fun runFire(opts: FireOptions) {
        showFire = false
        val id = activeId
        FireBurner.burn(
            context = appContext,
            opts = opts,
            fireproof = privacy.fireproof.value,
            tabUrl = currentUrl(),
            tabWebView = id?.let { webViews[it] },
        ) {
            Toast.makeText(
                appContext,
                if (opts.scope == FireScope.EVERYWHERE) "Burned: tabs and data cleared" else "Burned this tab",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // Fire (manual or clear-on-exit) asks the UI to close tabs; replayed if we weren't composed.
    LaunchedEffect(Unit) {
        FireBurner.events.collect { opts ->
            if (opts.scope == FireScope.EVERYWHERE) {
                tabStore.tabs.value.map { it.id }.forEach { destroyTab(it) }
            } else {
                tabStore.activeTab()?.id?.let { destroyTab(it) }
            }
            // Privacy: a Fire run must leave no restorable closed-tab URLs behind.
            tabStore.clearRecentlyClosed()
            if (tabStore.count == 0 || opts.scope == FireScope.THIS_TAB) tabStore.openTab(HOME_URL)
            FireBurner.consumeEvents()
        }
    }

    // Expose live tabs + WebViews to the optional fleet bridge while the browser is mounted.
    DisposableEffect(tabStore) {
        val pageController = WebViewPageController(
            tabStore = tabStore,
            webViews = webViews,
            loadingMap = loadingMap,
            onNavigateTab = { tabId, targetUrl ->
                tabStore.updateUrl(tabId, targetUrl)
                if (tabStore.activeTabId.value == tabId) {
                    urlBarText = targetUrl
                }
                webViews[tabId]?.let { wv ->
                    VictoriousWebViewClient.privacyLoad(wv, targetUrl, tabId, privacy)
                }
            },
        )
        BrowserPageBridge.attach(pageController)
        onDispose {
            BrowserPageBridge.detach(pageController)
        }
    }

    // Destroy all WebViews when the screen leaves composition.
    DisposableEffect(Unit) {
        onDispose {
            webViews.values.forEach { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
            webViews.clear()
        }
    }

    // Back priority: exit fullscreen → close find/tools → dismiss address-bar editing → page back.
    // The browser IS the home screen, so Back never leaves the app from here.
    BackHandler(enabled = fullscreenSession.isActive || showTools || showFind || urlFocused || (activeTab?.canGoBack == true)) {
        val id = activeId
        when {
            fullscreenSession.isActive -> exitFullscreen()
            showTools -> showTools = false
            showFind -> closeFind()
            urlFocused -> focusManager.clearFocus()
            id != null && webViews[id]?.canGoBack() == true -> webViews[id]?.goBack()
        }
    }

    // Element picker: Back cancels picking.
    BackHandler(enabled = pickerActive) { stopElementPicker() }

    fun applyDesktop(on: Boolean) {
        desktopUa = on
        browserPrefs.setDesktopSite(on) // persist across restarts
        val netId = NetIdSettings.get(appContext)
        webViews.values.forEach {
            applyVictoriousWebSettings(it, on, textZoom)
            // Bug fix: re-applying settings used to drop an active Net ID UA spoof.
            SpoofInjector.applyUserAgent(it, netId.fingerprint.value)
        }
        activeId?.let { webViews[it]?.reload() }
    }

    // Page text-zoom: persist and apply live to every open tab (no reload needed —
    // WebSettings.textZoom reflows the current page immediately).
    fun applyTextZoom(percent: Int) {
        browserPrefs.setTextZoom(percent)
        val snapped = TextZoom.snap(percent)
        webViews.values.forEach { it.settings.textZoom = snapped }
    }

    val isPrivateTabLocked = activeTab?.incognito == true && lockPrivateTabs && !privateUnlocked

    val voiceSearchLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val spoken = VoiceSearchLogic.extractQuery(result.resultCode, result.data)
        if (spoken != null && !isPrivateTabLocked) {
            urlBarText = spoken
            navigateTo(spoken)
        }
    }

    val qrCameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            Toast.makeText(appContext, "Camera permission is needed to scan QR codes", Toast.LENGTH_SHORT).show()
        }
    }

    val screenshotStoragePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = screenshotPendingLegacySave
        screenshotPendingLegacySave = null
        if (granted && pending != null) {
            saveScreenshotToGallery(pending.first, pending.second)
        } else if (!granted) {
            toast("Storage permission is needed to save to the gallery on this Android version")
        }
    }

    fun launchVoiceSearch() {
        if (isPrivateTabLocked) return
        try {
            voiceSearchLauncher.launch(VoiceSearchLogic.buildIntent())
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(appContext, "No voice search app available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchQrScanner() {
        if (isPrivateTabLocked) return
        val granted = ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showQrScanner = true
        } else {
            qrCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    val fragmentActivity = context as? FragmentActivity
    fun triggerPrivateUnlock() {
        val act = fragmentActivity
        if (act != null) {
            PrivateTabLockManager.promptUnlock(act)
        } else {
            PrivateTabLockManager.onAuthFailed("Device authentication is unavailable in this host.")
        }
    }
    LaunchedEffect(isPrivateTabLocked, activeId) {
        showHomeShare = false
        if (isPrivateTabLocked) {
            triggerPrivateUnlock()
        }
    }
    val activeLoadingForPull = activeId?.let { loadingMap[it] } ?: false
    LaunchedEffect(activeLoadingForPull, activeId) {
        if (!activeLoadingForPull) pullRefreshing = false
    }

    val latestActiveUrl = rememberUpdatedState(activeTab?.url)
    val latestActiveWebView = rememberUpdatedState(activeId?.let { webViews[it] })
    val latestIsCrashed = rememberUpdatedState(activeId?.let { crashedTabs[it] } != null)
    val latestIsLocked = rememberUpdatedState(isPrivateTabLocked)

    @Composable
    fun AddressBarRow() {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = if (bottomAddressBar) 4.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = if (isPrivateTabLocked) "Private tab (locked)" else urlBarText,
                onValueChange = { if (!isPrivateTabLocked) urlBarText = it },
                enabled = !isPrivateTabLocked,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { urlFocused = it.isFocused },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                },
                trailingIcon = if (!isPrivateTabLocked) {
                    {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (urlFocused && urlBarText.isNotEmpty()) {
                                Text(
                                    "✕",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clickable { urlBarText = "" }.padding(horizontal = 6.dp, vertical = 8.dp),
                                )
                            }
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .clickable { launchVoiceSearch() }
                                    .padding(6.dp),
                            ) { MicGlyph(tint = NeonCyan) }
                            if (!urlFocused || urlBarText.isEmpty()) {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .clickable { launchQrScanner() }
                                        .padding(6.dp),
                                ) { QrGlyph(tint = NeonMagenta) }
                            }
                        }
                    }
                } else null,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonCyan,
                    unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    cursorColor = NeonMagenta,
                ),
                placeholder = {
                    Text("Search or enter address", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (!isPrivateTabLocked) navigateTo(urlBarText) }),
            )
            if (!isPrivateTabLocked && urlBarText.isNotBlank()) {
                TextButton(onClick = { navigateTo(urlBarText) }) { Text("Go") }
            }
        }
    }

    @Composable
    fun SuggestionsBar() {
        val typed = urlBarText
        val isPrivate = activeTab?.incognito == true
        var remoteSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
        val showBar = !isPrivateTabLocked && urlFocused && typed.isNotBlank() && typed != activeTab?.url
        LaunchedEffect(showBar, typed, searchSuggestionsEnabled, isPrivate, searchEngine) {
            if (!showBar || !SearchSuggestionLogic.shouldFetch(typed, searchSuggestionsEnabled, isPrivate, searchEngine)) {
                remoteSuggestions = emptyList()
                return@LaunchedEffect
            }
            delay(250)
            remoteSuggestions = SearchSuggestionLogic.fetchSuggestions(searchEngine, typed)
        }
        if (showBar) {
            val suggestions = remember(typed, tabs, bookmarks, history, activeId) {
                buildSuggestions(typed, tabs, bookmarks, history, excludeTabId = activeId, limit = 6)
            }
            SuggestionList(
                suggestions = suggestions,
                typed = typed,
                searchLabel = searchEngine.label,
                onPick = { s ->
                    if (s.tabId != null) {
                        focusManager.clearFocus()
                        tabStore.activate(s.tabId)
                    } else {
                        navigateTo(s.url)
                    }
                },
                onSearch = { navigateTo(typed) },
                remoteSuggestions = remoteSuggestions,
                onPickRemote = { phrase ->
                    urlBarText = phrase
                    navigateTo(phrase)
                },
            )
        }
    }

    @Composable
    fun NavControlsRow() {
        val activeLoadingNow = activeId?.let { loadingMap[it] } == true
        // Contextual indicators scroll separately so the main controls stay reachable.
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Honest recon chips: only what we actually know.
                if (proxyOn) {
                    ReconChip("PROXY", NeonMagenta) { onOpenNetwork() }
                }
                val curUrl = activeTab?.url.orEmpty()
                val cert = activeId?.let { certs[it] }
                val tls = tlsHint(curUrl, cert?.issuedBy?.cName, proxyOn)
                if (tls != null) {
                    ReconChip(tls.label, if (tls.warn) NeonMagenta else NeonCyan) {
                        showSiteSettings = true
                    }
                } else if (!isNewTabUrl(curUrl) && curUrl.isNotBlank()) {
                    ReconChip("SITE", NeonCyan) { showSiteSettings = true }
                }
                popupBlockedHost?.let { _ ->
                    ReconChip("Pop-up blocked", NeonMagenta) { showPopupBlockedDialog = true }
                }
                val jsErrors = activeId?.let { ConsoleLog.errorCount(consoleLogs[it].orEmpty()) } ?: 0
                if (jsErrors > 0) {
                    ReconChip("JS $jsErrors", NeonMagenta) { showConsole = true }
                }
                if (activeTab?.incognito == true) {
                    ReconChip("PRIVATE", NeonMagenta) { }
                }
                @Suppress("UNUSED_EXPRESSION") offlineViewVersion
                if (activeId != null && offlineViews.containsKey(activeId)) {
                    ReconChip("Offline copy", NeonCyan) { readingStorageBytes = readingListStore.offlineStorageBytes(); showReadingList = true }
                }
                // Compact neon ad-block shield chip showing blocked requests on the current page.
                val pageAdBlocked = activeId?.let { privacyPages[it]?.adBlockedCount } ?: 0
                val activeChipHost = activeTab?.url?.let { runCatching { URI(it).host?.lowercase() }.getOrNull() }
                val adSiteAllowed = activeChipHost != null && adblockAllowlist.any { HostUtil.matchesSuffix(activeChipHost, it) }
                if (adBlocking || pageAdBlocked > 0) {
                    val chipLabel = if (adSiteAllowed) "ADS OFF" else "ADS $pageAdBlocked"
                    ReconChip(chipLabel, if (pageAdBlocked > 0) NeonMagenta else NeonCyan) { showAdblockSheet = true }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavButton("◀", enabled = activeTab?.canGoBack == true) {
                    activeId?.let { webViews[it]?.goBack() }
                }
                NavButton("▶", enabled = activeTab?.canGoForward == true) {
                    activeId?.let { webViews[it]?.goForward() }
                }
                if (activeLoadingNow) {
                    NavButton("✕", enabled = true) { activeId?.let { webViews[it]?.stopLoading() } }
                } else {
                    NavButton("↻", enabled = activeId != null) { activeId?.let { webViews[it]?.reload() } }
                }
            // Privacy Dashboard shield; Fire remains available in More.
            val pageBlocked = activeId?.let { privacyPages[it]?.totalBlockedCount } ?: 0
            IconButton(onClick = { showDashboard = true }) {
                Box(contentAlignment = Alignment.Center) {
                    PrivacyShieldIcon(active = privacyBlocking || adBlocking)
                    if (pageBlocked > 0) {
                        Text(
                            pageBlocked.coerceAtMost(99).toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonMagenta,
                            modifier = Modifier.align(Alignment.BottomEnd),
                        )
                    }
                }
            }
            val bmUrl = activeTab?.url ?: ""
            val isBookmarked = bmUrl.isNotBlank() && bookmarks.any { it.url == bmUrl }
            if (!isNewTabUrl(bmUrl)) IconButton(
                enabled = bmUrl.isNotBlank() && !isPrivateTabLocked,
                onClick = {
                    val now = bookmarkStore.toggle(bmUrl, activeTab?.title ?: "")
                    Toast.makeText(appContext, if (now) "Bookmarked" else "Bookmark removed", Toast.LENGTH_SHORT).show()
                },
            ) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = if (isBookmarked) "Remove bookmark" else "Add bookmark",
                    tint = if (isBookmarked) NeonCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Box {
                IconButton(onClick = { menuRecon = false; menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = NeonCyan)
                }
                @Suppress("UNUSED_EXPRESSION") readerVersion // recompose on reader changes
                val readerOn = activeId?.let { readerTabs.isActive(it) } == true
                val activeHost = run {
                    val u = activeId?.let { tabStore.get(it)?.url } ?: ""
                    runCatching { URI(u).host?.lowercase() }.getOrNull()
                }
                val extsPaused = activeHost != null && activeHost in pausedHosts
                val userscriptsRunning = run {
                    val tab = activeId?.let { tabStore.get(it) }
                    @Suppress("UNUSED_EXPRESSION") installedUserscripts // recount when scripts change
                    extStore.runningOn(tab?.url, tab?.incognito == true).size
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    @Composable
                    fun item(label: String, enabled: Boolean = true, keepOpen: Boolean = false, action: () -> Unit) {
                        DropdownMenuItem(
                            text = { Text(label) },
                            enabled = enabled,
                            onClick = { if (!keepOpen) menuOpen = false; action() },
                        )
                    }
                    if (!menuRecon) {
                        item("Search settings") { showSettingsSearch = true }
                        item("New tab") { tabStore.openTab(HOME_URL) }
                        item("New private tab") { tabStore.openTab(HOME_URL, incognito = true) }
                        item("Reopen closed tab", enabled = recentlyClosed.isNotEmpty()) { tabStore.reopenLastClosed() }
                        item("Close other tabs", enabled = activeId != null && tabs.size > 1) {
                            activeId?.let { keep -> tabStore.otherTabIds(keep).forEach { destroyTab(it) } }
                        }
                        item("Tabs (${tabs.size})…") { showTabSwitcher = true }
                        HorizontalDivider()
                        item("History") { showHistory = true }
                        item("Bookmarks") { favoritesOnly = false; showBookmarks = true }
                        item("Favorites") { favoritesOnly = true; showBookmarks = true }
                        item("Reading list") { readingStorageBytes = readingListStore.offlineStorageBytes(); showReadingList = true }
                        val canSavePage = !ReadingListLogic.isInternalPage(currentUrl()) && activeTab?.incognito != true
                        item("Add to reading list", enabled = canSavePage) { addCurrentToReadingList() }
                        item("Save for offline", enabled = canSavePage) { saveCurrentForOffline() }
                        item("Passwords") { showPasswords = true }
                        item("Backup & restore") { showBackupRestore = true }
                        item("Downloads") { showDownloads = true }
                        item("Scan a file") { scanFilePicker.launch(arrayOf("*/*")) }
                        HorizontalDivider()
                        item("Find in page") { showFind = true }
                        item("Voice search") { launchVoiceSearch() }
                        item("Scan QR code") { launchQrScanner() }
                        item("Open PDF…") { pdfPickerLauncher.launch(arrayOf("application/pdf")) }
                        item("Translate page", enabled = !isNewTabUrl(currentUrl()) && currentUrl().isNotBlank()) { showTranslateDialog = true }
                        item(
                            "Screenshot",
                            enabled = !com.victorious.browser.screenshot.ScreenshotLogic.isBlankPage(activeTab?.url),
                        ) { openScreenshotChoice() }
                        item("Share link", enabled = !isNewTabUrl(activeTab?.url) && !isPrivateTabLocked) { shareUrl() }
                        item("Copy link") { copyUrl() }
                        item("Check this link", enabled = !isNewTabUrl(currentUrl()) && currentUrl().isNotBlank()) {
                            com.victorious.browser.linkcheck.LinkCheckHandoff.request(currentUrl(), activeTab?.incognito == true)
                            onOpenTool?.invoke("linkcheck")
                        }
                        item("Look up & reverse lookup") {
                            val u = currentUrl()
                            if (!isNewTabUrl(u) && u.isNotBlank()) {
                                com.victorious.browser.lookup.LookupHandoff.request(u, activeTab?.incognito == true)
                            }
                            onOpenTool?.invoke("lookup")
                        }
                        item(if (desktopUa) "Desktop site: on" else "Desktop site: off") { applyDesktop(!desktopUa) }
                        item(if (readerOn) "Reader mode: on" else "Reader mode: off") { toggleReader() }
                        item(if (nightMode) "Night mode: on" else "Night mode: off") { nightSettings.setEnabled(!nightMode) }
                        item(if (bottomAddressBar) "Address bar: bottom" else "Address bar: top") { browserPrefs.setBottomAddressBar(!bottomAddressBar) }
                        item(if (lockPrivateTabs) "Lock private tabs: on" else "Lock private tabs: off") { browserPrefs.setLockPrivateTabs(!lockPrivateTabs) }
                        item("Zoom out  (${TextZoom.label(textZoom)})", enabled = TextZoom.canDecrease(textZoom), keepOpen = true) {
                            applyTextZoom(TextZoom.stepDown(textZoom))
                        }
                        item("Zoom in  (${TextZoom.label(textZoom)})", enabled = TextZoom.canIncrease(textZoom), keepOpen = true) {
                            applyTextZoom(TextZoom.stepUp(textZoom))
                        }
                        if (TextZoom.isModified(textZoom)) item("Reset text size", keepOpen = true) { applyTextZoom(TextZoom.DEFAULT) }
                        HorizontalDivider()
                        item("Fire…") { showFire = true }
                        val fp = activeHost != null && privacy.isFireproof(activeHost)
                        item(if (fp) "Fireproofed (tap to remove)" else "Fireproof this site", enabled = activeHost != null) {
                            activeHost?.let { h -> if (fp) privacy.removeFireproof(fireproofHosts.firstOrNull { f -> h == f || h.endsWith(".$f") } ?: h) else privacy.addFireproof(h) }
                        }
                        item("Ad blocking") { showAdblockSheet = true }
                        item(
                            "Hide an element",
                            enabled = ReadingListLogic.isWebUrl(currentUrl()) && activeId?.let { webViews[it] } != null,
                        ) { startElementPicker() }
                        if (adBlocking && activeHost != null && !AdblockSafety.isBypassedHost(activeHost)) {
                            val siteOff = adblockAllowlist.any { HostUtil.matchesSuffix(activeHost, it) }
                            item(if (siteOff) "Turn on ad blocking for this site" else "Turn off ad blocking for this site") {
                                browserPrefs.setAdblockAllowed(activeHost, !siteOff)
                            }
                        }
                        item("Privacy protections…") { showPrivacySettings = true }
                        item("Site settings…", enabled = !isNewTabUrl(currentUrl()) && currentUrl().isNotBlank()) { showSiteSettings = true }
                        HorizontalDivider()
                        item("Recon tools ▸", keepOpen = true) { menuRecon = true }
                        item("Search engine: ${searchEngine.label}") { showEngineDialog = true }
                        item(if (searchSuggestionsEnabled) "Search suggestions: on" else "Search suggestions: off") { browserPrefs.setSearchSuggestions(!searchSuggestionsEnabled) }
                        item("Encrypted DNS: ${dohProvider.label}") { showDohDialog = true }
                        item("Fleet tools…") { showTools = true }
                    } else {
                        item("◂ Back", keepOpen = true) { menuRecon = false }
                        HorizontalDivider()
                        item(if (proxyOn) "Proxy history (proxy on)" else "Proxy history") { onOpenNetwork() }
                        item("Send to repeater") { sendCurrentToRepeater() }
                        item("Cookie jar") { refreshCookies(); showCookies = true }
                        item("Web storage") { showStorage = true; refreshStorage() }
                        item("Console") { showConsole = true }
                        item("Clear site data…", enabled = SiteData.originOf(currentUrl()) != null) { showClearSite = true }
                        if (onOpenAntiPhish != null) item("Anti-Phish") { onOpenAntiPhish() }
                        item("Inject JS / HTML") { showInject = true }
                        item("URL tools") { showUrlTools = true }
                        item("Link preview & embed recon", enabled = currentUrl().isNotBlank()) { previewUrl = currentUrl() }
                        item("Screenshot → evidence") { captureShot() }
                        if (certs[activeId ?: ""] != null) item("Certificate info") { showCertInfo = true }
                        HorizontalDivider()
                        item(
                            if (extsPaused) "Userscripts on this site: off (tap to turn on)"
                            else "Userscripts on this site: $userscriptsRunning running",
                            enabled = activeHost != null,
                        ) {
                            activeHost?.let { extStore.setHostPaused(it, it !in pausedHosts) }
                        }
                        item("Userscripts") { onOpenExtensions() }
                        item("User scripts") { onOpenScripts() }
                        item("Fleet panels…") { showSwitcher = true }
                    }
                }
            }
            }
        }
    }

    /** Opens the screen or sheet a settings-search result points at. */
    fun openSettingsSearchResult(entry: SettingsSearchEntry) {
        settingsHighlight = entry.highlight
        when (entry.destination) {
            SettingsDestination.HISTORY -> showHistory = true
            SettingsDestination.BOOKMARKS -> { favoritesOnly = false; showBookmarks = true }
            SettingsDestination.FAVORITES -> { favoritesOnly = true; showBookmarks = true }
            SettingsDestination.SHARE_SAVED -> if (!isPrivateTabLocked) { showHomeShare = true }
            SettingsDestination.READING_LIST -> {
                readingStorageBytes = readingListStore.offlineStorageBytes(); showReadingList = true
            }
            SettingsDestination.PASSWORDS -> showPasswords = true
            SettingsDestination.BACKUP_RESTORE -> showBackupRestore = true
            SettingsDestination.DOWNLOADS -> showDownloads = true
            SettingsDestination.FIND_IN_PAGE -> showFind = true
            SettingsDestination.TRANSLATE -> showTranslateDialog = true
            SettingsDestination.QUICK_SETTINGS -> showQuickSettings = true
            SettingsDestination.FIRE -> showFire = true
            SettingsDestination.PRIVACY_DASHBOARD -> showDashboard = true
            SettingsDestination.ADBLOCK -> showAdblockSheet = true
            SettingsDestination.PRIVACY_SETTINGS -> showPrivacySettings = true
            SettingsDestination.SITE_SETTINGS -> showSiteSettings = true
            SettingsDestination.SEARCH_ENGINE -> showEngineDialog = true
            SettingsDestination.DOH -> showDohDialog = true
            SettingsDestination.FLEET_TOOLS -> showTools = true
            SettingsDestination.PROXY_HISTORY -> onOpenNetwork()
            SettingsDestination.COOKIE_JAR -> { refreshCookies(); showCookies = true }
            SettingsDestination.WEB_STORAGE -> { showStorage = true; refreshStorage() }
            SettingsDestination.CONSOLE -> showConsole = true
            SettingsDestination.CLEAR_SITE_DATA -> showClearSite = true
            SettingsDestination.INJECT -> showInject = true
            SettingsDestination.URL_TOOLS -> showUrlTools = true
            SettingsDestination.LINK_PREVIEW -> previewUrl = currentUrl()
            SettingsDestination.FLEET_PANELS -> showSwitcher = true
            SettingsDestination.TOOL -> entry.toolId?.let { id ->
                when (id) {
                    "network" -> onOpenNetwork()
                    "extensions" -> onOpenExtensions()
                    "scripts" -> onOpenScripts()
                    else -> onOpenTool?.invoke(id)
                }
            }
        }
    }

    @Composable
    fun FindInPageBar() {
        // Find-in-page bar (regular-browser feature).
        if (showFind) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = { findQuery = it; runFind(it) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Find in page") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        activeId?.let { webViews[it]?.findNext(true) }
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        cursorColor = NeonMagenta,
                        focusedLabelColor = NeonCyan,
                    ),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        findMatches > 0 -> "$findOrdinal/$findMatches"
                        findQuery.isBlank() -> ""
                        else -> "0/0"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NavButton("▲", enabled = findMatches > 0) {
                    activeId?.let { webViews[it]?.findNext(false) }
                }
                NavButton("▼", enabled = findMatches > 0) {
                    activeId?.let { webViews[it]?.findNext(true) }
                }
                TextButton(
                    onClick = { closeFind() },
                    colors = ButtonDefaults.textButtonColors(contentColor = NeonMagenta),
                ) { Text("Done") }
            }
        }


    }

    @Composable
    fun LoadingProgressBar() {
        val activeProgress = activeId?.let { progressMap[it] } ?: 0
        val activeLoading = activeId?.let { loadingMap[it] } ?: false
        if (!isPrivateTabLocked && (activeLoading || (activeProgress in 1..99))) {
            LinearProgressIndicator(
                progress = { activeProgress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = NeonCyan,
                trackColor = Color.Transparent,
            )
        } else {
            Spacer(Modifier.height(3.dp))
        }
    }

    @Composable
    fun AntiPhishBannerSection() {
        if (!isPrivateTabLocked && phishBanner) {
            phishResult?.let { r ->
                AntiPhishWarningBanner(
                    result = r,
                    onDismiss = { antiPhish.dismissCurrent() },
                    onReport = {
                        antiPhish.reportCurrent()
                        Toast.makeText(appContext, "Reported to Anti-Phish log", Toast.LENGTH_SHORT).show()
                    },
                    onOpenModule = onOpenAntiPhish,
                )
            }
        }
    }

    @Composable
    fun WebViewPane(paneModifier: Modifier) {
        Box(paneModifier) {
            AndroidView(
                factory = { ctx ->
                    val container = FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                    SwipeRefreshLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        // Dark-neon fleet pull-to-refresh indicator (#0B0F1A container, #00E5FF cyan / #FF2BD6 magenta).
                        setProgressBackgroundColorSchemeColor(0xFF0B0F1A.toInt())
                        setColorSchemeColors(0xFF00E5FF.toInt(), 0xFFFF2BD6.toInt())
                        addView(container)
                        setOnChildScrollUpCallback { _, _ ->
                            !PullToRefreshLogic.canPullToRefresh(
                                url = latestActiveUrl.value,
                                scrollY = latestActiveWebView.value?.scrollY ?: 0,
                                isCrashed = latestIsCrashed.value,
                                isLocked = latestIsLocked.value,
                            )
                        }
                        setOnRefreshListener {
                            val wv = latestActiveWebView.value
                            if (wv != null && PullToRefreshLogic.canPullToRefresh(
                                    url = latestActiveUrl.value,
                                    scrollY = wv.scrollY,
                                    isCrashed = latestIsCrashed.value,
                                    isLocked = latestIsLocked.value,
                                )
                            ) {
                                pullRefreshing = true
                                wv.reload()
                            } else {
                                pullRefreshing = false
                                isRefreshing = false
                            }
                        }
                    }
                },
                update = { swipeRefresh ->
                    val container = swipeRefresh.getChildAt(0) as? FrameLayout ?: return@AndroidView
                    val id = activeId
                    val crashActive = id != null && crashedTabs[id] != null
                    val reloadable = PullToRefreshLogic.isReloadableUrl(activeTab?.url)
                    swipeRefresh.isEnabled = reloadable && !crashActive && !isPrivateTabLocked
                    val loadingNow = id?.let { loadingMap[it] } ?: false
                    swipeRefresh.isRefreshing = pullRefreshing && loadingNow && !isPrivateTabLocked

                    if (id == null) {
                        container.removeAllViews()
                        return@AndroidView
                    }
                    val wv = webViews.getOrPut(id) {
                        buildWebView(id, tabStore.get(id)?.url ?: HOME_URL)
                    }
                    // Night mode is a global toggle: keep every live tab in sync.
                    webViews.values.forEach { applyNightMode(it, nightMode) }
                    val current = container.getChildAt(0)
                    if (current !== wv) {
                        (wv.parent as? ViewGroup)?.removeView(wv)
                        container.removeAllViews()
                        container.addView(wv)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (!isPrivateTabLocked && isNewTabUrl(activeTab?.url)) {
                NewTabPage(
                    isPrivate = activeTab?.incognito == true,
                    onShowAllTools = { showTools = true },
                    modifier = Modifier.fillMaxSize(),
                    onOpenBookmarks = { favoritesOnly = false; showBookmarks = true },
                    onOpenFavorites = { favoritesOnly = true; showBookmarks = true },
                    onOpenHistory = { showHistory = true },
                    onOpenDownloads = { showDownloads = true },
                    onOpenReadingList = { readingStorageBytes = readingListStore.offlineStorageBytes(); showReadingList = true },
                    onShare = { showHomeShare = true },
                    searchEngineLabel = searchEngine.label,
                )
            }
            // Renderer-crash recovery: keep the tab, offer Reload.
            val crashId = activeId
            val crashMsg = crashId?.let { crashedTabs[it] }
            if (!isPrivateTabLocked && crashId != null && crashMsg != null) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(crashMsg, style = MaterialTheme.typography.titleMedium, color = NeonMagenta)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "The page's renderer stopped. Reloading opens it in a fresh WebView.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    TextButton(
                        onClick = {
                            crashedTabs.remove(crashId)
                            val url = tabStore.get(crashId)?.url ?: HOME_URL
                            webViews[crashId] = buildWebView(crashId, url)
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = NeonCyan),
                    ) { Text("Reload") }
                }
            }
            // Private-tab biometric / device-credential lock screen.
            if (isPrivateTabLocked) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0B0F1A))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    com.victorious.browser.ui.components.BrandRing(size = 64.dp, strokeWidth = 5.dp, glow = true)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Private tabs locked",
                        style = MaterialTheme.typography.titleLarge,
                        color = NeonCyan,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Confirm your fingerprint or device screen lock to view private tabs.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!privateLockError.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            privateLockError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = NeonMagenta,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    com.victorious.browser.ui.components.NeonButton(
                        "Unlock private tabs",
                        onClick = { triggerPrivateUnlock() },
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val normalTab = tabs.firstOrNull { !it.incognito }
                        TextButton(
                            onClick = {
                                if (normalTab != null) tabStore.activate(normalTab.id)
                                else tabStore.openTab(HOME_URL)
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = NeonCyan),
                        ) { Text(if (normalTab != null) "Switch to normal tab" else "Open normal tab") }
                        TextButton(
                            onClick = { browserPrefs.setLockPrivateTabs(false) },
                            colors = ButtonDefaults.textButtonColors(contentColor = NeonMagenta),
                        ) { Text("Turn off lock") }
                    }
                }
            }
            if (pickerActive && elementPicker.activeTabId == activeId) {
                ElementPickerBar(
                    selector = pickerSelector,
                    previewing = pickerPreviewing,
                    onBigger = { elementPicker.bigger() },
                    onSmaller = { elementPicker.smaller() },
                    onPreview = { pickerPreviewing = !pickerPreviewing; elementPicker.preview() },
                    onCancel = { stopElementPicker() },
                    onHide = { hidePickedElement() },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Tab strip (quick switch) + tab-count button that opens the full switcher.
        TabBar(
            tabs = tabs,
            groups = groups,
            activeId = activeId,
            favicons = favicons,
            onSelect = { tabStore.activate(it) },
            onClose = { id -> destroyTab(id) },
            onNewTab = { tabStore.openTab(HOME_URL) },
            onShowAll = { showTabSwitcher = true },
        )

        val activeIsPrivate = activeTab?.incognito == true
        val activeOrigin = remember(activeTab?.url, activeIsPrivate) {
            if (activeIsPrivate) null else PasswordOriginPolicy.normalizeOrigin(activeTab?.url)
        }
        val matchingLogins = remember(savedCredentials, activeTab?.url, activeIsPrivate) {
            if (activeIsPrivate) emptyList()
            else passwordStore.matchesFor(activeTab?.url, isPrivateTab = false)
        }
        val visibleSaveProposal = pendingSaveProposal?.takeIf {
            !activeIsPrivate && (activeOrigin == null || it.origin == activeOrigin)
        }
        fun triggerFillCredential(cred: SavedCredential) {
            val id = activeId ?: return
            val tab = tabStore.get(id) ?: return
            if (tab.incognito) return
            if (PasswordOriginPolicy.normalizeOrigin(tab.url) != cred.origin) return
            val wv = webViews[id] ?: return
            wv.evaluateJavascript(PasswordFormScripts.buildFillScript(cred.username, cred.password)) { raw ->
                if (raw?.contains("no_password_field") == true) {
                    Toast.makeText(appContext, "No password field found on this page", Toast.LENGTH_SHORT).show()
                }
            }
        }
        @Composable
        fun PasswordBannersSection() {
            if (visibleSaveProposal != null) {
                SavePasswordBanner(
                    proposal = visibleSaveProposal,
                    onSave = {
                        passwordStore.saveOrUpdate(
                            originOrUrl = visibleSaveProposal.origin,
                            username = visibleSaveProposal.username,
                            password = visibleSaveProposal.password,
                            existingId = visibleSaveProposal.existingId,
                        )
                        pendingSaveProposal = null
                        Toast.makeText(appContext, if (visibleSaveProposal.isUpdate) "Password updated" else "Password saved", Toast.LENGTH_SHORT).show()
                    },
                    onNever = {
                        passwordStore.addNeverSave(visibleSaveProposal.origin)
                        pendingSaveProposal = null
                    },
                    onDismiss = { pendingSaveProposal = null },
                )
            }
            if (!activeIsPrivate && matchingLogins.isNotEmpty() && !isNewTabUrl(activeTab?.url)) {
                FillLoginChipBar(
                    matches = matchingLogins,
                    onFillSingle = { cred -> triggerFillCredential(cred) },
                    onOpenPicker = { showFillPicker = true },
                )
            }
            if (showFillPicker && matchingLogins.isNotEmpty()) {
                FillLoginPickerDialog(
                    matches = matchingLogins,
                    onSelect = { cred ->
                        showFillPicker = false
                        triggerFillCredential(cred)
                    },
                    onDismiss = { showFillPicker = false },
                )
            }
        }

        if (!bottomAddressBar) {
            AddressBarRow()
            SuggestionsBar()
            FindInPageBar()
            LoadingProgressBar()
            AntiPhishBannerSection()
            PasswordBannersSection()
            WebViewPane(Modifier.fillMaxWidth().weight(1f))
            NavControlsRow()
        } else {
            AntiPhishBannerSection()
            PasswordBannersSection()
            WebViewPane(Modifier.fillMaxWidth().weight(1f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .imePadding(),
            ) {
                SuggestionsBar()
                FindInPageBar()
                LoadingProgressBar()
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                AddressBarRow()
                NavControlsRow()
            }
        }
    }

    if (showTools) {
        ToolsSheet(
            onOpen = { id -> onOpenTool?.invoke(id) },
            onDismiss = { showTools = false },
            onSiteSettings = { showSiteSettings = true },
            onSearchPick = { entry -> openSettingsSearchResult(entry) },
        )
    }

    if (showSettingsSearch) {
        SettingsSearchSheet(
            onPick = { entry -> showSettingsSearch = false; openSettingsSearchResult(entry) },
            onDismiss = { showSettingsSearch = false },
        )
    }

    if (showQuickSettings) {
        val quickTab = activeId?.let { tabStore.get(it) }
        val quickUrl = quickTab?.url ?: ""
        QuickSettingsSheet(
            state = QuickSettingsState(
                desktopSite = desktopUa,
                readerMode = activeId?.let { readerTabs.isActive(it) } == true,
                readerAvailable = quickUrl.isNotBlank() && !isNewTabUrl(quickUrl) && quickTab?.incognito != true,
                nightMode = nightMode,
                bottomAddressBar = bottomAddressBar,
                textZoomLabel = TextZoom.label(textZoom),
                canZoomIn = TextZoom.canIncrease(textZoom),
                canZoomOut = TextZoom.canDecrease(textZoom),
                searchSuggestions = searchSuggestionsEnabled,
                lockPrivateTabs = lockPrivateTabs,
            ),
            highlightId = settingsHighlight,
            onDesktopSite = { applyDesktop(it) },
            onReaderMode = { toggleReader() },
            onNightMode = { nightSettings.setEnabled(it) },
            onBottomAddressBar = { browserPrefs.setBottomAddressBar(it) },
            onZoomIn = { applyTextZoom(TextZoom.stepUp(textZoom)) },
            onZoomOut = { applyTextZoom(TextZoom.stepDown(textZoom)) },
            onResetZoom = { applyTextZoom(TextZoom.DEFAULT) },
            onSearchSuggestions = { browserPrefs.setSearchSuggestions(it) },
            onLockPrivateTabs = { browserPrefs.setLockPrivateTabs(it) },
            onDismiss = { showQuickSettings = false; settingsHighlight = null },
        )
    }

    if (showUrlTools) {
        UrlToolsDialog(
            initialUrl = activeTab?.url ?: urlBarText,
            onOpenUrl = { url -> navigateTo(url) },
            onDismiss = { showUrlTools = false },
        )
    }
    if (showInject) {
        InjectionDialog(webView = activeId?.let { webViews[it] }, onDismiss = { showInject = false })
    }

    if (showSwitcher) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        FleetPanelSwitcherSheet(
            panels = panels,
            sheetState = sheetState,
            onDismiss = { showSwitcher = false },
            onOpenCurrent = { openPanelInTab(it, newTab = false) },
            onOpenNewTab = { openPanelInTab(it, newTab = true) },
        )
    }

    if (showScreenshotChoice) {
        com.victorious.browser.screenshot.ScreenshotChoiceDialog(
            onVisible = { takeScreenshot(com.victorious.browser.screenshot.ScreenshotLogic.Mode.VISIBLE) },
            onFullPage = { takeScreenshot(com.victorious.browser.screenshot.ScreenshotLogic.Mode.FULL_PAGE) },
            onDismiss = { showScreenshotChoice = false },
        )
    }

    screenshotProgress?.let { p ->
        com.victorious.browser.screenshot.ScreenshotProgressDialog(
            progress = p,
            onCancel = {
                screenshotJob?.cancel()
                screenshotProgress = null
            },
        )
    }

    screenshotPreview?.let { preview ->
        com.victorious.browser.screenshot.ScreenshotPreviewSheet(
            preview = preview,
            onSave = { top, bottom ->
                screenshotPendingLegacySave = top to bottom
                if (preview.isPrivateTab) {
                    screenshotPrivateAction = "save"
                } else if (
                    com.victorious.browser.screenshot.ScreenshotSaver.needsLegacyPermission() &&
                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                ) {
                    screenshotStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    screenshotPendingLegacySave = null
                    saveScreenshotToGallery(top, bottom)
                }
            },
            onShare = { top, bottom ->
                screenshotPendingLegacySave = top to bottom
                if (preview.isPrivateTab) screenshotPrivateAction = "share" else {
                    screenshotPendingLegacySave = null
                    shareScreenshot(top, bottom)
                }
            },
            onDiscard = { screenshotPreview = null },
        )
    }

    screenshotPrivateAction?.let { action ->
        com.victorious.browser.screenshot.PrivateScreenshotConfirmDialog(
            action = action,
            onConfirm = {
                screenshotPrivateAction = null
                val pending = screenshotPendingLegacySave
                screenshotPendingLegacySave = null
                if (pending != null) {
                    if (action == "share") {
                        shareScreenshot(pending.first, pending.second)
                    } else if (
                        com.victorious.browser.screenshot.ScreenshotSaver.needsLegacyPermission() &&
                        ContextCompat.checkSelfPermission(appContext, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    ) {
                        screenshotPendingLegacySave = pending
                        screenshotStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        saveScreenshotToGallery(pending.first, pending.second)
                    }
                }
            },
            onDismiss = { screenshotPrivateAction = null; screenshotPendingLegacySave = null },
        )
    }

    if (showReadingList) {
        ReadingListSheet(
            items = readingList,
            saveOfflineToo = saveOfflineToo,
            storageBytes = readingStorageBytes,
            faviconPath = { readingListStore.faviconFile(it)?.absolutePath },
            hasOfflineCopy = { readingListStore.archiveFile(it) != null || readingListStore.textFile(it) != null },
            onToggleSaveOfflineToo = { readingListStore.setSaveOfflineToo(it) },
            onOpenOnline = { item -> showReadingList = false; doOpenUrl(item.url, newTab = true, incognito = false) },
            onOpenOffline = { item -> showReadingList = false; openOfflineCopy(item) },
            onSetRead = { item, read -> readingListStore.setRead(item.id, read) },
            onShare = { item -> shareText(item.url) },
            onDelete = { item -> readingListStore.remove(item.id); readingStorageBytes = readingListStore.offlineStorageBytes() },
            onDeleteAllOffline = {
                readingListStore.deleteAllOfflineCopies()
                readingStorageBytes = readingListStore.offlineStorageBytes()
                toast("Offline copies deleted")
            },
            onDeleteAll = {
                readingListStore.deleteAll()
                readingStorageBytes = readingListStore.offlineStorageBytes()
                toast("Reading list deleted")
            },
            onDismiss = { showReadingList = false },
        )
    }

    if (showBookmarks) {
        BookmarksSheet(
            bookmarks = bookmarks,
            onDismiss = { showBookmarks = false },
            onOpen = { bm -> showBookmarks = false; doOpenUrl(bm.url, newTab = false) },
            onOpenNewTab = { bm -> showBookmarks = false; doOpenUrl(bm.url, newTab = true) },
            onRemove = { bm -> bookmarkStore.remove(bm.url) },
            onImportBookmarks = { candidates -> bookmarkStore.importBookmarks(candidates) },
            favoritesOnly = favoritesOnly,
            onToggleFavorite = { bm -> bookmarkStore.toggleFavorite(bm.url) },
        )
    }

    if (showHomeShare && !isPrivateTabLocked) {
        SavedLinkShareSheet(
            bookmarks = bookmarks,
            onDismiss = { showHomeShare = false },
            onShare = { bm ->
                showHomeShare = false
                if (isShareableBookmarkUrl(bm.url)) shareText(bm.url)
            },
        )
    }

    if (showBackupRestore) {
        com.victorious.browser.backup.BackupRestoreSheet(onDismiss = { showBackupRestore = false })
    }

    if (showPasswords) {
        PasswordsSheet(
            credentials = savedCredentials,
            neverSaveOrigins = neverSaveOrigins,
            savePasswordsEnabled = savePasswordsEnabled,
            onToggleSaveEnabled = { passwordStore.setSavePasswordsEnabled(it) },
            onSaveCredential = { originOrUrl, username, password, existingId ->
                passwordStore.saveOrUpdate(originOrUrl, username, password, existingId)
            },
            onDeleteCredential = { passwordStore.delete(it) },
            onRemoveNeverSave = { passwordStore.removeNeverSave(it) },
            onClearNeverSave = { passwordStore.clearNeverSave() },
            onDismiss = { showPasswords = false; settingsHighlight = null },
            highlightId = settingsHighlight,
        )
    }

    if (showHistory) {
        HistorySheet(
            history = history,
            onDismiss = { showHistory = false },
            onOpen = { h -> showHistory = false; doOpenUrl(h.url, newTab = false) },
            onOpenNewTab = { h -> showHistory = false; doOpenUrl(h.url, newTab = true) },
            onRemove = { h -> historyStore.remove(h.url) },
            onClearAll = { historyStore.clear() },
        )
    }

    if (showDownloads) {
        DownloadsSheet(
            records = downloads,
            statusOf = { downloadStore.status(it) },
            onDismiss = { showDownloads = false },
            onOpenFile = { r ->
                val uri = downloadStore.fileUri(r.downloadId)
                if (uri == null) {
                    Toast.makeText(appContext, "File not available", Toast.LENGTH_SHORT).show()
                } else {
                    val view = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, r.mimeType.ifBlank { context.contentResolver.getType(uri) ?: "*/*" })
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(view) }
                        .onFailure { Toast.makeText(appContext, "No app can open this file", Toast.LENGTH_SHORT).show() }
                }
            },
            onRemove = { r, deleteFile -> downloadStore.remove(r.downloadId, deleteFile) },
            scanLabel = { id ->
                @Suppress("UNUSED_EXPRESSION") scanResultsVersion
                downloadScanner.find(com.victorious.browser.filescan.DownloadScanner.downloadKey(id))?.let {
                    (if (it.deleted) "Deleted" else it.verdict.label) to com.victorious.browser.filescan.verdictColor(it.verdict)
                }
            },
            onScan = { r ->
                val existing = downloadScanner.find(com.victorious.browser.filescan.DownloadScanner.downloadKey(r.downloadId))
                if (existing != null) {
                    scanTargetDownload = r
                    scanTargetUri = existing.fileUri?.let { android.net.Uri.parse(it) } ?: downloadScanner.downloadUri(r.downloadId)
                    scanShown = existing
                    scanError = null
                    scanSheetOpen = true
                } else {
                    runFileScan(r, null, manual = true, showSheet = true)
                }
            },
            scanHeader = {
                com.victorious.browser.filescan.DownloadScanSettingsSection(
                    onScanFile = { scanFilePicker.launch(arrayOf("*/*")) },
                )
            },
        )
    }

    if (scanSheetOpen) {
        com.victorious.browser.filescan.ScanResultSheet(
            scan = scanShown,
            scanning = scanRunning,
            error = scanError,
            canDelete = scanTargetUri != null,
            onKeep = { scanSheetOpen = false },
            onDelete = {
                val shown = scanShown
                val uri = scanTargetUri
                val dl = scanTargetDownload
                val ok = runCatching {
                    if (dl != null) {
                        downloadStore.remove(dl.downloadId, deleteFile = true)
                        true
                    } else if (uri != null) {
                        if (uri.scheme == "file") java.io.File(uri.path ?: "").delete()
                        else android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) ||
                            context.contentResolver.delete(uri, null, null) > 0
                    } else false
                }.getOrDefault(false)
                if (ok && shown != null) {
                    downloadScanner.markDeleted(shown.key)
                    scanShown = shown.copy(deleted = true)
                    Toast.makeText(appContext, "File deleted", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(appContext, "Couldn't delete this file", Toast.LENGTH_SHORT).show()
                }
            },
            onRescanOnline = {
                runFileScan(scanTargetDownload, if (scanTargetDownload == null) scanTargetUri else null, manual = true, showSheet = true)
            },
        )
    }

    if (showTabSwitcher) {
        TabSwitcherSheet(
            tabs = tabs,
            activeId = activeId,
            favicons = favicons,
            onDismiss = { showTabSwitcher = false },
            onSelect = { tabStore.activate(it); showTabSwitcher = false },
            onClose = { destroyTab(it) },
            onNewTab = { tabStore.openTab(HOME_URL); showTabSwitcher = false },
            onNewPrivate = { tabStore.openTab(HOME_URL, incognito = true); showTabSwitcher = false },
            onCloseOthers = {
                val keep = activeId
                tabs.map { it.id }.filter { it != keep }.forEach { destroyTab(it) }
            },
            onCloseAll = {
                tabs.map { it.id }.forEach { destroyTab(it) }
                showTabSwitcher = false
            },
            groups = groups,
            privateTabsLocked = lockPrivateTabs && !privateUnlocked,
            onUnlockPrivate = { triggerPrivateUnlock() },
            onCreateGroup = { name, color, tabIds -> tabStore.createGroup(name, color, tabIds) },
            onRenameGroup = { gid, name -> tabStore.renameGroup(gid, name) },
            onRecolorGroup = { gid, color -> tabStore.recolorGroup(gid, color) },
            onToggleGroupCollapsed = { gid -> tabStore.toggleGroupCollapsed(gid) },
            onDeleteGroup = { gid -> tabStore.deleteGroup(gid) },
            onAssignTabToGroup = { tid, gid -> tabStore.assignTabToGroup(tid, gid) },
        )
    }

    if (showEngineDialog) {
        SearchEngineDialog(
            current = searchEngine,
            customTemplate = customSearchTemplate,
            onPick = { browserPrefs.setSearchEngine(it); showEngineDialog = false },
            onSetCustom = { template ->
                browserPrefs.setCustomSearchTemplate(template)
                browserPrefs.setSearchEngine(SearchEngine.CUSTOM)
                showEngineDialog = false
            },
            onDismiss = { showEngineDialog = false },
            searchSuggestionsEnabled = searchSuggestionsEnabled,
            onToggleSearchSuggestions = { browserPrefs.setSearchSuggestions(it) },
        )
    }

    pendingPdfDownload?.let { (pdfUrl, pdfUa, pdfDisp) ->
        val pdfFileName = PdfViewerLogic.safeFileName(pdfUrl, pdfDisp)
        PdfLinkChoiceDialog(
            url = pdfUrl,
            fileName = pdfFileName,
            onViewInBrowser = {
                pendingPdfDownload = null
                activePdfSource = PdfSource.RemoteUrl(
                    url = pdfUrl,
                    displayName = pdfFileName,
                    userAgent = pdfUa,
                    isPrivateTab = activeTab?.incognito == true,
                )
            },
            onDownloadFile = {
                pendingPdfDownload = null
                startDownloadImpl(pdfUrl, pdfUa, pdfDisp, "application/pdf")
            },
            onDismiss = { pendingPdfDownload = null },
        )
    }

    activePdfSource?.let { source ->
        PdfViewerDialog(
            source = source,
            onDownloadInstead = { url ->
                startDownloadImpl(url, activeId?.let { webViews[it]?.settings?.userAgentString }, null, "application/pdf")
            },
            onDismiss = { activePdfSource = null },
        )
    }

    if (showTranslateDialog) {
        TranslatePageDialog(
            currentUrl = currentUrl(),
            targetLangCode = translateTargetLang,
            customLibreTranslateUrl = customTranslateUrl,
            onSelectTargetLang = { browserPrefs.setTranslateTargetLang(it) },
            onSaveCustomLibreTranslateUrl = { browserPrefs.setCustomTranslateUrl(it) },
            onOpenTranslateUrl = { url, newTab -> doOpenUrl(url, newTab = newTab) },
            onExtractPageText = { cb ->
                val wv = activeId?.let { webViews[it] }
                if (wv == null) {
                    cb("")
                } else {
                    wv.evaluateJavascript(PageTranslateLogic.extractPageTextScript()) { raw ->
                        cb(PageTranslateLogic.decodeJsStringResult(raw))
                    }
                }
            },
            onCopyText = { text -> copyText(text) },
            onDismiss = { showTranslateDialog = false },
        )
    }

    if (showDohDialog) {
        DohSettingsDialog(
            currentProvider = dohProvider,
            currentCustomUrl = dohCustomUrl,
            proxyRunning = proxyOn,
            onSelectProvider = { browserPrefs.setDohProvider(it) },
            onSaveCustomUrl = { browserPrefs.setDohCustomUrl(it) },
            onDismiss = { showDohDialog = false },
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            onOpenUrl = { url ->
                showQrScanner = false
                navigateTo(url)
            },
            onSearchText = { text ->
                showQrScanner = false
                urlBarText = text
                navigateTo(text)
            },
            onCheckLink = onOpenTool?.let { open ->
                { url ->
                    showQrScanner = false
                    com.victorious.browser.linkcheck.LinkCheckHandoff.request(url, activeTab?.incognito == true)
                    open("linkcheck")
                }
            },
            onCopy = { text -> copyText(text) },
            onDismiss = { showQrScanner = false },
        )
    }

    linkMenu?.let { (url, isImage) ->
        LinkMenuDialog(
            url = url,
            isImage = isImage,
            onDismiss = { linkMenu = null },
            onOpen = { doOpenUrl(url, newTab = false) },
            onOpenNewTab = { doOpenUrl(url, newTab = true) },
            onOpenBackground = {
                tabStore.openTab(url, activate = false, incognito = activeTab?.incognito == true)
                Toast.makeText(appContext, "Opened in background tab", Toast.LENGTH_SHORT).show()
            },
            onCopy = { copyText(url) },
            onPreview = { previewUrl = url },
            onCheckLink = onOpenTool?.let { open ->
                {
                    com.victorious.browser.linkcheck.LinkCheckHandoff.request(url, activeTab?.incognito == true)
                    open("linkcheck")
                }
            },
            onShare = { shareText(url) },
            onBookmark = {
                bookmarkStore.add(url, "")
                Toast.makeText(appContext, "Bookmarked", Toast.LENGTH_SHORT).show()
            },
            onAddToReadingList = { addLinkToReadingList(url) },
            onDownload = {
                startDownloadImpl(url, activeId?.let { webViews[it]?.settings?.userAgentString }, null, null)
            },
            onReverseImage = longPressImage
                ?.takeIf { com.victorious.browser.osint.research.ReverseImage.isShareableImageUrl(it) }
                ?.let { src ->
                    {
                        com.victorious.browser.osint.research.ResearchHandoff.reverseImage(src, activeTab?.incognito == true)
                        onOpenTool?.invoke("research")
                        Unit
                    }
                },
        )
    }

    val pickList = sharedPick
    if (pickList != null && previewUrl == null) {
        com.victorious.browser.linkembed.SharedLinkPickerDialog(
            urls = pickList,
            onPick = { previewUrl = it },
            onCopyAll = { copyText(pickList.joinToString("\n"), "Copied ${pickList.size} links") },
            onDismiss = { sharedPick = null },
        )
    }

    previewUrl?.let { target ->
        com.victorious.browser.linkembed.LinkPreviewSheet(
            initialUrl = target,
            isPrivate = activeTab?.incognito == true,
            onDismiss = { previewUrl = null },
            // Opening a link leaves the share flow; closing the sheet returns to the picker.
            onOpen = { u -> sharedPick = null; doOpenUrl(u, newTab = false) },
            onOpenNewTab = { u -> sharedPick = null; doOpenUrl(u, newTab = true) },
            onCopy = { text, toast -> copyText(text, toast) },
        )
    }

    if (showCookies) {
        CookieJarSheet(
            url = currentUrl(),
            cookies = cookieRows,
            onDismiss = { showCookies = false },
            onRefresh = { refreshCookies() },
            onSave = { name, value ->
                runCatching {
                    BrowserRecon.setCookie(activeId?.let { webViews[it] }, currentUrl(), name, value)
                }.onFailure {
                    Toast.makeText(appContext, "Cookie not set: ${it.message}", Toast.LENGTH_SHORT).show()
                }
                refreshCookies()
            },
            onDelete = { name ->
                BrowserRecon.deleteCookie(activeId?.let { webViews[it] }, currentUrl(), name)
                refreshCookies()
            },
            onExport = {
                val json = CookieJarLogic.exportJson(currentUrl(), cookieRows, System.currentTimeMillis())
                copyText(json, "Cookie jar JSON copied")
            },
        )
    }

    if (showStorage) {
        StorageInspectorSheet(
            dump = storageDump,
            loading = storageLoading,
            onDismiss = { showStorage = false },
            onRefresh = { refreshStorage() },
            onSet = { store, key, value -> evalStorage(StorageInspector.setScript(store, key, value)) },
            onDelete = { store, key -> evalStorage(StorageInspector.removeScript(store, key)) },
            onClear = { store -> evalStorage(StorageInspector.clearScript(store)) },
            onExport = {
                val dump = storageDump
                if (dump == null) {
                    Toast.makeText(appContext, "Nothing to export yet", Toast.LENGTH_SHORT).show()
                } else {
                    copyText(StorageInspector.exportJson(dump, System.currentTimeMillis()), "Storage JSON copied")
                }
            },
        )
    }

    if (showConsole) {
        val id = activeId
        ConsoleSheet(
            entries = id?.let { consoleLogs[it] }.orEmpty(),
            onDismiss = { showConsole = false },
            onClear = { if (id != null) consoleLogs[id] = emptyList() },
            onCopy = {
                val text = id?.let { consoleLogs[it] }.orEmpty().joinToString("\n") { ConsoleLog.format(it) }
                copyText(text.ifBlank { "(empty)" }, "Console copied")
            },
        )
    }

    if (showClearSite) {
        val origin = SiteData.originOf(currentUrl())
        ClearSiteDataDialog(
            origin = origin,
            onDismiss = { showClearSite = false },
            onConfirm = {
                val wv = activeId?.let { webViews[it] }
                val url = currentUrl()
                BrowserRecon.clearCookiesForUrl(wv, url)
                origin?.let { BrowserRecon.clearOriginStorage(wv, it) }
                wv?.evaluateJavascript(SiteData.clearStorageScript()) { }
                showClearSite = false
                Toast.makeText(appContext, "Cleared site data for ${origin ?: url}", Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (showDashboard) {
        PrivacyDashboardSheet(
            host = hostOf(currentUrl()),
            stats = activeId?.let { privacyPages[it] },
            sessionBlocked = sessionBlocked,
            settings = privacy,
            onOpenSettings = { showDashboard = false; showPrivacySettings = true },
            onOpenAdblock = { showDashboard = false; showAdblockSheet = true },
            onDismiss = { showDashboard = false },
        )
    }
    if (showFire) {
        FireSheet(
            host = hostOf(currentUrl()),
            fireproofCount = fireproofHosts.size,
            onFire = { runFire(it) },
            onDismiss = { showFire = false },
        )
    }
    if (showPrivacySettings) {
        PrivacySettingsSheet(
            settings = privacy,
            onOpenAdblock = { showPrivacySettings = false; showAdblockSheet = true },
            onDismiss = { showPrivacySettings = false; settingsHighlight = null },
            highlightId = settingsHighlight,
        )
    }
    if (showAdblockSheet) {
        val adHost = activeTab?.url?.let { HostUtil.hostOf(it) }
        val adPageCount = activeId?.let { privacyPages[it]?.adBlockedCount } ?: 0
        AdblockSheet(
            host = adHost,
            pageAdBlocked = adPageCount,
            sessionAdBlocked = sessionAdBlocked,
            browserPrefs = browserPrefs,
            onDismiss = { showAdblockSheet = false },
            canHideElement = ReadingListLogic.isWebUrl(activeTab?.url) && activeId?.let { webViews[it] } != null,
            onHideElement = { showAdblockSheet = false; startElementPicker() },
        )
    }

    if (showCertInfo) {
        val cert = activeId?.let { certs[it] }
        AlertDialog(
            onDismissRequest = { showCertInfo = false },
            title = { Text("TLS certificate (as seen by WebView)") },
            text = {
                Text(
                    if (cert == null) "No certificate for this page." else certSummary(cert, proxyOn),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = { TextButton(onClick = { showCertInfo = false }) { Text("Close", color = NeonCyan) } },
        )
    }

    if (meshChecking) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Checking mesh…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Resolving mesh target and probing reachability.")
                }
            },
            confirmButton = {},
        )
    }

    meshBlock?.let { blocked ->
        AlertDialog(
            onDismissRequest = { meshBlock = null },
            title = {
                Text(
                    when (blocked.reason) {
                        MeshBlockReason.TUNNEL_DOWN -> "Mesh tunnel down"
                        MeshBlockReason.UNREACHABLE -> "Mesh node unreachable"
                        MeshBlockReason.UNKNOWN_HOST -> "Unknown mesh host"
                        MeshBlockReason.NOT_MESH_PANEL -> "Not a mesh panel"
                    },
                )
            },
            text = { Text(blocked.message) },
            confirmButton = {
                val retryPanel = pendingMeshPanel
                if (retryPanel != null && blocked.reason != MeshBlockReason.NOT_MESH_PANEL) {
                    TextButton(onClick = {
                        meshBlock = null
                        openPanelInTab(retryPanel, pendingMeshNewTab)
                    }) { Text("Retry", color = NeonCyan) }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    meshBlock = null
                    pendingMeshPanel = null
                }) { Text("Dismiss", color = NeonMagenta) }
            },
        )
    }

    // ---- Round 1 overlays / dialogs ----
    if (showSiteSettings) {
        SiteSettingsSheet(
            host = SitePermissionLogic.hostKey(currentUrl()),
            store = sitePerms,
            onDismiss = {
                showSiteSettings = false
                // Live-apply JavaScript change to the active tab.
                val id = activeId ?: return@SiteSettingsSheet
                webViews[id]?.let { applyJsForHost(it, SitePermissionLogic.hostKey(currentUrl()), tabStore.get(id)?.incognito == true) }
            },
        )
    }

    pendingSitePrompt?.let { prompt ->
        val (host, perms, isPrivate) = when (prompt) {
            is PendingSitePrompt.Media -> Triple(prompt.host, prompt.permissions, prompt.isPrivate)
            is PendingSitePrompt.Geo -> Triple(prompt.host, listOf(SitePermission.LOCATION), prompt.isPrivate)
        }
        SitePermissionPromptDialog(
            host = host,
            permissions = perms,
            isPrivate = isPrivate,
            onChoice = { choice ->
                when (prompt) {
                    is PendingSitePrompt.Media -> {
                        val persist = SitesJustWork.applyPermissionChoice(prompt.request, choice, prompt.isPrivate)
                        // Always / Block persist on non-private tabs; Allow once grants now and stores nothing.
                        if (persist != null) perms.forEach { setHostDecision(host, it, persist, isPrivate = false) }
                    }
                    is PendingSitePrompt.Geo -> {
                        val persist = SitesJustWork.applyGeoChoice(prompt.origin, prompt.callback, choice, prompt.isPrivate)
                        if (persist != null) setHostDecision(host, SitePermission.LOCATION, persist, isPrivate = false)
                    }
                }
                pendingSitePrompt = null
            },
            onDismiss = {
                when (prompt) {
                    is PendingSitePrompt.Media -> prompt.request.deny()
                    is PendingSitePrompt.Geo -> prompt.callback.invoke(prompt.origin, false, false)
                }
                pendingSitePrompt = null
            },
        )
    }


    if (showPopupBlockedDialog) {
        val host = popupBlockedHost
        AlertDialog(
            onDismissRequest = { showPopupBlockedDialog = false },
            title = { Text("Pop-up blocked", color = NeonMagenta) },
            text = {
                Text(
                    if (host.isNullOrBlank()) "A page tried to open a pop-up."
                    else "$host tried to open a pop-up window.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!host.isNullOrBlank()) {
                        allowOncePopups.value = allowOncePopups.value + host
                        Toast.makeText(appContext, "Pop-ups allowed once for $host", Toast.LENGTH_SHORT).show()
                    }
                    popupBlockedHost = null
                    showPopupBlockedDialog = false
                }) { Text("Allow once", color = NeonCyan) }
            },
            dismissButton = {
                Row {
                    if (!host.isNullOrBlank() && tabStore.activeTab()?.incognito != true) {
                        TextButton(onClick = {
                            sitePerms.set(host, SitePermission.POPUPS, PermissionDecision.ALLOW)
                            Toast.makeText(appContext, "Pop-ups always allowed for $host", Toast.LENGTH_SHORT).show()
                            popupBlockedHost = null
                            showPopupBlockedDialog = false
                        }) { Text("Always for site", color = NeonCyan) }
                    }
                    TextButton(onClick = {
                        showPopupBlockedDialog = false
                        popupBlockedHost = null
                    }) { Text("Keep blocked", color = NeonMagenta) }
                }
            },
        )
    }

    pendingExternalUrl?.let { url ->
        val scheme = ExternalScheme.schemeOf(url) ?: "?"
        ExternalLinkConfirmDialog(
            scheme = scheme,
            onOpen = {
                pendingExternalUrl = null
                when (val r = ExternalLaunch.launch(context, url)) {
                    ExternalLaunch.Result.Launched -> Unit
                    ExternalLaunch.Result.Failed ->
                        Toast.makeText(appContext, "No app can open this link", Toast.LENGTH_SHORT).show()
                    is ExternalLaunch.Result.Fallback -> {
                        val id = activeId
                        if (id != null) webViews[id]?.let { VictoriousWebViewClient.privacyLoad(it, r.url, id, privacy) }
                        else tabStore.openTab(r.url)
                    }
                }
            },
            onDismiss = { pendingExternalUrl = null },
        )
    }

    // HTML5 fullscreen video overlay (covers the whole browser chrome).
    val fsView = fullscreenView
    if (fsView != null) {
        AndroidView(
            factory = { ctx ->
                android.widget.FrameLayout(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { container ->
                if (fsView.parent !== container) {
                    (fsView.parent as? ViewGroup)?.removeView(fsView)
                    container.removeAllViews()
                    container.addView(
                        fsView,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }

    // Optional PiP: when the user leaves the app while a video is fullscreen, try PiP.
    androidx.compose.runtime.DisposableEffect(fullscreenView, activity) {
        val act = activity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE &&
                fullscreenSession.isActive &&
                act != null &&
                SitesJustWork.canEnterPip(act) &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ) {
                runCatching {
                    act.enterPictureInPictureMode(PictureInPictureParams.Builder().build())
                }
            }
        }
        val lifecycle = (act as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
}

@Composable
private fun TabBar(
    tabs: List<BrowserTab>,
    groups: List<TabGroup> = emptyList(),
    activeId: String?,
    favicons: SnapshotStateMap<String, Bitmap?>,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    onNewTab: () -> Unit,
    onShowAll: () -> Unit,
) {
    val groupColorById = remember(groups) { groups.associate { it.id to Color(it.color.argb) } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(tabs, key = { it.id }) { tab ->
                TabChip(
                    tab = tab,
                    active = tab.id == activeId,
                    favicon = favicons[tab.id],
                    groupColor = tab.groupId?.let { groupColorById[it] },
                    onSelect = { onSelect(tab.id) },
                    onClose = { onClose(tab.id) },
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        TextButton(
            onClick = onNewTab,
            colors = ButtonDefaults.textButtonColors(contentColor = NeonCyan),
        ) { Text("＋", style = MaterialTheme.typography.titleMedium) }
        // Tab-count square, Chrome-style: opens the full tab switcher.
        Box(
            Modifier
                .size(28.dp)
                .border(1.5.dp, NeonCyan, RoundedCornerShape(6.dp))
                .clickable(onClick = onShowAll),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (tabs.size > 99) ":D" else tabs.size.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = NeonCyan,
            )
        }
    }
}

@Composable
private fun ReconChip(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .padding(start = 4.dp)
            .widthIn(max = 150.dp)
            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private fun certSummary(cert: SslCertificate, proxyOn: Boolean): String {
    val fmt = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
    val sb = StringBuilder()
    sb.append("Issued to: ").append(cert.issuedTo?.dName.orEmpty()).append("\n\n")
    sb.append("Issued by: ").append(cert.issuedBy?.dName.orEmpty()).append("\n\n")
    cert.validNotBeforeDate?.let { sb.append("Valid from: ").append(fmt.format(it)).append("\n") }
    cert.validNotAfterDate?.let { sb.append("Valid until: ").append(fmt.format(it)).append("\n") }
    if (proxyOn) {
        sb.append("\nThe inspection proxy is on, so this is the certificate the proxy presented to WebView ")
            .append("(normally issued by the Victorious inspection CA), not the origin server's certificate.")
    } else {
        sb.append("\nShown as reported by WebView after the load. It is not an independent validation.")
    }
    return sb.toString()
}

@Composable
private fun TabChip(
    tab: BrowserTab,
    active: Boolean,
    favicon: Bitmap?,
    groupColor: Color? = null,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val border = when {
        active -> NeonCyan
        groupColor != null -> groupColor.copy(alpha = 0.7f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    }
    Row(
        modifier = Modifier
            .height(32.dp)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .background(
                if (active) NeonCyan.copy(alpha = 0.12f) else Color.Transparent,
                RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (groupColor != null && !tab.incognito) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(groupColor),
            )
            Spacer(Modifier.width(5.dp))
        }
        if (favicon != null) {
            Image(
                bitmap = favicon.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = tabLabel(tab),
            style = MaterialTheme.typography.labelMedium,
            color = if (active) NeonCyan else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 120.dp),
        )
        if (tab.incognito) {
            Spacer(Modifier.width(4.dp))
            Text("P", style = MaterialTheme.typography.labelSmall, color = NeonMagenta)
        }
        Spacer(Modifier.width(4.dp))
        Text(
            "✕",
            style = MaterialTheme.typography.labelMedium,
            color = NeonMagenta,
            modifier = Modifier
                .clickable(onClick = onClose)
                .padding(horizontal = 2.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FleetPanelSwitcherSheet(
    panels: List<Panel>,
    sheetState: androidx.compose.material3.SheetState,
    onDismiss: () -> Unit,
    onOpenCurrent: (Panel) -> Unit,
    onOpenNewTab: (Panel) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(
                "Quick panel switch",
                style = MaterialTheme.typography.titleMedium,
                color = NeonMagenta,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Filter panels") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            val filtered = panels.filter {
                query.isBlank() ||
                    it.name.contains(query, ignoreCase = true) ||
                    it.url.contains(query, ignoreCase = true)
            }
            if (filtered.isEmpty()) {
                Text(
                    "No matching panels.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column {
                filtered.forEach { panel ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    panel.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (panel.reachOverMesh) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "mesh",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NeonMagenta,
                                    )
                                }
                            }
                            Text(
                                panel.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { onOpenCurrent(panel) }) {
                            Text("Open", color = NeonCyan)
                        }
                        TextButton(onClick = { onOpenNewTab(panel) }) {
                            Text("New tab", color = NeonCyan)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val description = when (label) {
        "◀" -> "Back"
        "▶" -> "Forward"
        "✕" -> "Stop loading"
        else -> "Reload"
    }
    IconButton(onClick = onClick, enabled = enabled) {
        Text(label, style = MaterialTheme.typography.titleMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.clearAndSetSemantics { contentDescription = description })
    }
}

/** Tab label: page title if known, else the host, else the raw URL. */
internal fun tabLabel(tab: BrowserTab): String {
    if (isNewTabUrl(tab.url)) return "New tab"
    if (tab.title.isNotBlank()) return tab.title
    return hostOf(tab.url) ?: tab.url.ifBlank { "New tab" }
}

internal fun hostOf(url: String): String? =
    runCatching { URI(url).host }.getOrNull()?.takeIf { it.isNotBlank() }
