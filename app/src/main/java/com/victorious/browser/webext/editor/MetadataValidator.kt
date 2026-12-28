package com.victorious.browser.webext.editor

import com.victorious.browser.webext.GmShim
import com.victorious.browser.webext.MatchPattern

enum class IssueLevel { ERROR, WARNING, INFO }

/** One validation finding. [line] is 1-based, or 0 when it is about the whole script. */
data class MetaIssue(val level: IssueLevel, val line: Int, val message: String)

/**
 * Live checker for the `==UserScript==` block. It mirrors what the app's real parser
 * ([com.victorious.browser.webext.UserscriptParser]) accepts and ignores, and adds
 * editor hints (line numbers, duplicates, placeholder site).
 */
object MetadataValidator {
    const val PLACEHOLDER_HOST = "example.invalid"

    private const val OPEN = "==UserScript=="
    private const val CLOSE = "==/UserScript=="
    private val LINE = Regex("""^\s*//\s*@([A-Za-z][\w:-]*)(?:\s+(.*?))?\s*$""")

    /** Keys that only make sense once. */
    private val SINGLE = setOf(
        "name", "namespace", "version", "description", "run-at", "icon", "iconurl",
        "downloadurl", "updateurl", "homepage", "homepageurl", "website", "source", "noframes",
    )

    private val KNOWN = SINGLE + setOf(
        "match", "include", "exclude", "exclude-match", "grant", "require", "resource",
        "connect", "run-in", "antifeature", "author", "license", "compatible", "supporturl",
    )

    private val RUN_AT = setOf("document-start", "document-end", "document-idle", "document-body", "context-menu")

    /** Grants the shim implements (plus "none"). */
    private val SUPPORTED_GRANTS = GmShim.SUPPORTED_GRANTS + "none"

    /** Grants that exist in other managers but do nothing useful here. */
    private val STUB_GRANTS = setOf(
        "GM_xmlhttpRequest", "GM.xmlHttpRequest", "GM_openInTab", "GM.openInTab",
        "GM_setClipboard", "GM.setClipboard", "GM_registerMenuCommand", "GM.registerMenuCommand",
        "GM_notification", "GM.notification", "GM_getResourceText", "GM_getResourceURL",
        "GM_addElement", "GM_download", "GM_webRequest", "window.close", "window.focus", "window.onurlchange",
    )

