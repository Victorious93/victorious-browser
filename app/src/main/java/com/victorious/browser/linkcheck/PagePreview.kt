package com.victorious.browser.linkcheck

/**
 * Text-only preview of a fetched page: scripts, styles and markup removed, entities
 * decoded, whitespace collapsed. Nothing is rendered or run. Pure, unit-tested.
 */
object PagePreview {
    const val MAX_CHARS = 20_000

    data class Text(val title: String?, val body: String, val links: List<String>)

    private val ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "#39" to "'", "copy" to "©", "reg" to "®", "hellip" to "…", "mdash" to "—", "ndash" to "–",
    )

    fun decodeEntities(s: String): String = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { cp -> if (cp in 1..0x10FFFF) String(Character.toChars(cp)) else null } ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { cp -> if (cp in 1..0x10FFFF) String(Character.toChars(cp)) else null } ?: m.value
            else -> ENTITIES[e.lowercase()] ?: m.value
        }
    }

    fun toText(html: String, maxChars: Int = MAX_CHARS): Text {
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
            ?.let { decodeEntities(it).replace(Regex("\\s+"), " ").trim() }?.takeIf { it.isNotEmpty() }
        val links = Regex("(?is)<a\\b[^>]*href\\s*=\\s*(['\"])(.*?)\\1").findAll(html)
            .map { decodeEntities(it.groupValues[2]).trim() }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .distinct().take(50).toList()
        var s = html
            .replace(Regex("(?is)<(script|style|noscript|template|svg|iframe|object)\\b.*?</\\1\\s*>"), " ")
            .replace(Regex("(?is)<!--.*?-->"), " ")
            .replace(Regex("(?is)<head\\b.*?</head\\s*>"), " ")
            .replace(Regex("(?i)<(br|/p|/div|/li|/h[1-6]|/tr|/section|/article)\\b[^>]*>"), "\n")
            .replace(Regex("(?s)<[^>]+>"), " ")
        s = decodeEntities(s)
            .replace(Regex("[ \\t\\x0B\\f\\r\\u00A0]+"), " ")
            .replace(Regex(" *\\n[ \\n]*"), "\n")
            .trim()
        if (s.length > maxChars) s = s.take(maxChars) + "…"
        return Text(title, s, links)
    }
}
