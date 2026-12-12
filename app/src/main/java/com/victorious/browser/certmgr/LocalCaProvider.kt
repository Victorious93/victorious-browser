package com.victorious.browser.certmgr

import android.content.Context
import com.victorious.browser.inspect.LocalCertificateAuthority
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate

/**
 * Victorious Framework: this install's local inspection CA, for the proxy and the
 * cert-management screen.
 *
 * Each install generates its own root on first use and keeps it in app-private storage at
 * filesDir/certmgr/regen_ca.p12 (the same file a "Regenerate" used to write, so a root someone
 * already regenerated keeps working). There is no baked-in fallback: the old shared root, whose
 * private key shipped in every APK, is gone and nothing trusts it. Where this root's leaf
 * certificates are accepted is decided in [com.victorious.browser.inspect.InspectionTrust].
 */
object LocalCaProvider {

    /** Keystore password. The file is app-private (no backup), so this only satisfies PKCS12. */
    val PASSWORD: CharArray get() = "inspect".toCharArray()
    private const val DIR = "certmgr"
    private const val FILE = "regen_ca.p12"

    private fun rootFile(context: Context): File = File(File(context.filesDir, DIR), FILE)

    /** True once this install has generated its root. */
    fun hasRoot(context: Context): Boolean = rootFile(context).exists()

    /** Load this install's CA, generating it first if it does not exist yet. */
    @Synchronized
    fun loadAuthority(context: Context): LocalCertificateAuthority {
        val f = rootFile(context)
        if (!f.exists()) persistRegenerated(context)
        return f.inputStream().use { LocalCertificateAuthority.loadFromStream(it, PASSWORD) }
    }

    /** The active root certificate (for export / fingerprinting). */
    fun activeRootCert(context: Context): X509Certificate =
        loadAuthority(context).rootCert

    /** DER bytes of the active root certificate. */
    fun activeRootDer(context: Context): ByteArray = activeRootCert(context).encoded

    /**
     * Generate and persist a new root, replacing the current one. Returns the new root
     * certificate. Copies exported earlier stop working; takes effect on the next proxy start.
     */
    @Synchronized
    fun persistRegenerated(context: Context): X509Certificate {
        val material = CaGenerator.generateRoot()
        val ks: KeyStore = CaGenerator.toKeyStore(material, PASSWORD)
        val f = rootFile(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.outputStream().use { ks.store(it, PASSWORD) }
        if (!tmp.renameTo(f)) {
            tmp.delete()
            error("could not save the new inspection root")
        }
        return material.certificate
    }
}
