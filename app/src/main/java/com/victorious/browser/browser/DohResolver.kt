package com.victorious.browser.browser

import android.content.Context
import android.util.Log
import org.littleshoot.proxy.HostResolver
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale

/**
 * DNS-over-HTTPS (DoH) provider presets.
 *
 * OFF uses Android's system DNS (including Android Private DNS when enabled).
 * When enabled, proxied WebView traffic routed through LocalProxyService resolves
 * public hostnames over RFC 8484 DNS-over-HTTPS while bypassing local/mesh/LAN hosts.
 */
enum class DohProvider(
    val label: String,
    val endpointUrl: String,
    val description: String,
) {
    OFF(
        label = "System DNS",
        endpointUrl = "",
        description = "Uses Android system DNS (and Android Private DNS if enabled)",
    ),
    CLOUDFLARE(
        label = "Cloudflare",
        endpointUrl = "https://cloudflare-dns.com/dns-query",
        description = "1.1.1.1 · Fast RFC 8484 DNS-over-HTTPS",
    ),
    QUAD9(
        label = "Quad9",
        endpointUrl = "https://dns.quad9.net/dns-query",
        description = "9.9.9.9 · Malware-blocking DNS-over-HTTPS",
    ),
    ADGUARD(
        label = "AdGuard DNS",
        endpointUrl = "https://dns.adguard-dns.com/dns-query",
        description = "Ad & tracker blocking DNS-over-HTTPS",
    ),
    CUSTOM(
        label = "Custom HTTPS",
        endpointUrl = "",
        description = "Your own RFC 8484 https:// DoH endpoint",
    ),
    ;

    companion object {
        val DEFAULT = OFF
        fun fromName(name: String?): DohProvider =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Minimal RFC 8484 / RFC 1035 binary DNS wire-format encoder and response parser.
 * Zero third-party dependencies; works with every standard DoH resolver.
 */
object DnsWireCodec {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val CLASS_IN = 1

    data class DnsRecord(
        val address: InetAddress,
        val ttlSeconds: Int,
        val type: Int,
    )

    /** Encodes a standard single-question DNS query (RD=1) for [host] and [qtype]. */
    fun encodeQuery(host: String, qtype: Int = TYPE_A, id: Int = 0): ByteArray {
        val clean = host.trim().trimEnd('.')
        require(clean.isNotEmpty() && clean.length <= 253) { "Invalid DNS hostname: $host" }
        val labels = clean.split('.')
        val out = ByteArrayOutputStream(64)

        // 12-byte DNS header: ID, Flags (RD=0x0100), QDCOUNT=1, ANCOUNT=0, NSCOUNT=0, ARCOUNT=0
        out.write((id ushr 8) and 0xFF)
        out.write(id and 0xFF)
        out.write(0x01)
        out.write(0x00)
        out.write(0x00)
        out.write(0x01)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)

        for (label in labels) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            require(bytes.size in 1..63) { "Invalid DNS label length in $host" }
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0x00) // root terminator

        // QTYPE and QCLASS
        out.write((qtype ushr 8) and 0xFF)
        out.write(qtype and 0xFF)
        out.write((CLASS_IN ushr 8) and 0xFF)
        out.write(CLASS_IN and 0xFF)

        return out.toByteArray()
    }

    /** Decodes A (IPv4) and AAAA (IPv6) answer records from a raw DNS wire response. */
    fun decodeResponse(packet: ByteArray): List<DnsRecord> {
        if (packet.size < 12) return emptyList()

        val flags = u16(packet, 2)
        val isResponse = (flags and 0x8000) != 0
        val rcode = flags and 0x000F
        if (!isResponse || rcode != 0) return emptyList()

        val qdCount = u16(packet, 4)
        val anCount = u16(packet, 6)
        if (anCount == 0) return emptyList()

        var pos = 12
        repeat(qdCount) {
            pos = skipName(packet, pos)
            if (pos < 0 || pos + 4 > packet.size) return emptyList()
            pos += 4 // QTYPE + QCLASS
        }

        val records = mutableListOf<DnsRecord>()
        repeat(anCount) {
            pos = skipName(packet, pos)
            if (pos < 0 || pos + 10 > packet.size) return records
            val rtype = u16(packet, pos)
            val rclass = u16(packet, pos + 2)
            val ttl = u32(packet, pos + 4).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            val rdLength = u16(packet, pos + 8)
            pos += 10
            if (pos + rdLength > packet.size) return records

            if (rclass == CLASS_IN) {
                when {
                    rtype == TYPE_A && rdLength == 4 -> {
                        val addr = InetAddress.getByAddress(packet.copyOfRange(pos, pos + 4))
                        records += DnsRecord(addr, ttl, TYPE_A)
                    }
                    rtype == TYPE_AAAA && rdLength == 16 -> {
                        val addr = InetAddress.getByAddress(packet.copyOfRange(pos, pos + 16))
                        records += DnsRecord(addr, ttl, TYPE_AAAA)
                    }
                }
            }
            pos += rdLength
        }
        return records
    }

    /** Skips a DNS domain name starting at [offset], handling RFC 1035 compression pointers. */
    private fun skipName(packet: ByteArray, offset: Int): Int {
        var pos = offset
        var steps = 0
        while (pos < packet.size && steps++ < 128) {
            val len = packet[pos].toInt() and 0xFF
            when {
                len == 0 -> return pos + 1
                (len and 0xC0) == 0xC0 -> {
                    if (pos + 1 >= packet.size) return -1
                    return pos + 2
                }
                (len and 0xC0) != 0 -> return -1 // invalid label prefix
                else -> {
                    pos += 1 + len
                }
            }
        }
        return -1
    }

    private fun u16(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

    private fun u32(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFF) shl 24) or
            ((buf[offset + 1].toLong() and 0xFF) shl 16) or
            ((buf[offset + 2].toLong() and 0xFF) shl 8) or
            (buf[offset + 3].toLong() and 0xFF)
}

