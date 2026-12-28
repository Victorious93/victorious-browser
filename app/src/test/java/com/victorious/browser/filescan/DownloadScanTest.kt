package com.victorious.browser.filescan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DownloadScanTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun s(t: String) = t.toByteArray(Charsets.ISO_8859_1)

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            entries.forEach { (n, b) ->
                z.putNextEntry(ZipEntry(n))
                z.write(b)
                z.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    private val pe = bytes(0x4D, 0x5A, 0x90, 0x00) + ByteArray(60)
    private val elf = bytes(0x7F, 0x45, 0x4C, 0x46, 2, 1, 1) + ByteArray(20)
    private val dex = s("dex\n035\u0000") + ByteArray(20)

    @Test fun sniffsCommonTypes() {
        assertEquals(FileKind.PDF, FileSniffer.sniff(s("%PDF-1.7\n")))
        assertEquals(FileKind.PE, FileSniffer.sniff(pe))
        assertEquals(FileKind.ELF, FileSniffer.sniff(elf))
        assertEquals(FileKind.DEX, FileSniffer.sniff(dex))
        assertEquals(FileKind.ZIP, FileSniffer.sniff(zip(mapOf("a.txt" to s("hi")))))
        assertEquals(FileKind.PNG, FileSniffer.sniff(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
        assertEquals(FileKind.SCRIPT, FileSniffer.sniff(s("#!/bin/sh\necho hi\n")))
        assertEquals(FileKind.RAR, FileSniffer.sniff(s("Rar!\u001A\u0007\u0000")))
        assertEquals(FileKind.EMPTY, FileSniffer.sniff(ByteArray(0)))
        assertEquals(FileKind.HTML, FileSniffer.sniff(s("<!DOCTYPE html><html>")))
    }

    @Test fun zipNamesTellApkAndJarApart() {
        val apk = zip(mapOf("AndroidManifest.xml" to bytes(3, 0, 8, 0), "classes.dex" to dex))
        val head = apk.copyOf(16)
        assertEquals(FileKind.ZIP, FileSniffer.sniff(head))
        assertEquals(FileKind.APK, FileSniffer.sniff(head, ZipInspector.inspect(apk.inputStream()).entryNames))
        val jar = zip(mapOf("META-INF/MANIFEST.MF" to s("Manifest-Version: 1.0"), "A.class" to bytes(0xCA, 0xFE, 0xBA, 0xBE)))
        assertEquals(FileKind.JAR, FileSniffer.sniff(jar.copyOf(16), ZipInspector.inspect(jar.inputStream()).entryNames))
    }

    @Test fun extensionMismatchDetected() {
        assertTrue(FileSniffer.extensionMismatch("invoice.pdf", FileKind.PE))
        assertTrue(FileSniffer.extensionMismatch("invoice.pdf", FileKind.APK))
        assertTrue(FileSniffer.extensionMismatch("photo.jpg", FileKind.ELF))
        assertTrue(FileSniffer.extensionMismatch("readme.pdf", FileKind.SCRIPT))
        assertFalse(FileSniffer.extensionMismatch("report.pdf", FileKind.PDF))
        assertFalse(FileSniffer.extensionMismatch("app.apk", FileKind.APK))
        assertFalse(FileSniffer.extensionMismatch("docs.docx", FileKind.ZIP))
        assertFalse(FileSniffer.extensionMismatch("photo.JPG", FileKind.JPEG))
        assertFalse(FileSniffer.extensionMismatch("noext", FileKind.PE))
        assertFalse(FileSniffer.extensionMismatch("notes.txt", FileKind.TEXT))
    }

    @Test fun doubleExtensionsDetected() {
        assertEquals("pdf.exe", FileSniffer.doubleExtension("invoice.pdf.exe"))
        assertEquals("jpg.apk", FileSniffer.doubleExtension("photo.jpg.apk"))
        assertEquals("pdf.js", FileSniffer.doubleExtension("statement.PDF.JS"))
        assertNull(FileSniffer.doubleExtension("archive.tar.gz"))
        assertNull(FileSniffer.doubleExtension("report.pdf"))
        assertNull(FileSniffer.doubleExtension("my.backup.zip"))
    }

    @Test fun disguisedPdfIsSuspiciousWithDanger() {
        val f = ScanAnalysis.localFindings("invoice.pdf", FileKind.APK, null, null)
        assertTrue(f.any { it.severity == Severity.DANGER && it.text.contains("may be disguised") })
        assertEquals(Verdict.SUSPICIOUS, ScanAnalysis.aggregate(f, emptyList()).verdict)
    }

    @Test fun zipInspectionFindsRiskyEntriesAndNestedApk() {
        val nestedApk = zip(mapOf("AndroidManifest.xml" to bytes(3, 0), "classes.dex" to dex))
        val z = zip(
            mapOf(
                "readme.txt" to s("hello"),
                "tools/run.exe" to pe,
                "inner.apk" to nestedApk,
                "invoice.pdf.scr" to s("x"),
            ),
        )
        val r = ZipInspector.inspect(z.inputStream())
        assertFalse(r.capped)
        assertNull(r.error)
        assertEquals(4, r.entryNames.size)
        assertTrue(r.riskyEntries.any { it.name == "tools/run.exe" && it.kind == FileKind.PE })
        assertTrue(r.riskyEntries.any { it.name == "inner.apk" && it.kind == FileKind.APK })
        assertTrue(r.riskyEntries.any { it.reason.contains("double extension") })
        assertFalse(r.riskyEntries.any { it.name == "readme.txt" })
    }

    @Test fun zipEntryCapsStopInspection() {
        val entries = (1..50).associate { "f$it.txt" to s("data $it") }
        val r = ZipInspector.inspect(zip(entries).inputStream(), maxEntries = 10)
        assertTrue(r.capped)
        assertTrue(r.entriesSeen <= 10)
    }

    @Test fun zipBombByteCapStopsInspection() {
        // 8 MB of zeros compresses to a few KB; the decompressed-byte cap must stop reading.
        val bomb = zip(mapOf("zeros.bin" to ByteArray(8 * 1024 * 1024), "b.txt" to s("b")))
        assertTrue(bomb.size < 64 * 1024)
        val r = ZipInspector.inspect(bomb.inputStream(), maxTotalBytes = 1024 * 1024, maxEntryBytes = 512 * 1024)
        assertTrue(r.capped)
        val f = ScanAnalysis.localFindings("bomb.zip", FileKind.ZIP, r, null)
        assertTrue(f.any { it.text.contains("zip bomb") })
    }

    @Test fun cleanZipHasNoRiskyEntries() {
        val r = ZipInspector.inspect(zip(mapOf("a.txt" to s("a"), "img/p.png" to bytes(0x89, 0x50, 0x4E, 0x47))).inputStream())
        assertTrue(r.riskyEntries.isEmpty())
        val f = ScanAnalysis.localFindings("a.zip", FileKind.ZIP, r, null)
        assertEquals(Verdict.UNKNOWN, ScanAnalysis.aggregate(f, emptyList()).verdict)
    }

    @Test fun corruptZipDoesNotCrash() {
        val r = ZipInspector.inspect(bytes(0x50, 0x4B, 0x03, 0x04, 1, 2, 3).inputStream())
        assertNotNull(r)
    }

    @Test fun verdictAggregation() {
        val plain = ScanAnalysis.localFindings("report.pdf", FileKind.PDF, null, null)
        assertEquals(Verdict.UNKNOWN, ScanAnalysis.aggregate(plain, emptyList()).verdict)
        val notListed = LookupResult("MalwareBazaar (abuse.ch)", LookupStatus.NOT_LISTED, "Not in list")
        assertEquals(Verdict.CLEAN, ScanAnalysis.aggregate(plain, listOf(notListed)).verdict)
        val vtClean = LookupResult("VirusTotal", LookupStatus.CLEAN, "0 of 70")
        assertEquals(Verdict.CLEAN, ScanAnalysis.aggregate(plain, listOf(vtClean)).verdict)
        val known = LookupResult("VirusTotal", LookupStatus.KNOWN_MALWARE, "60 of 70")
        assertEquals(Verdict.KNOWN_MALWARE, ScanAnalysis.aggregate(plain, listOf(notListed, known)).verdict)
        val apk = ScanAnalysis.localFindings("app.apk", FileKind.APK, null, null)
        assertEquals(Verdict.SUSPICIOUS, ScanAnalysis.aggregate(apk, listOf(vtClean)).verdict)
        val susp = LookupResult("VirusTotal", LookupStatus.SUSPICIOUS, "1 of 70")
        assertEquals(Verdict.SUSPICIOUS, ScanAnalysis.aggregate(plain, listOf(susp)).verdict)
        val failed = LookupResult("VirusTotal", LookupStatus.FAILED, "Couldn't check online")
        assertEquals(Verdict.UNKNOWN, ScanAnalysis.aggregate(plain, listOf(failed)).verdict)
        val res = ScanAnalysis.aggregate(plain, listOf(known))
        assertTrue(res.findings.any { it.source == "VirusTotal" && it.severity == Severity.DANGER })
    }

    @Test fun malwareBazaarParsing() {
        val ok = """{"query_status":"ok","data":[{"sha256_hash":"ab","file_name":"x.exe","signature":"AgentTesla","file_type":"exe","first_seen":"2024-01-02 03:04:05"}]}"""
        val r = HashLookupParser.parseMalwareBazaar(200, ok)
        assertEquals(LookupStatus.KNOWN_MALWARE, r.status)
        assertTrue(r.detail.contains("AgentTesla"))
        assertEquals(LookupStatus.NOT_LISTED, HashLookupParser.parseMalwareBazaar(200, """{"query_status":"hash_not_found"}""").status)
        assertEquals(LookupStatus.FAILED, HashLookupParser.parseMalwareBazaar(401, """{"error": "Unauthorized"}""").status)
        assertEquals(LookupStatus.FAILED, HashLookupParser.parseMalwareBazaar(403, """{"query_status": "unknown_auth_key"}""").status)
        assertEquals(LookupStatus.FAILED, HashLookupParser.parseMalwareBazaar(200, "not json").status)
        assertEquals(LookupStatus.FAILED, HashLookupParser.parseMalwareBazaar(null, null).status)
    }

    @Test fun virusTotalParsing() {
        fun body(m: Int, s: Int, h: Int, u: Int) =
            """{"data":{"attributes":{"last_analysis_stats":{"malicious":$m,"suspicious":$s,"harmless":$h,"undetected":$u},"popular_threat_classification":{"suggested_threat_label":"trojan.agent"}}}}"""
        val bad = HashLookupParser.parseVirusTotalFile(200, body(45, 1, 0, 20))
        assertEquals(LookupStatus.KNOWN_MALWARE, bad.status)
        assertTrue(bad.detail.contains("45 of 66"))
        assertTrue(bad.detail.contains("trojan.agent"))
        assertEquals(LookupStatus.SUSPICIOUS, HashLookupParser.parseVirusTotalFile(200, body(1, 0, 0, 60)).status)
        assertEquals(LookupStatus.CLEAN, HashLookupParser.parseVirusTotalFile(200, body(0, 0, 60, 10)).status)
        assertEquals(LookupStatus.NOT_LISTED, HashLookupParser.parseVirusTotalFile(404, """{"error":{"code":"NotFoundError"}}""").status)
        assertEquals(LookupStatus.FAILED, HashLookupParser.parseVirusTotalFile(401, """{"error":{"code":"AuthenticationRequiredError"}}""").status)
        assertEquals(LookupStatus.FAILED, HashLookupParser.parseVirusTotalFile(429, "").status)
        assertEquals(LookupStatus.FAILED, HashLookupParser.parseVirusTotalFile(200, "{}").status)
    }

    @Test fun sha256KnownValue() {
        val (h, n) = FileSniffer.sha256("abc".byteInputStream())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", h)
        assertEquals(3L, n)
        assertTrue(HashLookupParser.isSha256(h))
        assertFalse(HashLookupParser.isSha256("xyz"))
    }

    @Test fun storedScanRoundTrip() {
        val scan = StoredScan(
            key = "dl:5", fileName = "app.apk", sha256 = "ab".repeat(32), sizeBytes = 12,
            verdict = Verdict.SUSPICIOUS, summary = "risky", findings = listOf(Finding("Local check", "apk", Severity.WARN)),
            apk = ApkDetails("com.example", "1.0", 3, listOf(ApkPermission("android.permission.CAMERA", true)), listOf("ff")),
            scannedAt = 99, downloadId = 5, fileUri = "content://downloads/5",
        )
        val back = DownloadScanner.decode(DownloadScanner.encode(listOf(scan)))
        assertEquals(listOf(scan), back)
        assertTrue(DownloadScanner.decode("garbage").isEmpty())
    }
}
