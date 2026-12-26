package com.victorious.browser.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowserPrefsComfortTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(BrowserPrefs.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        BrowserPrefs.resetForTest()
    }

    @After
    fun tearDown() {
        BrowserPrefs.resetForTest()
    }

    @Test
    fun bottomAddressBarDefaultsOffAndPersistsAcrossReload() {
        val prefs = BrowserPrefs.get(context)
        assertFalse(prefs.bottomAddressBar.value)

        prefs.setBottomAddressBar(true)
        assertTrue(prefs.bottomAddressBar.value)

        // Simulate process restart by resetting singleton and re-reading SharedPreferences
        BrowserPrefs.resetForTest()
        val reloaded = BrowserPrefs.get(context)
        assertTrue(reloaded.bottomAddressBar.value)

        reloaded.setBottomAddressBar(false)
        BrowserPrefs.resetForTest()
        assertFalse(BrowserPrefs.get(context).bottomAddressBar.value)
    }

    @Test
    fun lockPrivateTabsDefaultsOffAndPersistsAcrossReload() {
        val prefs = BrowserPrefs.get(context)
        assertFalse(prefs.lockPrivateTabs.value)

        prefs.setLockPrivateTabs(true)
        assertTrue(prefs.lockPrivateTabs.value)

        BrowserPrefs.resetForTest()
        assertTrue(BrowserPrefs.get(context).lockPrivateTabs.value)
    }
}