/** Thread-safe bounded TTL cache for DoH lookups. */
class DohCache(
    private val maxEntries: Int = 256,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class Entry(val addresses: List<InetAddress>, val expiresAtMs: Long)
    private val map = LinkedHashMap<String, Entry>(64, 0.75f, true)

    @Synchronized
    fun get(host: String): List<InetAddress>? {
        val key = host.lowercase(Locale.ROOT)
        val entry = map[key] ?: return null
        if (clockMs() >= entry.expiresAtMs) {
            map.remove(key)
            return null
        }
        return entry.addresses
    }

    @Synchronized
    fun put(host: String, addresses: List<InetAddress>, ttlSeconds: Int) {
        if (addresses.isEmpty()) return
        val clampedTtlMs = ttlSeconds.coerceIn(30, 3600) * 1000L
        val key = host.lowercase(Locale.ROOT)
        map[key] = Entry(addresses, clockMs() + clampedTtlMs)
        while (map.size > maxEntries) {
            val oldest = map.entries.iterator().next().key
            map.remove(oldest)
        }
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    fun size(): Int = map.size
}

/**
 * Pure DoH validation, bypass logic, and RFC 8484 HTTP client.
 */
object DohLogic {
    const val CONNECT_TIMEOUT_MS = 4_000
    const val READ_TIMEOUT_MS = 5_000
    const val MAX_RESPONSE_BYTES = 8 * 1024

    private val IPV4_LITERAL = Regex("""^(\d{1,3}\.){3}\d{1,3}$""")

    data class TestResult(
        val success: Boolean,
        val host: String,
        val addresses: List<String>,
        val latencyMs: Long,
        val error: String? = null,
    )

    /**
     * Validates a user-provided custom DoH endpoint URL.
     * Strictly requires https:// (never plaintext http://) and a valid host.
     */
    fun validateCustomDohUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.any { it.isWhitespace() }) return null
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme == "https" && !uri.host.isNullOrBlank()) trimmed else null
        } catch (_: Throwable) {
            null
        }
    }

    /** Returns the active DoH endpoint URL for [provider] and [customUrl], or null if OFF/invalid. */
    fun activeEndpoint(provider: DohProvider, customUrl: String): String? = when (provider) {
        DohProvider.OFF -> null
        DohProvider.CUSTOM -> validateCustomDohUrl(customUrl)?.takeIf { it.isNotEmpty() }
        else -> provider.endpointUrl
    }

    /**
     * Returns true when [host] must bypass external DoH and use system resolution instead:
     * loopback, literal IPs, single-label names, local/mesh suffixes, or the DoH server itself.
     */
    fun shouldBypassDoh(host: String, activeEndpointUrl: String? = null): Boolean {
        val h = host.trim().lowercase(Locale.ROOT).removePrefix("[").removeSuffix("]").trimEnd('.')
        if (h.isEmpty()) return true
        if (IPV4_LITERAL.matches(h) || ':' in h) return true
        if (PageTranslateLogic.isLocalOrMeshHost(h)) return true

        // Never recurse into DoH to resolve the DoH server's own hostname.
        if (!activeEndpointUrl.isNullOrBlank()) {
            val dohHost = try {
                URI(activeEndpointUrl).host?.lowercase(Locale.ROOT)?.trimEnd('.')
            } catch (_: Throwable) {
                null
            }
            if (dohHost != null && h == dohHost) return true
        }
        return false
    }

    /** Resolves [host] over RFC 8484 POST (application/dns-message) against [endpointUrl]. */
    fun resolveOverHttps(endpointUrl: String, host: String): List<DnsWireCodec.DnsRecord> {
        val aRecords = queryType(endpointUrl, host, DnsWireCodec.TYPE_A)
        if (aRecords.isNotEmpty()) return aRecords
        return queryType(endpointUrl, host, DnsWireCodec.TYPE_AAAA)
    }

    private fun queryType(endpointUrl: String, host: String, qtype: Int): List<DnsWireCodec.DnsRecord> {
        val query = DnsWireCodec.encodeQuery(host, qtype)
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/dns-message")
                setRequestProperty("Accept", "application/dns-message")
            }
            conn = c
            c.outputStream.use { it.write(query) }
            if (c.responseCode !in 200..299) return emptyList()

            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    val take = minOf(n, MAX_RESPONSE_BYTES - total)
                    if (take > 0) {
                        out.write(buf, 0, take)
                        total += take
                    }
                    if (total >= MAX_RESPONSE_BYTES) break
                }
            }
            DnsWireCodec.decodeResponse(out.toByteArray())
        } finally {
            conn?.disconnect()
        }
    }

    /** Runs a live self-test against [endpointUrl] and returns resolved addresses + latency. */
    fun testEndpoint(endpointUrl: String, testHost: String = "example.com"): TestResult {
        val start = System.currentTimeMillis()
        return try {
            val records = resolveOverHttps(endpointUrl, testHost)
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            if (records.isEmpty()) {
                TestResult(
                    success = false,
                    host = testHost,
                    addresses = emptyList(),
                    latencyMs = elapsed,
                    error = "No A/AAAA records returned by DoH server",
                )
            } else {
                TestResult(
                    success = true,
                    host = testHost,
                    addresses = records.mapNotNull { it.address.hostAddress }.distinct(),
                    latencyMs = elapsed,
                )
            }
        } catch (t: Throwable) {
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            TestResult(
                success = false,
                host = testHost,
                addresses = emptyList(),
                latencyMs = elapsed,
                error = t.message ?: t.javaClass.simpleName,
            )
        }
    }
}

