package com.victorious.browser.filescan

import org.json.JSONObject

/** Outcome of one online hash lookup. */
enum class LookupStatus {
    /** The service knows this file as malware. */
    KNOWN_MALWARE,
    /** Looked up; the service does not know this file. Not proof it is safe. */
    NOT_LISTED,
    /** Looked up; VirusTotal scanners disagree or only a few flag it. */
    SUSPICIOUS,
    /** Looked up; VirusTotal scanners mostly say harmless. */
    CLEAN,
    /** No key saved, so the lookup was skipped. */
    NO_KEY,
    /** Turned off in settings, or skipped for a private-tab download. */
    SKIPPED,
    /** Network or service problem. */
    FAILED,
}

data class LookupResult(
    val source: String,
    val status: LookupStatus,
    val detail: String,
)

/** Pure parsers for the two hash-lookup responses. No network here. */
object HashLookupParser {
    const val MALWAREBAZAAR = "MalwareBazaar (abuse.ch)"
    const val VIRUSTOTAL = "VirusTotal"

    fun isSha256(hash: String): Boolean = hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    /**
     * MalwareBazaar `query=get_info` answer. Seen live without a key: HTTP 401 `{"error": "Unauthorized"}`;
     * with a wrong key: HTTP 403 `{"query_status": "unknown_auth_key"}`.
     */
    fun parseMalwareBazaar(httpStatus: Int?, body: String?): LookupResult {
        val src = MALWAREBAZAAR
        if (body.isNullOrBlank()) return LookupResult(src, LookupStatus.FAILED, "Couldn't check online")
        return try {
            val json = JSONObject(body)
            if (json.has("error")) return LookupResult(src, LookupStatus.FAILED, "abuse.ch Auth-Key missing or rejected")
            when (val s = json.optString("query_status")) {
                "ok" -> {
                    val first = json.optJSONArray("data")?.optJSONObject(0)
                    val family = first?.optString("signature").orEmpty().takeIf { it.isNotBlank() && it != "null" }
                    val type = first?.optString("file_type").orEmpty().takeIf { it.isNotBlank() && it != "null" }
                    val seen = first?.optString("first_seen").orEmpty().takeIf { it.isNotBlank() && it != "null" }
                    val bits = listOfNotNull(
                        family?.let { "family $it" },
                        type?.let { "type $it" },
                        seen?.let { "first seen $it" },
                    )
                    LookupResult(src, LookupStatus.KNOWN_MALWARE, "Listed as malware" + if (bits.isEmpty()) "" else " (" + bits.joinToString(", ") + ")")
                }
                "hash_not_found" -> LookupResult(src, LookupStatus.NOT_LISTED, "Not in the MalwareBazaar malware list")
                "unknown_auth_key", "no_auth_key", "missing_auth_key" ->
                    LookupResult(src, LookupStatus.FAILED, "abuse.ch Auth-Key rejected — check the key in Downloads")
                "illegal_hash", "no_hash_provided" -> LookupResult(src, LookupStatus.FAILED, "The service rejected the fingerprint")
                else -> LookupResult(src, LookupStatus.FAILED, "Lookup inconclusive" + if (s.isBlank()) " (HTTP ${httpStatus ?: "-"})" else ": $s")
            }
        } catch (_: Exception) {
            LookupResult(src, LookupStatus.FAILED, if (httpStatus == 401 || httpStatus == 403) "abuse.ch Auth-Key missing or rejected" else "Unreadable answer")
        }
    }

    /** VirusTotal v3 `GET /files/{sha256}`. 404 means VirusTotal has never seen the file. */
    fun parseVirusTotalFile(httpStatus: Int?, body: String?): LookupResult {
        val src = VIRUSTOTAL
        if (httpStatus == 404) return LookupResult(src, LookupStatus.NOT_LISTED, "VirusTotal has never seen this file")
        if (httpStatus == 401 || httpStatus == 403) return LookupResult(src, LookupStatus.FAILED, "VirusTotal key rejected — check the key in Check link")
        if (httpStatus == 429) return LookupResult(src, LookupStatus.FAILED, "VirusTotal rate limit reached — try later")
        if (httpStatus == null || httpStatus !in 200..299 || body.isNullOrBlank()) {
            return LookupResult(src, LookupStatus.FAILED, "Couldn't check online" + (httpStatus?.let { " (HTTP $it)" } ?: ""))
        }
        return try {
            val attrs = JSONObject(body).getJSONObject("data").getJSONObject("attributes")
            val stats = attrs.getJSONObject("last_analysis_stats")
            val malicious = stats.optInt("malicious", 0)
            val suspicious = stats.optInt("suspicious", 0)
            val harmless = stats.optInt("harmless", 0)
            val undetected = stats.optInt("undetected", 0)
            val total = malicious + suspicious + harmless + undetected
            val label = attrs.optJSONObject("popular_threat_classification")?.optString("suggested_threat_label").orEmpty()
            val counts = "$malicious of $total scanners flag it as malicious" + (if (suspicious > 0) ", $suspicious as suspicious" else "") +
                (if (label.isNotBlank()) " ($label)" else "")
            when {
                malicious >= 3 -> LookupResult(src, LookupStatus.KNOWN_MALWARE, counts)
                malicious >= 1 || suspicious >= 1 -> LookupResult(src, LookupStatus.SUSPICIOUS, counts)
                else -> LookupResult(src, LookupStatus.CLEAN, "0 of $total scanners flag it")
            }
        } catch (_: Exception) {
            LookupResult(src, LookupStatus.FAILED, "Unreadable answer")
        }
    }
}
