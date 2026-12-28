package com.victorious.browser.webext.editor

import com.victorious.browser.webext.ParseResult
import com.victorious.browser.webext.UserscriptParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserscriptEditorTest {

    private val good = """
        // ==UserScript==
        // @name         Demo
        // @namespace    test
        // @match        *://*.example.com/*
        // @grant        none
        // ==/UserScript==
        console.log('hi');
    """.trimIndent()

    private fun msgs(src: String) = MetadataValidator.validate(src).joinToString("\n") { it.line.toString() + ":" + it.message }

    // ---- metadata validation ----

    @Test fun validScriptHasNoErrorsOrWarnings() {
        val issues = MetadataValidator.validate(good)
        assertTrue(msgs(good), issues.none { it.level != IssueLevel.INFO })
    }

    @Test fun missingBlockIsError() {
        val issues = MetadataValidator.validate("console.log(1)")
        assertTrue(MetadataValidator.hasErrors(issues))
    }

    @Test fun unclosedBlockIsError() {
        val issues = MetadataValidator.validate("// ==UserScript==\n// @name X\n// @match *://a.com/*\n")
        assertTrue(issues.any { it.level == IssueLevel.ERROR && it.message.contains("not closed") })
    }

    @Test fun missingNameIsError() {
        val src = "// ==UserScript==\n// @match *://a.com/*\n// ==/UserScript==\n"
        val issues = MetadataValidator.validate(src)
        assertTrue(issues.any { it.level == IssueLevel.ERROR && it.message.contains("@name") })
    }

    @Test fun noMatchOrIncludeWarns() {
        val src = "// ==UserScript==\n// @name X\n// ==/UserScript==\n"
        assertTrue(msgs(src).contains("never run"))
    }

    @Test fun malformedMatchWarnsWithLine() {
        val src = "// ==UserScript==\n// @name X\n// @match not a pattern\n// ==/UserScript==\n"
        val issue = MetadataValidator.validate(src).first { it.message.contains("Malformed @match") }
        assertEquals(3, issue.line)
    }

    @Test fun unsupportedGrantWarns() {
        val src = good.replace("// @grant        none", "// @grant        GM_xmlhttpRequest\n// @grant        GM_madeUp")
        val m = msgs(src)
        assertTrue(m, m.contains("GM_xmlhttpRequest is not supported"))
        assertTrue(m, m.contains("GM_madeUp is unknown"))
    }

    @Test fun supportedGrantIsFine() {
        val src = good.replace("// @grant        none", "// @grant        GM_setValue")
        assertFalse(msgs(src).contains("@grant"))
    }

    @Test fun requireAndResourceWarn() {
        val src = good.replace("// @grant        none", "// @require      https://cdn.example.com/lib.js\n// @resource     x https://e.com/x.css\n// @grant        none")
        val m = msgs(src)
        assertTrue(m, m.contains("@require is not supported"))
        assertTrue(m, m.contains("@resource is not supported"))
    }

    @Test fun duplicateNameWarns() {
        val src = good.replace("// @namespace    test", "// @name         Other\n// @namespace    test")
        val issue = MetadataValidator.validate(src).first { it.message.contains("@name appears 2 times") }
        assertEquals(3, issue.line)
    }

    @Test fun placeholderMatchWarns() {
        val src = good.replace("*://*.example.com/*", "*://example.invalid/*")
        assertTrue(msgs(src).contains("placeholder"))
    }

    @Test fun badRunAtWarns() {
        val src = good.replace("// @grant        none", "// @run-at       someday\n// @grant        none")
        assertTrue(msgs(src).contains("Unknown @run-at"))
    }

    // ---- match tester ----

    @Test fun testerMatchesSubdomain() {
        val r = MatchTester.test(good, "https://www.example.com/page")
        assertTrue(r.summary, r.wouldRun)
        assertEquals("@match *://*.example.com/*", r.matchedRule)
    }

    @Test fun testerRejectsOtherSite() {
        val r = MatchTester.test(good, "https://other.org/")
        assertFalse(r.wouldRun)
        assertNull(r.matchedRule)
    }

    @Test fun testerAddsHttpsToBareHost() {
        assertTrue(MatchTester.test(good, "example.com").wouldRun)
    }

    @Test fun testerRefusesInternalAndNonWeb() {
        assertFalse(MatchTester.test(good.replace("*://*.example.com/*", "*://*/*"), "file:///sdcard/a.html").wouldRun)
        assertFalse(MatchTester.test(good.replace("*://*.example.com/*", "*://*/*"), "about:blank").wouldRun)
        val internal = MatchTester.test(good.replace("*://*.example.com/*", "*://*/*"), "https://victorious.local/home")
        assertFalse(internal.wouldRun)
        assertTrue(internal.summary.contains("never run"))
    }

    @Test fun testerExcludeWins() {
        val src = good.replace("// @grant        none", "// @exclude      *://*.example.com/private*\n// @grant        none")
        val r = MatchTester.test(src, "https://example.com/private/x")
        assertFalse(r.wouldRun)
        assertNotNull(r.excludedBy)
        assertTrue(MatchTester.test(src, "https://example.com/public").wouldRun)
    }

    @Test fun testerIncludeRule() {
        val src = "// ==UserScript==\n// @name I\n// @include /^https:\\/\\/foo\\.test\\//\n// ==/UserScript==\n"
        val r = MatchTester.test(src, "https://foo.test/a")
        assertTrue(r.summary, r.wouldRun)
        assertTrue(r.matchedRule!!.startsWith("@include"))
    }

    @Test fun testerUnsavableScript() {
        assertFalse(MatchTester.test("no header", "https://example.com").wouldRun)
    }

    // ---- find / replace ----

    @Test fun findAllCaseInsensitiveAndSensitive() {
        val t = "Foo foo FOO"
        assertEquals(3, FindReplace.findAll(t, "foo", false).size)
        assertEquals(1, FindReplace.findAll(t, "foo", true).size)
        assertEquals(0, FindReplace.findAll(t, "", true).size)
    }

    @Test fun findDoesNotOverlap() {
        assertEquals(2, FindReplace.findAll("aaaa", "aa", true).size)
    }

    @Test fun nextAndPrevWrap() {
        val m = FindReplace.findAll("a b a b a", "a", true)
        assertEquals(listOf(0, 4, 8), m.map { it.start })
        assertEquals(1, FindReplace.nextIndex(m, 1))
        assertEquals(0, FindReplace.nextIndex(m, 9))
        assertEquals(2, FindReplace.prevIndex(m, 0))
        assertEquals(0, FindReplace.prevIndex(m, 4))
        assertEquals(-1, FindReplace.nextIndex(emptyList(), 0))
    }

    @Test fun replaceOneAndAll() {
        val one = FindReplace.replaceOne("a b a", FindReplace.Range(4, 5), "xyz")
        assertEquals("a b xyz", one.text)
        assertEquals(7, one.caret)
        val all = FindReplace.replaceAll("Cat cat", "cat", "dog", false)
        assertEquals("dog dog", all.text)
        assertEquals(2, all.count)
        val none = FindReplace.replaceAll("Cat", "cat", "dog", true)
        assertEquals(0, none.count)
    }

    @Test fun replaceAllWithQueryInsideReplacementTerminates() {
        val r = FindReplace.replaceAll("a a", "a", "aa", true)
        assertEquals("aa aa", r.text)
    }

    // ---- auto indent / tab ----

    @Test fun newlineKeepsIndent() {
        val s = EditState("  abc", 5)
        val r = EditorOps.newline(s)
        assertEquals("  abc\n  ", r.text)
        assertEquals(8, r.selStart)
    }

    @Test fun newlineAddsLevelAfterBrace() {
        val r = EditorOps.newline(EditState("if (x) {", 8))
        assertEquals("if (x) {\n  ", r.text)
    }

    @Test fun newlineBetweenBracesSplits() {
        val r = EditorOps.newline(EditState("{}", 1))
        assertEquals("{\n  \n}", r.text)
        assertEquals(4, r.selStart)
    }

    @Test fun typedNewlineIsIntercepted() {
        val old = EditState("  ab", 4)
        val r = EditorOps.intercept(old, "  ab\n", 5, 5)
        assertEquals("  ab\n  ", r.text)
    }

    @Test fun typedTabBecomesTwoSpaces() {
        val old = EditState("ab", 1)
        val r = EditorOps.intercept(old, "a\tb", 2, 2)
        assertEquals("a  b", r.text)
        assertEquals(3, r.selStart)
    }

    @Test fun ordinaryTypingPassesThrough() {
        val r = EditorOps.intercept(EditState("ab", 2), "abc", 3, 3)
        assertEquals("abc", r.text)
    }

    @Test fun tabIndentsSelectedLines() {
        val s = EditState("a\nb\nc", 0, 3)
        val r = EditorOps.tab(s)
        assertEquals("  a\n  b\nc", r.text)
    }

    @Test fun goToLine() {
        val t = "one\ntwo\nthree"
        assertEquals(4, EditorOps.goToLine(EditState(t, 0), 2).selStart)
        assertEquals(8, EditorOps.goToLine(EditState(t, 0), 3).selStart)
        assertEquals(13, EditorOps.goToLine(EditState(t, 0), 99).selStart)
        assertEquals(0, EditorOps.goToLine(EditState(t, 5), 0).selStart)
        assertEquals(3, EditorOps.lineOf(t, 9))
        assertEquals(3, EditorOps.lineCount(t))
    }

    // ---- undo ----

    @Test fun undoRedo() {
        val h = UndoStack()
        val a = EditState("", 0)
        val b = EditState("x", 1)
        val c = EditState("x y", 3)
        h.record(a, b)
        h.record(b, c)
        assertTrue(h.canUndo)
        val u1 = h.undo(c)!!
        assertEquals("x", u1.text)
        val u2 = h.undo(u1)!!
        assertEquals("", u2.text)
        assertNull(h.undo(u2))
        assertEquals("x", h.redo(u2)!!.text)
    }

    @Test fun typingIsMergedIntoOneStep() {
        val h = UndoStack()
        var cur = EditState("", 0)
        for (ch in listOf("a", "b", "c")) {
            val next = EditState(cur.text + ch, cur.text.length + 1)
            h.record(cur, next)
            cur = next
        }
        assertEquals(1, h.undoDepth)
        assertEquals("", h.undo(cur)!!.text)
    }

    @Test fun newEditClearsRedo() {
        val h = UndoStack()
        h.record(EditState("", 0), EditState("ab cd", 5))
        h.undo(EditState("ab cd", 5))
        assertTrue(h.canRedo)
        h.record(EditState("", 0), EditState("zz", 2))
        assertFalse(h.canRedo)
    }

    @Test fun historyIsBounded() {
        val h = UndoStack(maxEntries = 5)
        var cur = EditState("", 0)
        for (i in 1..20) {
            val next = EditState(cur.text + "\n" + i, 0)
            h.record(cur, next)
            cur = next
        }
        assertEquals(5, h.undoDepth)
    }

    @Test fun selectionOnlyChangeIsNotRecorded() {
        val h = UndoStack()
        h.record(EditState("abc", 0), EditState("abc", 2))
        assertFalse(h.canUndo)
    }

    // ---- templates ----

    @Test fun templatesParseCleanlyAndWarnAboutPlaceholder() {
        assertEquals(
            listOf("Blank", "Hide elements by CSS", "Auto-click a button", "Dark mode for a site", "Remove sticky headers", "Log page requests to console"),
            ScriptTemplates.all.map { it.title },
        )
        for (t in ScriptTemplates.all) {
            val r = UserscriptParser.parse(t.source)
            assertTrue(t.title + " should parse", r is ParseResult.Ok)
            r as ParseResult.Ok
            assertTrue(t.title, r.warnings.isEmpty())
            assertEquals(t.title, listOf("*://example.invalid/*"), r.meta.matches)
            val issues = MetadataValidator.validate(t.source)
            assertTrue(t.title + ": " + msgs(t.source), issues.none { it.level == IssueLevel.ERROR })
            assertTrue(t.title, issues.any { it.message.contains("placeholder") })
            assertFalse(t.title, MatchTester.test(t.source, "https://example.com/").wouldRun)
        }
    }

    @Test fun templateBracesAreBalanced() {
        for (t in ScriptTemplates.all) {
            assertEquals(t.title, t.source.count { it == '{' }, t.source.count { it == '}' })
            assertEquals(t.title, t.source.count { it == '(' }, t.source.count { it == ')' })
        }
    }

    // ---- highlighting ----

    @Test fun highlighterFindsTokens() {
        val src = "// note\nconst s = \"hi\";\n// @name X\nlet n = 42;"
        val kinds = JsHighlighter.tokenize(src).map { it.kind to src.substring(it.start, it.end) }
        assertTrue(kinds.toString(), kinds.contains(TokenKind.COMMENT to "// note"))
        assertTrue(kinds.toString(), kinds.contains(TokenKind.KEYWORD to "const"))
        assertTrue(kinds.toString(), kinds.contains(TokenKind.STRING to "\"hi\""))
        assertTrue(kinds.toString(), kinds.contains(TokenKind.META to "// @name X"))
        assertTrue(kinds.toString(), kinds.contains(TokenKind.NUMBER to "42"))
    }

    @Test fun commentMarkersInsideStringsAreNotComments() {
        val src = "const u = \"http://x\";"
        val toks = JsHighlighter.tokenize(src)
        assertTrue(toks.none { it.kind == TokenKind.COMMENT })
    }

    @Test fun highlightingDisabledForLargeScripts() {
        assertTrue(JsHighlighter.shouldHighlight("a".repeat(1000)))
        assertFalse(JsHighlighter.shouldHighlight("a".repeat(JsHighlighter.HIGHLIGHT_LIMIT_BYTES + 1)))
    }
}
