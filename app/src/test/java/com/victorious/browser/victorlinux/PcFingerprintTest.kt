package com.victorious.browser.victorlinux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class PcFingerprintTest {
    private fun cert(pem: String) =
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(pem.toByteArray())) as X509Certificate

    private val a = cert(A)
    private val b = cert(B)
    private val pinA = PcFingerprint.normalize(FA)!!

    @Test
    fun normalizesTheFormsThePcPrints() {
        assertEquals(64, pinA.length)
        assertEquals(pinA, PcFingerprint.normalize("sha256 Fingerprint=" + FA))
        assertEquals(pinA, PcFingerprint.normalize("SHA256:" + FA.replace(":", "")))
        assertEquals(pinA, PcFingerprint.normalize(FA.replace(":", " ")))
        assertNull(PcFingerprint.normalize("abc"))
        assertNull(PcFingerprint.normalize(FA + "00"))
        assertNull(PcFingerprint.normalize(null))
        assertEquals(FA, PcFingerprint.pretty(pinA))
    }

    @Test
    fun hashesTheDerCertificate() {
        assertEquals(pinA, PcFingerprint.of(a))
    }

    @Test
    fun acceptsOnlyThePinnedCertificateForTheSavedHost() {
        PinnedTrustManager(pinA, "192.168.1.50", tunnel = false).checkServerTrusted(arrayOf(a), "ECDHE_ECDSA")
        PinnedTrustManager(pinA, "victorlinux", tunnel = false).checkServerTrusted(arrayOf(a), "ECDHE_ECDSA")
        try {
            PinnedTrustManager(pinA, "192.168.1.50", tunnel = false).checkServerTrusted(arrayOf(b), "ECDHE_ECDSA")
            fail("other certificate accepted")
        } catch (e: PinnedTrustManager.PinMismatch) {
            assertEquals(PcFingerprint.of(b), e.presented)
        }
        try {
            PinnedTrustManager(pinA, "10.0.0.9", tunnel = false).checkServerTrusted(arrayOf(a), "ECDHE_ECDSA")
            fail("wrong host accepted")
        } catch (_: PinnedTrustManager.WrongHost) {
        }
        // A tunnel's address is the phone, so the pin alone decides.
        PinnedTrustManager(pinA, "10.0.0.9", tunnel = true).checkServerTrusted(arrayOf(a), "ECDHE_ECDSA")
    }

    @Test
    fun withoutAPinItTrustsNothingButRecords() {
        val tm = PinnedTrustManager(null, "192.168.1.50", tunnel = false)
        try {
            tm.checkServerTrusted(arrayOf(a), "ECDHE_ECDSA")
            fail("trusted without a pin")
        } catch (_: CertificateException) {
        }
        assertEquals(pinA, tm.presented)
        assertTrue(tm.acceptedIssuers.isEmpty())
    }

    companion object {
        private const val FA = "51:53:B0:B0:B9:D3:2B:F4:CD:95:3B:9E:E3:6C:7F:45:43:68:3A:45:04:8A:63:6F:B0:69:12:5C:88:A6:54:5A"
        private val A = """
-----BEGIN CERTIFICATE-----
MIIBsjCCAVigAwIBAgIUPFO2cv4yV6d7eKZe+hwduHwSLgUwCgYIKoZIzj0EAwIw
FjEUMBIGA1UEAwwLdmljdG9ybGludXgwHhcNMjYxMjI3MjM1NTUyWhcNMzYxMjI0
MjM1NTUyWjAWMRQwEgYDVQQDDAt2aWN0b3JsaW51eDBZMBMGByqGSM49AgEGCCqG
SM49AwEHA0IABJDBUL33g74uQCFv2/weYZ35SyCXwPwvMEt9jpygSBPKRBCPG/5c
acHbZ8rxALZPJbTlB21bS0r7ouFaTWGwfzejgYMwgYAwHQYDVR0OBBYEFJ3/8TWs
jeumuQKYc1b0L6yUrbqkMB8GA1UdIwQYMBaAFJ3/8TWsjeumuQKYc1b0L6yUrbqk
MA8GA1UdEwEB/wQFMAMBAf8wLQYDVR0RBCYwJIILdmljdG9ybGludXiCCWxvY2Fs
aG9zdIcEfwAAAYcEwKgBMjAKBggqhkjOPQQDAgNIADBFAiEAkPtcCXsZpWVNIP7Y
lSb9gSIET+QpTvSMF3owQsnP1bgCICRS2qCz3VCLdbNNRZ9VwoT04MgQBX2vkOt3
lAG5l/0f
-----END CERTIFICATE-----
""".trimIndent()
        private val B = """
-----BEGIN CERTIFICATE-----
MIIBsTCCAVigAwIBAgIUc9+i/QZvhDcd8+W0BQYRJCsBpMMwCgYIKoZIzj0EAwIw
FjEUMBIGA1UEAwwLdmljdG9ybGludXgwHhcNMjYxMjI3MjM1NTUyWhcNMzYxMjI0
MjM1NTUyWjAWMRQwEgYDVQQDDAt2aWN0b3JsaW51eDBZMBMGByqGSM49AgEGCCqG
SM49AwEHA0IABFzx9ZJgTIU6B21sxmVBYlQVAIm0WcFXD7mu+b8uE2qvEfUOCjDQ
gp+hKvoAMsutv1vg7L467nUpxsKfUvQnKJ2jgYMwgYAwHQYDVR0OBBYEFL8/CtZM
WpYfL32JylJcoxJ8fszOMB8GA1UdIwQYMBaAFL8/CtZMWpYfL32JylJcoxJ8fszO
MA8GA1UdEwEB/wQFMAMBAf8wLQYDVR0RBCYwJIILdmljdG9ybGludXiCCWxvY2Fs
aG9zdIcEfwAAAYcEwKgBMjAKBggqhkjOPQQDAgNHADBEAiAfDwTCxjDyjS3c0LXC
wEYhneTrsum/VzukP8Gjn00RRwIgFlDwp/Z3XxyGNuYpr+APdE+nUlMnmMRoIn2d
9hEMKMA=
-----END CERTIFICATE-----
""".trimIndent()
    }
}