/**
 * LittleProxy [HostResolver] backed by [DohLogic] + [DohCache].
 *
 * Dynamically reads [BrowserPrefs] on each lookup so toggling DoH takes effect
 * immediately while the local proxy is running. Falls back to system DNS when
 * DoH is OFF, when [DohLogic.shouldBypassDoh] matches (local/mesh/IPs), or if
 * the DoH endpoint is unreachable.
 */
class DohHostResolver(
    context: Context,
    private val cache: DohCache = sharedCache,
) : HostResolver {
    private val appContext = context.applicationContext

    @Throws(UnknownHostException::class)
    override fun resolve(host: String, port: Int): InetSocketAddress {
        val prefs = BrowserPrefs.get(appContext)
        val endpoint = DohLogic.activeEndpoint(prefs.dohProvider.value, prefs.dohCustomUrl.value)

        if (endpoint == null || DohLogic.shouldBypassDoh(host, endpoint)) {
            return InetSocketAddress(InetAddress.getByName(host), port)
        }

        cache.get(host)?.firstOrNull()?.let { cached ->
            return InetSocketAddress(cached, port)
        }

        try {
            val records = DohLogic.resolveOverHttps(endpoint, host)
            if (records.isNotEmpty()) {
                val minTtl = records.minOf { it.ttlSeconds }
                val addrs = records.map { it.address }
                cache.put(host, addrs, minTtl)
                return InetSocketAddress(addrs.first(), port)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "DoH lookup failed for $host; falling back to system DNS", t)
        }

        return InetSocketAddress(InetAddress.getByName(host), port)
    }

    companion object {
        private const val TAG = "DohHostResolver"
        val sharedCache = DohCache()
    }
}
