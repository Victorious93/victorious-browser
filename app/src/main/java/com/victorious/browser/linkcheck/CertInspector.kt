package com.victorious.browser.linkcheck

import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Reads a site's TLS certificate for display. The inspection uses its OWN one-off
 * SSLContext and socket: nothing global changes, the inspection proxy's trust is not
 * touched, and no request is sent over the connection (it closes right after the
 * handshake). Whether the system would trust the chain is checked separately against
 * the platform's default trust store and reported, never used to open anything.
 */
object CertInspector {

    data class CertFacts(
        val subject: String,
        val commonName: String?,
        val issuer: String,
        val issuerOrg: String?,
        val sans: List<String>,
        val notBefore: Date,
        val notAfter: Date,
        val selfSigned: Boolean,
        val sha256: String,
    )

    data class Report(
        val host: String,
        val port: Int,
        val leaf: CertFacts?,
        val chainLength: Int,
        val protocol: String?,
        val cipher: String?,
        val trusted: Boolean,
        val trustError: String?,
        val hostnameMatches: Boolean,
        val error: String? = null,
    )

    /** Attribute value from an RFC 2253 DN, e.g. dnAttr("CN=a,O=b", "O") = "b". */
    fun dnAttr(dn: String, key: String): String? =
        Regex("(?:^|,)\\s*" + Regex.escape(key) + "=((?:\\\\.|[^,])*)").find(dn)?.groupValues?.get(1)?.replace("\\,", ",")?.trim()

    /**
     * RFC 6125 host matching: exact, or a single leftmost "*" label that matches exactly
     * one label (no wildcard on a public suffix like "*.com"). IP hosts match IP SANs exactly.
     */
    fun hostMatches(host: String, names: List<String>): Boolean {
        val h = host.trim().trimEnd('.').lowercase()
        return names.any { raw ->
            val n = raw.trim().trimEnd('.').lowercase()
            when {
                n == h -> true
                n.startsWith("*.") -> {
                    val suffix = n.substring(2)
                    suffix.count { it == '.' } >= 1 && h.endsWith(".$suffix") && !h.removeSuffix(".$suffix").contains('.')
                }
                else -> false
            }
        }
    }

    fun facts(cert: X509Certificate): CertFacts {
        val subject = cert.subjectX500Principal.getName("RFC2253")
        val issuer = cert.issuerX500Principal.getName("RFC2253")
        val sans = runCatching {
            cert.subjectAlternativeNames?.mapNotNull { entry ->
                val type = entry[0] as? Int
                if (type == 2 || type == 7) entry[1]?.toString() else null
            }
        }.getOrNull().orEmpty()
        val selfSigned = subject == issuer && runCatching { cert.verify(cert.publicKey); true }.getOrDefault(false)
        val sha = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }
        return CertFacts(subject, dnAttr(subject, "CN"), issuer, dnAttr(issuer, "O") ?: dnAttr(issuer, "CN"), sans,
            cert.notBefore, cert.notAfter, selfSigned, sha)
    }

    /** Verdict findings from a certificate report. */
    fun findings(r: Report, now: Date = Date()): List<Finding> {
        val out = mutableListOf<Finding>()
        fun add(code: String, sev: Severity, title: String, detail: String = "") {
            out += Finding(code, sev, title, detail, FindingGroup.CERTIFICATE)
        }
        if (r.error != null) {
            add("tls_failed", Severity.MEDIUM, "Couldn't open a secure connection", r.error)
            return out
        }
        val leaf = r.leaf ?: return out
        if (now.after(leaf.notAfter)) add("cert_expired", Severity.HIGH, "Certificate expired", "Expired on ${leaf.notAfter}.")
        if (now.before(leaf.notBefore)) add("cert_not_yet", Severity.HIGH, "Certificate not valid yet", "Starts on ${leaf.notBefore}.")
        if (!r.hostnameMatches) add("cert_mismatch", Severity.HIGH, "Certificate is for a different site",
            "It covers: " + (leaf.sans.ifEmpty { listOfNotNull(leaf.commonName) }).take(6).joinToString())
        if (leaf.selfSigned) add("cert_self_signed", Severity.HIGH, "Self-signed certificate", "Nobody vouches for this site's identity.")
        else if (!r.trusted) add("cert_untrusted", Severity.HIGH, "Certificate not trusted by Android", r.trustError ?: "")
        val ageDays = (now.time - leaf.notBefore.time) / 86_400_000L
        if (out.isEmpty() && ageDays in 0..2) add("cert_brand_new", Severity.INFO, "Certificate issued in the last 2 days", "New certificates are normal, but very common on fresh scam sites.")
        return out
    }

    /**
     * Connects straight to [host]:[port] (never through the inspection proxy, so the real
     * certificate is seen), records the chain, then closes. Blocking; call off the main thread.
     */
    fun inspect(host: String, port: Int = 443, timeoutMs: Int = 8_000): Report {
        var chain: Array<X509Certificate>? = null
        var authType = "RSA"
        val recorder = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) = throw CertificateException("client auth not used")
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {
                @Suppress("UNCHECKED_CAST")
                chain = c as Array<X509Certificate>?
                if (a != null) authType = a
                // Accept for this one read-only handshake; trust is evaluated below.
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return try {
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, arrayOf(recorder), null)
            val raw = Socket()
            raw.connect(InetSocketAddress(host, port), timeoutMs)
            raw.soTimeout = timeoutMs
            (ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket).use { s ->
                runCatching {
                    val params = s.sslParameters
                    params.serverNames = listOf(SNIHostName(host))
                    s.sslParameters = params
                }
                s.startHandshake()
                val session = s.session
                val c = chain ?: (session.peerCertificates.filterIsInstance<X509Certificate>().toTypedArray())
                val leaf = c.firstOrNull()
                val facts = leaf?.let { facts(it) }
                val (trusted, trustError) = systemTrust(c, authType)
                val names = facts?.sans?.ifEmpty { listOfNotNull(facts.commonName) }.orEmpty()
                Report(host, port, facts, c.size, session.protocol, session.cipherSuite, trusted, trustError, hostMatches(host, names))
            }
        } catch (e: Exception) {
            Report(host, port, null, 0, null, null, false, null, false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun systemTrust(chain: Array<X509Certificate>, authType: String): Pair<Boolean, String?> = try {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        val tm = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
        tm.checkServerTrusted(chain, authType)
        true to null
    } catch (e: Exception) {
        false to (e.message?.take(200) ?: e.javaClass.simpleName)
    }
}
