package com.victorious.browser.victorlinux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.security.cert.CertificateException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/** What one request to the PC came to, before the status card turns it into words. */
sealed interface PcReply {
    data class Http(val code: Int, val body: String) : PcReply

    /** No route, refused, timed out or DNS failed. */
    data class Unreachable(val reason: String) : PcReply

    /** The certificate didn't match the pin, or isn't for the saved address. */
    data class BadCertificate(val presented: String?, val wrongHost: Boolean) : PcReply

    /** Refused before sending: the URL isn't the saved origin. */
    data object NotSaved : PcReply
}

/**
 * The only network code that talks to a VictorLinux PC. Its own pinned TLS per connection (never a
 * global TrustManager or HostnameVerifier), no proxy (so the inspection proxy and HTTP history
 * never see the key), no redirects, GET only, short timeouts, and the key only to the saved origin.
 */
object PcHttp {
    private const val TIMEOUT_MS = 8_000
    private const val MAX_BODY = 256 * 1024

    /**
     * Trust on first use: connects without sending anything and returns the SHA-256 of the
     * certificate the PC presented, for the owner to compare with the PC before pinning.
     */
    suspend fun presentedFingerprint(origin: PcOrigin): Result<String> =
        withContext(Dispatchers.IO) {
            if (origin.isPlain) return@withContext Result.failure(IOException("Plain http has no certificate"))
            val tm = PinnedTrustManager(pin = null, host = origin.host, tunnel = true)
            val conn = open(origin.url("/victor/health"), tm, origin, tunnel = true) as HttpsURLConnection
            try {
                conn.connect()
                Result.failure(IOException("The PC was trusted without a pin"))
            } catch (e: IOException) {
                tm.presented?.let { Result.success(it) } ?: Result.failure(e)
            } finally {
                conn.disconnect()
            }
        }

    /** GET [path] on the saved PC with its key. */
    suspend fun get(pc: SavedPc, path: String, key: String): PcReply =
        withContext(Dispatchers.IO) {
            val url = pc.origin.url(path)
            if (!PcAddress.sameOrigin(pc.origin, url)) return@withContext PcReply.NotSaved
            val tm = PinnedTrustManager(pin = pc.pin, host = pc.origin.host, tunnel = pc.tunnel)
            val conn =
                try {
                    open(url, tm, pc.origin, pc.tunnel)
                } catch (e: IOException) {
                    return@withContext PcReply.Unreachable(e.javaClass.simpleName)
                }
            try {
                conn.requestMethod = "GET"
                conn.setRequestProperty("Authorization", "Bearer $key")
                conn.setRequestProperty("Accept", "application/json")
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.use { s -> String(s.readNBytesCompat(MAX_BODY), Charsets.UTF_8) }.orEmpty()
                PcReply.Http(code, body)
            } catch (e: SSLException) {
                certificateReply(e, tm)
            } catch (e: IOException) {
                PcReply.Unreachable(e.javaClass.simpleName)
            } finally {
                conn.disconnect()
            }
        }

    private fun certificateReply(e: SSLException, tm: PinnedTrustManager): PcReply {
        var c: Throwable? = e
        while (c != null) {
            if (c is PinnedTrustManager.WrongHost) return PcReply.BadCertificate(tm.presented, wrongHost = true)
            if (c is CertificateException) return PcReply.BadCertificate(tm.presented, wrongHost = false)
            c = c.cause
        }
        // A handshake that failed for another reason (protocol, reset) is a link problem.
        return if (e is SSLHandshakeException && tm.presented != null) {
            PcReply.BadCertificate(tm.presented, wrongHost = false)
        } else {
            PcReply.Unreachable(e.javaClass.simpleName)
        }
    }

    private fun open(url: String, tm: PinnedTrustManager, origin: PcOrigin, tunnel: Boolean): HttpURLConnection {
        val conn = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.useCaches = false
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        if (conn is HttpsURLConnection) {
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, arrayOf(tm), null)
            conn.sslSocketFactory = ctx.socketFactory
            // The trust manager already checked the certificate names the saved host; for a
            // tunnel the pin alone decides. Either way only the saved host name is accepted here.
            conn.hostnameVerifier =
                if (tunnel) {
                    javax.net.ssl.HostnameVerifier { name, _ -> name.equals(origin.host, ignoreCase = true) }
                } else {
                    HttpsURLConnection.getDefaultHostnameVerifier()
                }
        }
        return conn
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
