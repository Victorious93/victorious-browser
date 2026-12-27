package com.victorious.browser.backup

import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Why a backup file could not be opened. Messages are plain language for the UI. */
enum class BackupError(val message: String) {
    NOT_A_BACKUP("This file is not a Victorious Browser backup."),
    NEWER_FORMAT("This backup was made by a newer version of Victorious Browser. Update the app and try again."),
    WRONG_PASSPHRASE("Wrong passphrase, or the backup file is damaged."),
    CORRUPT("The backup file is damaged or incomplete."),
    TOO_LARGE("This file is too large to be a Victorious Browser backup."),
    WEAK_KDF("This backup uses weaker encryption settings than this app allows."),
}

class BackupException(val error: BackupError, cause: Throwable? = null) : Exception(error.message, cause)

/** Parsed, not-yet-decrypted outer envelope of a `.vbbackup` file. */
data class BackupEnvelope(
    val version: Int,
    val kdf: String,
    val iterations: Int,
    val salt: ByteArray,
    val nonce: ByteArray,
    val ciphertext: ByteArray,
)

/**
 * Passphrase encryption for backup files. Pure JVM (no Android APIs) so it is unit-tested directly.
 *
 * File layout (UTF-8 JSON text):
 * ```
 * { "format": "victorious-browser-backup", "version": 1, "cipher": "AES-256-GCM",
 *   "kdf": "PBKDF2-HMAC-SHA256", "iterations": 310000, "salt": b64, "nonce": b64, "data": b64 }
 * ```
 * The whole payload is always encrypted; there is no plaintext export. The header fields
 * (format, version, cipher, kdf, iterations) are bound to the ciphertext as GCM additional
 * authenticated data, so editing any of them makes decryption fail.
 */
object BackupCrypto {
    const val FORMAT = "victorious-browser-backup"
    const val VERSION = 1
    const val CIPHER = "AES-256-GCM"
    const val KDF = "PBKDF2-HMAC-SHA256"
    const val ITERATIONS = 310_000
    const val MIN_ITERATIONS = 310_000
    const val MAX_ITERATIONS = 5_000_000
    const val MIN_PASSPHRASE_LENGTH = 8
    const val MAX_FILE_BYTES = 32 * 1024 * 1024
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128

    private val random = SecureRandom()

    /** Plain-language problem with a new passphrase pair, or null when acceptable. */
    fun passphraseProblem(passphrase: String, confirm: String): String? = when {
        passphrase.length < MIN_PASSPHRASE_LENGTH ->
            "Use a passphrase of at least $MIN_PASSPHRASE_LENGTH characters."
        passphrase != confirm -> "The two passphrases do not match."
        else -> null
    }

    fun encrypt(plaintext: ByteArray, passphrase: CharArray, iterations: Int = ITERATIONS): ByteArray {
        require(iterations >= MIN_ITERATIONS) { "iterations too low" }
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val key = deriveKey(passphrase, salt, iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(aad(VERSION, CIPHER, KDF, iterations))
            val ct = cipher.doFinal(plaintext)
            val json = JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("cipher", CIPHER)
                .put("kdf", KDF)
                .put("iterations", iterations)
                .put("salt", b64(salt))
                .put("nonce", b64(nonce))
                .put("data", b64(ct))
            return json.toString(2).toByteArray(Charsets.UTF_8)
        } finally {
            key.fill(0)
        }
    }

    /** Reads and validates the outer header without needing the passphrase. */
    fun parseEnvelope(file: ByteArray): BackupEnvelope {
        if (file.size > MAX_FILE_BYTES) throw BackupException(BackupError.TOO_LARGE)
        val text = String(file, Charsets.UTF_8).trim().removePrefix("\uFEFF")
        val o = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupException(BackupError.NOT_A_BACKUP, e)
        }
        if (o.optString("format") != FORMAT) throw BackupException(BackupError.NOT_A_BACKUP)
        val version = o.optInt("version", -1)
        if (version < 1) throw BackupException(BackupError.CORRUPT)
        if (version > VERSION) throw BackupException(BackupError.NEWER_FORMAT)
        if (o.optString("cipher") != CIPHER || o.optString("kdf") != KDF) {
            throw BackupException(BackupError.CORRUPT)
        }
        val iterations = o.optInt("iterations", -1)
        if (iterations < MIN_ITERATIONS) throw BackupException(BackupError.WEAK_KDF)
        if (iterations > MAX_ITERATIONS) throw BackupException(BackupError.CORRUPT)
        val salt = unb64(o.optString("salt")) ?: throw BackupException(BackupError.CORRUPT)
        val nonce = unb64(o.optString("nonce")) ?: throw BackupException(BackupError.CORRUPT)
        val data = unb64(o.optString("data")) ?: throw BackupException(BackupError.CORRUPT)
        if (salt.size < 8 || nonce.size != NONCE_BYTES || data.size < TAG_BITS / 8) {
            throw BackupException(BackupError.CORRUPT)
        }
        return BackupEnvelope(version, KDF, iterations, salt, nonce, data)
    }

    /** Decrypts a backup file. Throws [BackupException] with a clear reason on any failure. */
    fun decrypt(file: ByteArray, passphrase: CharArray): ByteArray {
        val env = parseEnvelope(file)
        val key = deriveKey(passphrase, env.salt, env.iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, env.nonce))
            cipher.updateAAD(aad(env.version, CIPHER, env.kdf, env.iterations))
            return cipher.doFinal(env.ciphertext)
        } catch (e: AEADBadTagException) {
            throw BackupException(BackupError.WRONG_PASSPHRASE, e)
        } catch (e: GeneralSecurityException) {
            throw BackupException(BackupError.WRONG_PASSPHRASE, e)
        } finally {
            key.fill(0)
        }
    }

    private fun aad(version: Int, cipher: String, kdf: String, iterations: Int): ByteArray =
        "$FORMAT|$version|$cipher|$kdf|$iterations".toByteArray(Charsets.UTF_8)

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String): ByteArray? =
        if (s.isBlank()) null else runCatching { Base64.getDecoder().decode(s) }.getOrNull()
}
