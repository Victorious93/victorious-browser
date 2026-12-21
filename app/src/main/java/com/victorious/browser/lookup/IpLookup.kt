package com.victorious.browser.lookup

import org.json.JSONObject
import java.net.InetAddress

/**
 * IP lookup: offline classification (public vs private / loopback / link-local / CGNAT /
 * reserved / documentation / multicast) and parsing of the public RDAP answer for an IP.
 * The RDAP fetch itself is user-triggered (see [LookupSession]).
 */
object IpLookup {

    data class Classification(
        val ip: String,
        val version: Int,
        val scope: String,
        val isPublic: Boolean,
        val reverseDnsName: String?,
        val notes: List<String>,
    )

    data class RdapIp(
        val handle: String?,
        val name: String?,
        val range: String?,
        val cidrs: List<String>,
        val type: String?,
        val country: String?,
        val status: List<String>,
        val registered: String?,
        val lastChanged: String?,
        val entities: List<Pair<String, String>>,
        val abuseContacts: List<String>,
        val registry: String?,
    )

    private fun v4(ip: String): IntArray? {
        if (!LookupInput.isIpv4(ip)) return null
        return ip.split('.').map { it.toInt() }.toIntArray()
    }

    private fun cidr4(a: IntArray, net: String, bits: Int): Boolean {
        val n = net.split('.').map { it.toInt() }
        var ipL = 0L; var netL = 0L
        for (i in 0..3) { ipL = (ipL shl 8) or a[i].toLong(); netL = (netL shl 8) or n[i].toLong() }
        val mask = if (bits == 0) 0L else (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
        return (ipL and mask) == (netL and mask)
    }

    fun classify(raw: String): Classification? {
        val ip = raw.trim().removeSurrounding("[", "]").substringBefore('%')
        v4(ip)?.let { a ->
            val notes = mutableListOf<String>()
            val (scope, pub) = when {
                cidr4(a, "0.0.0.0", 8) -> "This network (0.0.0.0/8)" to false
                cidr4(a, "10.0.0.0", 8) || cidr4(a, "172.16.0.0", 12) || cidr4(a, "192.168.0.0", 16) -> "Private (RFC 1918)" to false
                cidr4(a, "100.64.0.0", 10) -> "Shared address space / CGNAT (RFC 6598); also used by Tailscale" to false
                cidr4(a, "127.0.0.0", 8) -> "Loopback" to false
                cidr4(a, "169.254.0.0", 16) -> "Link-local" to false
                cidr4(a, "192.0.0.0", 24) -> "IETF protocol assignments" to false
                cidr4(a, "192.0.2.0", 24) || cidr4(a, "198.51.100.0", 24) || cidr4(a, "203.0.113.0", 24) -> "Documentation (TEST-NET)" to false
                cidr4(a, "192.88.99.0", 24) -> "Deprecated 6to4 relay anycast" to false
                cidr4(a, "198.18.0.0", 15) -> "Benchmarking" to false
                cidr4(a, "224.0.0.0", 4) -> "Multicast" to false
                cidr4(a, "240.0.0.0", 4) -> "Reserved" to false
                else -> "Public" to true
            }
            if (!pub) notes += "Not reachable on the public internet; RDAP will have no public registration."
            return Classification(ip, 4, scope, pub, reverseV4(a), notes)
        }
        if (!LookupInput.isIpv6(ip)) return null
        val bytes = runCatching { InetAddress.getByName(ip).address }.getOrNull() ?: return null
        val b = bytes.map { it.toInt() and 0xFF }
        fun prefix(bits: Int, vararg p: Int): Boolean {
            for (i in 0 until bits) {
                val byte = i / 8; val bit = 7 - (i % 8)
                val x = (b[byte] shr bit) and 1
                val y = if (byte < p.size) (p[byte] shr bit) and 1 else 0
                if (x != y) return false
            }
            return true
        }
        val allZero = b.all { it == 0 }
        val loop = b.dropLast(1).all { it == 0 } && b[15] == 1
        val mapped = b.take(10).all { it == 0 } && b[10] == 0xFF && b[11] == 0xFF
        val (scope, pub) = when {
            allZero -> "Unspecified (::)" to false
            loop -> "Loopback (::1)" to false
            mapped -> "IPv4-mapped IPv6" to false
            b[0] == 0xFD && b[1] == 0x7A && b[2] == 0x11 && b[3] == 0x5C && b[4] == 0xA1 && b[5] == 0xE0 -> "Tailscale unique local (fd7a:115c:a1e0::/48)" to false
            prefix(7, 0xFC) -> "Unique local (fc00::/7)" to false
            prefix(10, 0xFE, 0x80) -> "Link-local (fe80::/10)" to false
            b[0] == 0xFF -> "Multicast" to false
            prefix(32, 0x20, 0x01, 0x0D, 0xB8) -> "Documentation (2001:db8::/32)" to false
            prefix(3, 0x20) -> "Public (global unicast)" to true
            else -> "Reserved / other" to false
        }
        val notes = if (!pub) listOf("Not a public global address; RDAP will have no public registration.") else emptyList()
        return Classification(ip, 6, scope, pub, reverseV6(b), notes)
    }

    fun reverseV4(a: IntArray): String = a.reversed().joinToString(".") + ".in-addr.arpa"

    fun reverseV6(b: List<Int>): String =
        b.reversed().joinToString(".") { "%02x".format(it).reversed().toList().joinToString(".") } + ".ip6.arpa"

    /** Parse an RDAP IP response (RFC 9083). Throws on invalid JSON. */
    fun parseRdap(json: String): RdapIp {
        val o = JSONObject(json)
        val info = com.victorious.browser.osint.research.Rdap.parse(json)
        val cidrs = buildList {
            val arr = o.optJSONArray("cidr0_cidrs")
            if (arr != null) for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val p = c.optString("v4prefix").ifBlank { c.optString("v6prefix") }
                if (p.isNotBlank()) add("$p/${c.optInt("length")}")
            }
        }
        val abuse = mutableListOf<String>()
        collectAbuse(o.optJSONArray("entities"), abuse, 0)
        val registry = o.optString("port43").ifBlank { null }
        return RdapIp(
            handle = info.handle,
            name = info.name,
            range = info.range,
            cidrs = cidrs,
            type = o.optString("type").ifBlank { null },
            country = info.country,
            status = info.status,
            registered = info.event("registration"),
            lastChanged = info.event("last changed"),
            entities = info.entities,
            abuseContacts = abuse.distinct(),
            registry = registry,
        )
    }

    private fun collectAbuse(arr: org.json.JSONArray?, out: MutableList<String>, depth: Int) {
        if (arr == null || depth > 3) return
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val roles = e.optJSONArray("roles")?.let { r -> (0 until r.length()).map { r.optString(it).lowercase() } }.orEmpty()
            if ("abuse" in roles) {
                val v = e.optJSONArray("vcardArray")?.optJSONArray(1)
                if (v != null) for (j in 0 until v.length()) {
                    val p = v.optJSONArray(j) ?: continue
                    if (p.optString(0) == "email") p.optString(3).takeIf { it.isNotBlank() }?.let { out += it }
                }
                com.victorious.browser.osint.research.Rdap.vcardFn(e.optJSONArray("vcardArray"))?.let { if (out.isEmpty()) out += it }
            }
            collectAbuse(e.optJSONArray("entities"), out, depth + 1)
        }
    }
}
