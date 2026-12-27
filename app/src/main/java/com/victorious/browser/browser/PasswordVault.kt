package com.victorious.browser.browser

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.victorious.browser.export.EndpointSecurity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * One locally stored login entry. Credentials are encrypted at rest via Android Keystore
 * AES-256-GCM and matched strictly by exact normalized [origin] (scheme://host[:port]).
 */
data class SavedCredential(
    val id: String,
    val origin: String,
    val host: String,
    val username: String,
    val password: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Pending save or update prompt shown in a compact dark-neon banner after a password form
 * submission on an eligible normal (non-private) tab.
 */
data class SavePromptProposal(
    val origin: String,
    val host: String,
    val username: String,
    val password: String,
    val existingId: String? = null,
) {
    val isUpdate: Boolean get() = existingId != null
}

/**
 * Pure origin normalization and eligibility rules for the password vault.
 *
 * Security invariants:
 * - Origins are strictly normalized to scheme://host[:port] (default ports 80/443 omitted).
 * - Only https:// origins OR loopback/private/mesh http:// origins (per [EndpointSecurity.isPrivateHost])
 *   are eligible for saving or autofilling.
 * - Public plain http:// origins are always refused.
 * - Private/incognito tabs are always refused.
 * - Matching is exact-origin only: https://evil.example.com never matches https://example.com,
 *   and http://localhost:8080 never matches https://localhost:8080 or http://localhost:9090.
 */
object PasswordOriginPolicy {
    data class NormalizedOrigin(
        val origin: String,
        val scheme: String,
        val host: String,
        val port: Int,
    )

    fun parseOrigin(rawUrl: String?): NormalizedOrigin? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        val rawHost = uri.host?.lowercase()?.trim().orEmpty()
        if (rawHost.isEmpty()) return null
        val defaultPort = if (scheme == "https") 443 else 80
        val explicitPort = uri.port
        if (explicitPort != -1 && explicitPort !in 1..65535) return null
        val effectivePort = if (explicitPort == -1) defaultPort else explicitPort
        val hostPart = if (':' in rawHost && !rawHost.startsWith("[")) "[$rawHost]" else rawHost
        val portSuffix = if (effectivePort == defaultPort) "" else ":$effectivePort"
        val normalized = "$scheme://$hostPart$portSuffix"
        return NormalizedOrigin(
            origin = normalized,
            scheme = scheme,
            host = rawHost.removePrefix("[").removeSuffix("]"),
            port = effectivePort,
        )
    }

    fun normalizeOrigin(rawUrl: String?): String? = parseOrigin(rawUrl)?.origin

    fun hostOf(rawUrl: String?): String? = parseOrigin(rawUrl)?.host

    /**
     * True iff [rawUrl] has an https:// origin or a loopback/private/mesh http:// origin.
     * Public http:// pages and non-http(s) schemes always return false.
     */
    fun isOriginEligible(rawUrl: String?): Boolean {
        val parsed = parseOrigin(rawUrl) ?: return false
        return when (parsed.scheme) {
            "https" -> true
            "http" -> EndpointSecurity.isPrivateHost(parsed.host)
            else -> false
        }
    }

    /** True iff the vault may save or fill credentials on this tab. Never true for private tabs. */
    fun canUseVaultForTab(rawUrl: String?, isPrivateTab: Boolean): Boolean =
        !isPrivateTab && isOriginEligible(rawUrl)

    /** Human-readable reason when an origin is ineligible, or null when eligible. */
    fun ineligibilityReason(rawUrl: String?): String? {
        val parsed = parseOrigin(rawUrl)
            ?: return "Enter a valid https:// address (or a private/local http:// address)."
        if (parsed.scheme == "http" && !EndpointSecurity.isPrivateHost(parsed.host)) {
            return "Passwords cannot be saved for public http:// sites. Use https:// or a local/private address."
        }
        return null
    }
}

/**
 * Abstraction for encrypted persistence of the password vault payload and preferences.
 * Production uses [KeystorePasswordBlobStore] (Android Keystore AES-256-GCM); unit tests
 * can supply an in-memory implementation.
 */
interface PasswordVaultStorage {
    fun readCredentialsJson(): String?
    fun writeCredentialsJson(json: String)
    fun readNeverSaveOrigins(): Set<String>
    fun writeNeverSaveOrigins(origins: Set<String>)
    fun readSaveEnabled(): Boolean
    fun writeSaveEnabled(enabled: Boolean)
}

/**
 * Android Keystore AES-256-GCM encrypted storage for saved credentials, following the same
 * cipher pattern as [com.victorious.browser.osint.research.SecretBox].
 */
class KeystorePasswordBlobStore(context: Context) : PasswordVaultStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override fun readCredentialsJson(): String? = runCatching {
        val encoded = prefs.getString(KEY_VAULT_BLOB, null) ?: return null
        val blob = Base64.decode(encoded, Base64.NO_WRAP)
        if (blob.size <= GCM_IV_BYTES) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, GCM_IV_BYTES))
        String(cipher.doFinal(blob, GCM_IV_BYTES, blob.size - GCM_IV_BYTES), Charsets.UTF_8)
    }.getOrNull()

    override fun writeCredentialsJson(json: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val blob = cipher.iv + cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_VAULT_BLOB, Base64.encodeToString(blob, Base64.NO_WRAP))
            .apply()
    }

    override fun readNeverSaveOrigins(): Set<String> =
        prefs.getStringSet(KEY_NEVER_SAVE, emptySet())?.toSet().orEmpty()

    override fun writeNeverSaveOrigins(origins: Set<String>) {
        prefs.edit().putStringSet(KEY_NEVER_SAVE, origins.toSet()).apply()
    }

    override fun readSaveEnabled(): Boolean = prefs.getBoolean(KEY_SAVE_ENABLED, true)

    override fun writeSaveEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SAVE_ENABLED, enabled).apply()
    }

    companion object {
        private const val PREFS_NAME = "browser_password_vault"
        private const val KEY_ALIAS = "victorious_password_vault_v1"
        private const val KEY_VAULT_BLOB = "credentials_gcm_v1"
        private const val KEY_NEVER_SAVE = "never_save_origins"
        private const val KEY_SAVE_ENABLED = "save_passwords_enabled"
        private const val GCM_IV_BYTES = 12
    }
}

