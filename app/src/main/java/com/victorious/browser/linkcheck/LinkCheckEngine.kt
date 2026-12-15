package com.victorious.browser.linkcheck

import com.victorious.browser.antiphish.DomainAnalyzer

/** Which outside services a check will contact, shown on screen before it runs. Pure. */
object LinkCheckPlan {
    data class Service(val name: String, val why: String)

    data class Keys(
        val phishTank: Boolean = true,
        val urlHaus: Boolean = false,
        val safeBrowsing: Boolean = false,
        val virusTotal: Boolean = false,
    )

    fun services(p: LinkInput.Parsed?, keys: Keys): List<Service> {
        if (p == null || !p.isHttp || p.host.isEmpty()) return emptyList()
        val isIp = DomainAnalyzer.isIpLiteral(p.host) || UrlStructure.obfuscatedIpv4(p.host) != null
        return buildList {
            add(Service(p.host + " (and any site it redirects to)", "Follow redirects, read headers" + if (p.isHttps) " and certificate" else ""))
            if (!isIp) add(Service("Cloudflare DNS (cloudflare-dns.com)", "DNS records and server IP"))
            add(Service("rdap.org and the registry it points to", if (isIp) "Who the IP is registered to" else "Domain age, registrar, IP registry country"))
            if (keys.phishTank) add(Service("PhishTank (checkurl.phishtank.com)", "Known phishing list"))
            if (keys.urlHaus) add(Service("URLhaus (abuse.ch)", "Known malware links, your key"))
            if (keys.safeBrowsing) add(Service("Google Safe Browsing", "Google's unsafe-site lists, your key"))
            if (keys.virusTotal) add(Service("VirusTotal", "Many scanners at once, your key (the link is submitted to VirusTotal)"))
        }
    }
}

/** Findings drawn from a redirect trace. Pure. */
object RedirectFindings {
    fun of(start: LinkInput.Parsed, t: TraceResult): List<Finding> {
        val out = mutableListOf<Finding>()
        fun add(code: String, sev: Severity, title: String, detail: String = "") {
            out += Finding(code, sev, title, detail, FindingGroup.REDIRECTS)
        }
        val stop = t.stopReason
        when {
            stop == null -> Unit
            stop.contains("private", true) -> add("redirect_private", Severity.HIGH, "Bounces to a local or private address", "A public link that points into your own network is a red flag. It was not followed.")
            stop.contains("loop", true) -> add("redirect_loop", Severity.LOW, "Redirect loop", "The link keeps sending you in circles.")
            stop.contains("more than", true) -> add("redirect_many", Severity.MEDIUM, "Too many redirects", stop)
            stop.contains("could not connect", true) -> add("unreachable", Severity.INFO, "Couldn't reach the site", stop.removePrefix("Stopped: "))
            else -> add("redirect_stopped", Severity.INFO, stop.removePrefix("Stopped: "))
        }
        val n = t.redirectCount
        if (n >= 4 && stop == null) add("redirect_chain", Severity.LOW, "Long redirect chain ($n hops)", "Scam links often bounce through several sites to dodge filters.")
        val hosts = t.hops.mapNotNull { runCatching { java.net.URI(it.url).host?.lowercase() }.getOrNull() }
        val startReg = DomainAnalyzer.registrableDomain(start.host)
        val finalHost = t.finalUrl?.let { runCatching { java.net.URI(it).host?.lowercase() }.getOrNull() }
        if (finalHost != null && DomainAnalyzer.registrableDomain(finalHost) != startReg && n > 0) {
            add("redirect_offsite", Severity.INFO, "Ends up on a different site", "Starts at $startReg, lands on " + DomainAnalyzer.registrableDomain(finalHost) + ".")
        }
        if (t.hops.zipWithNext().any { (a, b) -> a.url.startsWith("https://") && b.url.startsWith("http://") }) {
            add("redirect_downgrade", Severity.MEDIUM, "Drops from https to http on the way", "Part of the trip is unencrypted.")
        }
        if (t.hops.any { it.via == "meta" }) add("redirect_meta", Severity.INFO, "Uses a page-level redirect", "The page itself forwards you on (meta refresh).")
        if (hosts.distinct().size >= 4) add("redirect_hosts", Severity.INFO, "Passes through ${hosts.distinct().size} different sites")
        return out
    }
}
