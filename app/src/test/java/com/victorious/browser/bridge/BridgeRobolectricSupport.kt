package com.victorious.browser.bridge

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import com.victorious.browser.certmgr.CaGenerator
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSigningInfo
import java.security.MessageDigest

/** Shared helpers for the Robolectric bridge/proxy tests (ROADMAP B6). */
object BridgeRobolectricSupport {
    /** Public certificate of the fleet controller's DEBUG signing key (SHA-256 = pinned debug cert). */
    fun dcaDebugCert(): ByteArray =
        BridgeRobolectricSupport::class.java.getResourceAsStream("/bridge/dca-debug-cert.der")!!
            .use { it.readBytes() }

    /** A freshly generated certificate that is not pinned by the allowlist. */
    fun unpinnedCert(): ByteArray = CaGenerator.generateRoot().certificate.encoded

    fun sha256Colon(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }

    /**
     * Installs [pkg] in Robolectric's PackageManager, signed by [certDer], and maps [uid] to it.
     * Populates both the legacy `signatures` (API < 28) and `signingInfo` (API 28+).
     */
    fun installSignedPackage(context: Context, pkg: String, uid: Int, certDer: ByteArray?) {
        val pm = context.packageManager
        val info = PackageInfo().apply { packageName = pkg }
        if (certDer != null) {
            val sigs = arrayOf(Signature(certDer))
            @Suppress("DEPRECATION")
            info.signatures = sigs
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                // SigningDetails is a hidden platform class (API 28+), so build it reflectively.
                // Robolectric's SigningInfo reads its signers from ShadowSigningInfo, not SigningDetails.
                val details = Class.forName("android.content.pm.SigningDetails")
                    .getConstructor(Array<Signature>::class.java, Int::class.javaPrimitiveType)
                    .newInstance(sigs, 1)
                val signingInfo = SigningInfo::class.java
                    .getDeclaredConstructor(Class.forName("android.content.pm.SigningDetails"))
                    .apply { isAccessible = true }
                    .newInstance(details)
                Shadow.extract<ShadowSigningInfo>(signingInfo).setSignatures(sigs)
                info.signingInfo = signingInfo
            }
        }
        shadowOf(pm).installPackage(info)
        shadowOf(pm).setPackagesForUid(uid, pkg)
    }

    /** Clears the cached [BridgeSettings] singleton so each test starts from fresh prefs. */
    fun resetBridgeSettings() {
        val f = BridgeSettings::class.java.getDeclaredField("instance").apply { isAccessible = true }
        f.set(null, null)
    }
}
