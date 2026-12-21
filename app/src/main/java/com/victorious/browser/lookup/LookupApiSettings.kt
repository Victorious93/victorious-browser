package com.victorious.browser.lookup

import android.content.Context
import com.victorious.browser.osint.research.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Minimal secret storage contract so the BYO-key logic can be unit-tested with a test double. */
interface SecretStore {
    fun put(name: String, value: String)
    fun get(name: String): String?
    fun clear(name: String)
}

/** [SecretBox] (Android Keystore AES-GCM, app-private prefs) behind [SecretStore]. */
class SecretBoxStore(context: Context) : SecretStore {
    private val box = SecretBox(context.applicationContext)
    override fun put(name: String, value: String) = box.put(name, value)
    override fun get(name: String): String? = box.get(name)
    override fun clear(name: String) = box.put(name, "")
}

/**
 * Optional bring-your-own Melissa (or compatible) API key. Local only, OFF by default,
 * never required. The key is encrypted with [SecretBox], masked in the UI, never logged.
 */
class LookupApiSettings(private val store: SecretStore, context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("lookup_settings", Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    /** Whether the user chose to use their own key. Off by default. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _hasKey = MutableStateFlow(!store.get(KEY_MELISSA).isNullOrBlank())
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    fun setEnabled(v: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, v).apply()
        _enabled.value = v
    }

    /** Saves the trimmed key. Blank input clears it. Returns false if the key looks invalid. */
    fun saveKey(raw: String): Boolean {
        val k = raw.trim()
        if (k.isEmpty()) { clearKey(); return true }
        if (!isPlausibleKey(k)) return false
        store.put(KEY_MELISSA, k)
        _hasKey.value = true
        return true
    }

    fun clearKey() {
        store.clear(KEY_MELISSA)
        _hasKey.value = false
        setEnabled(false)
    }

    /** The key, only when one is saved AND the user enabled it. Never put this in logs or UI text. */
    fun activeKey(): String? = if (_enabled.value) store.get(KEY_MELISSA)?.takeIf { it.isNotBlank() } else null

    /** Masked form for display, e.g. bullets + last 4 characters. Never returns the full key. */
    fun maskedKey(): String? = store.get(KEY_MELISSA)?.takeIf { it.isNotBlank() }?.let { mask(it) }

    companion object {
        const val KEY_MELISSA = "lookup_melissa_api_key"
        private const val KEY_ENABLED = "byo_key_enabled"

        fun isPlausibleKey(k: String): Boolean = k.length in 6..128 && k.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        fun mask(key: String): String {
            val k = key.trim()
            if (k.isEmpty()) return ""
            if (k.length <= 4) return "••••"
            return "••••" + k.takeLast(4)
        }

        @Volatile private var instance: LookupApiSettings? = null
        fun get(context: Context): LookupApiSettings =
            instance ?: synchronized(this) { instance ?: LookupApiSettings(SecretBoxStore(context), context).also { instance = it } }
    }
}
