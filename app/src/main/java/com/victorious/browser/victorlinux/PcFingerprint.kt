package com.victorious.browser.victorlinux

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.X509TrustManager

/** SHA-256 of a certificate's DER bytes, the form VictorLinux reports (64 lowercase hex). */
object PcFingerprint {
    private val HEX64 = Regex("^[0-9a-f]{64}$")

    /**
     * Accepts what the owner may paste: plain hex, colon or space separated (as openssl and
     * victor-tls-cert print it), or with a "SHA256:" / "SHA256 Fingerprint=" label. Returns 64
     * lowercase hex, or null when it isn't a SHA-256 fingerprint.
     */
    fun normalize(text: String?): String? {
        var t = text?.trim()?.lowercase(Locale.ROOT) ?: return null
        t = t.substringAfter("fingerprint=", t)
        t = t.removePrefix("sha256:").removePrefix("sha256=").removePrefix("sha-256:")
        t = t.filterNot { it == ':' || it.isWhitespace() }
        return t.takeIf { HEX64.matches(it) }
    }

    fun of(cert: X509Certificate): String = hex(MessageDigest.getInstance("SHA-256").digest(cert.encoded))

    /** "AB:CD:…", the way the PC's `victor-tls-cert` and openssl show it, for comparing by eye. */
    fun pretty(hex: String): String = hex.uppercase(Locale.ROOT).chunked(2).joinToString(":")

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}

/**
 * Trust for this one PC only, never installed globally. With a [pin], a server certificate is
 * accepted only when its SHA-256 matches the pin and, unless [tunnel], its subject alternative
 * names include [host]. With no pin it accepts nothing and only records what was presented, for
 * trust on first use. The proxy's, WebView's and the system's trust are never touched.
 */
class PinnedTrustManager(
    private val pin: String?,
    private val host: String,
    private val tunnel: Boolean,
) : X509TrustManager {
    @Volatile var presented: String? = null
        private set

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("No certificate")
        val fp = PcFingerprint.of(leaf)
        presented = fp
        if (pin == null) throw CertificateException("No pin yet")
        if (fp != pin) throw PinMismatch(fp)
        if (!tunnel && !namesHost(leaf, host)) throw WrongHost(host)
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificates are not used")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    class PinMismatch(val presented: String) : CertificateException("Certificate does not match the pin")

    class WrongHost(val host: String) : CertificateException("Certificate is not for $host")

    companion object {
        /** True when the certificate's DNS or IP subject alternative names include [host]. */
        fun namesHost(cert: X509Certificate, host: String): Boolean {
            val want = host.lowercase(Locale.ROOT).removePrefix("[").removeSuffix("]")
            val names = runCatching { cert.subjectAlternativeNames }.getOrNull() ?: return false
            return names.any { entry ->
                val type = entry.getOrNull(0) as? Int
                val value = (entry.getOrNull(1) as? String)?.lowercase(Locale.ROOT) ?: return@any false
                when (type) {
                    2 -> value == want
                    7 -> sameIp(value, want)
                    else -> false
                }
            }
        }

        private fun sameIp(a: String, b: String): Boolean {
            if (a == b) return true
            // IPv6 can be written several ways; compare as addresses only when both are literals.
            if (!a.contains(':') || !b.contains(':')) return false
            return runCatching {
                java.net.InetAddress.getByName(a).address.contentEquals(java.net.InetAddress.getByName(b).address)
            }.getOrDefault(false)
        }
    }
}
