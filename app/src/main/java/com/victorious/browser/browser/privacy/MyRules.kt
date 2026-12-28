package com.victorious.browser.browser.privacy

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Result of checking one line of the user's own filter rules. */
enum class MyRuleLineStatus { BLANK, COMMENT, VALID, INVALID }

data class MyRuleLine(val lineNumber: Int, val text: String, val status: MyRuleLineStatus, val reason: String? = null)

data class MyRulesValidation(
    val lines: List<MyRuleLine>,
    val lineCount: Int,
    val byteCount: Int,
) {
    val validCount: Int get() = lines.count { it.status == MyRuleLineStatus.VALID }
    val invalidCount: Int get() = lines.count { it.status == MyRuleLineStatus.INVALID }
    val invalidLines: List<MyRuleLine> get() = lines.filter { it.status == MyRuleLineStatus.INVALID }
    val overLineCap: Boolean get() = lineCount > MyRulesLogic.MAX_LINES
    val overByteCap: Boolean get() = byteCount > MyRulesLogic.MAX_BYTES
    val overCap: Boolean get() = overLineCap || overByteCap

    /** Plain summary for the editor, e.g. "3 valid, 1 invalid (line 4)". */
    fun summary(): String {
        val base = "$validCount valid, $invalidCount invalid"
        val bad = invalidLines.take(20).joinToString(", ") { it.lineNumber.toString() }
        val more = if (invalidLines.size > 20) ", …" else ""
        val withLines = if (invalidCount > 0) "$base (line" + (if (invalidCount > 1) "s " else " ") + bad + more + ")" else base
        return if (overCap) "$withLines — too large: limit ${MyRulesLogic.MAX_LINES} lines / ${MyRulesLogic.MAX_BYTES / 1024} KB" else withLines
    }
}

/**
 * Pure-Kotlin helpers for "My rules": the user's own Adblock Plus-syntax rules
 * (network rules, `@@` exceptions, and `##` / `#@#` cosmetic rules).
 */
object MyRulesLogic {
    const val MAX_LINES = 2000
    const val MAX_BYTES = 256 * 1024

    fun lineCount(text: String): Int = if (text.isEmpty()) 0 else text.split('\n').size

    fun byteCount(text: String): Int = text.toByteArray(Charsets.UTF_8).size

    fun withinCaps(text: String): Boolean = lineCount(text) <= MAX_LINES && byteCount(text) <= MAX_BYTES

    /** Normalizes line endings and trims trailing blank lines. */
    fun normalize(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n').trimEnd()

    fun validate(raw: String): MyRulesValidation {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val rawLines = if (text.isEmpty()) emptyList() else text.split('\n')
        val lines = rawLines.mapIndexed { i, l -> classify(i + 1, l) }
        return MyRulesValidation(lines, rawLines.size, byteCount(raw))
    }

    private fun classify(n: Int, rawLine: String): MyRuleLine {
        val line = rawLine.trim()
        if (line.isEmpty()) return MyRuleLine(n, rawLine, MyRuleLineStatus.BLANK)
        if (line.startsWith("!") || line.startsWith("[Adblock", ignoreCase = true)) {
            return MyRuleLine(n, rawLine, MyRuleLineStatus.COMMENT)
        }
        if (line.length > 2048) return MyRuleLine(n, rawLine, MyRuleLineStatus.INVALID, "Line is too long")
        val parsed = AdblockFilterParser.parse(line)
        return if (parsed.totalRules > 0) {
            MyRuleLine(n, rawLine, MyRuleLineStatus.VALID)
        } else {
            val reason = if (parsed.skippedUnsupported > 0) "Rule type not supported" else "Not a valid filter rule"
            MyRuleLine(n, rawLine, MyRuleLineStatus.INVALID, reason)
        }
    }

    /** Only the lines that parse as rules (comments and invalid lines dropped), for the matcher. */
    fun validRulesText(text: String): String =
        validate(text).lines.filter { it.status == MyRuleLineStatus.VALID }.joinToString("\n") { it.text.trim() }

    private fun key(line: String) = line.trim()

    /**
     * Merge: keep every current line, then append backup lines that are not already present
     * (compared trimmed). Replace: the backup text. Caps are respected: lines that would push
     * the result past 2,000 lines / 256 KB are not added. Returns the merged text and how many
     * backup lines were added.
     */
    fun merge(existing: String, incoming: String, replace: Boolean): Pair<String, Int> {
        val inc = normalize(incoming)
        if (replace) {
            val capped = capText(inc)
            val added = if (capped.isEmpty()) 0 else capped.split('\n').count { it.isNotBlank() }
            return capped to added
        }
        val cur = normalize(existing)
        val seen = HashSet<String>()
        if (cur.isNotEmpty()) cur.split('\n').forEach { if (it.isNotBlank()) seen.add(key(it)) }
        val out = ArrayList<String>()
        if (cur.isNotEmpty()) out.addAll(cur.split('\n'))
        var added = 0
        if (inc.isNotEmpty()) {
            for (l in inc.split('\n')) {
                if (l.isBlank()) continue
                if (!seen.add(key(l))) continue
                out.add(l.trim())
                added++
            }
        }
        var result = out.joinToString("\n")
        while (!withinCaps(result) && added > 0) {
            // Drop appended lines from the end until the caps hold.
            out.removeAt(out.size - 1)
            added--
            result = out.joinToString("\n")
        }
        return result.trimEnd() to added
    }

    /** Truncates text to the caps (used only for Replace with an oversized backup). */
    fun capText(text: String): String {
        var lines = normalize(text).let { if (it.isEmpty()) emptyList() else it.split('\n') }
        if (lines.size > MAX_LINES) lines = lines.take(MAX_LINES)
        var t = lines.joinToString("\n")
        while (byteCount(t) > MAX_BYTES && lines.isNotEmpty()) {
            lines = lines.dropLast(1)
            t = lines.joinToString("\n")
        }
        return t
    }

    /**
     * Appends one rule (for example `host##selector` from the element picker) unless it is
     * already present. Returns the new text, or null if it would exceed the caps.
     */
    fun appendRule(existing: String, rule: String): String? {
        val r = rule.trim()
        if (r.isEmpty()) return existing
        val cur = normalize(existing)
        if (cur.isNotEmpty() && cur.split('\n').any { key(it) == r }) return cur
        val next = if (cur.isEmpty()) r else cur + "\n" + r
        return if (withinCaps(next)) next else null
    }

    /** Builds `host##selector` for "Hide on this site", or null if host/selector is unusable. */
    fun siteHideRule(host: String?, selector: String): String? {
        val h = host?.trim()?.lowercase()?.removeSuffix(".") ?: return null
        if (h.isEmpty() || !HOST_RE.matches(h)) return null
        val sel = selector.trim()
        if (!ElementSelector.isAcceptableSelector(sel)) return null
        val rule = "$h##$sel"
        return if (AdblockFilterParser.parse(rule).cosmeticRules.size == 1) rule else null
    }

    private val HOST_RE = Regex("^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*$|^\\[[0-9a-f:.]+\\]$")
}

/**
 * Stores "My rules" locally in app-private preferences and rebuilds the ad-block matcher on save.
 * My rules apply whenever ad blocking is on, even if no downloaded list is enabled.
 */
class MyRulesStore private constructor(private val prefs: SharedPreferences, private val filesDir: File?) {
    private val _text = MutableStateFlow(prefs.getString(KEY_TEXT, "").orEmpty())
    val text: StateFlow<String> = _text.asStateFlow()

