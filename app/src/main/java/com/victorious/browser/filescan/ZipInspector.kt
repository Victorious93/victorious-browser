package com.victorious.browser.filescan

import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/** Result of looking inside a ZIP-type file (ZIP, APK, JAR, Office) without writing anything to disk. */
data class ZipInspection(
    val entryNames: List<String>,
    val riskyEntries: List<RiskyEntry>,
    val entriesSeen: Int,
    /** True when a cap stopped the inspection early (possible zip bomb or huge archive). */
    val capped: Boolean,
    val error: String? = null,
) {
    data class RiskyEntry(val name: String, val kind: FileKind, val reason: String)

    val isApk: Boolean
        get() = entryNames.any { it == "AndroidManifest.xml" } && entryNames.any { it.endsWith(".dex") }
}

/**
 * Lists ZIP entries by streaming. Nothing is extracted to disk. Caps protect against zip bombs:
 * at most [maxEntries] entries, at most [maxTotalBytes] decompressed bytes in total, and at most
 * [maxEntryBytes] decompressed bytes per entry. Nested archives are looked into one level deep,
 * only in memory, and only while the shared caps last.
 */
object ZipInspector {
    const val MAX_ENTRIES = 2000
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
    const val MAX_ENTRY_BYTES = 16L * 1024 * 1024
    private const val NESTED_KEEP_BYTES = 4 * 1024 * 1024

    private class Budget(var entries: Int, var bytes: Long) {
        var capped = false
    }

    fun inspect(
        input: InputStream,
        maxEntries: Int = MAX_ENTRIES,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
        maxEntryBytes: Long = MAX_ENTRY_BYTES,
    ): ZipInspection {
        val names = ArrayList<String>()
        val risky = ArrayList<ZipInspection.RiskyEntry>()
        val budget = Budget(maxEntries, maxTotalBytes)
        var error: String? = null
        try {
            scan(input, names, risky, budget, maxEntryBytes, depth = 0, prefix = "")
        } catch (e: Exception) {
            error = "Couldn't read the archive (" + (e.javaClass.simpleName) + ")"
        }
        val seen = maxEntries - budget.entries
        return ZipInspection(names, risky, seen.coerceAtLeast(0), budget.capped, error)
    }

    private fun scan(
        input: InputStream,
        names: MutableList<String>,
        risky: MutableList<ZipInspection.RiskyEntry>,
        budget: Budget,
        maxEntryBytes: Long,
        depth: Int,
        prefix: String,
    ) {
        val zip = ZipInputStream(input)
        val buf = ByteArray(32 * 1024)
        while (true) {
            if (budget.entries <= 0 || budget.bytes <= 0) {
                budget.capped = true
                return
            }
            val entry = zip.nextEntry ?: break
            budget.entries--
            val name = entry.name ?: ""
            names.add(name)
            val head = ByteArray(FileSniffer.HEAD_BYTES)
            var headLen = 0
            var entryBytes = 0L
            val lower = name.lowercase(Locale.ROOT)
            val nestedCandidate = depth == 0 && (lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".jar") ||
                lower.endsWith(".xapk") || lower.endsWith(".apks"))
            val keep = if (nestedCandidate) java.io.ByteArrayOutputStream() else null
            var entryCapped = false
            while (true) {
                val n = zip.read(buf)
                if (n < 0) break
                if (headLen < head.size) {
                    val c = minOf(n, head.size - headLen)
                    System.arraycopy(buf, 0, head, headLen, c)
                    headLen += c
                }
                if (keep != null && keep.size() < NESTED_KEEP_BYTES) keep.write(buf, 0, minOf(n, NESTED_KEEP_BYTES - keep.size()))
                entryBytes += n
                budget.bytes -= n
                if (entryBytes > maxEntryBytes || budget.bytes <= 0) {
                    entryCapped = true
                    budget.capped = true
                    break
                }
            }
            if (entry.isDirectory) continue
            val h = head.copyOf(headLen)
            var kind = FileSniffer.sniff(h)
            if (kind == FileKind.ZIP && keep != null && keep.size() > 0 && !entryCapped) {
                val innerNames = ArrayList<String>()
                scan(keep.toByteArray().inputStream(), innerNames, risky, budget, maxEntryBytes, depth + 1, "$prefix$name!/")
                if (innerNames.any { it == "AndroidManifest.xml" } && innerNames.any { it.endsWith(".dex") }) kind = FileKind.APK
            } else if (kind == FileKind.ZIP && nestedCandidate) {
                // Nested archive too big to hold in memory: judge by its name below.
            }
            val full = prefix + name
            val ext = FileSniffer.extensionOf(name)
            when {
                kind.risky && kind != FileKind.SCRIPT ->
                    risky.add(ZipInspection.RiskyEntry(full, kind, "contains " + kind.label))
                kind == FileKind.SCRIPT && ext !in setOf("js", "json") ->
                    risky.add(ZipInspection.RiskyEntry(full, kind, "contains a script"))
                ext in FileSniffer.EXECUTABLE_EXT && kind != FileKind.TEXT ->
                    risky.add(ZipInspection.RiskyEntry(full, kind, "contains a file named like a program (.$ext)"))
                nestedCandidate && kind == FileKind.ZIP && entryCapped ->
                    risky.add(ZipInspection.RiskyEntry(full, kind, "contains a nested archive too big to check"))
            }
            FileSniffer.doubleExtension(name)?.let {
                risky.add(ZipInspection.RiskyEntry(full, kind, "double extension .$it"))
            }
            if (kind != FileKind.ZIP && FileSniffer.extensionMismatch(name, kind) && ext in FileSniffer.HARMLESS_LOOKING_EXT) {
                risky.add(ZipInspection.RiskyEntry(full, kind, "named .$ext but is " + kind.label))
            }
        }
    }
}
