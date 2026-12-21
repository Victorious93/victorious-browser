package com.victorious.browser.lookup

import java.net.URLEncoder

/**
 * One-tap reverse-lookup shortcuts to public lookup pages. Every shortcut is opened in a
 * private tab by the browser. The app never scrapes these sites, never logs in, and never
 * bypasses captchas; the user sees whatever the site shows publicly.
 */
object LookupShortcuts {

    data class Shortcut(val label: String, val url: String, val note: String? = null)

    /** A shortcut target that the browser must open in a private (incognito) tab. */
    data class PrivateTabTarget(val url: String, val incognito: Boolean = true)

    /** RFC 3986 percent-encoding (spaces become %20; + : @ / ? # & = are escaped). */
    fun enc(s: String): String = URLEncoder.encode(s.trim(), "UTF-8")
        .replace("+", "%20")
        .replace("*", "%2A")
        .replace("%7E", "~")

    private fun digits(s: String) = s.filter { it.isDigit() }

    fun forTarget(type: LookupType, value: String): List<Shortcut> {
        val v = value.trim()
        if (v.isEmpty()) return emptyList()
        val q = enc(v)
        val quoted = enc("\"" + v + "\"")
        return when (type) {
            LookupType.PHONE -> {
                val d = digits(v)
                val national = if (d.length == 11 && d.startsWith("1")) d.substring(1) else d
                val dashed = if (national.length == 10) national.substring(0, 3) + "-" + national.substring(3, 6) + "-" + national.substring(6) else national
                listOf(
                    Shortcut("Melissa Lookups: phone", "https://lookups.melissa.com/home/phonecheck/?phone=" + enc(national)),
                    Shortcut("Melissa Lookups: all-in-one", "https://lookups.melissa.com/home/onelookup/?input=" + enc(national)),
                    Shortcut("NumLookup", "https://www.numlookup.com/" + enc(national)),
                    Shortcut("TruePeopleSearch: phone", "https://www.truepeoplesearch.com/resultphone?phoneno=" + enc(dashed)),
                    Shortcut("CyberBackgroundChecks: phone", "https://www.cyberbackgroundchecks.com/phone/" + enc(dashed)),
                    Shortcut("Google: exact number", "https://www.google.com/search?q=" + quoted),
                )
            }
            LookupType.ADDRESS -> listOf(
                Shortcut("Melissa Lookups: address", "https://lookups.melissa.com/home/addresscheck/address/?address=" + q),
                Shortcut("Melissa Lookups: all-in-one", "https://lookups.melissa.com/home/onelookup/?input=" + q),
                Shortcut("OpenStreetMap search", AddressLookup.osmSearchLink(v)),
                Shortcut("US Census Geocoder", "https://geocoding.geo.census.gov/geocoder/locations/onelineaddress?address=" + q + "&benchmark=Public_AR_Current&format=json"),
                Shortcut("Google Maps search", "https://www.google.com/maps/search/?api=1&query=" + q),
            )
            LookupType.EMAIL -> listOf(
                Shortcut("Melissa Lookups: email", "https://lookups.melissa.com/home/emailcheck/email/?email=" + q),
                Shortcut("Melissa Lookups: all-in-one", "https://lookups.melissa.com/home/onelookup/?input=" + q),
                Shortcut("Have I Been Pwned", "https://haveibeenpwned.com/account/" + q, "Opens the site; you run the check there"),
                Shortcut("EmailRep", "https://emailrep.io/" + q),
                Shortcut("Google: exact address", "https://www.google.com/search?q=" + quoted),
            )
            LookupType.IP -> listOf(
                Shortcut("Melissa Lookups: IP location", "https://lookups.melissa.com/home/iplocation/ip?ip=" + q),
                Shortcut("ARIN RDAP (JSON)", "https://rdap.org/ip/" + q),
                Shortcut("ARIN Whois search", "https://search.arin.net/rdap/?query=" + q),
                Shortcut("BGPView", "https://bgpview.io/ip/" + q),
                Shortcut("AbuseIPDB", "https://www.abuseipdb.com/check/" + q),
            )
            LookupType.DOMAIN -> listOf(
                Shortcut("ICANN Lookup", "https://lookup.icann.org/en/lookup?name=" + q),
                Shortcut("crt.sh certificates", "https://crt.sh/?q=" + q),
                Shortcut("DNSViz", "https://dnsviz.net/d/" + q + "/dnssec/"),
                Shortcut("MXToolbox", "https://mxtoolbox.com/SuperTool.aspx?action=mx%3a" + q),
                Shortcut("RDAP (JSON)", "https://rdap.org/domain/" + q),
                Shortcut("Melissa Lookups: all-in-one", "https://lookups.melissa.com/home/onelookup/?input=" + q),
            )
            LookupType.UNKNOWN -> listOf(
                Shortcut("Melissa Lookups: all-in-one", "https://lookups.melissa.com/home/onelookup/?input=" + q),
            )
        }
    }

    /** Every shortcut opens in a private tab. Only https targets are allowed. */
    fun privateTabTarget(s: Shortcut): PrivateTabTarget? =
        if (s.url.startsWith("https://")) PrivateTabTarget(s.url, incognito = true) else null
}
