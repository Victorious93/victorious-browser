package com.victorious.browser.linkcheck

import android.content.Context
import com.victorious.browser.antiphish.DomainAnalyzer
import com.victorious.browser.inspect.LocalProxyService
import com.victorious.browser.osint.research.Doh
import com.victorious.browser.osint.research.Rdap
import com.victorious.browser.osint.research.ResearchNet
import com.victorious.browser.urltools.UrlScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/**
 * Every network call the link checker makes. Redirect tracing, DNS, RDAP and the
 * reputation lookups go through the local inspection proxy when it is running (so they
 * show up in proxy history, like Deep Research). The certificate read always connects
 * directly so the site's real certificate is seen, not the inspection one.
 */
class LinkCheckNet(private val context: Context) {
    private val research = ResearchNet(context.applicationContext)

    private fun proxy(): Proxy? =
        if (LocalProxyService.isRunning.value) Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", LocalProxyService.port)) else null

    private fun socketFactory(): javax.net.ssl.SSLSocketFactory? =
        if (LocalProxyService.isRunning.value) LocalProxyService.proxiedSocketFactory() else null

    val viaProxy: Boolean get() = LocalProxyService.isRunning.value

    suspend fun trace(url: String): TraceResult = withContext(Dispatchers.IO) {
        RedirectTracer(UrlConnectionHopTransport(proxy(), socketFactory()))
            .trace(url, mapOf("User-Agent" to USER_AGENT, "Accept" to "text/html,application/xhtml+xml,*/*;q=0.8", "Accept-Language" to "en"))
    }

    suspend fun certificate(host: String, port: Int): CertInspector.Report = withContext(Dispatchers.IO) {
        CertInspector.inspect(host, port)
    }

    /** RDAP + DNS + IP registry country for [host]. Failures are recorded, not thrown. */
    suspend fun domain(host: String): Pair<DomainFacts.Summary, Boolean> = coroutineScope {
        val isIp = DomainAnalyzer.isIpLiteral(host)
        val reg = if (isIp) host else DomainAnalyzer.registrableDomain(host)
        val rdapJob = async {
            if (isIp) null else research.rdap(Rdap.domainUrl(reg))
        }
        val dnsJob = async {
            if (isIp) emptyMap() else listOf("A", "AAAA", "CNAME", "MX", "NS").associateWith { t ->
                research.dns(if (t == "MX" || t == "NS") reg else host, t)
            }
        }
        var s = DomainFacts.Summary(reg, null, null, null, null)
        rdapJob.await()?.let { r ->
            s = r.fold({ DomainFacts.fromRdap(reg, it) }, { s.copy(rdapError = it.message ?: "RDAP lookup failed") })
        }
        val dns = dnsJob.await()
        val answers = dns.mapNotNull { (k, v) -> v.getOrNull()?.let { k to it } }.toMap()
        s = DomainFacts.withDns(s, answers)
        val nx = answers["A"]?.status == 3 && answers["AAAA"]?.status == 3
        if (!isIp && answers.isEmpty()) s = s.copy(dnsError = dns.values.firstOrNull()?.exceptionOrNull()?.message ?: "DNS lookup failed")
        val ip = if (isIp) host else s.serverIp
        if (ip != null) {
            research.rdap(Rdap.ipUrl(ip)).fold(
                { s = s.copy(ipCountry = it.country, ipNetwork = it.name ?: it.handle) },
                { s = s.copy(ipError = it.message) },
            )
        }
        s to nx
    }

    suspend fun phishTank(url: String): Reputation.Result = withContext(Dispatchers.IO) {
        val (code, body) = post(Reputation.PHISHTANK_ENDPOINT, Reputation.phishTankForm(url), "application/x-www-form-urlencoded",
            mapOf("User-Agent" to Reputation.PHISHTANK_UA))
        Reputation.interpretPhishTank(code, body)
    }

    suspend fun safeBrowsing(url: String, apiKey: String): Reputation.Result = withContext(Dispatchers.IO) {
        val endpoint = Reputation.GSB_ENDPOINT + "?key=" + java.net.URLEncoder.encode(apiKey.trim(), "UTF-8")
        val (code, body) = post(endpoint, Reputation.gsbRequestBody(url), "application/json", emptyMap())
        Reputation.interpretGsb(code, body)
    }

    suspend fun urlHaus(url: String, key: String): Reputation.Result =
        UrlScanner.checkUrlHaus(url, key).fold(
            { Reputation.fromScanVerdict("URLhaus", it.malicious, it.detail) },
            { Reputation.Result("URLhaus", Reputation.Status.UNKNOWN, it.message ?: "Lookup failed") },
        )

    suspend fun virusTotal(url: String, key: String): Reputation.Result =
        UrlScanner.checkVirusTotal(url, key).fold(
            { Reputation.fromScanVerdict("VirusTotal", it.malicious, it.detail) },
            { Reputation.Result("VirusTotal", Reputation.Status.UNKNOWN, it.message ?: "Lookup failed") },
        )

    /** Bounded GET of a page for the text preview (no JS, no cookies). */
    suspend fun fetchPage(url: String): com.victorious.browser.linkembed.FetchResult =
        research.get(url, maxBytes = 512 * 1024, headers = mapOf("Accept" to "text/html,*/*;q=0.5"), timeoutMs = 15_000)

    private fun post(endpoint: String, body: String, contentType: String, headers: Map<String, String>): Pair<Int?, String> = try {
        val p = proxy()
        val u = URL(endpoint)
        val conn = (if (p != null) u.openConnection(p) else u.openConnection()) as HttpURLConnection
        try {
            val sf = socketFactory()
            if (sf != null && conn is javax.net.ssl.HttpsURLConnection) conn.sslSocketFactory = sf
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", contentType)
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.use { s -> readCapped(s, 256 * 1024) }.orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        null to (e.message ?: "")
    }

    private fun readCapped(input: java.io.InputStream, max: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        while (out.size() < max) {
            val n = input.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toString("UTF-8")
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android) VictoriousBrowser/0.2 LinkCheck"
    }
}
