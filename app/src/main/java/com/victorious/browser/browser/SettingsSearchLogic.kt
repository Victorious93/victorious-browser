package com.victorious.browser.browser

import java.text.Normalizer

/**
 * Matching and ranking for the settings search. Pure Kotlin, works offline.
 *
 * Ranking (best first):
 *  1. title equals the query
 *  2. title starts with the query
 *  3. a title word starts with the query
 *  4. title contains the query
 *  5. a keyword equals / starts with the query
 *  6. a keyword contains the query
 *  7. the summary contains the query
 *  8. typo match (edit distance 1, query words of 5+ letters)
 * Multi-word queries must match every word somewhere in the entry.
 * Case- and accent-insensitive.
 */
object SettingsSearchLogic {
    const val MAX_RESULTS = 30

    private val COMBINING = Regex("\\p{M}+")
    private val SPLIT = Regex("[^\\p{L}\\p{N}]+")

    /** Lower-case, strip accents, trim. */
    fun normalize(text: String): String =
        COMBINING.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "")
            .lowercase()
            .replace('ß', 's')
            .trim()

    private fun words(text: String): List<String> = SPLIT.split(normalize(text)).filter { it.isNotEmpty() }

    /**
     * Optimal string alignment distance (Levenshtein plus swaps of two neighbouring
     * letters, so "passwrod" → "password" counts as 1). Capped: returns [limit] + 1
     * once it is known to exceed [limit].
     */
    fun editDistance(a: String, b: String, limit: Int = 1): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
                }
            }
        }
        return minOf(d[a.length][b.length], limit + 1)
    }

    private fun typoWord(q: String, candidates: List<String>): Boolean {
        if (q.length < 5) return false
        return candidates.any { w -> w.length >= 4 && editDistance(q, w, 1) <= 1 } ||
            // A mistyped prefix, e.g. "passwrod" vs "password": compare against the same-length prefix.
            candidates.any { w -> w.length > q.length && editDistance(q, w.substring(0, q.length), 1) <= 1 }
    }

    /** Score for one query (already normalized) against one entry; 0 = no match. */
    internal fun scoreOne(q: String, e: SettingsSearchEntry): Int {
        if (q.isEmpty()) return 0
        val title = normalize(e.title)
        val titleWords = words(e.title)
        if (title == q) return 1000
        if (title.startsWith(q)) return 900
        if (titleWords.any { it.startsWith(q) }) return 820
        val kws = e.keywords.map { normalize(it) }
        if (kws.any { it == q }) return 740
        if (kws.any { it.startsWith(q) || words(it).any { w -> w.startsWith(q) } }) return 700
        if (kws.any { it.contains(q) }) return 660
        // Title contains the query in the middle of a word (e.g. "ads" inside "Downloads").
        if (title.contains(q)) return 620
        if (normalize(e.summary).contains(q) || normalize(e.where).contains(q)) return 500
        val kwWords = e.keywords.flatMap { words(it) }
        if (typoWord(q, titleWords)) return 420
        if (typoWord(q, kwWords)) return 380
        if (typoWord(q, words(e.summary))) return 320
        return 0
    }

    /** Score of [query] against [e]; 0 = no match. */
    fun score(query: String, e: SettingsSearchEntry): Int {
        val q = normalize(query).replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return 0
        val whole = scoreOne(q, e)
        val parts = q.split(' ').filter { it.isNotEmpty() }
        if (parts.size <= 1) return whole
        var sum = 0
        for (p in parts) {
            val s = scoreOne(p, e)
            if (s == 0) return whole
            sum += s
        }
        // Every word matched: average, slightly below a whole-phrase match of the same tier.
        val avg = sum / parts.size - 5
        return maxOf(whole, avg)
    }

    /** Ranked results for [query]. Empty query → empty list. */
    fun search(
        query: String,
        entries: List<SettingsSearchEntry> = SettingsSearchRegistry.entries,
        limit: Int = MAX_RESULTS,
    ): List<SettingsSearchEntry> {
        if (normalize(query).isEmpty()) return emptyList()
        return entries
            .mapIndexedNotNull { index, e ->
                val s = score(query, e)
                if (s > 0) Triple(e, s, index) else null
            }
            .sortedWith(compareByDescending<Triple<SettingsSearchEntry, Int, Int>> { it.second }.thenBy { it.third })
            .map { it.first }
            .distinctBy { it.destination to it.toolId to it.title }
            .take(limit)
    }
}
