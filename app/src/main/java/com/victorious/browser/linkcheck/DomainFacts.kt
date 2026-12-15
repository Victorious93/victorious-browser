package com.victorious.browser.linkcheck

import com.victorious.browser.osint.research.Doh
import com.victorious.browser.osint.research.Rdap
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Domain age, registrar, DNS and server-IP facts, built from the Deep Research hub's
 * existing RDAP and DNS-over-HTTPS parsers ([Rdap], [Doh]). Pure, unit-tested.
 */
object DomainFacts {

    data class Summary(
        val domain: String,
        val registered: String?,
        val ageDays: Long?,
        val expires: String?,
        val registrar: String?,
        val rdapError: String? = null,
        val a: List<String> = emptyList(),
        val aaaa: List<String> = emptyList(),
        val cname: List<String> = emptyList(),
        val mx: List<String> = emptyList(),
        val ns: List<String> = emptyList(),
        val dnsError: String? = null,
        /** Country the IP block is registered to (RDAP), not where the server physically is. */
        val ipCountry: String? = null,
        val ipNetwork: String? = null,
        val ipError: String? = null,
    ) {
        val serverIp: String? get() = a.firstOrNull() ?: aaaa.firstOrNull()
    }

    fun parseDate(s: String?): Instant? {
        if (s.isNullOrBlank()) return null
        return try { OffsetDateTime.parse(s.trim()).toInstant() } catch (_: DateTimeParseException) {
            runCatching { Instant.parse(s.trim()) }.getOrNull()
        }
    }

    fun ageDays(registered: String?, now: Instant = Instant.now()): Long? =
        parseDate(registered)?.let { ((now.toEpochMilli() - it.toEpochMilli()) / 86_400_000L).coerceAtLeast(0) }

    fun registrar(info: Rdap.Info): String? =
        info.entities.firstOrNull { (roles, _) -> roles.split(',').any { it.trim().equals("registrar", true) } }?.second

    fun fromRdap(domain: String, info: Rdap.Info, now: Instant = Instant.now()): Summary {
        val reg = info.event("registration")
        return Summary(domain, reg, ageDays(reg, now), info.event("expiration"), registrar(info))
    }

    fun withDns(s: Summary, answers: Map<String, Doh.Answer>): Summary {
        fun of(type: String) = answers[type]?.records?.filter { it.type == type }?.map { it.data.trimEnd('.') }.orEmpty()
        return s.copy(a = of("A"), aaaa = of("AAAA"), cname = of("CNAME"), mx = of("MX"), ns = of("NS"))
    }

    const val VERY_NEW_DAYS = 30L
    const val NEW_DAYS = 180L

    fun findings(s: Summary, nxdomain: Boolean = false): List<Finding> {
        val out = mutableListOf<Finding>()
        if (nxdomain) {
            out += Finding("nxdomain", Severity.MEDIUM, "This domain doesn't exist (no DNS)", "The link can't load. It may be a typo, or a scam site that was taken down.", FindingGroup.DOMAIN)
        }
        val age = s.ageDays
        when {
            age == null -> Unit
            age < VERY_NEW_DAYS -> out += Finding("domain_very_new", Severity.HIGH, "Brand-new domain ($age days old)", "Most scam sites are only days or weeks old.", FindingGroup.DOMAIN)
            age < NEW_DAYS -> out += Finding("domain_new", Severity.LOW, "Fairly new domain ($age days old)", group = FindingGroup.DOMAIN)
        }
        return out
    }
}
