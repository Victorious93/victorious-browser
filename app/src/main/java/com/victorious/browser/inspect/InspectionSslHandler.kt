package com.victorious.browser.inspect

import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Build
import android.webkit.SslErrorHandler
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Victorious Framework: lets a WebView accept this install's inspection certificates while the
 * local proxy is running. Every WebViewClient in the app calls [tryProceed] from
 * onReceivedSslError; if it returns false the client keeps its normal handling (cancel).
 * The decision itself is [InspectionTrust.acceptForWebView].
 */
object InspectionSslHandler {

    /** Proceeds and returns true only for this install's own valid leaf for the page's host. */
    fun tryProceed(handler: SslErrorHandler, error: SslError): Boolean {
        if (error.primaryError != SslError.SSL_UNTRUSTED) return false
        val leaf = x509Of(error.certificate) ?: return false
        val host = runCatching { Uri.parse(error.url).host }.getOrNull()
        val ok = InspectionTrust.acceptForWebView(
            proxyRunning = LocalProxyService.isRunning.value,
            root = LocalProxyService.activeRoot,
            leaf = leaf,
            host = host,
        )
        if (ok) handler.proceed()
        return ok
    }

    private fun x509Of(cert: SslCertificate?): X509Certificate? {
        if (cert == null) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return cert.x509Certificate
        // Before API 29 the DER bytes are only reachable through the saved-state bundle.
        val der = SslCertificate.saveState(cert)?.getByteArray("x509-certificate") ?: return null
        return runCatching {
            CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
        }.getOrNull()
    }
}
