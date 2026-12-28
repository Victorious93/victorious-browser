package com.victorious.browser.filescan

import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/** What the first bytes of a file say it really is. */
enum class FileKind(val label: String, val family: Family) {
    PDF("PDF document", Family.DOCUMENT),
    ZIP("ZIP archive", Family.ARCHIVE),
    APK("Android app (APK)", Family.ANDROID_APP),
    JAR("Java archive (JAR)", Family.ARCHIVE),
    DEX("Android DEX code", Family.EXECUTABLE),
    ELF("Linux program (ELF)", Family.EXECUTABLE),
    PE("Windows program (EXE/DLL)", Family.EXECUTABLE),
    MACH_O("macOS program", Family.EXECUTABLE),
    SCRIPT("Script", Family.SCRIPT),
    RAR("RAR archive", Family.ARCHIVE),
    SEVEN_ZIP("7-Zip archive", Family.ARCHIVE),
    GZIP("GZIP archive", Family.ARCHIVE),
    BZIP2("BZIP2 archive", Family.ARCHIVE),
    XZ("XZ archive", Family.ARCHIVE),
    CAB("CAB archive", Family.ARCHIVE),
    OLE("Old Office document", Family.DOCUMENT),
    PNG("PNG image", Family.MEDIA),
    JPEG("JPEG image", Family.MEDIA),
    GIF("GIF image", Family.MEDIA),
    WEBP("WebP image", Family.MEDIA),
    BMP("BMP image", Family.MEDIA),
    MP4("MP4 video/audio", Family.MEDIA),
    MP3("MP3 audio", Family.MEDIA),
    HTML("Web page (HTML)", Family.TEXT),
    TEXT("Text", Family.TEXT),
    EMPTY("Empty file", Family.UNKNOWN),
    UNKNOWN("Unknown type", Family.UNKNOWN),
    ;

    enum class Family { DOCUMENT, ARCHIVE, ANDROID_APP, EXECUTABLE, SCRIPT, MEDIA, TEXT, UNKNOWN }

    /** Types that can run code on a phone or computer. */
    val risky: Boolean
        get() = this == APK || this == DEX || this == ELF || this == PE || this == MACH_O || this == SCRIPT || this == JAR
}

/** Pure helpers: magic-byte sniffing, extension checks, hashing. No Android imports. */
object FileSniffer {
    const val HEAD_BYTES = 512

    private fun startsWith(b: ByteArray, vararg sig: Int, offset: Int = 0): Boolean {
        if (b.size < offset + sig.size) return false
        for (i in sig.indices) if ((b[offset + i].toInt() and 0xFF) != sig[i]) return false
        return true
    }

    private fun ascii(b: ByteArray, offset: Int, s: String): Boolean {
        if (b.size < offset + s.length) return false
        for (i in s.indices) if (b[offset + i].toInt() != s[i].code) return false
        return true
    }

    /** Sniffs [head] (first bytes of the file). [zipNames] lets a ZIP be told apart as APK/JAR. */
    fun sniff(head: ByteArray, zipNames: Collection<String>? = null): FileKind {
        if (head.isEmpty()) return FileKind.EMPTY
        if (ascii(head, 0, "%PDF")) return FileKind.PDF
        if (startsWith(head, 0x50, 0x4B, 0x03, 0x04) || startsWith(head, 0x50, 0x4B, 0x05, 0x06) ||
            startsWith(head, 0x50, 0x4B, 0x07, 0x08)
        ) {
            if (zipNames != null) {
                if (zipNames.any { it == "AndroidManifest.xml" } && zipNames.any { it == "classes.dex" || it.startsWith("classes") && it.endsWith(".dex") }) {
                    return FileKind.APK
                }
                if (zipNames.any { it.equals("META-INF/MANIFEST.MF", ignoreCase = true) } && zipNames.any { it.endsWith(".dex") }) {
                    return FileKind.APK
                }
                if (zipNames.any { it.equals("META-INF/MANIFEST.MF", ignoreCase = true) } && zipNames.any { it.endsWith(".class") }) {
                    return FileKind.JAR
                }
            }
            return FileKind.ZIP
        }
        if (ascii(head, 0, "dex\n") && head.size > 7 && head[7].toInt() == 0) return FileKind.DEX
        if (startsWith(head, 0x7F, 0x45, 0x4C, 0x46)) return FileKind.ELF
        if (ascii(head, 0, "MZ")) return FileKind.PE
        if (startsWith(head, 0xFE, 0xED, 0xFA, 0xCE) || startsWith(head, 0xFE, 0xED, 0xFA, 0xCF) ||
            startsWith(head, 0xCE, 0xFA, 0xED, 0xFE) || startsWith(head, 0xCF, 0xFA, 0xED, 0xFE) ||
            startsWith(head, 0xCA, 0xFE, 0xBA, 0xBE)
        ) return FileKind.MACH_O
        if (ascii(head, 0, "Rar!")) return FileKind.RAR
        if (startsWith(head, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C)) return FileKind.SEVEN_ZIP
        if (startsWith(head, 0x1F, 0x8B)) return FileKind.GZIP
        if (ascii(head, 0, "BZh")) return FileKind.BZIP2
        if (startsWith(head, 0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00)) return FileKind.XZ
        if (startsWith(head, 0x4D, 0x53, 0x43, 0x46)) return FileKind.CAB
        if (startsWith(head, 0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)) return FileKind.OLE
        if (startsWith(head, 0x89, 0x50, 0x4E, 0x47)) return FileKind.PNG
        if (startsWith(head, 0xFF, 0xD8, 0xFF)) return FileKind.JPEG
        if (ascii(head, 0, "GIF8")) return FileKind.GIF
        if (ascii(head, 0, "RIFF") && ascii(head, 8, "WEBP")) return FileKind.WEBP
        if (ascii(head, 0, "BM")) return FileKind.BMP
        if (ascii(head, 4, "ftyp")) return FileKind.MP4
        if (ascii(head, 0, "ID3") || startsWith(head, 0xFF, 0xFB)) return FileKind.MP3
        if (ascii(head, 0, "#!")) return FileKind.SCRIPT
        val text = head.toString(Charsets.ISO_8859_1).trimStart('\uFEFF', ' ', '\n', '\r', '\t').lowercase(Locale.ROOT)
        if (text.startsWith("<!doctype html") || text.startsWith("<html")) return FileKind.HTML
        if (looksLikeText(head)) return FileKind.TEXT
        return FileKind.UNKNOWN
    }

