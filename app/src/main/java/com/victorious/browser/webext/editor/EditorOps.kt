package com.victorious.browser.webext.editor

/**
 * Pure text-editing helpers for the userscript editor (JVM-testable, no Android deps).
 * Offsets are character indexes into the text; selections are [start, end).
 */
data class EditState(val text: String, val selStart: Int, val selEnd: Int = selStart) {
    val start: Int get() = minOf(selStart, selEnd).coerceIn(0, text.length)
    val end: Int get() = maxOf(selStart, selEnd).coerceIn(0, text.length)
    val hasSelection: Boolean get() = start != end
}

object EditorOps {
    const val INDENT = "  "

    /** 1-based line number of [offset]. */
    fun lineOf(text: String, offset: Int): Int {
        val o = offset.coerceIn(0, text.length)
        var line = 1
        for (i in 0 until o) if (text[i] == '\n') line++
        return line
    }

    fun lineCount(text: String): Int = text.count { it == '\n' } + 1

    /** Offset of the first character of 1-based [line] (clamped to the last line). */
    fun offsetOfLine(text: String, line: Int): Int {
        if (line <= 1) return 0
        var seen = 1
        for (i in text.indices) {
            if (text[i] == '\n') {
                seen++
                if (seen == line) return i + 1
            }
        }
        return text.length
    }

    /** Start offset of the line containing [offset]. */
    fun lineStart(text: String, offset: Int): Int {
        val o = offset.coerceIn(0, text.length)
        val nl = text.lastIndexOf('\n', o - 1)
        return if (nl < 0) 0 else nl + 1
    }

    fun goToLine(s: EditState, line: Int): EditState {
        val o = offsetOfLine(s.text, line)
        return s.copy(selStart = o, selEnd = o)
    }

    /**
     * What pressing Enter should insert: a newline, the leading whitespace of the current
     * line, plus one extra indent level when the text before the cursor ends with '{',
     * '[' or '('. If the cursor sits right before a closing bracket, a second line with
     * the original indent is added and the cursor lands on the indented middle line.
     */
    fun newline(s: EditState): EditState {
        val text = s.text
        val a = s.start
        val b = s.end
        val ls = lineStart(text, a)
        val linePrefix = text.substring(ls, a)
        val baseIndent = linePrefix.takeWhile { it == ' ' || it == '\t' }
        val trimmed = linePrefix.trimEnd()
        val opens = trimmed.endsWith("{") || trimmed.endsWith("[") || trimmed.endsWith("(")
        val inner = if (opens) baseIndent + INDENT else baseIndent
        val rest = text.substring(b)
        val nextNonSpace = rest.firstOrNull { it != ' ' && it != '\t' }
        val closes = opens && (nextNonSpace == '}' || nextNonSpace == ']' || nextNonSpace == ')')
        val insert = if (closes) "\n" + inner + "\n" + baseIndent else "\n" + inner
        val newText = text.substring(0, a) + insert + rest
        val caret = a + 1 + inner.length
        return EditState(newText, caret)
    }

    /** Tab: insert two spaces, or indent every selected line when the selection spans lines. */
    fun tab(s: EditState): EditState {
        val text = s.text
        val a = s.start
        val b = s.end
        if (s.hasSelection && text.substring(a, b).contains('\n')) {
            val ls = lineStart(text, a)
            val block = text.substring(ls, b)
            val indented = block.split("\n").joinToString("\n") { if (it.isEmpty()) it else INDENT + it }
            val newText = text.substring(0, ls) + indented + text.substring(b)
            return EditState(newText, ls, ls + indented.length)
        }
        val newText = text.substring(0, a) + INDENT + text.substring(b)
        return EditState(newText, a + INDENT.length)
    }

    /**
     * Turns a plain edit from the text field into an editor edit: a single typed newline
     * gets auto-indent, a single typed tab becomes two spaces. Anything else passes through.
     */
    fun intercept(old: EditState, newText: String, newSelStart: Int, newSelEnd: Int): EditState {
        val plain = EditState(newText, newSelStart, newSelEnd)
        if (newText.length != old.text.length - (old.end - old.start) + 1) return plain
        val a = old.start
        // The inserted char must sit where the old selection started.
        if (!newText.startsWith(old.text.substring(0, a))) return plain
        if (!newText.endsWith(old.text.substring(old.end))) return plain
        if (newText.length != old.text.length - (old.end - old.start) + 1) return plain
        return when (newText[a]) {
            '\n' -> newline(old)
            '\t' -> tab(old)
            else -> plain
        }
    }
}

