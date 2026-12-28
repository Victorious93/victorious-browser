package com.victorious.browser.browser.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for My rules validation, caps, merge, and element-picker selector building. */
class MyRulesAndPickerTest {

    @Test
    fun validation_counts_valid_invalid_and_reports_line_numbers() {
        val text = listOf(
            "! my rules",
            "||ads.example^",
            "@@||good.example^",
            "example.com##.banner",
            "example.com#@#.banner",
            "",
            "example.com##div:has-text(ad)",
            "/regex/",
        ).joinToString("\n")
        val v = MyRulesLogic.validate(text)
        assertEquals(4, v.validCount)
        assertTrue(v.lines[0].status == MyRuleLineStatus.COMMENT)
        assertTrue(v.lines[5].status == MyRuleLineStatus.BLANK)
        assertEquals(listOf(7, 8), v.invalidLines.map { it.lineNumber })
        assertTrue(v.summary().contains("lines 7, 8"))
    }

    @Test
    fun validation_accepts_cosmetic_exceptions() {
        val v = MyRulesLogic.validate("example.com#@#.banner")
        assertEquals(1, v.validCount)
        assertEquals(0, v.invalidCount)
    }

    @Test
    fun caps_are_enforced() {
        val okLines = (1..MyRulesLogic.MAX_LINES).joinToString("\n") { "||a$it.example^" }
        assertTrue(MyRulesLogic.withinCaps(okLines))
        assertTrue(MyRulesLogic.validate(okLines + "\n||extra.example^").overLineCap)
        val big = "!" + "x".repeat(MyRulesLogic.MAX_BYTES)
        assertTrue(MyRulesLogic.validate(big).overByteCap)
        assertFalse(MyRulesLogic.withinCaps(big))
        val appended = MyRulesLogic.appendRule(okLines, "||new.example^")
        assertNull(appended)
    }

    @Test
    fun merge_appends_missing_lines_and_replace_overwrites() {
        val (merged, added) = MyRulesLogic.merge("||a.example^\n||b.example^", "||b.example^\n||c.example^", replace = false)
        assertEquals("||a.example^\n||b.example^\n||c.example^", merged)
        assertEquals(1, added)
        val (replaced, _) = MyRulesLogic.merge("||a.example^", "||z.example^", replace = true)
        assertEquals("||z.example^", replaced)
        val (same, none) = MyRulesLogic.merge("||a.example^", " ||a.example^ ", replace = false)
        assertEquals("||a.example^", same)
        assertEquals(0, none)
    }

    @Test
    fun append_rule_skips_duplicates() {
        assertEquals("a.example##.x", MyRulesLogic.appendRule("", "a.example##.x"))
        assertEquals("a.example##.x", MyRulesLogic.appendRule("a.example##.x", "a.example##.x"))
        assertEquals("a.example##.x\nb.example##.y", MyRulesLogic.appendRule("a.example##.x", "b.example##.y"))
    }

    @Test
    fun site_hide_rule_builds_host_rule() {
        assertEquals("example.com##.ad", MyRulesLogic.siteHideRule("Example.COM", ".ad"))
        assertNull(MyRulesLogic.siteHideRule("example.com", ".ad{display:block}"))
        assertNull(MyRulesLogic.siteHideRule(null, ".ad"))
        assertNull(MyRulesLogic.siteHideRule("bad host", ".ad"))
    }

    @Test
    fun selector_escaping_follows_css_rules() {
        assertEquals("abc", ElementSelector.escapeIdent("abc"))
        assertEquals("a\\.b", ElementSelector.escapeIdent("a.b"))
        assertEquals("\\31 23", ElementSelector.escapeIdent("123"))
        assertEquals("-\\31 23", ElementSelector.escapeIdent("-123"))
        assertEquals("\\-", ElementSelector.escapeIdent("-"))
        assertEquals("a\\:b\\#c", ElementSelector.escapeIdent("a:b#c"))
        assertEquals("sp\\ ace", ElementSelector.escapeIdent("sp ace"))
    }

    @Test
    fun selector_prefers_unique_stable_id_then_classes_then_nth_path() {
        assertEquals("#main-ad", ElementSelector.build(listOf(PickerNode("div", id = "main-ad", idUnique = true))))
        // Unstable ids are skipped.
        val unstable = ElementSelector.build(
            listOf(
                PickerNode("div", id = "ember12345", idUnique = true, classes = listOf("promo")),
                PickerNode("body"),
            ),
        )
        assertEquals("div.promo", unstable)
        val path = ElementSelector.build(
            listOf(
                PickerNode("span", nthOfType = 2, sameTypeSiblings = 3),
                PickerNode("div", classes = listOf("card", "active"), nthOfType = 1, sameTypeSiblings = 2),
                PickerNode("section", id = "content", idUnique = true),
                PickerNode("body"),
            ),
        )
        assertEquals("#content > div.card > span:nth-of-type(2)", path)
    }

    @Test
    fun selector_escapes_special_characters_in_ids_and_classes() {
        assertEquals("#a\\.b", ElementSelector.build(listOf(PickerNode("div", id = "a.b", idUnique = true))))
        val s = ElementSelector.build(listOf(PickerNode("div", classes = listOf("w:1/2")), PickerNode("body")))
        assertEquals("div.w\\:1\\/2", s)
    }

    @Test
    fun selector_acceptance_rejects_unsafe_or_oversized_strings() {
        assertTrue(ElementSelector.isAcceptableSelector("#content > div.card > span:nth-of-type(2)"))
        assertTrue(ElementSelector.isAcceptableSelector("div[data-x=\"a>b\"]"))
        assertFalse(ElementSelector.isAcceptableSelector(""))
        assertFalse(ElementSelector.isAcceptableSelector("div{color:red}"))
        assertFalse(ElementSelector.isAcceptableSelector("div</style>"))
        assertFalse(ElementSelector.isAcceptableSelector("a##b"))
        assertFalse(ElementSelector.isAcceptableSelector("div:nth-of-type(2"))
        assertFalse(ElementSelector.isAcceptableSelector("x".repeat(ElementSelector.MAX_SELECTOR_LENGTH + 1)))
        assertFalse(ElementSelector.isAcceptableSelector(null))
    }

    @Test
    fun stored_rules_parse_only_valid_lines() {
        val parsed = MyRulesStore.parseStored("! c\n||ads.example^\nexample.com##.banner\nexample.com##div:has(.x)")
        assertNotNull(parsed)
        assertEquals(1, parsed!!.networkRules.size)
        assertEquals(1, parsed.cosmeticRules.size)
        assertNull(MyRulesStore.parseStored(""))
    }
}
