package com.victorious.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingListLogicTest {
    private var nextId = 0
    private fun ids(): String = "id" + (++nextId)

    private fun add(list: List<ReadingListItem>, url: String, title: String = "", now: Long = 1L) =
        ReadingListLogic.add(list, url, title, now) { ids() }

    @Test fun addPutsNewestFirstAndFillsBlankTitle() {
        var l = emptyList<ReadingListItem>()
        l = add(l, "https://a.example/one", "One")
        l = add(l, "https://b.example/two", "")
        assertEquals(listOf("https://b.example/two", "https://a.example/one"), l.map { it.url })
        assertEquals("https://b.example/two", l[0].title)
        assertFalse(l[0].read)
        assertFalse(l[0].hasOfflineCopy)
    }

    @Test fun addDedupesSamePageIgnoringFragmentHostCaseAndDefaultPort() {
        var l = emptyList<ReadingListItem>()
        l = add(l, "https://Example.com/post", "Post")
        l = add(l, "https://example.com:443/post#comments", "Other")
        l = add(l, "https://example.com/post", "")
        assertEquals(1, l.size)
        assertEquals("Post", l[0].title)
        // Different query or path is a different page.
        l = add(l, "https://example.com/post?p=2", "")
        assertEquals(2, l.size)
    }

    @Test fun reAddingReadEntryMarksItUnreadAndMovesToTop() {
        var l = emptyList<ReadingListItem>()
        l = add(l, "https://a.example/", "A")
        l = add(l, "https://b.example/", "B")
        l = ReadingListLogic.setRead(l, l[1].id, true)
        assertTrue(l[1].read)
        l = add(l, "https://a.example/", "A")
        assertEquals("https://a.example/", l[0].url)
        assertFalse(l[0].read)
        assertEquals(2, l.size)
    }

    @Test fun ignoresNonWebUrls() {
        var l = emptyList<ReadingListItem>()
        for (u in listOf("", "about:blank", NEW_TAB_URL, "data:text/html,hi", "file:///sdcard/x.html", "javascript:alert(1)")) {
            l = add(l, u, "x")
        }
        assertTrue(l.isEmpty())
    }

    @Test fun markReadAndUnread() {
        var l = add(emptyList(), "https://a.example/", "A")
        val id = l[0].id
        l = ReadingListLogic.setRead(l, id, true)
        assertTrue(l[0].read)
        l = ReadingListLogic.setRead(l, id, false)
        assertFalse(l[0].read)
        l = ReadingListLogic.markReadByUrl(l, "https://A.example/#top")
        assertTrue(l[0].read)
    }

    @Test fun deleteRemovesOnlyThatEntry() {
        var l = emptyList<ReadingListItem>()
        l = add(l, "https://a.example/", "A")
        l = add(l, "https://b.example/", "B")
        val bId = l[0].id
        l = ReadingListLogic.remove(l, bId)
        assertEquals(listOf("https://a.example/"), l.map { it.url })
        assertEquals(l, ReadingListLogic.remove(l, "missing"))
    }

    @Test fun filtersAndSearches() {
        var l = emptyList<ReadingListItem>()
        l = add(l, "https://news.example/kotlin", "Kotlin news")
        l = add(l, "https://blog.example/android", "Android blog")
        l = add(l, "https://docs.example/compose", "Compose docs")
        l = ReadingListLogic.markReadByUrl(l, "https://blog.example/android")
        assertEquals(3, ReadingListLogic.filter(l, ReadingFilter.ALL, "").size)
        assertEquals(2, ReadingListLogic.filter(l, ReadingFilter.UNREAD, "").size)
        assertEquals(listOf("Android blog"), ReadingListLogic.filter(l, ReadingFilter.READ, "").map { it.title })
        assertEquals(listOf("Kotlin news"), ReadingListLogic.filter(l, ReadingFilter.ALL, "KOTLIN").map { it.title })
        assertEquals(listOf("Compose docs"), ReadingListLogic.filter(l, ReadingFilter.UNREAD, "docs.example").map { it.title })
        assertTrue(ReadingListLogic.filter(l, ReadingFilter.READ, "kotlin").isEmpty())
    }

    @Test fun offlineCopyAttachClearAndTotals() {
        var l = add(emptyList(), "https://a.example/", "A")
        l = ReadingListLogic.attachOffline(l, "https://a.example/", "A", "abc.mht", "abc.txt", 2048, 5)
        assertTrue(l[0].hasOfflineCopy)
        assertEquals(2048L, l[0].offlineBytes)
        // Attaching to a page not yet listed adds it.
        l = ReadingListLogic.attachOffline(l, "https://c.example/", "C", "ccc.mht", null, 1024, 6)
        assertEquals(2, l.size)
        assertEquals(3072L, ReadingListLogic.totalOfflineBytes(l))
        l = ReadingListLogic.clearOffline(l)
        assertTrue(l.none { it.hasOfflineCopy })
        assertEquals(0L, ReadingListLogic.totalOfflineBytes(l))
        assertEquals(2, l.size)
    }

    @Test fun jsonRoundTripAndExport() {
        var l = emptyList<ReadingListItem>()
        l = add(l, "https://a.example/", "A", 10)
        l = ReadingListLogic.attachOffline(l, "https://a.example/", "A", "abc.mht", "abc.txt", 99, 10)
        l = ReadingListLogic.setRead(l, l[0].id, true)
        val decoded = ReadingListLogic.decode(ReadingListLogic.encode(l))
        assertEquals(l, decoded)
        val export = ReadingListLogic.exportJson(l, saveOfflineToo = true)
        assertTrue(export.contains("victorious-reading-list"))
        assertEquals(l, ReadingListLogic.decode(export))
        assertTrue(ReadingListLogic.decode("not json").isEmpty())
        assertTrue(ReadingListLogic.decode(null).isEmpty())
    }

    @Test fun decodeRejectsUnsafeFileNamesAndDuplicates() {
        val raw = """[{"id":"1","url":"https://a.example/","archive":"../../evil.mht","text":"ok.txt"},
            {"id":"2","url":"https://a.example/#x"},{"id":"3","url":"javascript:alert(1)"}]"""
        val l = ReadingListLogic.decode(raw)
        assertEquals(1, l.size)
        assertNull(l[0].offlineArchive)
        assertEquals("ok.txt", l[0].offlineText)
    }

    @Test fun sizeCap() {
        val cap = ReadingListLogic.MAX_OFFLINE_BYTES
        assertEquals(25L * 1024 * 1024, cap)
        assertTrue(ReadingListLogic.withinSizeCap(0))
        assertTrue(ReadingListLogic.withinSizeCap(cap))
        assertFalse(ReadingListLogic.withinSizeCap(cap + 1))
        assertFalse(ReadingListLogic.withinSizeCap(-1))
        assertTrue(ReadingListLogic.withinSizeCap(10, cap = 10))
        assertFalse(ReadingListLogic.withinSizeCap(11, cap = 10))
    }

    @Test fun internalPageGuard() {
        for (u in listOf(null, "", "   ", NEW_TAB_URL, "about:blank", "data:text/html,<p>x</p>", "file:///data/user/0/x.mht",
            "javascript:void(0)", "content://media/1", "blob:https://a.example/uuid", "victorious://panels")) {
            assertTrue("should be internal: $u", ReadingListLogic.isInternalPage(u))
            assertEquals(OfflineGuard.INTERNAL_PAGE, ReadingListLogic.guard(u, isPrivateTab = false))
            // Internal wins even in a private tab (never offered a confirm).
            assertEquals(OfflineGuard.INTERNAL_PAGE, ReadingListLogic.guard(u, isPrivateTab = true))
        }
        assertFalse(ReadingListLogic.isInternalPage("https://example.com/"))
        assertFalse(ReadingListLogic.isInternalPage("HTTP://example.com/"))
    }

    @Test fun privateTabGuardRefuses() {
        assertEquals(OfflineGuard.OK, ReadingListLogic.guard("https://example.com/", isPrivateTab = false))
        assertEquals(OfflineGuard.PRIVATE_TAB, ReadingListLogic.guard("https://example.com/", isPrivateTab = true))
        assertEquals(OfflineGuard.PRIVATE_TAB, ReadingListLogic.guardLink("https://example.com/link", isPrivateTab = true))
        assertEquals(OfflineGuard.INTERNAL_PAGE, ReadingListLogic.guardLink("mailto:a@b.c", isPrivateTab = false))
        assertEquals(OfflineGuard.INTERNAL_PAGE, ReadingListLogic.guardLink("victorious://panels", isPrivateTab = true))
    }

    @Test fun versionedImportRoundTripAndRejectsNewerOrForeignJson() {
        var l = emptyList<ReadingListItem>()
        l = add(l, "https://a.example/", "A", 10)
        l = ReadingListLogic.setRead(l, l[0].id, true)
        val export = ReadingListLogic.exportJson(l, saveOfflineToo = true)
        val imported = ReadingListLogic.importJson(export)
        assertNotNull(imported)
        assertEquals(l, imported!!.items)
        assertEquals(true, imported.saveOfflineToo)
        assertEquals(l, ReadingListLogic.importJson(ReadingListLogic.encode(l))!!.items)
        assertNull(ReadingListLogic.importJson(null))
        assertNull(ReadingListLogic.importJson("not json"))
        assertNull(ReadingListLogic.importJson("""{"format":"something-else","version":1,"items":[]}"""))
        val newer = export.replace("\"version\":" + ReadingListLogic.EXPORT_VERSION, "\"version\":" + (ReadingListLogic.EXPORT_VERSION + 1))
        assertTrue(newer != export)
        assertNull(ReadingListLogic.importJson(newer))
    }

    @Test fun backupRestoreMergeAndReplaceDropsOfflineInfoFromBackup() {
        var mine = add(emptyList(), "https://a.example/", "A")
        mine = ReadingListLogic.attachOffline(mine, "https://a.example/", "A", "aaa.mht", null, 50, 1)
        val backup = ReadingListLogic.forBackup(
            add(add(emptyList(), "https://a.example/", "Backup A"), "https://b.example/", "B"),
        )
        assertTrue(backup.none { it.hasOfflineCopy })
        val (merged, droppedMerge) = ReadingListLogic.restoreFromBackup(mine, backup, replace = false)
        assertEquals(listOf("https://a.example/", "https://b.example/"), merged.map { it.url })
        assertEquals("aaa.mht", merged[0].offlineArchive)
        assertTrue(droppedMerge.isEmpty())
        val (replaced, dropped) = ReadingListLogic.restoreFromBackup(mine, backup, replace = true)
        assertEquals(listOf("https://b.example/", "https://a.example/"), replaced.map { it.url })
        assertTrue(dropped.isEmpty())
        val (_, dropped2) = ReadingListLogic.restoreFromBackup(mine, listOf(backup[0]), replace = true)
        assertEquals(listOf("https://a.example/"), dropped2.map { it.url })
    }

    @Test fun fileNamesAreStableAndSafe() {
        val a = ReadingListLogic.fileBaseFor("https://Example.com/p#1")
        val b = ReadingListLogic.fileBaseFor("https://example.com/p")
        assertEquals(a, b)
        assertTrue(a.matches(Regex("[0-9a-f]{24}")))
        assertNotNull(ReadingListLogic.safeFileName("abc.mht"))
        assertNull(ReadingListLogic.safeFileName("../abc.mht"))
    }

    @Test fun htmlToTextAndSnapshotDocument() {
        val text = ReadingListLogic.htmlToText("<h1>Title</h1><p>Hello <b>world</b> &amp; friends</p><script>evil()</script><p>Next</p>")
        assertTrue(text.contains("Hello world & friends"))
        assertTrue(text.contains("Next"))
        assertFalse(text.contains("evil"))
        assertFalse(text.contains("<"))
        val doc = ReadingListLogic.textSnapshotDocument("<T>", "https://a.example/?a=1&b=2", "x < y")
        assertTrue(doc.contains("&lt;T&gt;"))
        assertTrue(doc.contains("x &lt; y"))
        assertTrue(doc.contains("#0B0F1A"))
    }
}
