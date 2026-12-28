package com.victorious.browser.filescan

enum class Severity { INFO, WARN, DANGER }

/** One plain-language finding and where it came from. */
data class Finding(val source: String, val text: String, val severity: Severity)

data class ApkPermission(val name: String, val dangerous: Boolean)

/** Details read from an APK with PackageManager.getPackageArchiveInfo. */
data class ApkDetails(
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long?,
    val permissions: List<ApkPermission>,
    val signerSha256: List<String>,
    val error: String? = null,
) {
    val dangerousCount: Int get() = permissions.count { it.dangerous }
}

data class LocalReport(
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val kind: FileKind,
    val findings: List<Finding>,
    val apk: ApkDetails? = null,
    val zip: ZipInspection? = null,
)

enum class Verdict(val label: String) {
    CLEAN("Clean"),
    UNKNOWN("Unknown"),
    SUSPICIOUS("Suspicious"),
    KNOWN_MALWARE("Known malware"),
}

data class ScanResult(
    val verdict: Verdict,
    val summary: String,
    val findings: List<Finding>,
)

/** Local (offline) checks and the final verdict. Pure Kotlin, unit-tested. */
object ScanAnalysis {
    const val LOCAL = "Local check"

    private val SCRIPT_EXT = setOf("sh", "bash", "bat", "cmd", "ps1", "vbs", "vbe", "js", "jse", "wsf", "hta", "py", "pl")

    fun localFindings(fileName: String, kind: FileKind, zip: ZipInspection?, apk: ApkDetails?): List<Finding> {
        val out = ArrayList<Finding>()
        val ext = FileSniffer.extensionOf(fileName)
        out.add(Finding(LOCAL, "File content looks like: " + kind.label + (if (ext.isNotEmpty()) " (name ends in .$ext)" else " (no extension)"), Severity.INFO))

        FileSniffer.doubleExtension(fileName)?.let {
            out.add(Finding(LOCAL, "Double extension .$it — the name hides what the file really is.", Severity.DANGER))
        }
        if (FileSniffer.extensionMismatch(fileName, kind)) {
            val sev = if (kind.risky || ext in FileSniffer.HARMLESS_LOOKING_EXT) Severity.DANGER else Severity.WARN
            out.add(Finding(LOCAL, "The name says .$ext but the content is " + kind.label + ". The file may be disguised.", sev))
        }
        when (kind) {
            FileKind.APK -> out.add(Finding(LOCAL, "This is an Android app. Only install apps you trust.", Severity.WARN))
            FileKind.DEX -> out.add(Finding(LOCAL, "This is Android code (DEX) that can run on a phone.", Severity.WARN))
            FileKind.ELF -> out.add(Finding(LOCAL, "This is a Linux program that can run code.", Severity.WARN))
            FileKind.PE -> out.add(Finding(LOCAL, "This is a Windows program (EXE/DLL).", Severity.WARN))
            FileKind.MACH_O -> out.add(Finding(LOCAL, "This is a macOS program.", Severity.WARN))
            FileKind.JAR -> out.add(Finding(LOCAL, "This is a Java program archive (JAR).", Severity.WARN))
            FileKind.SCRIPT -> out.add(Finding(LOCAL, "This file is a script that can run commands.", Severity.WARN))
            FileKind.EMPTY -> out.add(Finding(LOCAL, "The file is empty.", Severity.INFO))
            else -> Unit
        }
        if (kind != FileKind.SCRIPT && ext in SCRIPT_EXT && kind.family != FileKind.Family.EXECUTABLE) {
            out.add(Finding(LOCAL, "The name ends in .$ext, a script type that can run commands.", Severity.WARN))
        }
        if (zip != null) {
            if (zip.error != null) out.add(Finding(LOCAL, zip.error, Severity.INFO))
            if (zip.capped) {
                out.add(Finding(LOCAL, "The archive is very large or has too many files, so only part of it was checked (this can be a zip bomb).", Severity.WARN))
            }
            zip.riskyEntries.take(20).forEach { e ->
                out.add(Finding(LOCAL, "Inside the archive: \"${e.name}\" ${e.reason}.", Severity.WARN))
            }
            if (zip.riskyEntries.size > 20) {
                out.add(Finding(LOCAL, "…and ${zip.riskyEntries.size - 20} more risky files inside the archive.", Severity.WARN))
            }
            if (zip.riskyEntries.isEmpty() && !zip.capped && zip.error == null && kind.family == FileKind.Family.ARCHIVE) {
                out.add(Finding(LOCAL, "Looked inside the archive (${zip.entriesSeen} items): no programs or scripts found.", Severity.INFO))
            }
        }
        if (apk != null) {
            if (apk.error != null) out.add(Finding("APK info", apk.error, Severity.INFO))
            if (apk.dangerousCount > 0) {
                out.add(Finding("APK info", "Asks for ${apk.dangerousCount} sensitive permission(s), marked below.", Severity.INFO))
            }
            if (apk.signerSha256.isEmpty() && apk.error == null) {
                out.add(Finding("APK info", "No signer certificate could be read.", Severity.WARN))
            }
        }
        return out
    }

    /**
     * Known malware: an online list says so.
     * Suspicious: a local danger/warning, or VirusTotal says suspicious.
     * Clean: nothing suspicious locally AND at least one online lookup says clean.
     * Unknown: nothing suspicious found, but no online source confirmed it.
     */
    fun aggregate(local: List<Finding>, lookups: List<LookupResult>, onlineNote: String? = null): ScanResult {
        val all = ArrayList<Finding>(local)
        lookups.forEach { l ->
            val sev = when (l.status) {
                LookupStatus.KNOWN_MALWARE -> Severity.DANGER
                LookupStatus.SUSPICIOUS -> Severity.WARN
                else -> Severity.INFO
            }
            all.add(Finding(l.source, l.detail, sev))
        }
        if (onlineNote != null) all.add(Finding("Online check", onlineNote, Severity.INFO))

        val known = lookups.any { it.status == LookupStatus.KNOWN_MALWARE }
        val danger = local.any { it.severity == Severity.DANGER }
        val warn = local.any { it.severity == Severity.WARN }
        val vtSusp = lookups.any { it.status == LookupStatus.SUSPICIOUS }
        val confirmedClean = lookups.any { it.status == LookupStatus.CLEAN } ||
            lookups.any { it.status == LookupStatus.NOT_LISTED }

        val verdict = when {
            known -> Verdict.KNOWN_MALWARE
            danger || warn || vtSusp -> Verdict.SUSPICIOUS
            confirmedClean -> Verdict.CLEAN
            else -> Verdict.UNKNOWN
        }
        val summary = when (verdict) {
            Verdict.KNOWN_MALWARE -> "This file is known malware. Delete it unless you downloaded it on purpose for research."
            Verdict.SUSPICIOUS -> "Something about this file looks risky. Read the reasons before opening it."
            Verdict.CLEAN -> "No problems found, and an online list check found nothing against it. No check can promise a file is safe."
            Verdict.UNKNOWN -> "No problems found on this phone, but nothing confirms the file is safe."
        }
        return ScanResult(verdict, summary, all)
    }
}
