package com.victorious.browser.bridge

import com.victorious.browser.sandbox.SandboxManager
import com.victorious.browser.sandbox.SandboxName

/**
 * Thin seam between the fleet bridge and [SandboxManager] so bridge tests can supply a
 * fake sandbox store (the WebView Profile API is not available under Robolectric).
 *
 * Only user-created sandboxes are exposed. The reserved default profile and the
 * app-internal profiles (private tabs, embed viewer) are hidden and treated as unknown.
 */
interface SandboxBridgeAccess {
    fun isSupported(): Boolean
    /** Existing user sandbox names (internal profiles already filtered out). */
    fun list(): List<String>
    /** Deletes the sandbox and its cookies/storage. False if unsupported, missing or still in use. */
    fun delete(name: String): Boolean

    companion object {
        /** Mirrors `browser.INCOGNITO_PROFILE` (private tabs). */
        const val INCOGNITO_PROFILE_NAME = "incognito"
        /** Mirrors `linkembed.EMBED_VIEWER_PROFILE` (embed viewer). */
        const val EMBED_VIEWER_PROFILE_NAME = "embed-viewer"

        val INTERNAL_PROFILES: Set<String> = setOf(
            SandboxName.DEFAULT_PROFILE_NAME,
            INCOGNITO_PROFILE_NAME,
            EMBED_VIEWER_PROFILE_NAME,
        )

        /** True for a syntactically valid, non-internal sandbox id. */
        fun isExposedId(id: String): Boolean =
            id.length <= BridgeProtocol.MAX_SANDBOX_ID_CHARS &&
                SandboxName.isValid(id) &&
                id !in INTERNAL_PROFILES

        fun visibleNames(names: List<String>): List<String> =
            names.filter { isExposedId(it) }.distinct().sorted()
    }
}

object RealSandboxBridgeAccess : SandboxBridgeAccess {
    override fun isSupported(): Boolean = SandboxManager.isSupported()

    override fun list(): List<String> =
        if (!isSupported()) emptyList() else SandboxBridgeAccess.visibleNames(SandboxManager.list())

    override fun delete(name: String): Boolean =
        SandboxBridgeAccess.isExposedId(name) && SandboxManager.delete(name)
}

/** Swap point for tests; production always uses [RealSandboxBridgeAccess]. */
object SandboxBridgeRuntime {
    @Volatile
    var access: SandboxBridgeAccess = RealSandboxBridgeAccess

    fun reset() {
        access = RealSandboxBridgeAccess
    }
}
