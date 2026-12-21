package com.victorious.browser.lookup

import org.json.JSONArray
import java.net.URLEncoder

/**
 * Address / ZIP lookup. Offline: US ZIP / ZIP+4 and basic street-address format checks.
 * Online (user-triggered only): OpenStreetMap Nominatim geocoding, parsed here.
 */
object AddressLookup {

    const val NOMINATIM = "https://nominatim.openstreetmap.org/search"
    const val USER_AGENT = "VictoriousBrowser/1.0 (+https://github.com/Victorious93/victorious-browser)"

    data class Offline(
        val input: String,
        val zip: String?,
        val zip4: String?,
        val state: String?,
        val hasStreetNumber: Boolean,
        val hasStreetSuffix: Boolean,
        val poBox: Boolean,
        val kind: String,
        val notes: List<String>,
    )

    data class Place(
        val displayName: String,
        val lat: Double,
        val lon: Double,
        val category: String?,
        val type: String?,
        val components: List<Pair<String, String>>,
        val osmLink: String,
    )

    private val ZIP_ANY = Regex("""(?<![\d-])(\d{5})(?:-(\d{4}))?(?![\d-])""")
    private val STATE = Regex("""\b(A[LKZR]|C[AOT]|D[EC]|FL|GA|HI|I[ADLN]|K[SY]|LA|M[ADEINOST]|N[CDEHJMVY]|O[HKR]|PA|RI|S[CD]|T[NX]|UT|V[AT]|W[AIVY]|DC|PR)\b""")
    private val SUFFIX = Regex("""(?i)\b(street|st|avenue|ave|road|rd|boulevard|blvd|lane|ln|drive|dr|court|ct|way|place|pl|terrace|ter|parkway|pkwy|circle|cir|highway|hwy|square|sq|trail|trl)\b""")

    fun offline(raw: String): Offline {
        val t = raw.trim()
        val z = ZIP_ANY.findAll(t).lastOrNull()
        val zip = z?.groupValues?.get(1)
        val zip4 = z?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }
        val state = STATE.findAll(t.uppercase()).lastOrNull()?.value
        val poBox = Regex("""(?i)\bP\.?\s?O\.?\s+Box\s+\d+""").containsMatchIn(t)
        val streetNo = Regex("""^\s*\d{1,6}[A-Za-z]?\s+\S""").containsMatchIn(t)
        val suffix = SUFFIX.containsMatchIn(t)
        val onlyZip = zip != null && t.replace(ZIP_ANY, "").isBlank()
        val kind = when {
            onlyZip && zip4 != null -> "US ZIP+4"
            onlyZip -> "US ZIP code"
            poBox -> "PO Box"
            streetNo && suffix -> "Street address"
            streetNo || suffix -> "Partial street address"
            zip != null -> "Address with ZIP"
            else -> "Place or address"
        }
        val notes = buildList {
            if (zip != null && !onlyZip && !streetNo && !poBox) add("No street number found")
            if (t.length < 4) add("Too short to be an address")
            if (zip != null && zip.startsWith("00") ) add("ZIP codes do not start with 00")
        }
        return Offline(t, zip, zip4, state, streetNo, suffix, poBox, kind, notes)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun nominatimUrl(query: String, limit: Int = 3): String =
        "$NOMINATIM?format=jsonv2&addressdetails=1&limit=${limit.coerceIn(1, 5)}&q=${enc(query.trim().take(300))}"

    fun osmLink(lat: Double, lon: Double): String =
        "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=17/$lat/$lon"

    fun osmSearchLink(query: String): String = "https://www.openstreetmap.org/search?query=${enc(query.trim())}"

    private val COMPONENT_ORDER = listOf(
        "house_number" to "House number", "road" to "Road", "neighbourhood" to "Neighbourhood",
        "suburb" to "Suburb", "city" to "City", "town" to "Town", "village" to "Village",
        "county" to "County", "state" to "State", "postcode" to "Postcode",
        "country" to "Country", "country_code" to "Country code",
    )

    /** Parse a Nominatim jsonv2 array. Empty array → empty list. Malformed → failure. */
    fun parseNominatim(json: String): Result<List<Place>> = runCatching {
        val arr = JSONArray(json.trim())
        buildList {
            for (i in 0 until minOf(arr.length(), 5)) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optString("lat").toDoubleOrNull() ?: continue
                val lon = o.optString("lon").toDoubleOrNull() ?: continue
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
                val addr = o.optJSONObject("address")
                val comps = COMPONENT_ORDER.mapNotNull { (k, label) ->
                    addr?.optString(k)?.takeIf { it.isNotBlank() }?.let { label to it }
                }
                add(
                    Place(
                        displayName = o.optString("display_name").take(400),
                        lat = lat,
                        lon = lon,
                        category = o.optString("category").ifBlank { o.optString("class") }.ifBlank { null },
                        type = o.optString("type").ifBlank { null },
                        components = comps,
                        osmLink = osmLink(lat, lon),
                    ),
                )
            }
        }
    }
}
