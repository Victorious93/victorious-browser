package com.victorious.browser.lookup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LookupApiSettingsTest {

    private class FakeStore : SecretStore {
        val map = mutableMapOf<String, String>()
        override fun put(name: String, value: String) { if (value.isBlank()) map.remove(name) else map[name] = value.trim() }
        override fun get(name: String): String? = map[name]
        override fun clear(name: String) { map.remove(name) }
    }

    private lateinit var context: Context
    private lateinit var store: FakeStore
    private lateinit var settings: LookupApiSettings

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("lookup_settings", Context.MODE_PRIVATE).edit().clear().commit()
        store = FakeStore()
        settings = LookupApiSettings(store, context)
    }

    @Test fun defaultsAreEmptyAndDisabled() {
        assertFalse(settings.enabled.value)
        assertFalse(settings.hasKey.value)
        assertNull(settings.maskedKey())
        assertNull(settings.activeKey())
    }

    @Test fun saveRetrieveMaskClear() {
        assertTrue(settings.saveKey("  abcdEFGH1234  "))
        assertTrue(settings.hasKey.value)
        assertEquals("abcdEFGH1234", store.get(LookupApiSettings.KEY_MELISSA))
        val masked = settings.maskedKey()!!
        assertEquals("••••1234", masked)
        assertFalse(masked.contains("abcdEFGH"))
        // Saved but not enabled → not active.
        assertNull(settings.activeKey())
        settings.setEnabled(true)
        assertEquals("abcdEFGH1234", settings.activeKey())
        settings.clearKey()
        assertFalse(settings.hasKey.value)
        assertFalse(settings.enabled.value)
        assertNull(settings.maskedKey())
        assertNull(store.get(LookupApiSettings.KEY_MELISSA))
    }

    @Test fun rejectsImplausibleKeys() {
        assertFalse(settings.saveKey("ab"))
        assertFalse(settings.saveKey("bad key with spaces"))
        assertFalse(settings.hasKey.value)
        assertTrue(settings.saveKey(""))
        assertFalse(settings.hasKey.value)
    }

    @Test fun maskingNeverLeaksShortKeys() {
        assertEquals("", LookupApiSettings.mask(""))
        assertEquals("••••", LookupApiSettings.mask("abc"))
        assertEquals("••••", LookupApiSettings.mask("abcd"))
        assertEquals("••••bcde", LookupApiSettings.mask("abcde"))
    }

    @Test fun nothingSecretInStringForms() {
        settings.saveKey("SUPERSECRETKEY9999")
        settings.setEnabled(true)
        val text = listOf(settings.maskedKey(), settings.enabled.value.toString(), settings.hasKey.value.toString()).joinToString()
        assertFalse(text.contains("SUPERSECRETKEY"))
    }

    @Test fun enabledFlagPersists() {
        settings.saveKey("keykeykey1")
        settings.setEnabled(true)
        val again = LookupApiSettings(store, context)
        assertTrue(again.enabled.value)
    }

    @Test fun historyLogRoundTripAndBounds() {
        val log = LookupHistoryLog(max = 3)
        for (i in 1..4) log.add(LookupHistoryEntry("id$i", i.toLong(), LookupType.IP, "10.0.0.$i", "Private"))
        assertEquals(3, log.entries.size)
        assertEquals("10.0.0.4", log.entries.first().query)
        log.add(LookupHistoryEntry("dup", 9, LookupType.IP, "10.0.0.3", "x"))
        assertEquals(3, log.entries.size)
        assertEquals("dup", log.entries.first().id)
        log.delete("dup")
        val back = LookupHistoryLog.fromJson(log.toJson())
        assertEquals(log.entries, back.entries)
        assertTrue(LookupHistoryLog.fromJson("garbage").entries.isEmpty())
        log.clear()
        assertTrue(log.entries.isEmpty())
    }
}
