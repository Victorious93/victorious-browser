package com.victorious.browser.victorlinux

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * App-private prefs "victorlinux_pc". Not on the fleet bridge's config.export list, and named in
 * [com.victorious.browser.bridge.ConfigBackup.SECRET_PREFS] so it is refused if asked for.
 */
class PcStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): SavedPc? {
        val origin = PcOrigin.fromBase(prefs.getString(K_ORIGIN, null)) ?: return null
        val pin = PcFingerprint.normalize(prefs.getString(K_PIN, null))
        if (pin == null && !origin.isPlain) return null
        return SavedPc(
            origin = origin,
            name = prefs.getString(K_NAME, "").orEmpty(),
            tunnel = prefs.getBoolean(K_TUNNEL, false),
            pin = pin,
            pcId = prefs.getString(K_PC_ID, null),
            lastModel = prefs.getString(K_MODEL, null),
        )
    }

    fun save(pc: SavedPc) {
        prefs.edit()
            .putString(K_ORIGIN, pc.origin.base)
            .putString(K_NAME, pc.name.trim().take(60))
            .putBoolean(K_TUNNEL, pc.tunnel)
            .putString(K_PIN, pc.pin)
            .putString(K_PC_ID, pc.pcId)
            .putString(K_MODEL, pc.lastModel)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val PREFS = "victorlinux_pc"
        private const val K_ORIGIN = "origin"
        private const val K_NAME = "name"
        private const val K_TUNNEL = "tunnel"
        private const val K_PIN = "tls_pin_sha256"
        private const val K_PC_ID = "pc_id"
        private const val K_MODEL = "last_model"
    }
}

/**
 * The PC's Bearer key, encrypted with an AES-256-GCM key that stays in the Android Keystore under
 * its own alias (not Deep Research's). Only ciphertext is stored, in prefs "victorlinux_secrets".
 * [clear] deletes both the ciphertext and the Keystore key.
 */
class PcKeyBox(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun put(value: String) {
        val v = value.trim()
        if (v.isEmpty()) return
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val blob = c.iv + c.doFinal(v.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(K_KEY, Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
    }

    fun get(): String? =
        runCatching {
            val blob = Base64.decode(prefs.getString(K_KEY, null) ?: return null, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12))
            String(c.doFinal(blob, 12, blob.size - 12), Charsets.UTF_8)
        }.getOrNull()

    fun has(): Boolean = prefs.contains(K_KEY)

    fun clear() {
        prefs.edit().clear().apply()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }

    companion object {
        const val PREFS = "victorlinux_secrets"
        private const val ALIAS = "victorious_victorlinux_pc_key"
        private const val K_KEY = "bearer_ciphertext"
    }
}
