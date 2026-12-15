package com.victorious.browser.linkcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryLogTest {
    private fun e(id: String, t: Long = 1L, level: VerdictLevel = VerdictLevel.SAFE) =
        HistoryEntry(id, t, "https://$id.example/", null, level, 0, listOf("r1"), offlineOnly = true)

    @Test fun newestFirstAndReplaceById() {
        val log = HistoryLog()
        log.add(e("a")); log.add(e("b")); log.add(e("a", t = 5, level = VerdictLevel.CAUTION))
        assertEquals(listOf("a", "b"), log.entries.map { it.id })
        assertEquals(VerdictLevel.CAUTION, log.entries[0].level)
    }

    @Test fun capDropsOldest() {
        val log = HistoryLog(max = 3)
        listOf("a", "b", "c", "d").forEach { log.add(e(it)) }
        assertEquals(listOf("d", "c", "b"), log.entries.map { it.id })
    }

    @Test fun deleteAndClear() {
        val log = HistoryLog()
        log.add(e("a")); log.add(e("b"))
        assertTrue(log.delete("a"))
        assertEquals(listOf("b"), log.entries.map { it.id })
        log.clear()
        assertTrue(log.entries.isEmpty())
    }

    @Test fun jsonRoundTrip() {
        val log = HistoryLog()
        log.add(e("a").copy(finalUrl = "https://final.example/", reasons = listOf("Fake address before an @", "x")))
        log.add(e("b", level = VerdictLevel.DANGEROUS).copy(offlineOnly = false, score = 100))
        val back = HistoryLog.fromJson(log.toJson())
        assertEquals(log.entries, back.entries)
        assertNull(back.entries.first { it.id == "b" }.finalUrl)
    }

    @Test fun brokenJsonIsTolerated() {
        assertTrue(HistoryLog.fromJson("not json").entries.isEmpty())
        assertTrue(HistoryLog.fromJson(null).entries.isEmpty())
        val partial = HistoryLog.fromJson("""[{"id":"x","url":"https://a/","level":"NOPE"},{"id":"y","url":"https://b/","level":"SAFE","t":3}]""")
        assertEquals(listOf("y"), partial.entries.map { it.id })
    }
}
