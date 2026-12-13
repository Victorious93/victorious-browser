package com.victorious.browser.inspect

import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * Victorious Framework: trust for this install's own inspection root, decided in code.
 *
 * The inspection root used to be one key pair baked into every APK and trusted app-wide through
 * network_security_config, so anyone with a copy of the APK could mint certificates this browser
 * accepted for any site. Now each install generates its own root on first use
 * ([com.victorious.browser.certmgr.LocalCaProvider]) and nothing trusts it statically. A
 * certificate signed by it is accepted only while the inspection proxy is running, only for the
 * host it names, and only by the paths that go through the proxy: the WebView's
 * onReceivedSslError ([acceptForWebView]) and the app's own proxied HTTP calls ([socketFactory]).
 *
 * Pure JVM, so it is unit-tested.
 */
object InspectionTrust {

    /** True if [leaf] is currently valid and its signature verifies with [root]'s public key. */
    fun signedByRoot(leaf: X509Certificate, root: X509Certificate, now: Date = Date()): Boolean =
        try {
            leaf.checkValidity(now)
            leaf.verify(root.publicKey)
            true
        } catch (_: Exception) {
            false
        }

    /** True if [leaf]'s subject alternative names include [host] as a DNS name (case-insensitive). */
    fun coversHost(leaf: X509Certificate, host: String): Boolean {
        val names = try {
            leaf.subjectAlternativeNames
        } catch (_: Exception) {
            null
        } ?: return false
        return names.any { it.size >= 2 && it[0] == DNS_NAME && (it[1] as? String).equals(host, ignoreCase = true) }
    }

    /**
     * Decision for a WebView TLS error: proceed only if the proxy is running, a root is active,
     * and [leaf] is a valid certificate for [host] signed by that root. Everything else keeps the
     * WebView's default (cancel).
     */
    fun acceptForWebView(
        proxyRunning: Boolean,
        root: X509Certificate?,
        leaf: X509Certificate?,
        host: String?,
        now: Date = Date(),
    ): Boolean {
        if (!proxyRunning || root == null || leaf == null || host.isNullOrBlank()) return false
        return coversHost(leaf, host) && signedByRoot(leaf, root, now)
    }

    /**
     * Trust manager for the app's own HTTPS calls that go through the local proxy: the platform
     * CAs as usual, plus a server certificate signed by [root]. Host names are still checked by
     * the caller (HttpsURLConnection's default verifier).
     */
    fun trustManager(root: X509Certificate, system: X509TrustManager = systemTrustManager()): X509TrustManager =
        object : X509ExtendedTrustManager() {
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                try {
                    system.checkServerTrusted(chain, authType)
                } catch (e: CertificateException) {
                    val leaf = chain?.firstOrNull() ?: throw e
                    if (!signedByRoot(leaf, root)) throw e
                }
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
                checkServerTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
                checkServerTrusted(chain, authType)
            }

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("client certificates are not accepted")
            }

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
                checkClientTrusted(chain, authType)
            }

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
                checkClientTrusted(chain, authType)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
        }

    /** Socket factory built on [trustManager], for HttpsURLConnection calls routed through the proxy. */
    fun socketFactory(root: X509Certificate): SSLSocketFactory =
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager(root)), null) }.socketFactory

    /** The platform's default trust manager (system CAs). */
    fun systemTrustManager(): X509TrustManager {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private const val DNS_NAME = 2
}