/**
 * Bounded undo/redo history of editor states. Consecutive single-character typing
 * (or single-character deletes) is merged into one step so undo works in word-sized chunks.
 */
class UndoStack(private val maxEntries: Int = 200, private val maxChars: Long = 8_000_000L) {
    private val undo = ArrayDeque<EditState>()
    private val redo = ArrayDeque<EditState>()
    private var lastKind = Kind.OTHER

    private enum class Kind { TYPE, DELETE, OTHER }

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()
    val undoDepth: Int get() = undo.size

    /** Call with the state BEFORE a change and the state AFTER it. */
    fun record(before: EditState, after: EditState) {
        if (before.text == after.text) return
        val kind = classify(before.text, after.text)
        val merge = (kind == Kind.TYPE || kind == Kind.DELETE) && kind == lastKind &&
            undo.isNotEmpty() && !after.text.contains('\n').let { false }
        redo.clear()
        if (!merge) {
            undo.addLast(before)
            trim()
        }
        lastKind = kind
    }

    fun undo(current: EditState): EditState? {
        val prev = undo.removeLastOrNull() ?: return null
        redo.addLast(current)
        lastKind = Kind.OTHER
        return prev
    }

    fun redo(current: EditState): EditState? {
        val next = redo.removeLastOrNull() ?: return null
        undo.addLast(current)
        lastKind = Kind.OTHER
        return next
    }

    fun clear() {
        undo.clear(); redo.clear(); lastKind = Kind.OTHER
    }

    private fun trim() {
        while (undo.size > maxEntries) undo.removeFirst()
        var total = undo.sumOf { it.text.length.toLong() }
        while (undo.size > 1 && total > maxChars) {
            total -= undo.removeFirst().text.length
        }
    }

    private fun classify(a: String, b: String): Kind {
        val d = b.length - a.length
        if (d == 1 || d == -1) {
            // find first difference
            var i = 0
            val n = minOf(a.length, b.length)
            while (i < n && a[i] == b[i]) i++
            val tailOk = if (d == 1) a.regionMatches(i, b, i + 1, a.length - i)
            else a.regionMatches(i + 1, b, i, b.length - i)
            if (tailOk) {
                val ch = if (d == 1) b[i] else a[i]
                if (ch == '\n') return Kind.OTHER
                return if (d == 1) Kind.TYPE else Kind.DELETE
            }
        }
        return Kind.OTHER
    }
}

/** Find / replace over plain text. Pure and JVM-testable. */
object FindReplace {
    data class Range(val start: Int, val end: Int)

    fun findAll(text: String, query: String, matchCase: Boolean): List<Range> {
        if (query.isEmpty()) return emptyList()
        val out = mutableListOf<Range>()
        var from = 0
        while (from <= text.length - query.length) {
            val i = text.indexOf(query, from, ignoreCase = !matchCase)
            if (i < 0) break
            out += Range(i, i + query.length)
            from = i + query.length
        }
        return out
    }

    /** Index into [matches] of the first match starting at or after [from]; wraps to 0. -1 if none. */
    fun nextIndex(matches: List<Range>, from: Int): Int {
        if (matches.isEmpty()) return -1
        val i = matches.indexOfFirst { it.start >= from }
        return if (i >= 0) i else 0
    }

    /** Index of the last match starting before [from]; wraps to the last match. -1 if none. */
    fun prevIndex(matches: List<Range>, from: Int): Int {
        if (matches.isEmpty()) return -1
        val i = matches.indexOfLast { it.start < from }
        return if (i >= 0) i else matches.size - 1
    }

    data class ReplaceResult(val text: String, val caret: Int, val count: Int)

    /** Replaces [range] with [replacement]. */
    fun replaceOne(text: String, range: Range, replacement: String): ReplaceResult {
        val t = text.substring(0, range.start) + replacement + text.substring(range.end)
        return ReplaceResult(t, range.start + replacement.length, 1)
    }

    fun replaceAll(text: String, query: String, replacement: String, matchCase: Boolean): ReplaceResult {
        val matches = findAll(text, query, matchCase)
        if (matches.isEmpty()) return ReplaceResult(text, 0, 0)
        val sb = StringBuilder()
        var last = 0
        for (m in matches) {
            sb.append(text, last, m.start).append(replacement)
            last = m.end
        }
        sb.append(text, last, text.length)
        return ReplaceResult(sb.toString(), 0, matches.size)
    }
}
