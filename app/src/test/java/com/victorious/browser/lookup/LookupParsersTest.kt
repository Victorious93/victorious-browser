package com.victorious.browser.lookup

import com.victorious.browser.osint.research.Doh
import com.victorious.browser.osint.research.Rdap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupParsersTest {

    private val rdapIp = """
        {"objectClassName":"ip network","handle":"NET-8-8-8-0-1","startAddress":"8.8.8.0","endAddress":"8.8.8.255",
         "ipVersion":"v4","name":"GOGL","type":"DIRECT ALLOCATION","country":"US","status":["active"],
         "port43":"whois.arin.net",
         "cidr0_cidrs":[{"v4prefix":"8.8.8.0","length":24}],
         "events":[{"eventAction":"registration","eventDate":"2014-03-14T00:00:00-04:00"},
                   {"eventAction":"last changed","eventDate":"2023-12-28T00:00:00-05:00"}],
         "entities":[{"roles":["registrant"],"vcardArray":["vcard",[["version",{},"text","4.0"],["fn",{},"text","Google LLC"]]]},
                     {"roles":["abuse"],"vcardArray":["vcard",[["version",{},"text","4.0"],["fn",{},"text","Abuse"],["email",{},"text","network-abuse@example.net"]]]}]}
    """.trimIndent()

    @Test fun rdapIp() {
        val r = IpLookup.parseRdap(rdapIp)
        assertEquals("GOGL", r.name)
        assertEquals("NET-8-8-8-0-1", r.handle)
        assertEquals("8.8.8.0 – 8.8.8.255", r.range)
        assertEquals(listOf("8.8.8.0/24"), r.cidrs)
        assertEquals("US", r.country)
        assertEquals("DIRECT ALLOCATION", r.type)
        assertEquals(listOf("active"), r.status)
        assertTrue(r.registered!!.startsWith("2014-03-14"))
        assertTrue(r.entities.any { it.second == "Google LLC" })
        assertEquals(listOf("network-abuse@example.net"), r.abuseContacts)
        assertEquals("whois.arin.net", r.registry)
    }

    @Test fun rdapIpMinimalAndMalformed() {
        val r = IpLookup.parseRdap("{}")
        assertNull(r.name)
        assertTrue(r.cidrs.isEmpty())
        assertTrue(runCatching { IpLookup.parseRdap("not json") }.isFailure)
        assertTrue(runCatching { IpLookup.parseRdap("") }.isFailure)
    }

    @Test fun ipClassification() {
        fun c(s: String) = IpLookup.classify(s)!!
        assertTrue(c("8.8.8.8").isPublic)
        assertEquals("Private (RFC 1918)", c("10.1.2.3").scope)
        assertEquals("Private (RFC 1918)", c("172.16.0.1").scope)
        assertTrue(c("172.32.0.1").isPublic)
        assertEquals("Private (RFC 1918)", c("192.168.0.1").scope)
        assertEquals("Loopback", c("127.0.0.1").scope)
        assertEquals("Link-local", c("169.254.1.1").scope)
        assertTrue(c("100.64.0.1").scope.contains("CGNAT"))
        assertTrue(c("100.127.255.255").scope.contains("CGNAT"))
        assertTrue(c("100.128.0.1").isPublic)
        assertTrue(c("203.0.113.9").scope.startsWith("Documentation"))
        assertFalse(c("224.0.0.1").isPublic)
        assertFalse(c("255.255.255.255").isPublic)
        assertEquals("4.3.2.1.in-addr.arpa", c("1.2.3.4").reverseDnsName)
        assertEquals("Loopback (::1)", c("::1").scope)
        assertTrue(c("fd00::1").scope.startsWith("Unique local"))
        assertTrue(c("fd7a:115c:a1e0::1").scope.startsWith("Tailscale"))
        assertTrue(c("fe80::1").scope.startsWith("Link-local"))
        assertTrue(c("2001:db8::1").scope.startsWith("Documentation"))
        assertTrue(c("2001:4860:4860::8888").isPublic)
        assertEquals(6, c("2001:4860:4860::8888").version)
        assertTrue(c("2001:4860:4860::8888").reverseDnsName!!.endsWith(".ip6.arpa"))
        assertEquals(32, c("::1").reverseDnsName!!.removeSuffix(".ip6.arpa").split(".").size)
        assertNull(IpLookup.classify("not-an-ip"))
    }

    private val rdapDomain = """
        {"objectClassName":"domain","ldhName":"EXAMPLE.COM","status":["client delete prohibited"],
         "events":[{"eventAction":"registration","eventDate":"1995-08-14T04:00:00Z"},
                   {"eventAction":"expiration","eventDate":"2027-08-13T04:00:00Z"}],
         "nameservers":[{"ldhName":"A.IANA-SERVERS.NET"},{"ldhName":"B.IANA-SERVERS.NET"}],
         "entities":[{"roles":["registrar"],"vcardArray":["vcard",[["version",{},"text","4.0"],["fn",{},"text","Example Registrar, Inc."]]]}]}
    """.trimIndent()

    @Test fun rdapDomain() {
        val info = DomainLookup.withRdap(DomainLookup.Info("example.com"), Rdap.parse(rdapDomain))
        assertEquals("Example Registrar, Inc.", info.registrar)
        assertTrue(info.registered!!.startsWith("1995-08-14"))
        assertTrue(info.expires!!.startsWith("2027-08-13"))
        assertEquals(listOf("client delete prohibited"), info.status)
        assertEquals(listOf("a.iana-servers.net", "b.iana-servers.net"), info.rdapNameservers)
        assertTrue(runCatching { Rdap.parse("<html>") }.isFailure)
    }

    @Test fun dohRecords() {
        fun ans(type: Int, vararg data: String) = Result.success(
            Doh.parse("""{"Status":0,"Answer":[""" + data.joinToString(",") { "{\"name\":\"example.com.\",\"type\":" + type + ",\"TTL\":300,\"data\":\"" + it + "\"}" } + "]}"),
        )
        val answers = mapOf(
            "A" to ans(1, "93.184.216.34"),
            "AAAA" to ans(28, "2606:2800:220:1:248:1893:25c8:1946"),
            "MX" to ans(15, "20 mx2.example.com.", "10 mx1.example.com."),
            "TXT" to ans(16, "v=spf1 -all"),
            "NS" to ans(2, "a.iana-servers.net."),
        )
        val d = DomainLookup.withDns(DomainLookup.Info("example.com"), answers)
        assertEquals(listOf("93.184.216.34"), d.a)
        assertEquals(listOf("2606:2800:220:1:248:1893:25c8:1946"), d.aaaa)
        assertEquals(listOf("10 mx1.example.com", "20 mx2.example.com"), d.mx)
        assertEquals(listOf("v=spf1 -all"), d.txt)
        assertEquals(listOf("a.iana-servers.net"), d.ns)
        assertEquals("NOERROR", d.dnsStatus["A"])
        assertNull(d.dnsError)
    }

    @Test fun dohNxdomainAndFailure() {
        val nx = Result.success(Doh.parse("""{"Status":3}"""))
        val d = DomainLookup.withDns(DomainLookup.Info("nope.invalid"), mapOf("A" to nx, "AAAA" to nx))
        assertTrue(DomainLookup.nxdomain(d))
        assertTrue(d.a.isEmpty())
        val fail = DomainLookup.withDns(DomainLookup.Info("x.com"), mapOf("A" to Result.failure(IllegalStateException("timeout"))))
        assertEquals("timeout", fail.dnsError)
        assertTrue(runCatching { Doh.parse("garbage") }.isFailure)
    }

    @Test fun emailOffline() {
        val ok = EmailLookup.offline("mailto:Jane.Doe@Example.COM?subject=hi")
        assertEquals("Jane.Doe@Example.COM", ok.email)
        assertTrue(ok.validSyntax)
        assertEquals("example.com", ok.domain)
        assertFalse(ok.disposable)
        val bad = EmailLookup.offline("not-an-email")
        assertFalse(bad.validSyntax)
        assertTrue(bad.problems.isNotEmpty())
        val disp = EmailLookup.offline("a@mailinator.com")
        assertTrue(disp.disposable)
        assertTrue(EmailLookup.offline("a@sub.yopmail.com").disposable)
        assertTrue(EmailLookup.offline("info@example.com").roleAccount)
        assertTrue(EmailLookup.offline("me@gmail.com").freeProvider)
    }

    @Test fun emailDns() {
        val base = EmailLookup.offline("a@example.com")
        val e = EmailLookup.withDns(
            base,
            mx = listOf("10 aspmx.l.google.com.", "20 alt1.aspmx.l.google.com."),
            txt = listOf("google-site-verification=abc", "v=spf1 include:_spf.google.com ~all"),
            dmarcTxt = listOf("v=DMARC1; p=reject; rua=mailto:d@example.com"),
        )
        assertTrue(e.dnsChecked)
        assertEquals(listOf("10 aspmx.l.google.com", "20 alt1.aspmx.l.google.com"), e.mx)
        assertEquals("Google Workspace / Gmail", e.mailProvider)
        assertEquals("SPF soft-fail (~all)", e.spf)
        assertEquals("DMARC p=reject", e.dmarc)
        val none = EmailLookup.withDns(base, emptyList(), emptyList(), emptyList())
        assertEquals("No SPF record", none.spf)
        assertEquals("No DMARC record", none.dmarc)
        assertTrue(none.mx.isEmpty())
        val err = EmailLookup.withDns(base, null, null, null, "timeout")
        assertEquals("timeout", err.dnsError)
    }

    private val nominatim = """
        [{"place_id":1,"lat":"38.8976633","lon":"-77.0365739","category":"office","type":"government",
          "display_name":"White House, 1600, Pennsylvania Avenue Northwest, Washington, District of Columbia, 20500, United States",
          "address":{"office":"White House","house_number":"1600","road":"Pennsylvania Avenue Northwest","city":"Washington",
                     "state":"District of Columbia","postcode":"20500","country":"United States","country_code":"us"}}]
    """.trimIndent()

    @Test fun nominatimParse() {
        val places = AddressLookup.parseNominatim(nominatim).getOrThrow()
        assertEquals(1, places.size)
        val p = places[0]
        assertEquals(38.8976633, p.lat, 1e-6)
        assertEquals(-77.0365739, p.lon, 1e-6)
        assertTrue(p.components.contains("Postcode" to "20500"))
        assertTrue(p.components.contains("House number" to "1600"))
        assertTrue(p.osmLink.startsWith("https://www.openstreetmap.org/?mlat=38.8976633"))
    }

    @Test fun nominatimEmptyAndMalformed() {
        assertTrue(AddressLookup.parseNominatim("[]").getOrThrow().isEmpty())
        assertTrue(AddressLookup.parseNominatim("<html>error</html>").isFailure)
        assertTrue(AddressLookup.parseNominatim("").isFailure)
        assertTrue(AddressLookup.parseNominatim("""{"error":"x"}""").isFailure)
        assertTrue(AddressLookup.parseNominatim("""[{"display_name":"no coords"}]""").getOrThrow().isEmpty())
    }

    @Test fun nominatimUrlAndOfflineAddress() {
        val u = AddressLookup.nominatimUrl("1600 Pennsylvania Ave NW, Washington, DC 20500")
        assertTrue(u.startsWith("https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=3&q="))
        assertTrue(u.contains("1600%20Pennsylvania%20Ave%20NW%2C%20Washington%2C%20DC%2020500"))
        assertTrue(AddressLookup.USER_AGENT.contains("github.com/Victorious93/victorious-browser"))
        val z = AddressLookup.offline("20500-0003")
        assertEquals("20500", z.zip)
        assertEquals("0003", z.zip4)
        assertEquals("US ZIP+4", z.kind)
        val a = AddressLookup.offline("1600 Pennsylvania Ave NW, Washington, DC 20500")
        assertEquals("Street address", a.kind)
        assertEquals("DC", a.state)
        assertTrue(a.hasStreetNumber)
    }
}
