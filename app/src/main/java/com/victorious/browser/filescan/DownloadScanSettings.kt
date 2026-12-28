package com.victorious.browser.filescan

import android.content.Context
import com.victorious.browser.osint.research.SecretBox
import com.victorious.browser.urltools.UrlHausSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Download scan settings.
 * - [autoScan]: local (offline) checks after each finished download. Default ON.
 * - [onlineLookups]: send only the file's SHA-256 fingerprint to MalwareBazaar / VirusTotal. Default OFF.
 *
 * The abuse.ch Auth-Key is the same free key used for URLhaus in Check link, so it is read from
 * and saved to the same encrypted [SecretBox] slot ([SecretBox.URLHAUS]). The VirusTotal key is
 * the one saved in Check link ([com.victorious.browser.urltools.VirusTotalSettings]).
 */
class DownloadScanSettings private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _autoScan = MutableStateFlow(prefs.getBoolean(K_AUTO, true))
    val autoScan: StateFlow<Boolean> = _autoScan.asStateFlow()

    private val _onlineLookups = MutableStateFlow(prefs.getBoolean(K_ONLINE, false))
    val onlineLookups: StateFlow<Boolean> = _onlineLookups.asStateFlow()

    fun setAutoScan(v: Boolean) {
        prefs.edit().putBoolean(K_AUTO, v).apply()
        _autoScan.value = v
    }

    fun setOnlineLookups(v: Boolean) {
        prefs.edit().putBoolean(K_ONLINE, v).apply()
        _onlineLookups.value = v
    }

    /** abuse.ch Auth-Key (shared with URLhaus). Never logged. */
    fun abuseChKey(): String = runCatching { SecretBox(app).get(SecretBox.URLHAUS) }.getOrNull().orEmpty()

    fun setAbuseChKey(v: String) = UrlHausSettings.get(app).setAuthKey(v)

    companion object {
        private const val PREFS = "download_scan_settings"
        private const val K_AUTO = "auto_scan_local"
        private const val K_ONLINE = "online_hash_lookups"

        @Volatile private var instance: DownloadScanSettings? = null
        fun get(context: Context): DownloadScanSettings =
            instance ?: synchronized(this) { instance ?: DownloadScanSettings(context).also { instance = it } }
    }
}
