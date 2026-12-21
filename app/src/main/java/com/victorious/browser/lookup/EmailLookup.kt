package com.victorious.browser.lookup

import com.victorious.browser.osint.research.DisposableDomains
import com.victorious.browser.osint.research.EmailChecks

/** Email lookup: offline syntax / domain / disposable checks, plus DNS mail-record results. Pure. */
object EmailLookup {

    data class Info(
        val email: String,
        val validSyntax: Boolean,
        val local: String,
        val domain: String,
        val problems: List<String>,
        val disposable: Boolean,
        val freeProvider: Boolean,
        val roleAccount: Boolean,
        val dnsChecked: Boolean = false,
        val mx: List<String> = emptyList(),
        val mailProvider: String? = null,
        val spf: String? = null,
        val dmarc: String? = null,
        val dnsError: String? = null,
        val notes: List<String> = emptyList(),
    )

    private val FREE = setOf(
        "gmail.com", "googlemail.com", "yahoo.com", "outlook.com", "hotmail.com", "live.com", "msn.com",
        "aol.com", "icloud.com", "me.com", "proton.me", "protonmail.com", "gmx.com", "gmx.net", "mail.com",
        "yandex.com", "zoho.com", "fastmail.com",
    )
    private val ROLE = setOf(
        "admin", "administrator", "info", "support", "sales", "contact", "help", "noreply", "no-reply",
        "postmaster", "hostmaster", "webmaster", "abuse", "billing", "office", "team", "hello",
    )

    fun normalize(raw: String): String = raw.trim().removePrefix("mailto:").substringBefore('?').trim().trim('<', '>')

    fun offline(raw: String): Info {
        val e = normalize(raw)
        val s = EmailChecks.syntax(e)
        val domain = s.domain
        val disposable = domain.isNotEmpty() && DisposableDomains.isDisposable(domain)
        val role = s.local.lowercase() in ROLE
        val notes = buildList {
            if (disposable) add("Disposable / temporary email domain")
            if (role) add("Role address (shared mailbox such as info@ or support@)")
            if (s.local.contains('+')) add("Plus-addressing tag: mail goes to the part before '+'")
        }
        return Info(
            email = e,
            validSyntax = s.valid,
            local = s.local,
            domain = domain,
            problems = s.problems,
            disposable = disposable,
            freeProvider = domain in FREE,
            roleAccount = role,
            notes = notes,
        )
    }

    /** Apply DNS results: [mx] MX record data, [txt] domain TXT, [dmarcTxt] TXT of _dmarc.<domain>. */
    fun withDns(info: Info, mx: List<String>?, txt: List<String>?, dmarcTxt: List<String>?, error: String? = null): Info {
        val parsedMx = EmailChecks.parseMx(mx.orEmpty())
        return info.copy(
            dnsChecked = true,
            mx = parsedMx.map { "${it.priority} ${it.host}" },
            mailProvider = EmailChecks.mailProvider(parsedMx),
            spf = if (txt == null) null else EmailChecks.parseSpf(txt).summary,
            dmarc = if (dmarcTxt == null) null else EmailChecks.parseDmarc(dmarcTxt).summary,
            dnsError = error,
        )
    }
}
