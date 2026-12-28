package com.victorious.browser.filescan

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.victorious.browser.urltools.VirusTotalSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream

/** A finished scan, kept so the Downloads list can show the last verdict. */
data class StoredScan(
    val key: String,
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long,
    val verdict: Verdict,
    val summary: String,
    val findings: List<Finding>,
    val apk: ApkDetails?,
    val scannedAt: Long,
    val deleted: Boolean = false,
    /** DownloadManager id when the file came from the browser's downloads list. */
    val downloadId: Long? = null,
    val fileUri: String? = null,
)

/** Runs file scans: local checks always, online hash lookups only when allowed. */
class DownloadScanner private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("download_scan_results", Context.MODE_PRIVATE)

    fun interface Opener {
        fun open(): InputStream?
    }

    /** Where a finished browser download can be read from. */
    fun downloadUri(downloadId: Long): Uri? {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return null
        runCatching { dm.getUriForDownloadedFile(downloadId) }.getOrNull()?.let { return it }
        return runCatching {
            dm.query(DownloadManager.Query().setFilterById(downloadId)).use { c ->
                if (!c.moveToFirst()) return null
                val idx = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                if (idx < 0) null else c.getString(idx)?.let { Uri.parse(it) }
            }
        }.getOrNull()
    }

    fun displayName(uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment ?: "file"
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    private fun openerFor(uri: Uri): Opener = Opener {
        if (uri.scheme == "file") uri.path?.let { File(it).inputStream() } else context.contentResolver.openInputStream(uri)
    }

    /**
     * Scans the file at [uri]. [allowOnline] false means local checks only (e.g. automatic scan
     * of a private-tab download, or online lookups turned off).
     */
    suspend fun scan(uri: Uri, fileName: String, allowOnline: Boolean, onlineOffReason: String? = null): Pair<LocalReport, ScanResult> =
        withContext(Dispatchers.IO) {
            val opener = openerFor(uri)
            val head = ByteArray(FileSniffer.HEAD_BYTES)
            var headLen = 0
            val (sha, size) = (opener.open() ?: throw java.io.IOException("Couldn't open the file")).use { s ->
                while (headLen < head.size) {
                    val n = s.read(head, headLen, head.size - headLen)
                    if (n < 0) break
                    headLen += n
                }
                FileSniffer.sha256(java.io.SequenceInputStream(head.copyOf(headLen).inputStream(), s))
            }
            val headBytes = head.copyOf(headLen)
            var kind = FileSniffer.sniff(headBytes)
            var zip: ZipInspection? = null
            if (kind == FileKind.ZIP) {
                zip = opener.open()?.use { ZipInspector.inspect(it) }
                if (zip != null) kind = FileSniffer.sniff(headBytes, zip.entryNames)
            }
            val apk = if (kind == FileKind.APK) ApkInspector.inspect(context) { opener.open() } else null
            val local = ScanAnalysis.localFindings(fileName, kind, zip, apk)
            val report = LocalReport(fileName, size, sha, kind, local, apk, zip)

            val lookups = ArrayList<LookupResult>()
            var note: String? = onlineOffReason
            val settings = DownloadScanSettings.get(context)
            if (allowOnline && settings.onlineLookups.value) {
                val mbKey = settings.abuseChKey()
                val vtKey = VirusTotalSettings.get(context).apiKey.value
                if (mbKey.isBlank() && vtKey.isBlank()) {
                    note = "Online checks are on, but no abuse.ch or VirusTotal key is saved, so only local checks ran."
                } else {
                    if (mbKey.isNotBlank()) lookups.add(HashLookupNet.malwareBazaar(sha, mbKey))
                    if (vtKey.isNotBlank()) lookups.add(HashLookupNet.virusTotal(sha, vtKey))
                }
            } else if (note == null) {
                note = "Online fingerprint checks are off (turn them on in Downloads)."
            }
            report to ScanAnalysis.aggregate(local, lookups, note)
        }

    // ── Stored results ──

    @Synchronized
    fun save(scan: StoredScan) {
        val all = loadAll().filterNot { it.key == scan.key }
        val next = (listOf(scan) + all).take(MAX_STORED)
        prefs.edit().putString(K_RESULTS, encode(next)).apply()
        _version.value = _version.value + 1
    }

    @Synchronized
    fun loadAll(): List<StoredScan> = decode(prefs.getString(K_RESULTS, null))

    fun find(key: String): StoredScan? = loadAll().firstOrNull { it.key == key }

    @Synchronized
    fun markDeleted(key: String) {
        val next = loadAll().map { if (it.key == key) it.copy(deleted = true) else it }
        prefs.edit().putString(K_RESULTS, encode(next)).apply()
        _version.value = _version.value + 1
    }

    // ── Private-tab downloads (so automatic online lookups skip them) ──

    @Synchronized
    fun markPrivateDownload(id: Long) {
        val set = prefs.getStringSet(K_PRIVATE, emptySet())!!.toMutableSet()
        set.add(id.toString())
        prefs.edit().putStringSet(K_PRIVATE, set.toList().takeLast(500).toSet()).apply()
    }

    fun isPrivateDownload(id: Long): Boolean = prefs.getStringSet(K_PRIVATE, emptySet())!!.contains(id.toString())

    companion object {
        private const val K_RESULTS = "results_json"
        private const val K_PRIVATE = "private_download_ids"
        private const val MAX_STORED = 200
        val version = kotlinx.coroutines.flow.MutableStateFlow(0)
        private val _version get() = version

        @Volatile private var instance: DownloadScanner? = null
        fun get(context: Context): DownloadScanner =
            instance ?: synchronized(this) { instance ?: DownloadScanner(context.applicationContext).also { instance = it } }

        fun downloadKey(id: Long) = "dl:$id"

        internal fun encode(list: List<StoredScan>): String {
            val arr = JSONArray()
            list.forEach { s ->
                val f = JSONArray()
                s.findings.forEach { f.put(JSONObject().put("s", it.source).put("t", it.text).put("v", it.severity.name)) }
                val o = JSONObject().put("k", s.key).put("n", s.fileName).put("h", s.sha256).put("z", s.sizeBytes)
                    .put("v", s.verdict.name).put("m", s.summary).put("f", f).put("t", s.scannedAt).put("d", s.deleted)
                s.downloadId?.let { o.put("dl", it) }
                s.fileUri?.let { o.put("u", it) }
                s.apk?.let { a ->
                    val perms = JSONArray()
                    a.permissions.forEach { perms.put(JSONObject().put("n", it.name).put("d", it.dangerous)) }
                    o.put("apk", JSONObject().put("p", a.packageName ?: JSONObject.NULL).put("vn", a.versionName ?: JSONObject.NULL)
                        .put("vc", a.versionCode ?: JSONObject.NULL).put("perms", perms).put("sig", JSONArray(a.signerSha256))
                        .put("e", a.error ?: JSONObject.NULL))
                }
                arr.put(o)
            }
            return arr.toString()
        }

        internal fun decode(raw: String?): List<StoredScan> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val f = o.optJSONArray("f") ?: JSONArray()
                        val findings = buildList {
                            for (j in 0 until f.length()) {
                                val x = f.optJSONObject(j) ?: continue
                                add(Finding(x.optString("s"), x.optString("t"), runCatching { Severity.valueOf(x.optString("v")) }.getOrDefault(Severity.INFO)))
                            }
                        }
                        val apk = o.optJSONObject("apk")?.let { a ->
                            val p = a.optJSONArray("perms") ?: JSONArray()
                            val perms = buildList {
                                for (j in 0 until p.length()) {
                                    val x = p.optJSONObject(j) ?: continue
                                    add(ApkPermission(x.optString("n"), x.optBoolean("d")))
                                }
                            }
                            val sig = a.optJSONArray("sig") ?: JSONArray()
                            ApkDetails(
                                a.optString("p").takeIf { !a.isNull("p") },
                                a.optString("vn").takeIf { !a.isNull("vn") },
                                if (a.isNull("vc")) null else a.optLong("vc"),
                                perms,
                                (0 until sig.length()).map { sig.optString(it) },
                                a.optString("e").takeIf { !a.isNull("e") },
                            )
                        }
                        add(
                            StoredScan(
                                key = o.getString("k"), fileName = o.optString("n"), sha256 = o.optString("h"),
                                sizeBytes = o.optLong("z"), verdict = runCatching { Verdict.valueOf(o.optString("v")) }.getOrDefault(Verdict.UNKNOWN),
                                summary = o.optString("m"), findings = findings, apk = apk, scannedAt = o.optLong("t"),
                                deleted = o.optBoolean("d"), downloadId = if (o.has("dl")) o.optLong("dl") else null,
                                fileUri = o.optString("u").takeIf { it.isNotBlank() },
                            ),
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
