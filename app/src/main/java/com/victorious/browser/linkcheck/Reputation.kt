package com.victorious.browser.linkcheck

import org.json.JSONArray
import org.json.JSONObject

/**
 * Free reputation lookups. PhishTank's check endpoint answers without a key (low rate
 * limit). URLhaus needs a free abuse.ch Auth-Key, Google Safe Browsing and VirusTotal
 * need the user's own API key; none are bundled. Request building and response reading
 * are pure and unit-tested; the HTTP calls live in [LinkCheckNet].
 */
object Reputation {
    enum class Status { LISTED, SUSPECTED, NOT_LISTED, UNKNOWN, SKIPPED }

    data class Result(val source: String, val status: Status, val detail: String)

    const val PHISHTANK_ENDPOINT = "https://checkurl.phishtank.com/checkurl/"
    const val PHISHTANK_UA = "phishtank/victorious-browser"
    const val GSB_ENDPOINT = "https://safebrowsing.googleapis.com/v4/threatMatches:find"

    fun phishTankForm(url: String): String =
        "url=" + java.net.URLEncoder.encode(url, "UTF-8") + "&format=json"

    /** PhishTank: in_database + verified + valid = confirmed phish; in_database only = reported. */
    fun interpretPhishTank(status: Int?, body: String): Result {
        if (status == 509 || status == 429) return Result("PhishTank", Status.UNKNOWN, "Rate limited, try again later")
        if (status == null || status !in 200..299) return Result("PhishTank", Status.UNKNOWN, "No answer (HTTP ${status ?: "-"})")
        return runCatching {
            val r = JSONObject(body).getJSONObject("results")
            val inDb = r.optBoolean("in_database", false)
            val verified = r.optBoolean("verified", false)
            val valid = r.optBoolean("valid", false)
            when {
                inDb && verified && valid -> Result("PhishTank", Status.LISTED, "Confirmed phishing site (report ${r.optString("phish_id")})")
                inDb && !verified -> Result("PhishTank", Status.SUSPECTED, "Reported, not yet confirmed by the community")
                inDb -> Result("PhishTank", Status.NOT_LISTED, "Was reported before; no longer marked as phishing")
                else -> Result("PhishTank", Status.NOT_LISTED, "Not in PhishTank")
            }
        }.getOrElse { Result("PhishTank", Status.UNKNOWN, "Unreadable answer") }
    }

    fun gsbRequestBody(url: String): String = JSONObject()
        .put("client", JSONObject().put("clientId", "victorious-browser").put("clientVersion", "0.2"))
        .put(
            "threatInfo",
            JSONObject()
                .put("threatTypes", JSONArray(listOf("MALWARE", "SOCIAL_ENGINEERING", "UNWANTED_SOFTWARE", "POTENTIALLY_HARMFUL_APPLICATION")))
                .put("platformTypes", JSONArray(listOf("ANY_PLATFORM")))
                .put("threatEntryTypes", JSONArray(listOf("URL")))
                .put("threatEntries", JSONArray().put(JSONObject().put("url", url))),
        ).toString()

    fun interpretGsb(status: Int?, body: String): Result {
        if (status == 400 || status == 403) return Result("Google Safe Browsing", Status.UNKNOWN, "API key rejected (HTTP $status)")
        if (status == null || status !in 200..299) return Result("Google Safe Browsing", Status.UNKNOWN, "No answer (HTTP ${status ?: "-"})")
        return runCatching {
            val matches = JSONObject(body.ifBlank { "{}" }).optJSONArray("matches")
            if (matches == null || matches.length() == 0) {
                Result("Google Safe Browsing", Status.NOT_LISTED, "Not on Google's lists")
            } else {
                val types = (0 until matches.length()).mapNotNull { matches.optJSONObject(it)?.optString("threatType") }.distinct()
                Result("Google Safe Browsing", Status.LISTED, "Flagged: " + types.joinToString { it.lowercase().replace('_', ' ') })
            }
        }.getOrElse { Result("Google Safe Browsing", Status.UNKNOWN, "Unreadable answer") }
    }

    /** Maps the existing URL-tools scanner verdicts (URLhaus / VirusTotal) onto this shape. */
    fun fromScanVerdict(source: String, malicious: Boolean?, detail: String): Result = Result(
        source,
        when (malicious) { true -> Status.LISTED; false -> Status.NOT_LISTED; null -> Status.UNKNOWN },
        detail,
    )

    fun findings(results: List<Result>): List<Finding> = results.mapNotNull { r ->
        when (r.status) {
            Status.LISTED -> Finding("rep_" + r.source.lowercase().filter { it.isLetter() }, Severity.CRITICAL, "Listed by ${r.source}", r.detail, FindingGroup.REPUTATION)
            Status.SUSPECTED -> Finding("rep_" + r.source.lowercase().filter { it.isLetter() }, Severity.LOW, "Reported to ${r.source}", r.detail, FindingGroup.REPUTATION)
            else -> null
        }
    }
}
