package com.victorious.browser.lookup

/**
 * Offline phone-number lookup. Builds on the Deep Research hub's libphonenumber helper
 * (Apache-2.0, already bundled) and adds NANP (US/Canada) area-code notes: toll-free,
 * premium-rate, fictional 555, and special-use codes. No network.
 */
object PhoneLookup {

    data class Info(
        val input: String,
        val valid: Boolean,
        val possible: Boolean,
        val countryCallingCode: Int,
        val regionCode: String?,
        val countryName: String?,
        val location: String?,
        val carrierHint: String?,
        val lineType: String,
        val timeZones: List<String>,
        val e164: String,
        val international: String,
        val national: String,
        val nanp: NanpInfo?,
        val notes: List<String>,
    )

    data class NanpInfo(
        val areaCode: String,
        val exchange: String,
        val kind: String,
        val tollFree: Boolean,
        val premium: Boolean,
        val fictional: Boolean,
    )

    sealed interface Outcome {
        data class Ok(val info: Info) : Outcome
        data class Error(val message: String) : Outcome
    }

    val TOLL_FREE = setOf("800", "888", "877", "866", "855", "844", "833")
    val PREMIUM = setOf("900")

    /** Non-geographic / special-use NANP area codes. */
    val SPECIAL: Map<String, String> = buildMap {
        listOf("500", "521", "522", "523", "524", "525", "526", "527", "528", "529", "533", "544", "566", "577", "588")
            .forEach { put(it, "Personal communications services") }
        put("600", "Canadian special services")
        put("622", "Canadian non-geographic services")
        put("700", "Carrier-specific services")
        put("710", "US government")
    }

    private val EXT = Regex("""(?i)\s*(?:ext|extn|extension|x)\.?\s*(\d+)\s*$""")

    /** Removes a trailing extension ("ext 9", "x123") and common labels. */
    fun clean(raw: String): String =
        raw.trim()
            .replace(Regex("""(?i)^(?:tel:|call|phone|mobile|cell|fax)\s*:?\s*"""), "")
            .replace(EXT, "")
            .trim()

    fun extension(raw: String): String? = EXT.find(raw.trim())?.groupValues?.get(1)

    /** NANP details for a +1 number in E.164 form (+1, then area code, exchange, line). */
    fun nanp(e164: String): NanpInfo? {
        val d = e164.removePrefix("+")
        if (!e164.startsWith("+1") || d.length != 11 || !d.all { it.isDigit() }) return null
        val npa = d.substring(1, 4)
        val nxx = d.substring(4, 7)
        val line = d.substring(7)
        val toll = npa in TOLL_FREE
        val prem = npa in PREMIUM
        val fictional = nxx == "555" && line in "0100".."0199"
        val kind = when {
            toll -> "Toll-free"
            prem -> "Premium rate (900)"
            npa in SPECIAL -> SPECIAL.getValue(npa)
            nxx == "555" -> "555 exchange (often fictional or directory assistance)"
            npa[0] in '2'..'9' -> "Geographic area code"
            else -> "Non-geographic"
        }
        return NanpInfo(npa, nxx, kind, toll, prem, fictional)
    }

    fun analyze(raw: String, defaultRegion: String = "US"): Outcome {
        val cleaned = clean(raw)
        val digitCount = cleaned.count { it.isDigit() }
        if (digitCount < 3) return Outcome.Error("Not enough digits for a phone number")
        if (digitCount > 15) return Outcome.Error("Too many digits for a phone number (max 15)")
        return when (val o = com.victorious.browser.osint.research.PhoneLookup.analyze(cleaned, defaultRegion)) {
            is com.victorious.browser.osint.research.PhoneLookup.Outcome.Error -> Outcome.Error(o.message)
            is com.victorious.browser.osint.research.PhoneLookup.Outcome.Ok -> {
                val r = o.result
                val n = nanp(r.e164)
                val notes = buildList {
                    if (!r.valid) add(if (r.possible) "Possible length, but not a valid number for its region" else "Not a possible phone number")
                    n?.let {
                        if (it.tollFree) add("Toll-free number (${it.areaCode})")
                        if (it.premium) add("Premium-rate 900 number: calls can cost money")
                        if (it.fictional) add("555-01xx numbers are reserved for fiction")
                        SPECIAL[it.areaCode]?.let { s -> add("Special-use area code ${it.areaCode}: $s") }
                    }
                    if (r.carrier != null) add("Carrier is the original assignment; the number may have been ported")
                    extension(raw)?.let { add("Extension $it") }
                }
                val country = r.regionCode?.let { java.util.Locale("", it).getDisplayCountry(java.util.Locale.ENGLISH) }?.takeIf { it.isNotBlank() }
                Outcome.Ok(
                    Info(
                        input = raw.trim(),
                        valid = r.valid,
                        possible = r.possible,
                        countryCallingCode = r.countryCode,
                        regionCode = r.regionCode,
                        countryName = country,
                        location = r.location,
                        carrierHint = r.carrier,
                        lineType = n?.takeIf { it.tollFree || it.premium }?.let { if (it.tollFree) "Toll-free" else "Premium rate" } ?: r.lineType,
                        timeZones = r.timeZones,
                        e164 = r.e164,
                        international = r.international,
                        national = r.national,
                        nanp = n,
                        notes = notes,
                    ),
                )
            }
        }
    }
}
