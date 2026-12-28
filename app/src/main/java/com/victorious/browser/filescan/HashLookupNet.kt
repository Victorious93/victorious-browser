package com.victorious.browser.filescan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Online hash lookups. Only the SHA-256 fingerprint is sent, never the file.
 * Keys go only in request headers to the service that issued them, and are never logged.
 * Any network problem becomes a FAILED result ("Couldn't check online"), never a crash.
 */
object HashLookupNet {
    private const val MB_ENDPOINT = "https://mb-api.abuse.ch/api/v1/"
    private const val VT_FILE_ENDPOINT = "https://www.virustotal.com/api/v3/files/"
    private const val TIMEOUT_MS = 8_000
    private const val MAX_BODY = 512 * 1024

    private data class Resp(val code: Int, val body: String)

    private fun readLimited(c: HttpURLConnection, ok: Boolean): String {
        val stream = (if (ok) c.inputStream else c.errorStream) ?: return ""
        return stream.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (out.size() < MAX_BODY) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
            out.toString("UTF-8")
        }
    }

    suspend fun malwareBazaar(sha256: String, authKey: String): LookupResult = withContext(Dispatchers.IO) {
        val src = HashLookupParser.MALWAREBAZAAR
        if (authKey.isBlank()) return@withContext LookupResult(src, LookupStatus.NO_KEY, "Needs your free abuse.ch Auth-Key (add it in Downloads)")
        if (!HashLookupParser.isSha256(sha256)) return@withContext LookupResult(src, LookupStatus.FAILED, "Bad fingerprint")
        try {
            val c = URL(MB_ENDPOINT).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.setRequestProperty("Auth-Key", authKey)
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val body = "query=get_info&hash=" + URLEncoder.encode(sha256.lowercase(), "UTF-8")
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            val resp = Resp(code, readLimited(c, code in 200..299))
            c.disconnect()
            HashLookupParser.parseMalwareBazaar(resp.code, resp.body)
        } catch (_: Exception) {
            LookupResult(src, LookupStatus.FAILED, "Couldn't check online")
        }
    }

    suspend fun virusTotal(sha256: String, apiKey: String): LookupResult = withContext(Dispatchers.IO) {
        val src = HashLookupParser.VIRUSTOTAL
        if (apiKey.isBlank()) return@withContext LookupResult(src, LookupStatus.NO_KEY, "Needs your own VirusTotal key (add it in Check link)")
        if (!HashLookupParser.isSha256(sha256)) return@withContext LookupResult(src, LookupStatus.FAILED, "Bad fingerprint")
        try {
            val c = URL(VT_FILE_ENDPOINT + sha256.lowercase()).openConnection() as HttpURLConnection
            c.requestMethod = "GET"
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.setRequestProperty("x-apikey", apiKey)
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            val body = readLimited(c, code in 200..299)
            c.disconnect()
            HashLookupParser.parseVirusTotalFile(code, body)
        } catch (_: Exception) {
            LookupResult(src, LookupStatus.FAILED, "Couldn't check online")
        }
    }
}
