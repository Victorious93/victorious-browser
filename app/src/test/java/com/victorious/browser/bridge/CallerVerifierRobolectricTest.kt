package com.victorious.browser.bridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.victorious.browser.bridge.BridgeRobolectricSupport.dcaDebugCert
import com.victorious.browser.bridge.BridgeRobolectricSupport.installSignedPackage
import com.victorious.browser.bridge.BridgeRobolectricSupport.sha256Colon
import com.victorious.browser.bridge.BridgeRobolectricSupport.unpinnedCert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Victorious Framework: bridge caller identity = sendingUid -> package + pinned signing cert. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34])
class CallerVerifierRobolectricTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val controller = ControllerAllowlist.CONTROLLER_PACKAGE

    @Test
    fun debugCertFixtureMatchesPinnedDebugFingerprint() {
        assertEquals(ControllerAllowlist.DEBUG_CERT_SHA256, sha256Colon(dcaDebugCert()))
        assertTrue(ControllerAllowlist.isAllowedCert(sha256Colon(dcaDebugCert())))
    }

    @Test
    fun allowlistPinsExactlyDebugAndReleaseControllerCerts() {
        assertEquals(
            setOf(ControllerAllowlist.DEBUG_CERT_SHA256, ControllerAllowlist.RELEASE_CERT_SHA256),
            ControllerAllowlist.PINNED_CERTS,
        )
        assertTrue(ControllerAllowlist.isAllowedCert(ControllerAllowlist.RELEASE_CERT_SHA256.lowercase()))
        assertFalse(ControllerAllowlist.isAllowedCert(sha256Colon(unpinnedCert())))
    }

    @Test
    fun onlyControllerPackageIsAllowlistedAndNoDebugSuffixPackage() {
        assertTrue(ControllerAllowlist.isAllowedPackage("ai.droidcommand.app"))
        assertFalse(ControllerAllowlist.isAllowedPackage("ai.droidcommand.app.debug"))
        assertFalse(ControllerAllowlist.isAllowedPackage("com.victorious.browser"))
        assertFalse(ControllerAllowlist.isAllowedPackage(""))
    }

    @Test
    fun controllerSignedWithDebugCertIsAllowed() {
        installSignedPackage(ctx, controller, 11001, dcaDebugCert())
        val v = CallerVerifier.verify(ctx, 11001)
        assertTrue(v.reason, v.allowed)
        assertEquals(listOf(controller), v.packages)
        assertEquals("ok", v.reason)
    }

    @Test
    fun controllerSignedWithUnpinnedCertIsRejected() {
        installSignedPackage(ctx, controller, 11002, unpinnedCert())
        val v = CallerVerifier.verify(ctx, 11002)
        assertFalse(v.allowed)
        assertTrue(v.reason, v.reason.contains("signing cert not pinned"))
    }

    @Test
    fun controllerWithNoSigningInfoIsRejected() {
        installSignedPackage(ctx, controller, 11003, null)
        assertFalse(CallerVerifier.verify(ctx, 11003).allowed)
    }

    @Test
    fun unknownPackageWithPinnedCertIsRejected() {
        installSignedPackage(ctx, "com.example.other", 11004, dcaDebugCert())
        val v = CallerVerifier.verify(ctx, 11004)
        assertFalse(v.allowed)
        assertEquals(listOf("com.example.other"), v.packages)
        assertTrue(v.reason, v.reason.contains("not in controller allowlist"))
    }

    @Test
    fun debugSuffixControllerPackageIsRejectedEvenWithPinnedCert() {
        installSignedPackage(ctx, "ai.droidcommand.app.debug", 11005, dcaDebugCert())
        assertFalse(CallerVerifier.verify(ctx, 11005).allowed)
    }

    @Test
    fun missingSendingUidIsRejected() {
        installSignedPackage(ctx, controller, 11006, dcaDebugCert())
        val v = CallerVerifier.verify(ctx, -1)
        assertFalse(v.allowed)
        assertEquals("missing sendingUid", v.reason)
        assertTrue(v.packages.isEmpty())
    }

    @Test
    fun uidWithNoPackagesIsRejected() {
        val v = CallerVerifier.verify(ctx, 11999)
        assertFalse(v.allowed)
        assertTrue(v.reason, v.reason.contains("no packages for uid"))
    }

    @Test
    fun sharedUidIsAllowedOnlyWhenControllerPackageHasPinnedCert() {
        installSignedPackage(ctx, controller, 11007, dcaDebugCert())
        installSignedPackage(ctx, "com.example.shared", 11007, unpinnedCert())
        shadowOf(ctx.packageManager).setPackagesForUid(11007, "com.example.shared", controller)
        assertTrue(CallerVerifier.verify(ctx, 11007).allowed)

        installSignedPackage(ctx, controller, 11008, unpinnedCert())
        installSignedPackage(ctx, "com.example.shared", 11008, dcaDebugCert())
        shadowOf(ctx.packageManager).setPackagesForUid(11008, "com.example.shared", controller)
        assertFalse(CallerVerifier.verify(ctx, 11008).allowed)
    }
}
