package com.victorious.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercises the pure JSON codec behind [BookmarkStore] (the Context-bound store is not unit-tested). */
class BookmarkStoreTest {
    @Test
    fun roundTripsBookmarks() {
        val list = listOf(
            Bookmark("https://example.com/", "Example"),
            Bookmark("https://youtube.com/", "YouTube"),
        )
        assertEquals(list, decodeBookmarks(encodeBookmarks(list)))
    }

    @Test
    fun favoritesSurviveLocalStorageAndLegacyEntriesStayUnpinned() {
        val raw = """[{"url":"https://one.example/","title":"One","favorite":true},{"url":"https://two.example/","title":"Two"}]"""
        val restored = org.json.JSONArray(encodeBookmarks(decodeBookmarks(raw)))
        assertTrue(restored.getJSONObject(0).optBoolean("favorite"))
        assertTrue(!restored.getJSONObject(1).optBoolean("favorite"))
    }

    @Test
    fun shareOnlyOffersWebLinksWithoutEmbeddedCredentials() {
        assertTrue(isShareableBookmarkUrl("https://example.com/page"))
        assertTrue(isShareableBookmarkUrl("http://example.org"))
        assertTrue(!isShareableBookmarkUrl("victorious://newtab"))
        assertTrue(!isShareableBookmarkUrl("javascript:alert(1)"))
        assertTrue(!isShareableBookmarkUrl("https://user:secret@example.com/"))
        assertTrue(!isShareableBookmarkUrl("https://"))
    }

    @Test
    fun emptyAndNullDecodeToEmpty() {
        assertTrue(decodeBookmarks(null).isEmpty())
        assertTrue(decodeBookmarks("").isEmpty())
        assertTrue(decodeBookmarks("   ").isEmpty())
    }

    @Test
    fun malformedJsonDecodesToEmptyNotCrash() {
        assertTrue(decodeBookmarks("{not valid json").isEmpty())
        assertTrue(decodeBookmarks("[1, 2, 3]").isEmpty())
    }

    @Test
    fun entriesWithoutUrlAreSkipped() {
        // A stored object missing "url" is dropped rather than becoming a blank bookmark.
        val raw = """[{"title":"no url here"},{"url":"https://ok.test/","title":"ok"}]"""
        val decoded = decodeBookmarks(raw)
        assertEquals(1, decoded.size)
        assertEquals("https://ok.test/", decoded[0].url)
    }

    @Test
    fun titleDefaultsToUrlWhenAbsent() {
        val decoded = decodeBookmarks("""[{"url":"https://notitle.test/"}]""")
        assertEquals(1, decoded.size)
        assertEquals("https://notitle.test/", decoded[0].title)
    }
}
