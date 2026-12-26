package com.victorious.browser.browser

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceSearchLogicTest {

    @Test
    fun buildIntentSetsFreeFormModelAndPrompt() {
        val intent = VoiceSearchLogic.buildIntent("Say something")
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
        assertEquals(
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL),
        )
        assertEquals("Say something", intent.getStringExtra(RecognizerIntent.EXTRA_PROMPT))
    }

    @Test
    fun extractQueryReturnsTrimmedTopMatch() {
        val data = Intent().putStringArrayListExtra(
            RecognizerIntent.EXTRA_RESULTS,
            arrayListOf("  android security tools  ", "second option"),
        )
        assertEquals("android security tools", VoiceSearchLogic.extractQuery(Activity.RESULT_OK, data))
    }

    @Test
    fun extractQuerySkipsBlankLeadingEntries() {
        val data = Intent().putStringArrayListExtra(
            RecognizerIntent.EXTRA_RESULTS,
            arrayListOf("   ", "", "wireguard setup"),
        )
        assertEquals("wireguard setup", VoiceSearchLogic.extractQuery(Activity.RESULT_OK, data))
    }

    @Test
    fun extractQueryReturnsNullWhenCancelledOrEmpty() {
        val data = Intent().putStringArrayListExtra(
            RecognizerIntent.EXTRA_RESULTS,
            arrayListOf("ignored"),
        )
        assertNull(VoiceSearchLogic.extractQuery(Activity.RESULT_CANCELED, data))
        assertNull(VoiceSearchLogic.extractQuery(Activity.RESULT_OK, null))
        assertNull(VoiceSearchLogic.extractQuery(Activity.RESULT_OK, Intent()))
        val empty = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("  "))
        assertNull(VoiceSearchLogic.extractQuery(Activity.RESULT_OK, empty))
    }
}