    fun validate(source: String): List<MetaIssue> {
        val issues = mutableListOf<MetaIssue>()
        val lines = source.lines()
        val start = lines.indexOfFirst { it.trim().startsWith("//") && it.contains(OPEN) && !it.contains(CLOSE) }
        if (start < 0) {
            issues += MetaIssue(IssueLevel.ERROR, 0, "No ==UserScript== metadata block found. The script cannot be saved without it.")
            return issues
        }
        val end = (start + 1 until lines.size).firstOrNull { lines[it].contains(CLOSE) }
        if (end == null) {
            issues += MetaIssue(IssueLevel.ERROR, start + 1, "Metadata block is not closed with ==/UserScript==.")
            return issues
        }
        if (start > 0 && lines.subList(0, start).any { it.isNotBlank() }) {
            issues += MetaIssue(IssueLevel.INFO, start + 1, "The metadata block is not at the top of the file.")
        }

        data class Tag(val key: String, val value: String, val line: Int)
        val tags = mutableListOf<Tag>()
        for (i in start + 1 until end) {
            val raw = lines[i]
            if (raw.isBlank()) continue
            val m = LINE.find(raw)
            if (m == null) {
                if (raw.trim().startsWith("//") && raw.contains("@")) {
                    issues += MetaIssue(IssueLevel.WARNING, i + 1, "This line looks like a metadata key but could not be read.")
                }
                continue
            }
            tags += Tag(m.groupValues[1].lowercase(), m.groupValues[2].trim(), i + 1)
        }

        val names = tags.filter { it.key == "name" }
        if (names.isEmpty() || names.first().value.isBlank()) {
            issues += MetaIssue(IssueLevel.ERROR, names.firstOrNull()?.line ?: (start + 1), "@name is missing. The script cannot be saved without a name.")
        }

        val matches = tags.filter { it.key == "match" }
        val includes = tags.filter { it.key == "include" }
        if (matches.none { it.value.isNotBlank() } && includes.none { it.value.isNotBlank() }) {
            issues += MetaIssue(IssueLevel.WARNING, start + 1, "No @match or @include, so this script will never run.")
        }

        for (t in matches) {
            if (t.value.isBlank()) {
                issues += MetaIssue(IssueLevel.WARNING, t.line, "@match has no pattern.")
            } else if (!MatchPattern.isValid(t.value)) {
                issues += MetaIssue(IssueLevel.WARNING, t.line, "Malformed @match pattern \"${t.value}\". It is ignored. Use scheme://host/path, e.g. *://*.example.com/*")
            }
            if (t.value.contains(PLACEHOLDER_HOST)) {
                issues += MetaIssue(IssueLevel.WARNING, t.line, "@match still uses the placeholder site $PLACEHOLDER_HOST. Change it to the site you want.")
            }
        }
        for (t in includes) {
            if (t.value.contains(PLACEHOLDER_HOST)) {
                issues += MetaIssue(IssueLevel.WARNING, t.line, "@include still uses the placeholder site $PLACEHOLDER_HOST. Change it to the site you want.")
            }
            if (t.value.startsWith("/") && t.value.length >= 2) {
                val last = t.value.lastIndexOf('/')
                val body = if (last > 0) t.value.substring(1, last) else ""
                if (last <= 0 || runCatching { Regex(body) }.isFailure) {
                    issues += MetaIssue(IssueLevel.WARNING, t.line, "@include regular expression is not valid and will never match.")
                }
            }
        }
        for (t in tags.filter { it.key == "exclude" || it.key == "exclude-match" }) {
            if (t.key == "exclude-match" && t.value.isNotBlank() && !MatchPattern.isValid(t.value)) {
                issues += MetaIssue(IssueLevel.WARNING, t.line, "Malformed @exclude-match pattern \"${t.value}\".")
            }
        }

        for (t in tags.filter { it.key == "grant" }) {
            val g = t.value
            when {
                g.isBlank() -> issues += MetaIssue(IssueLevel.WARNING, t.line, "@grant has no value.")
                g in SUPPORTED_GRANTS -> {}
                g in STUB_GRANTS -> issues += MetaIssue(IssueLevel.WARNING, t.line, "@grant $g is not supported here; calls to it do nothing or fail.")
                else -> issues += MetaIssue(IssueLevel.WARNING, t.line, "@grant $g is unknown and not supported.")
            }
        }

        for (t in tags.filter { it.key == "require" }) {
            issues += MetaIssue(IssueLevel.WARNING, t.line, "@require is not supported: outside code is never downloaded, so this line is ignored.")
        }
        for (t in tags.filter { it.key == "resource" }) {
            issues += MetaIssue(IssueLevel.WARNING, t.line, "@resource is not supported and is ignored.")
        }
        for (t in tags.filter { it.key == "connect" }) {
            issues += MetaIssue(IssueLevel.INFO, t.line, "@connect is ignored (scripts have no cross-site network access).")
        }

        for (t in tags.filter { it.key == "run-at" }) {
            if (t.value.lowercase() !in RUN_AT) {
                issues += MetaIssue(IssueLevel.WARNING, t.line, "Unknown @run-at \"${t.value}\". The script will run at document-idle.")
            } else if (t.value.lowercase() == "document-body" || t.value.lowercase() == "context-menu") {
                issues += MetaIssue(IssueLevel.INFO, t.line, "@run-at ${t.value} is treated as document-idle.")
            }
        }

        for (key in SINGLE) {
            val same = tags.filter { it.key == key }
            if (same.size > 1) {
                issues += MetaIssue(IssueLevel.WARNING, same[1].line, "@$key appears ${same.size} times. Only the first one is used.")
            }
        }
        val seen = HashSet<String>()
        for (t in tags) {
            if (t.key !in SINGLE && !seen.add(t.key + "\u0000" + t.value) && t.value.isNotBlank()) {
                issues += MetaIssue(IssueLevel.INFO, t.line, "@${t.key} ${t.value} is listed more than once.")
            }
        }
        for (t in tags) {
            if (t.key !in KNOWN && !t.key.startsWith("name:") && !t.key.startsWith("description:")) {
                issues += MetaIssue(IssueLevel.INFO, t.line, "@${t.key} is not used by this app.")
            }
        }

        return issues.sortedWith(compareBy({ it.line }, { it.level.ordinal }))
    }

    fun hasErrors(issues: List<MetaIssue>): Boolean = issues.any { it.level == IssueLevel.ERROR }
}
