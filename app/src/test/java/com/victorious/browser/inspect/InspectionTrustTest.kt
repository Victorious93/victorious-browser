package com.victorious.browser.inspect

import com.victorious.browser.certmgr.CaGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.X509TrustManager

/** Victorious Framework: this install's inspection root is accepted only where it should be. */
class InspectionTrustTest {

    private val password = "inspect".toCharArray()

    private fun newAuthority(): LocalCertificateAuthority {
        val material = CaGenerator.generateRoot()
        val out = ByteArrayOutputStream()
        CaGenerator.toKeyStore(material, password).store(out, password)
        return LocalCertificateAuthority.loadFromStream(ByteArrayInputStream(out.toByteArray()), password)
    }

    private fun leafFor(ca: LocalCertificateAuthority, host: String): X509Certificate =
        ca.keyStoreForHost(host, password).getCertificate(host) as X509Certificate

    private val mine = newAuthority()
    private val other = newAuthority()

    @Test
    fun aLeafFromThisRootIsAcceptedForItsHostWhileTheProxyRuns() {
        val leaf = leafFor(mine, "example.com")
        assertTrue(InspectionTrust.acceptForWebView(true, mine.rootCert, leaf, "example.com"))
        assertTrue(InspectionTrust.acceptForWebView(true, mine.rootCert, leaf, "EXAMPLE.com"))
    }

    @Test
    fun nothingIsAcceptedWhileTheProxyIsStopped() {
        val leaf = leafFor(mine, "example.com")
        assertFalse(InspectionTrust.acceptForWebView(false, mine.rootCert, leaf, "example.com"))
        assertFalse(InspectionTrust.acceptForWebView(true, null, leaf, "example.com"))
    }

    @Test
    fun aLeafFromAnotherRootIsRefused() {
        // What an attacker holding some other key (for example the old shared one) would present.
        val forged = leafFor(other, "example.com")
        assertFalse(InspectionTrust.acceptForWebView(true, mine.rootCert, forged, "example.com"))
        assertFalse(InspectionTrust.signedByRoot(forged, mine.rootCert))
    }

    @Test
    fun aLeafForAnotherHostIsRefused() {
        val leaf = leafFor(mine, "example.com")
        assertFalse(InspectionTrust.acceptForWebView(true, mine.rootCert, leaf, "bank.example"))
        assertFalse(InspectionTrust.acceptForWebView(true, mine.rootCert, leaf, null))
        assertFalse(InspectionTrust.acceptForWebView(true, mine.rootCert, null, "example.com"))
    }

    @Test
    fun anExpiredLeafIsRefused() {
        val leaf = leafFor(mine, "example.com")
        val afterExpiry = Date(leaf.notAfter.time + 1000)
        assertFalse(InspectionTrust.acceptForWebView(true, mine.rootCert, leaf, "example.com", afterExpiry))
    }

    @Test
    fun theRootItselfIsNotAcceptedAsALeaf() {
        assertFalse(InspectionTrust.coversHost(mine.rootCert, "example.com"))
    }

    private class Rejecting : X509TrustManager {
        var calls = 0
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            calls++
            throw CertificateException("not a system CA")
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    @Test
    fun proxiedCallsTrustThisRootAndStillCheckSystemCasFirst() {
        val system = Rejecting()
        val tm = InspectionTrust.trustManager(mine.rootCert, system)
        tm.checkServerTrusted(arrayOf(leafFor(mine, "example.com"), mine.rootCert), "RSA")
        assertEquals(1, system.calls)
        try {
            tm.checkServerTrusted(arrayOf(leafFor(other, "example.com")), "RSA")
            fail("a leaf from another root must be refused")
        } catch (_: CertificateException) {
        }
        try {
            tm.checkClientTrusted(arrayOf(leafFor(mine, "example.com")), "RSA")
            fail("client certificates must be refused")
        } catch (_: CertificateException) {
        }
    }

    @Test
    fun twoGeneratedRootsDiffer() {
        assertFalse(mine.rootCert.publicKey == other.rootCert.publicKey)
    }
}
