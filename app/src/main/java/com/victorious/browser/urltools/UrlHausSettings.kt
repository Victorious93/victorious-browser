package com.victorious.browser.urltools

import android.content.Context
import com.victorious.browser.osint.research.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's URLhaus (abuse.ch) Auth-Key, free at https://auth.abuse.ch/. Empty by default:
 * [UrlScanner.checkUrlHaus] is not called when it is blank (abuse.ch requires the key on
 * every call, see [UrlScanner]). Sent only as the Auth-Key header on URLhaus's own API.
 *
 * Stored encrypted in [SecretBox] (AES-GCM, key in the Android Keystore), like the
 * Have I Been Pwned key. A key saved by older builds in plain SharedPreferences is moved
 * into [SecretBox] on first use and the plain copy is deleted.
 */
class UrlHausSettings private constructor(context: Context) {
    private val secrets = SecretBox(context)
    private val _value = MutableStateFlow(load(context.applicationContext))
    val authKey: StateFlow<String> = _value.asStateFlow()

    fun setAuthKey(value: String) {
        val v = value.trim()
        runCatching { secrets.put(SecretBox.URLHAUS, v) }
        _value.value = v
    }

    private fun load(context: Context): String {
        val legacy = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = legacy.getString(KEY_LEGACY, null)
        if (!old.isNullOrBlank()) {
            val moved = runCatching { secrets.put(SecretBox.URLHAUS, old); secrets.get(SecretBox.URLHAUS) == old.trim() }.getOrDefault(false)
            if (moved) legacy.edit().remove(KEY_LEGACY).apply() else return old
        }
        return runCatching { secrets.get(SecretBox.URLHAUS) }.getOrNull().orEmpty()
    }

    companion object {
        private const val PREFS = "urlhaus_settings"
        private const val KEY_LEGACY = "auth_key"

        @Volatile private var instance: UrlHausSettings? = null

        fun get(context: Context): UrlHausSettings =
            instance ?: synchronized(this) {
                instance ?: UrlHausSettings(context).also { instance = it }
            }
    }
}
