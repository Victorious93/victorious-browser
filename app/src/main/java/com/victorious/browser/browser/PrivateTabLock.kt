package com.victorious.browser.browser

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Result of checking whether the device can authenticate the user for private tabs. */
enum class DeviceLockAvailability {
    AVAILABLE,
    NONE_ENROLLED,
    UNAVAILABLE,
}

/**
 * Pure-Kotlin state machine for the opt-in private-tab lock.
 *
 * - When [enabled] is false, [isLockedFor] is always false (disabled bypass).
 * - When [enabled] is true and [incognito] is true, the tab is locked until
 *   [onAuthSucceeded] is called.
 * - Backgrounding the app ([onAppBackgrounded]) immediately re-locks private tabs.
 */
class PrivateTabLockController(
    initialEnabled: Boolean = false,
) {
    private val _enabled = MutableStateFlow(initialEnabled)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        if (!on) {
            _unlocked.value = false
            _lastError.value = null
        }
    }

    /** True when a tab must be concealed behind the private-tab lock screen. */
    fun isLockedFor(incognito: Boolean): Boolean =
        incognito && _enabled.value && !_unlocked.value

    fun onAuthSucceeded() {
        _unlocked.value = true
        _lastError.value = null
    }

    fun onAuthFailed(message: String?) {
        _lastError.value = message?.takeIf { it.isNotBlank() }
    }

    fun clearError() {
        _lastError.value = null
    }

    /** Re-lock private tabs when the app goes to background (e.g. Activity.onStop). */
    fun onAppBackgrounded() {
        _unlocked.value = false
    }

    companion object {
        fun availabilityMessage(availability: DeviceLockAvailability): String? = when (availability) {
            DeviceLockAvailability.AVAILABLE -> null
            DeviceLockAvailability.NONE_ENROLLED ->
                "No fingerprint or screen lock is set up on this device. Set a screen lock in Android Settings, or turn off Private tab lock."
            DeviceLockAvailability.UNAVAILABLE ->
                "Device authentication is unavailable on this device. Turn off Private tab lock to view private tabs."
        }
    }
}

/**
 * Process-wide holder for the private-tab lock state and AndroidX BiometricPrompt helper.
 */
object PrivateTabLockManager {
    private const val ALLOWED_AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private val controller = PrivateTabLockController(initialEnabled = false)

    val enabled: StateFlow<Boolean> get() = controller.enabled
    val unlocked: StateFlow<Boolean> get() = controller.unlocked
    val lastError: StateFlow<String?> get() = controller.lastError

    fun setEnabled(on: Boolean) = controller.setEnabled(on)
    fun isLockedFor(incognito: Boolean): Boolean = controller.isLockedFor(incognito)
    fun onAuthSucceeded() = controller.onAuthSucceeded()
    fun onAuthFailed(message: String?) = controller.onAuthFailed(message)
    fun clearError() = controller.clearError()
    fun onAppBackgrounded() = controller.onAppBackgrounded()

    fun checkAvailability(context: Context): DeviceLockAvailability {
        val status = runCatching {
            BiometricManager.from(context).canAuthenticate(ALLOWED_AUTHENTICATORS)
        }.getOrElse { return DeviceLockAvailability.UNAVAILABLE }
        return when (status) {
            BiometricManager.BIOMETRIC_SUCCESS -> DeviceLockAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> DeviceLockAvailability.NONE_ENROLLED
            else -> DeviceLockAvailability.UNAVAILABLE
        }
    }

    /**
     * Launch the system fingerprint / device-credential prompt. Checks availability
     * first so devices without biometrics or a screen lock show a clear message
     * instead of crashing.
     */
    fun promptUnlock(
        activity: FragmentActivity,
        onSuccess: () -> Unit = {},
        onUnavailableOrError: (String) -> Unit = {},
    ) {
        val availability = checkAvailability(activity)
        val unavailableMsg = PrivateTabLockController.availabilityMessage(availability)
        if (unavailableMsg != null) {
            onAuthFailed(unavailableMsg)
            onUnavailableOrError(unavailableMsg)
            return
        }
        clearError()
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onAuthSucceeded()
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    val msg = errString.toString().ifBlank { "Authentication cancelled." }
                    onAuthFailed(msg)
                    onUnavailableOrError(msg)
                }

                override fun onAuthenticationFailed() {
                    onAuthFailed("Authentication not recognized. Try again.")
                }
            },
        )
        // Note: when DEVICE_CREDENTIAL is allowed, setNegativeButtonText must NOT be called.
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock private tabs")
            .setSubtitle("Use your fingerprint or device screen lock")
            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { err ->
            val msg = err.message ?: "Unable to start device authentication."
            onAuthFailed(msg)
            onUnavailableOrError(msg)
        }
    }
}
