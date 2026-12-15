package com.victorious.browser.linkcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerdictScorerTest {
    private fun f(code: String, s: Severity) = Finding(code, s, code)

    @Test fun noFindingsIsSafe() {
        val v = VerdictScorer.score(emptyList(), offlineOnly = true)
        assertEquals(VerdictLevel.SAFE, v.level)
        assertEquals(0, v.score)
        assertTrue(v.offlineOnly)
    }

    @Test fun infoNeverChangesVerdict() {
        val v = VerdictScorer.score(List(10) { f("i$it", Severity.INFO) }, false)
        assertEquals(VerdictLevel.SAFE, v.level)
        assertTrue(v.reasons.isEmpty())
    }

    @Test fun singleLowStaysSafe() {
        assertEquals(VerdictLevel.SAFE, VerdictScorer.score(listOf(f("a", Severity.LOW)), false).level)
    }

    @Test fun lowsAddUpToCaution() {
        val v = VerdictScorer.score(listOf(f("a", Severity.LOW), f("b", Severity.LOW), f("c", Severity.LOW)), false)
        assertEquals(VerdictLevel.CAUTION, v.level)
        assertEquals(30, v.score)
    }

    @Test fun mediumIsCaution() {
        assertEquals(VerdictLevel.CAUTION, VerdictScorer.score(listOf(f("a", Severity.MEDIUM)), false).level)
    }

    @Test fun criticalIsDangerous() {
        assertEquals(VerdictLevel.DANGEROUS, VerdictScorer.score(listOf(f("a", Severity.CRITICAL)), false).level)
    }

    @Test fun twoHighsAreDangerous() {
        val v = VerdictScorer.score(listOf(f("a", Severity.HIGH), f("b", Severity.HIGH)), false)
        assertEquals(VerdictLevel.DANGEROUS, v.level)
    }

    @Test fun sameCodeCountsOnceAndReasonsSortedWorstFirst() {
        val v = VerdictScorer.score(listOf(f("a", Severity.LOW), f("a", Severity.HIGH), f("b", Severity.MEDIUM)), false)
        assertEquals(listOf("a", "b"), v.reasons.map { it.code })
        assertEquals(Severity.HIGH.weight + Severity.MEDIUM.weight, v.score)
    }

    @Test fun scoreIsCapped() {
        val v = VerdictScorer.score(List(5) { f("c$it", Severity.CRITICAL) }, false)
        assertEquals(100, v.score)
    }

    @Test fun endToEndOfflineVerdicts() {
        fun verdict(url: String) = VerdictScorer.score(UrlStructure.analyze(LinkInput.parse(url)!!), true).level
        assertEquals(VerdictLevel.SAFE, verdict("https://www.wikipedia.org/"))
        assertEquals(VerdictLevel.DANGEROUS, verdict("https://www.paypal.com@evil.example/"))
        assertEquals(VerdictLevel.DANGEROUS, verdict("https://\u0430pple.com/"))
        assertEquals(VerdictLevel.CAUTION, verdict("http://203.0.113.9/"))
    }

    @Test fun combinedStateVerdictUsesOnlineFindings() {
        val p = LinkInput.parse("https://example.org/")!!
        val base = CheckState(input = "x", parsed = p, structure = UrlStructure.analyze(p))
        assertEquals(VerdictLevel.SAFE, LinkCheckVerdict.compute(base)!!.level)
        val listed = base.copy(onlineDone = true, reputation = listOf(Reputation.Result("PhishTank", Reputation.Status.LISTED, "x")))
        val v = LinkCheckVerdict.compute(listed)!!
        assertEquals(VerdictLevel.DANGEROUS, v.level)
        assertEquals(false, v.offlineOnly)
    }

    @Test fun finalStructureLabelsFinalPage() {
        val start = LinkInput.parse("https://bit.ly/x")!!
        val f = LinkCheckVerdict.finalStructure(start, "http://203.0.113.9/login", emptyList())
        assertTrue(f.any { it.code == "final_ip_host" && it.title.startsWith("Final page:") })
        assertTrue(LinkCheckVerdict.finalStructure(start, "https://bit.ly/other", emptyList()).isEmpty())
    }
}
