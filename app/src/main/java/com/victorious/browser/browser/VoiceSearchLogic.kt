package com.victorious.browser.browser

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent

/**
 * Pure helpers for Android's built-in speech recognizer ([RecognizerIntent.ACTION_RECOGNIZE_SPEECH]).
 */
object VoiceSearchLogic {

    /** Builds the free-form speech recognition intent. */
    fun buildIntent(prompt: String = "Speak to search"): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

    /**
     * Extracts the top non-blank recognized phrase from an activity result, or null when
     * cancelled or empty.
     */
    fun extractQuery(resultCode: Int, data: Intent?): String? {
        if (resultCode != Activity.RESULT_OK || data == null) return null
        val matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: return null
        return matches.firstNotNullOfOrNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
    }
}
