package com.victorious.browser.browser.privacy

/**
 * One element on the path from the picked element up toward <html>, as described by the picker.
 * [index] is the 0-based position in the path (0 = picked element).
 */
data class PickerNode(
    val tag: String,
    val id: String? = null,
    /** True when [id] occurs only once in the document. */
    val idUnique: Boolean = false,
    val classes: List<String> = emptyList(),
    /** 1-based position among siblings with the same tag. */
    val nthOfType: Int = 1,
    /** Number of siblings with the same tag (including itself). */
    val sameTypeSiblings: Int = 1,
)

/**
 * Pure-Kotlin CSS selector builder and escaper for the element picker (tap-to-hide).
 * The in-page picker script mirrors this logic; keeping it here makes the rules unit-testable.
 *
 * Preference order: a unique stable id, then tag + stable classes, then an nth-of-type path
 * up to the nearest unique id (or body).
 */
object ElementSelector {
    const val MAX_SELECTOR_LENGTH = 512
    private const val MAX_DEPTH = 8

    private val UNSTABLE_ID = Regex("^(?:[0-9]+|.*[0-9]{4,}.*|[0-9a-f]{8,}|:.*|.*:r[0-9a-z]+:.*|(?:ember|react|radix|headlessui|mui|ext-gen|yui)[-_]?.*|[0-9a-f]{8}-[0-9a-f]{4}-.*)$", RegexOption.IGNORE_CASE)
    private val UNSTABLE_CLASS = Regex("^(?:.*[0-9]{4,}.*|[0-9a-f]{6,}|css-[a-z0-9]{4,}|sc-[a-zA-Z0-9]+|jsx-[0-9]+|(?:active|hover|focus|selected|open|opened|closed|show|shown|hide|hidden|visible|disabled|loading|loaded|collapsed|expanded|is-.*|has-.*))$", RegexOption.IGNORE_CASE)

    /** CSS identifier escaping, following the CSSOM serialize-an-identifier rules. */
    fun escapeIdent(value: String): String {
        if (value.isEmpty()) return ""
        val sb = StringBuilder()
        val chars = value.toCharArray()
        var i = 0
        while (i < chars.size) {
            val c = chars[i]
            val code = c.code
            when {
                code == 0 -> sb.append('\uFFFD')
                code in 0x1..0x1F || code == 0x7F -> sb.append('\\').append(code.toString(16)).append(' ')
                i == 0 && c in '0'..'9' -> sb.append('\\').append(code.toString(16)).append(' ')
                i == 1 && c in '0'..'9' && chars[0] == '-' -> sb.append('\\').append(code.toString(16)).append(' ')
                code >= 0x80 || c == '-' || c == '_' || c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' -> sb.append(c)
                else -> sb.append('\\').append(c)
            }
            i++
        }
        if (chars.size == 1 && chars[0] == '-') return "\\-"
        return sb.toString()
    }

    fun isStableId(id: String?): Boolean =
        !id.isNullOrBlank() && id.length <= 64 && !id.any { it.isWhitespace() } && !UNSTABLE_ID.matches(id)

    fun isStableClass(cls: String): Boolean =
        cls.isNotBlank() && cls.length <= 48 && !UNSTABLE_CLASS.matches(cls)

    private fun tagName(tag: String): String = tag.lowercase().ifBlank { "*" }

    private fun segment(n: PickerNode, forceNth: Boolean): String {
        val sb = StringBuilder(tagName(n.tag))
        n.classes.filter { isStableClass(it) }.take(2).forEach { sb.append('.').append(escapeIdent(it)) }
        val hasClass = sb.length > tagName(n.tag).length
        if ((forceNth || !hasClass) && n.sameTypeSiblings > 1) sb.append(":nth-of-type(").append(n.nthOfType.coerceAtLeast(1)).append(')')
        return sb.toString()
    }

    /**
     * Builds a selector for the element described by [path] (index 0 = the element, then ancestors).
     */
    fun build(path: List<PickerNode>): String {
        if (path.isEmpty()) return ""
        val target = path[0]
        if (target.idUnique && isStableId(target.id)) return "#" + escapeIdent(target.id!!)
        val parts = ArrayList<String>()
        for ((i, n) in path.withIndex()) {
            if (i >= MAX_DEPTH) break
            val tag = tagName(n.tag)
            if (i > 0 && n.idUnique && isStableId(n.id)) {
                parts.add(0, "#" + escapeIdent(n.id!!))
                break
            }
            if (i > 0 && (tag == "body" || tag == "html")) break
            parts.add(0, segment(n, forceNth = false))
        }
        var sel = parts.joinToString(" > ")
        if (sel.length > MAX_SELECTOR_LENGTH) sel = parts.takeLast(3).joinToString(" > ")
        return sel
    }

    /**
     * Checks a selector string received from the page: non-blank, length-capped, and free of
     * characters that could break out of a CSS rule or a filter line.
     */
    fun isAcceptableSelector(selector: String?): Boolean {
        val s = selector ?: return false
        if (s.isBlank() || s.length > MAX_SELECTOR_LENGTH) return false
        if (s.any { c -> c.code < 0x20 || c.code == 0x7B || c.code == 0x7D || c.code == 0x3B || c.code == 0x3C }) return false
        if (s.contains("</") || s.lowercase().contains("</style")) return false
        if (s.contains("##") || s.contains("#@#") || s.contains("#?#") || s.contains("#$#")) return false
        if (s.contains("/*") || s.contains("*/")) return false
        // Balanced brackets / parentheses and quotes.
        var paren = 0
        var bracket = 0
        var quote: Char? = null
        var escaped = false
        for (c in s) {
            if (escaped) { escaped = false; continue }
            if (c == '\\') { escaped = true; continue }
            if (quote != null) { if (c == quote) quote = null; continue }
            when (c) {
                '"', '\'' -> quote = c
                '(' -> paren++
                ')' -> { paren--; if (paren < 0) return false }
                '[' -> bracket++
                ']' -> { bracket--; if (bracket < 0) return false }
            }
        }
        return paren == 0 && bracket == 0 && quote == null && !escaped
    }
}
