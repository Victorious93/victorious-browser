package com.victorious.browser.urltools

import android.content.Context
import com.victorious.browser.osint.research.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's own VirusTotal API key. Empty by default: [UrlScanner.checkVirusTotal] is not
 * called when it is blank. The key is sent only as the x-apikey header on VirusTotal's own
 * API; it is not logged and not included in exports.
 *
 * Stored encrypted in [SecretBox] (AES-GCM, key in the Android Keystore), like the
 * Have I Been Pwned key. A key saved by older builds in plain SharedPreferences is moved
 * into [SecretBox] on first use and the plain copy is deleted.
 */
class VirusTotalSettings private constructor(context: Context) {
    private val secrets = SecretBox(context)
    private val _value = MutableStateFlow(load(context.applicationContext))
    val apiKey: StateFlow<String> = _value.asStateFlow()

    fun setApiKey(value: String) {
        val v = value.trim()
        runCatching { secrets.put(SecretBox.VIRUSTOTAL, v) }
        _value.value = v
    }

    private fun load(context: Context): String {
        val legacy = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = legacy.getString(KEY_LEGACY, null)
        if (!old.isNullOrBlank()) {
            val moved = runCatching { secrets.put(SecretBox.VIRUSTOTAL, old); secrets.get(SecretBox.VIRUSTOTAL) == old.trim() }.getOrDefault(false)
            if (moved) legacy.edit().remove(KEY_LEGACY).apply() else return old
        }
        return runCatching { secrets.get(SecretBox.VIRUSTOTAL) }.getOrNull().orEmpty()
    }

    companion object {
        private const val PREFS = "virustotal_settings"
        private const val KEY_LEGACY = "api_key"

        @Volatile private var instance: VirusTotalSettings? = null

        fun get(context: Context): VirusTotalSettings =
            instance ?: synchronized(this) {
                instance ?: VirusTotalSettings(context).also { instance = it }
            }
    }
}
