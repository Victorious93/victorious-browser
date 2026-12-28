package com.victorious.browser.victorlinux

/** The one saved VictorLinux PC. Nothing here is secret; the key lives in [PcKeyBox]. */
data class SavedPc(
    val origin: PcOrigin,
    val name: String,
    /** The owner said this address is a tunnel on the phone (adb reverse, SSH forward). */
    val tunnel: Boolean,
    /** SHA-256 of the PC's certificate, 64 lowercase hex. Null only for a plain http link. */
    val pin: String?,
    /** Pinned by the first successful Check PC. */
    val pcId: String? = null,
    /** Running model file name at the last successful Check PC. */
    val lastModel: String? = null,
) {
    val label: String get() = name.ifBlank { origin.host }
}