    fun current(): String = _text.value

    /** Saves [raw]. Returns an error message, or null on success. Invalid lines are kept but not applied. */
    private val file: File? = filesDir?.let { File(it, FILE_NAME) }

    private fun persist(t: String) {
        prefs.edit().putString(KEY_TEXT, t).commit()
        file?.let { f ->
            runCatching {
                f.parentFile?.mkdirs()
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(t, Charsets.UTF_8)
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }
        }
    }

    fun save(raw: String, context: Context): String? {
        val t = MyRulesLogic.normalize(raw)
        if (!MyRulesLogic.withinCaps(t)) {
            return "Too large: My rules is limited to ${MyRulesLogic.MAX_LINES} lines and ${MyRulesLogic.MAX_BYTES / 1024} KB."
        }
        persist(t)
        _text.value = t
        AdblockListManager.get(context).rebuildNow()
        return null
    }

    /** Adds one picker rule. Returns an error message, or null on success. */
    fun addRule(rule: String, context: Context): String? {
        val next = MyRulesLogic.appendRule(_text.value, rule) ?: return "My rules is full (limit ${MyRulesLogic.MAX_LINES} lines / ${MyRulesLogic.MAX_BYTES / 1024} KB)."
        return save(next, context)
    }

    /** Parsed My rules for the matcher; empty if nothing valid or over the caps. */
    fun parsedForMatcher(): ParsedFilterList? {
        val t = _text.value
        if (t.isBlank() || !MyRulesLogic.withinCaps(t)) return null
        val valid = MyRulesLogic.validRulesText(t)
        if (valid.isBlank()) return null
        return AdblockFilterParser.parse(valid)
    }

    /**
     * Backup restore. Merge appends backup lines not already present; Replace overwrites.
     * Returns the number of lines added.
     */
    fun restoreBackup(incoming: String, replace: Boolean, context: Context): Int {
        val (merged, added) = MyRulesLogic.merge(_text.value, incoming, replace)
        persist(merged)
        _text.value = merged
        AdblockListManager.get(context).rebuildNow()
        return added
    }

    companion object {
        private const val PREFS_NAME = "adblock_my_rules"
        private const val KEY_TEXT = "text_v1"

        @Volatile
        private var instance: MyRulesStore? = null

        fun get(context: Context): MyRulesStore =
            instance ?: synchronized(this) {
                instance ?: MyRulesStore(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                    context.applicationContext.filesDir,
                ).also {
                    instance = it
                    // Keep the mirror file in sync (for example after an upgrade from a build without it).
                    it.persist(it._text.value)
                }
            }

        const val FILE_NAME = "adblock_my_rules.txt"

        /** Parses stored My rules text for the matcher (valid lines only, within caps). */
        fun parseStored(t: String): ParsedFilterList? {
            if (t.isBlank() || !MyRulesLogic.withinCaps(t)) return null
            val valid = MyRulesLogic.validRulesText(t)
            if (valid.isBlank()) return null
            return AdblockFilterParser.parse(valid)
        }

        internal fun resetForTest() {
            synchronized(this) { instance = null }
        }
    }
}
