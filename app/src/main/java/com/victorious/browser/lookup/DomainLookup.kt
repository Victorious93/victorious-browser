package com.victorious.browser.lookup

import com.victorious.browser.osint.research.Doh
import com.victorious.browser.osint.research.Rdap

/** Domain lookup result assembly from DNS-over-HTTPS answers and RDAP. Pure. */
object DomainLookup {

    data class Info(
        val domain: String,
        val dnsStatus: Map<String, String> = emptyMap(),
        val a: List<String> = emptyList(),
        val aaaa: List<String> = emptyList(),
        val cname: List<String> = emptyList(),
        val mx: List<String> = emptyList(),
        val txt: List<String> = emptyList(),
        val ns: List<String> = emptyList(),
        val dnsError: String? = null,
        val registrar: String? = null,
        val registered: String? = null,
        val expires: String? = null,
        val updated: String? = null,
        val status: List<String> = emptyList(),
        val rdapNameservers: List<String> = emptyList(),
        val rdapError: String? = null,
        val punycodeNote: String? = null,
    )

    val DNS_TYPES = listOf("A", "AAAA", "CNAME", "MX", "TXT", "NS")

    fun withDns(info: Info, answers: Map<String, Result<Doh.Answer>>): Info {
        fun of(type: String): List<String> =
            answers[type]?.getOrNull()?.records?.filter { it.type == type }?.map { it.data.trim().trimEnd('.') }.orEmpty()
        val statuses = answers.mapNotNull { (k, v) -> v.getOrNull()?.let { k to it.statusText } }.toMap()
        val err = if (answers.values.none { it.isSuccess }) answers.values.firstOrNull()?.exceptionOrNull()?.message ?: "DNS lookup failed" else null
        val mx = answers["MX"]?.getOrNull()?.records?.filter { it.type == "MX" }?.map { it.data.trim() }
            ?.let { com.victorious.browser.osint.research.EmailChecks.parseMx(it) }?.map { "${it.priority} ${it.host}" }.orEmpty()
        return info.copy(
            dnsStatus = statuses,
            a = of("A"),
            aaaa = of("AAAA"),
            cname = of("CNAME"),
            mx = mx,
            txt = of("TXT").map { it.take(300) },
            ns = of("NS"),
            dnsError = err,
        )
    }

    fun withRdap(info: Info, rdap: Rdap.Info): Info = info.copy(
        registrar = com.victorious.browser.linkcheck.DomainFacts.registrar(rdap),
        registered = rdap.event("registration"),
        expires = rdap.event("expiration"),
        updated = rdap.event("last changed"),
        status = rdap.status,
        rdapNameservers = rdap.nameservers,
        rdapError = null,
    )

    fun nxdomain(info: Info): Boolean = info.dnsStatus["A"] == "NXDOMAIN"
}