    private fun looksLikeText(b: ByteArray): Boolean {
        var odd = 0
        for (x in b) {
            val v = x.toInt() and 0xFF
            if (v == 0) return false
            if (v < 0x09 || (v in 0x0E..0x1F)) odd++
        }
        return odd * 20 < b.size
    }

    fun extensionOf(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot == base.length - 1) return ""
        return base.substring(dot + 1).lowercase(Locale.ROOT)
    }

    /** Extensions normally used for each kind (first is the usual one). */
    private val EXT_FOR_KIND: Map<FileKind, Set<String>> = mapOf(
        FileKind.PDF to setOf("pdf"),
        FileKind.ZIP to setOf("zip", "apk", "jar", "xapk", "apks", "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "aar", "kmz", "crx", "xpi", "ipa", "zipx"),
        FileKind.APK to setOf("apk", "xapk", "apks", "zip", "apkm"),
        FileKind.JAR to setOf("jar", "zip", "war"),
        FileKind.DEX to setOf("dex"),
        FileKind.ELF to setOf("elf", "so", "bin", "o", "ko", ""),
        FileKind.PE to setOf("exe", "dll", "scr", "sys", "msi", "ocx", "cpl", "com", "drv", "efi"),
        FileKind.MACH_O to setOf("dylib", "macho", ""),
        FileKind.RAR to setOf("rar"),
        FileKind.SEVEN_ZIP to setOf("7z"),
        FileKind.GZIP to setOf("gz", "tgz", "gzip"),
        FileKind.BZIP2 to setOf("bz2", "tbz2", "tbz"),
        FileKind.XZ to setOf("xz", "txz"),
        FileKind.CAB to setOf("cab"),
        FileKind.OLE to setOf("doc", "xls", "ppt", "msi", "msg"),
        FileKind.PNG to setOf("png"),
        FileKind.JPEG to setOf("jpg", "jpeg", "jpe"),
        FileKind.GIF to setOf("gif"),
        FileKind.WEBP to setOf("webp"),
        FileKind.BMP to setOf("bmp"),
        FileKind.MP4 to setOf("mp4", "m4a", "m4v", "mov", "3gp"),
        FileKind.MP3 to setOf("mp3"),
        FileKind.HTML to setOf("html", "htm", "xhtml"),
    )

    /** Extensions that claim to be a harmless document, image, media or text file. */
    val HARMLESS_LOOKING_EXT = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "txt", "rtf", "csv",
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "mp3", "mp4", "mov", "avi", "mkv",
    )

    val EXECUTABLE_EXT = setOf(
        "apk", "xapk", "apks", "dex", "exe", "dll", "scr", "msi", "com", "bat", "cmd", "ps1", "vbs", "vbe",
        "js", "jse", "wsf", "hta", "jar", "sh", "elf", "so", "bin", "lnk", "pif", "reg",
    )

    /**
     * True when the extension says one thing and the bytes say another, in a way that matters.
     * Unknown content or no extension is not called a mismatch.
     */
    fun extensionMismatch(fileName: String, kind: FileKind): Boolean {
        val ext = extensionOf(fileName)
        if (ext.isEmpty()) return false
        if (kind == FileKind.UNKNOWN || kind == FileKind.EMPTY || kind == FileKind.TEXT || kind == FileKind.SCRIPT) {
            // A script with a shebang saved as .sh/.py is normal; a shebang inside a .pdf is not.
            return kind == FileKind.SCRIPT && ext in HARMLESS_LOOKING_EXT
        }
        val ok = EXT_FOR_KIND[kind] ?: return false
        if (ext in ok) return false
        // Text-ish extensions for HTML are fine.
        if (kind == FileKind.HTML && ext in setOf("txt", "xml")) return false
        return true
    }

    private val SAFE_COMPOUND = setOf("tar.gz", "tar.bz2", "tar.xz", "tar.zst")

    /**
     * Double extension trick, e.g. "invoice.pdf.exe" or "photo.jpg.apk".
     * Returns the disguised pair like "pdf.exe", or null.
     */
    fun doubleExtension(fileName: String): String? {
        val base = fileName.substringAfterLast('/').lowercase(Locale.ROOT).trim()
        val parts = base.split('.').filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        val last = parts.last()
        val prev = parts[parts.size - 2]
        if ("$prev.$last" in SAFE_COMPOUND) return null
        if (last in EXECUTABLE_EXT && (prev in HARMLESS_LOOKING_EXT || prev in setOf("zip", "rar", "7z"))) return "$prev.$last"
        // Spaces between the extensions: "invoice.pdf   .exe" — split keeps them; also check trimmed.
        return null
    }

    /** Streams [input] fully and returns lowercase hex SHA-256 and the byte count. */
    fun sha256(input: InputStream): Pair<String, Long> {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
            total += n
        }
        return hex(md.digest()) to total
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { String.format(Locale.ROOT, "%02x", it) }
}