/**
 * Local encrypted password vault with strict exact-origin matching, private-tab refusal,
 * "Never save" list management, and CRUD operations.
 */
class PasswordStore internal constructor(
    private val storage: PasswordVaultStorage,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _credentials = MutableStateFlow(decodeCredentials(storage.readCredentialsJson()))
    val credentials: StateFlow<List<SavedCredential>> = _credentials.asStateFlow()

    private val _neverSaveOrigins = MutableStateFlow(
        storage.readNeverSaveOrigins().mapNotNull { PasswordOriginPolicy.normalizeOrigin(it) }.toSet(),
    )
    val neverSaveOrigins: StateFlow<Set<String>> = _neverSaveOrigins.asStateFlow()

    private val _savePasswordsEnabled = MutableStateFlow(storage.readSaveEnabled())
    val savePasswordsEnabled: StateFlow<Boolean> = _savePasswordsEnabled.asStateFlow()

    fun setSavePasswordsEnabled(enabled: Boolean) {
        _savePasswordsEnabled.value = enabled
        storage.writeSaveEnabled(enabled)
    }

    /**
     * Returns credentials matching the exact normalized origin of [url].
     * Always returns an empty list for private tabs or ineligible origins (e.g. public http://).
     */
    fun matchesFor(url: String?, isPrivateTab: Boolean): List<SavedCredential> {
        if (!PasswordOriginPolicy.canUseVaultForTab(url, isPrivateTab)) return emptyList()
        val origin = PasswordOriginPolicy.normalizeOrigin(url) ?: return emptyList()
        return _credentials.value.filter { it.origin == origin }
    }

    /**
     * Decides whether to show a Save or Update password prompt for a form submission.
     * Returns null if saving is disabled, tab is private, origin is ineligible or in the
     * "Never save" list, password is empty, or the exact (origin, username, password) is
     * already stored.
     */
    fun shouldOfferSave(
        url: String?,
        username: String,
        password: String,
        isPrivateTab: Boolean,
    ): SavePromptProposal? {
        if (!_savePasswordsEnabled.value) return null
        if (!PasswordOriginPolicy.canUseVaultForTab(url, isPrivateTab)) return null
        if (password.isEmpty()) return null
        val parsed = PasswordOriginPolicy.parseOrigin(url) ?: return null
        if (parsed.origin in _neverSaveOrigins.value) return null
        val cleanUser = username.trim()
        val existing = _credentials.value.firstOrNull {
            it.origin == parsed.origin && it.username == cleanUser
        }
        if (existing != null && existing.password == password) return null
        return SavePromptProposal(
            origin = parsed.origin,
            host = parsed.host,
            username = cleanUser,
            password = password,
            existingId = existing?.id,
        )
    }

    /**
     * Saves a new credential or updates an existing one (by [existingId] or matching
     * (origin, username)). Returns a failure [Result] if origin is ineligible or password is empty.
     */
    fun saveOrUpdate(
        originOrUrl: String,
        username: String,
        password: String,
        existingId: String? = null,
    ): Result<SavedCredential> {
        val reason = PasswordOriginPolicy.ineligibilityReason(originOrUrl)
        if (reason != null) return Result.failure(IllegalArgumentException(reason))
        if (password.isEmpty()) return Result.failure(IllegalArgumentException("Password cannot be empty."))
        val parsed = PasswordOriginPolicy.parseOrigin(originOrUrl)
            ?: return Result.failure(IllegalArgumentException("Invalid address."))
        val cleanUser = username.trim()
        val now = clock()
        val current = _credentials.value

        val existing = existingId?.let { id -> current.firstOrNull { it.id == id } }
            ?: current.firstOrNull { it.origin == parsed.origin && it.username == cleanUser }

        val saved = if (existing != null) {
            existing.copy(
                origin = parsed.origin,
                host = parsed.host,
                username = cleanUser,
                password = password,
                updatedAt = now,
            )
        } else {
            SavedCredential(
                id = UUID.randomUUID().toString(),
                origin = parsed.origin,
                host = parsed.host,
                username = cleanUser,
                password = password,
                createdAt = now,
                updatedAt = now,
            )
        }

        val updated = if (existing != null) {
            current.map { if (it.id == existing.id) saved else it }
        } else {
            listOf(saved) + current
        }
        _credentials.value = updated
        persistCredentials()
        if (parsed.origin in _neverSaveOrigins.value) {
            removeNeverSave(parsed.origin)
        }
        return Result.success(saved)
    }

    fun delete(id: String) {
        val updated = _credentials.value.filterNot { it.id == id }
        if (updated.size != _credentials.value.size) {
            _credentials.value = updated
            persistCredentials()
        }
    }

    fun addNeverSave(urlOrOrigin: String): Boolean {
        val origin = PasswordOriginPolicy.normalizeOrigin(urlOrOrigin) ?: return false
        if (origin in _neverSaveOrigins.value) return false
        _neverSaveOrigins.value = _neverSaveOrigins.value + origin
        storage.writeNeverSaveOrigins(_neverSaveOrigins.value)
        return true
    }

    fun removeNeverSave(origin: String) {
        val normalized = PasswordOriginPolicy.normalizeOrigin(origin) ?: origin
        if (normalized in _neverSaveOrigins.value) {
            _neverSaveOrigins.value = _neverSaveOrigins.value - normalized
            storage.writeNeverSaveOrigins(_neverSaveOrigins.value)
        }
    }

    fun clearNeverSave() {
        if (_neverSaveOrigins.value.isNotEmpty()) {
            _neverSaveOrigins.value = emptySet()
            storage.writeNeverSaveOrigins(emptySet())
        }
    }

    /** Replaces every saved login (used by Backup & restore). Entries are re-checked against origin policy. */
    fun replaceAll(list: List<SavedCredential>) {
        _credentials.value = list.filter {
            it.password.isNotEmpty() && PasswordOriginPolicy.isOriginEligible(it.origin)
        }
        persistCredentials()
    }

    /** Replaces the "Never save" list (used by Backup & restore). */
    fun replaceNeverSave(origins: Set<String>) {
        _neverSaveOrigins.value = origins.mapNotNull { PasswordOriginPolicy.normalizeOrigin(it) }.toSet()
        storage.writeNeverSaveOrigins(_neverSaveOrigins.value)
    }

    private fun persistCredentials() {
        storage.writeCredentialsJson(encodeCredentials(_credentials.value))
    }

    companion object {
        @Volatile private var instance: PasswordStore? = null

        fun get(context: Context): PasswordStore =
            instance ?: synchronized(this) {
                instance ?: PasswordStore(KeystorePasswordBlobStore(context)).also { instance = it }
            }

        internal fun encodeCredentials(list: List<SavedCredential>): String {
            val arr = JSONArray()
            list.forEach { c ->
                arr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("origin", c.origin)
                        .put("host", c.host)
                        .put("username", c.username)
                        .put("password", c.password)
                        .put("createdAt", c.createdAt)
                        .put("updatedAt", c.updatedAt),
                )
            }
            return arr.toString()
        }

        internal fun decodeCredentials(raw: String?): List<SavedCredential> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").trim()
                        val origin = PasswordOriginPolicy.normalizeOrigin(o.optString("origin")) ?: continue
                        val host = o.optString("host").ifBlank { PasswordOriginPolicy.hostOf(origin).orEmpty() }
                        val password = o.optString("password")
                        if (id.isEmpty() || password.isEmpty()) continue
                        add(
                            SavedCredential(
                                id = id,
                                origin = origin,
                                host = host,
                                username = o.optString("username"),
                                password = password,
                                createdAt = o.optLong("createdAt", 0L),
                                updatedAt = o.optLong("updatedAt", 0L),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

/**
 * Strictly scoped JavaScript helpers for:
 * 1. Detecting password form submissions on eligible normal tabs (never injected into
 *    private tabs or ineligible origins).
 * 2. User-triggered autofill using safe JSON string quoting ([JSONObject.quote]) and
 *    React/Vue-compatible native setter + input/change event dispatch.
 */
object PasswordFormScripts {
    const val BRIDGE_NAME = "__vbPasswordBridge"

    /**
     * Escapes a Kotlin string into a safe JavaScript string literal using [JSONObject.quote],
     * also escaping JS line/paragraph separators and </ sequences so arbitrary characters
     * (quotes, backslashes, newlines, script tags) can never break out of the literal.
     */
    fun quoteJsString(value: String): String =
        JSONObject.quote(value)
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
            .replace("</", "<\\/")

    /**
     * Small, idempotent capture listener that reports (location.href, username, password)
     * to [BRIDGE_NAME] when a non-empty password field is submitted.
     */
    fun formSubmitObserverScript(): String = """
        (function() {
          if (window.__vbPwHooked || !window.$BRIDGE_NAME) return;
          window.__vbPwHooked = true;
          function isVisible(el) {
            if (!el) return false;
            var s = window.getComputedStyle ? window.getComputedStyle(el) : null;
            return !s || (s.display !== 'none' && s.visibility !== 'hidden');
          }
          function findUsername(root, pwInput) {
            var scope = (pwInput && pwInput.form) || root || document;
            var candidates = Array.prototype.slice.call(
              scope.querySelectorAll('input[type="email"], input[type="text"], input[type="tel"], input:not([type])')
            ).filter(function(el) { return !el.disabled && !el.readOnly && isVisible(el); });
            var ranked = candidates.filter(function(el) {
              var hint = ((el.autocomplete || '') + ' ' + (el.name || '') + ' ' + (el.id || '') + ' ' + (el.placeholder || '')).toLowerCase();
              return /user|email|login|account|id/.test(hint);
            });
            var pick = ranked[0] || candidates[0] || null;
            return pick ? String(pick.value || '').trim() : '';
          }
          function reportFrom(root) {
            try {
              var scope = root && root.querySelectorAll ? root : document;
              var pws = Array.prototype.slice.call(scope.querySelectorAll('input[type="password"]'))
                .filter(function(el) { return el && !el.disabled && String(el.value || '').length > 0; });
              if (!pws.length) return;
              var pw = pws[0];
              var user = findUsername(scope, pw);
              window.$BRIDGE_NAME.onCredentialsSubmitted(String(location.href || ''), user, String(pw.value));
            } catch (_) {}
          }
          document.addEventListener('submit', function(ev) {
            reportFrom(ev.target);
          }, true);
          document.addEventListener('keydown', function(ev) {
            if (ev.key === 'Enter' && ev.target && ev.target.type === 'password') {
              reportFrom(ev.target.form || document);
            }
          }, true);
          document.addEventListener('click', function(ev) {
            var btn = ev.target && ev.target.closest ? ev.target.closest('button, input[type="submit"], [role="button"]') : null;
            if (btn) reportFrom(btn.form || document);
          }, true);
        })();
    """.trimIndent()

    /**
     * Generates a user-triggered autofill script for [username] and [password].
     * Uses native HTMLInputElement value setter + input & change events so
     * React/Vue/Angular forms pick up the filled values cleanly.
     */
    fun buildFillScript(username: String, password: String): String {
        val quotedUser = quoteJsString(username)
        val quotedPass = quoteJsString(password)
        return """
            (function() {
              var u = $quotedUser;
              var p = $quotedPass;
              function setNativeValue(el, val) {
                var desc = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
                if (desc && desc.set) {
                  desc.set.call(el, val);
                } else {
                  el.value = val;
                }
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
              }
              function isVisible(el) {
                if (!el || el.disabled || el.readOnly) return false;
                var s = window.getComputedStyle ? window.getComputedStyle(el) : null;
                return !s || (s.display !== 'none' && s.visibility !== 'hidden');
              }
              var pws = Array.prototype.slice.call(document.querySelectorAll('input[type="password"]')).filter(isVisible);
              if (!pws.length) return 'no_password_field';
              var pw = pws[0];
              var scope = pw.form || document;
              var candidates = Array.prototype.slice.call(
                scope.querySelectorAll('input[type="email"], input[type="text"], input[type="tel"], input:not([type])')
              ).filter(isVisible);
              var ranked = candidates.filter(function(el) {
                var hint = ((el.autocomplete || '') + ' ' + (el.name || '') + ' ' + (el.id || '') + ' ' + (el.placeholder || '')).toLowerCase();
                return /user|email|login|account|id/.test(hint);
              });
              var userEl = ranked[0] || candidates[0] || null;
              if (userEl && u.length > 0) setNativeValue(userEl, u);
              setNativeValue(pw, p);
              return 'filled';
            })();
        """.trimIndent()
    }
}
