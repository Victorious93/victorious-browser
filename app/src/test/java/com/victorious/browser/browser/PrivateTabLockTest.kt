package com.victorious.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateTabLockTest {

    @Test
    fun disabledSettingNeverLocksPrivateOrNormalTabs() {
        val controller = PrivateTabLockController(initialEnabled = false)
        assertFalse(controller.isLockedFor(incognito = true))
        assertFalse(controller.isLockedFor(incognito = false))
    }

    @Test
    fun enabledLockProtectsPrivateTabsAndRelocksOnBackground() {
        val controller = PrivateTabLockController(initialEnabled = true)
        assertFalse(controller.isLockedFor(incognito = false))
        assertTrue(controller.isLockedFor(incognito = true))

        // Failed auth keeps locked and surfaces message
        controller.onAuthFailed("Fingerprint not recognized")
        assertTrue(controller.isLockedFor(incognito = true))
        assertEquals("Fingerprint not recognized", controller.lastError.value)

        // Successful auth unlocks and clears error
        controller.onAuthSucceeded()
        assertFalse(controller.isLockedFor(incognito = true))
        assertNull(controller.lastError.value)

        // Going to background re-locks immediately
        controller.onAppBackgrounded()
        assertTrue(controller.isLockedFor(incognito = true))
    }

    @Test
    fun disablingLockResetsUnlockedStateAndErrors() {
        val controller = PrivateTabLockController(initialEnabled = true)
        controller.onAuthSucceeded()
        assertFalse(controller.isLockedFor(incognito = true))

        controller.setEnabled(false)
        assertFalse(controller.unlocked.value)
        assertNull(controller.lastError.value)
        assertFalse(controller.isLockedFor(incognito = true))

        // Re-enabling starts locked again
        controller.setEnabled(true)
        assertTrue(controller.isLockedFor(incognito = true))
    }

    @Test
    fun availabilityMessagesHandleUnavailableAndNoneEnrolled() {
        assertNull(PrivateTabLockController.availabilityMessage(DeviceLockAvailability.AVAILABLE))
        val noneEnrolled = PrivateTabLockController.availabilityMessage(DeviceLockAvailability.NONE_ENROLLED)
        val unavailable = PrivateTabLockController.availabilityMessage(DeviceLockAvailability.UNAVAILABLE)
        assertNotNull(noneEnrolled)
        assertNotNull(unavailable)
        assertTrue(noneEnrolled!!.contains("screen lock", ignoreCase = true))
        assertTrue(unavailable!!.contains("unavailable", ignoreCase = true))
    }
}
