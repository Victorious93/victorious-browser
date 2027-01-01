package com.victorious.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchEngineDefaultTest {
    @Test
    fun missingOrUnknownChoiceUsesDuckDuckGoAndSavedChoicesSurvive() {
        assertEquals(SearchEngine.DUCKDUCKGO, SearchEngine.DEFAULT)
        assertEquals(SearchEngine.DUCKDUCKGO, SearchEngine.fromName(null))
        assertEquals(SearchEngine.DUCKDUCKGO, SearchEngine.fromName("unknown"))
        assertEquals(SearchEngine.BRAVE, SearchEngine.fromName("BRAVE"))
    }
}
