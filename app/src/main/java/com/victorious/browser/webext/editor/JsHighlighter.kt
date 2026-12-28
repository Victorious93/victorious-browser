package com.victorious.browser.webext.editor

/** Token kinds for light JavaScript syntax highlighting. */
enum class TokenKind { KEYWORD, STRING, COMMENT, NUMBER, META }

data class Token(val start: Int, val end: Int, val kind: TokenKind)

/**
 * Small hand-written JavaScript tokenizer for editor colours. It is not a parser:
 * it only colours keywords, strings (including template literals), comments,
 * numbers and `// @key` metadata lines. Highlighting is skipped for very large
 * scripts so typing stays responsive.
 */
object JsHighlighter {
    /** Highlighting is turned off above this size (UTF-8 bytes), per the editor spec (~100 KB). */
    const val HIGHLIGHT_LIMIT_BYTES = 100 * 1024

    private val KEYWORDS = setOf(
        "break", "case", "catch", "class", "const", "continue", "debugger", "default", "delete",
        "do", "else", "export", "extends", "finally", "for", "function", "if", "import", "in",
        "instanceof", "let", "new", "return", "super", "switch", "this", "throw", "try", "typeof",
        "var", "void", "while", "with", "yield", "async", "await", "of", "static", "get", "set",
        "true", "false", "null", "undefined",
    )

    fun shouldHighlight(text: String): Boolean =
        text.length <= HIGHLIGHT_LIMIT_BYTES && text.toByteArray(Charsets.UTF_8).size <= HIGHLIGHT_LIMIT_BYTES

    private fun isIdentStart(c: Char) = c.isLetter() || c == '_' || c == '$'
    private fun isIdentPart(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'

    fun tokenize(text: String): List<Token> {
        val out = ArrayList<Token>()
        val n = text.length
        var i = 0
        var lineStart = true
        while (i < n) {
            val c = text[i]
            if (c == '\n') { lineStart = true; i++; continue }
            if (c == ' ' || c == '\t' || c == '\r') { i++; continue }
            // Metadata line: // @key ...  (only when it starts the line)
            if (lineStart && c == '/' && i + 1 < n && text[i + 1] == '/') {
                val rest = text.substring(i + 2, minOf(n, i + 40)).trimStart()
                val end = text.indexOf('\n', i).let { if (it < 0) n else it }
                if (rest.startsWith("@") || rest.startsWith("==UserScript==") || rest.startsWith("==/UserScript==")) {
                    out += Token(i, end, TokenKind.META)
                } else {
                    out += Token(i, end, TokenKind.COMMENT)
                }
                i = end
                continue
            }
            lineStart = false
            if (c == '/' && i + 1 < n && text[i + 1] == '/') {
                val end = text.indexOf('\n', i).let { if (it < 0) n else it }
                out += Token(i, end, TokenKind.COMMENT)
                i = end
                continue
            }
            if (c == '/' && i + 1 < n && text[i + 1] == '*') {
                val close = text.indexOf("*/", i + 2)
                val end = if (close < 0) n else close + 2
                out += Token(i, end, TokenKind.COMMENT)
                i = end
                continue
            }
            if (c == '"' || c == '\'' || c == '`') {
                var j = i + 1
                while (j < n) {
                    val d = text[j]
                    if (d == '\\') { j += 2; continue }
                    if (d == c) { j++; break }
                    if (d == '\n' && c != '`') break
                    j++
                }
                val end = minOf(j, n)
                out += Token(i, end, TokenKind.STRING)
                i = end
                continue
            }
            if (c.isDigit()) {
                var j = i + 1
                while (j < n && (text[j].isLetterOrDigit() || text[j] == '.')) j++
                out += Token(i, j, TokenKind.NUMBER)
                i = j
                continue
            }
            if (isIdentStart(c)) {
                var j = i + 1
                while (j < n && isIdentPart(text[j])) j++
                if (text.substring(i, j) in KEYWORDS) out += Token(i, j, TokenKind.KEYWORD)
                i = j
                continue
            }
            i++
        }
        return out
    }
}
