package com.victorious.browser.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DohResolverTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(BrowserPrefs.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        BrowserPrefs.resetForTest()
    }

    @After
    fun tearDown() {
        BrowserPrefs.resetForTest()
    }

    @Test
    fun encodesRfc8484DnsWireQuery() {
        val wire = DnsWireCodec.encodeQuery("example.com", DnsWireCodec.TYPE_A, id = 0x1234)
        // Header: ID=0x1234, Flags=0x0100 (RD=1), QDCOUNT=1
        assertEquals(0x12, wire[0].toInt() and 0xFF)
        assertEquals(0x34, wire[1].toInt() and 0xFF)
        assertEquals(0x01, wire[2].toInt() and 0xFF)
        assertEquals(0x00, wire[3].toInt() and 0xFF)
        assertEquals(0x00, wire[4].toInt() and 0xFF)
        assertEquals(0x01, wire[5].toInt() and 0xFF)

        // QNAME: 7 "example" 3 "com" 0
        assertEquals(7, wire[12].toInt() and 0xFF)
        assertEquals("example", String(wire, 13, 7, Charsets.US_ASCII))
        assertEquals(3, wire[20].toInt() and 0xFF)
        assertEquals("com", String(wire, 21, 3, Charsets.US_ASCII))
        assertEquals(0, wire[24].toInt() and 0xFF)

        // QTYPE=A(1), QCLASS=IN(1)
        assertEquals(1, wire[26].toInt() and 0xFF)
        assertEquals(1, wire[28].toInt() and 0xFF)
    }

    @Test
    fun decodesDnsWireResponseWithPointerCompressionAAndAAAA() {
        val out = ByteArrayOutputStream()
        // Header: ID=0, Flags=0x8180 (QR=1, RD=1, RA=1, RCODE=0), QDCOUNT=1, ANCOUNT=2, NS=0, AR=0
        out.write(byteArrayOf(0x00, 0x00, 0x81.toByte(), 0x80.toByte(), 0x00, 0x01, 0x00, 0x02, 0x00, 0x00, 0x00, 0x00))
        // Question: 7 example 3 com 0, QTYPE=A, QCLASS=IN
        out.write(byteArrayOf(7, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte()))
        out.write(byteArrayOf(3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0))
        out.write(byteArrayOf(0x00, 0x01, 0x00, 0x01))

        // Answer 1: compressed name pointer 0xC00C, TYPE=A (1), CLASS=IN (1), TTL=300, RDLEN=4, 93.184.216.34
        out.write(byteArrayOf(0xC0.toByte(), 0x0C, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x01, 0x2C, 0x00, 0x04, 93, 184.toByte(), 216.toByte(), 34))

        // Answer 2: compressed name pointer 0xC00C, TYPE=AAAA (28), CLASS=IN (1), TTL=120, RDLEN=16, 2606:2800:220:1::1
        out.write(byteArrayOf(0xC0.toByte(), 0x0C, 0x00, 0x1C, 0x00, 0x01, 0x00, 0x00, 0x00, 0x78, 0x00, 0x10))
        out.write(byteArrayOf(0x26, 0x06, 0x28, 0x00, 0x02, 0x20, 0x00, 0x01, 0, 0, 0, 0, 0, 0, 0, 1))

        val records = DnsWireCodec.decodeResponse(out.toByteArray())
        assertEquals(2, records.size)
        assertEquals("93.184.216.34", records[0].address.hostAddress)
        assertEquals(300, records[0].ttlSeconds)
        assertEquals(DnsWireCodec.TYPE_A, records[0].type)
        assertEquals(DnsWireCodec.TYPE_AAAA, records[1].type)
        assertEquals(120, records[1].ttlSeconds)
    }

    @Test
    fun rejectsNxdomainAndTruncatedDnsResponses() {
        // RCODE=3 (NXDOMAIN)
        val nxdomain = byteArrayOf(0x00, 0x00, 0x81.toByte(), 0x83.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        assertTrue(DnsWireCodec.decodeResponse(nxdomain).isEmpty())
        assertTrue(DnsWireCodec.decodeResponse(byteArrayOf(1, 2, 3)).isEmpty())
    }

    @Test
    fun enforcesBypassRulesForLocalIpsMeshAndDohSelfHost() {
        val cf = DohProvider.CLOUDFLARE.endpointUrl
        assertTrue(DohLogic.shouldBypassDoh("localhost", cf))
        assertTrue(DohLogic.shouldBypassDoh("127.0.0.1", cf))
        assertTrue(DohLogic.shouldBypassDoh("192.168.1.1", cf))
        assertTrue(DohLogic.shouldBypassDoh("100.64.0.1", cf))
        assertTrue(DohLogic.shouldBypassDoh("::1", cf))
        assertTrue(DohLogic.shouldBypassDoh("mybox.local", cf))
        assertTrue(DohLogic.shouldBypassDoh("panel.internal", cf))
        assertTrue(DohLogic.shouldBypassDoh("node.ts.net", cf))
        assertTrue(DohLogic.shouldBypassDoh("router", cf))
        assertTrue(DohLogic.shouldBypassDoh("cloudflare-dns.com", cf)) // prevent recursion

        assertFalse(DohLogic.shouldBypassDoh("example.com", cf))
        assertFalse(DohLogic.shouldBypassDoh("github.com", cf))
    }

    @Test
    fun validatesCustomDohUrlRequiresHttps() {
        assertEquals("", DohLogic.validateCustomDohUrl("   "))
        assertEquals("https://dns.nextdns.io/abc123", DohLogic.validateCustomDohUrl("https://dns.nextdns.io/abc123"))
        assertNull(DohLogic.validateCustomDohUrl("http://dns.example.com/dns-query"))
        assertNull(DohLogic.validateCustomDohUrl("https://bad host/dns-query"))
        assertNull(DohLogic.validateCustomDohUrl("not-a-url"))
    }

    @Test
    fun cacheRespectsTtlExpiryAndClear() {
        var now = 1_000_000L
        val cache = DohCache(maxEntries = 4, clockMs = { now })
        val addr = InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))

        cache.put("example.com", listOf(addr), ttlSeconds = 60)
        assertNotNull(cache.get("EXAMPLE.COM"))
        assertEquals("93.184.216.34", cache.get("example.com")!!.first().hostAddress)

        // Advance past 60s TTL -> expired
        now += 61_000L
        assertNull(cache.get("example.com"))

        cache.put("a.com", listOf(addr), ttlSeconds = 120)
        assertEquals(1, cache.size())
        cache.clear()
        assertEquals(0, cache.size())
    }

    @Test
    fun browserPrefsPersistsDohProviderAndCustomUrl() {
        val prefs = BrowserPrefs.get(context)
        assertEquals(DohProvider.OFF, prefs.dohProvider.value)
        assertEquals("", prefs.dohCustomUrl.value)

        prefs.setDohProvider(DohProvider.QUAD9)
        prefs.setDohCustomUrl("https://dns.custom.example/dns-query")
        // Plain http:// must be ignored
        prefs.setDohCustomUrl("http://insecure.example/dns-query")

        BrowserPrefs.resetForTest()
        val reloaded = BrowserPrefs.get(context)
        assertEquals(DohProvider.QUAD9, reloaded.dohProvider.value)
        assertEquals("https://dns.custom.example/dns-query", reloaded.dohCustomUrl.value)
    }
}
