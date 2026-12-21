package com.victorious.browser.lookup

import android.content.Context
import com.victorious.browser.inspect.LocalProxyService
import com.victorious.browser.osint.research.Doh
import com.victorious.browser.osint.research.Rdap
import com.victorious.browser.osint.research.ResearchNet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class LookupState(
    val input: String = "",
    val detected: LookupInput.Detected? = null,
    val type: LookupType = LookupType.UNKNOWN,
    val value: String = "",
    val phone: PhoneLookup.Info? = null,
    val phoneError: String? = null,
    val ip: IpLookup.Classification? = null,
    val ipRdap: IpLookup.RdapIp? = null,
    val ipReverseDns: List<String> = emptyList(),
    val email: EmailLookup.Info? = null,
    val domain: DomainLookup.Info? = null,
    val address: AddressLookup.Offline? = null,
    val places: List<AddressLookup.Place>? = null,
    val error: String? = null,
    val onlineRunning: Boolean = false,
    val onlineDone: Boolean = false,
    val onlineNote: String? = null,
    val privateMode: Boolean = false,
    val hasResult: Boolean = false,
)

/**
 * Runs one lookup: offline checks right away (nothing leaves the phone), online lookups
 * only when the user taps "Look up online". Saves to local history unless private.
 */
class LookupSession(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val net = ResearchNet(app)
    private val history = LookupHistoryStore.get(app)
    private val _state = MutableStateFlow(LookupState())
    val state: StateFlow<LookupState> = _state.asStateFlow()
    private var job: Job? = null

    val viaProxy: Boolean get() = LocalProxyService.isRunning.value

    /** Offline detection + offline checks. Never touches the network. */
    fun prepare(text: String, override: LookupType? = null, privateMode: Boolean = _state.value.privateMode) {
        job?.cancel()
        val det = LookupInput.detect(text, override)
        val type = det.type
        val value = det.value
        var s = LookupState(input = text, detected = det, type = type, value = value, privateMode = privateMode, hasResult = value.isNotBlank())
        when (type) {
            LookupType.PHONE -> when (val o = PhoneLookup.analyze(value)) {
                is PhoneLookup.Outcome.Ok -> s = s.copy(phone = o.info)
                is PhoneLookup.Outcome.Error -> s = s.copy(phoneError = o.message)
            }
            LookupType.IP -> {
                val c = IpLookup.classify(value)
                s = s.copy(ip = c, error = if (c == null) "Not a valid IP address" else null)
            }
            LookupType.EMAIL -> s = s.copy(email = EmailLookup.offline(value))
            LookupType.DOMAIN -> {
                val host = LookupInput.hostOf(value) ?: value
                s = s.copy(domain = DomainLookup.Info(host, punycodeNote = if (host.contains("xn--")) "Internationalized name shown in punycode" else null))
            }
            LookupType.ADDRESS -> s = s.copy(address = AddressLookup.offline(value))
            LookupType.UNKNOWN -> Unit
        }
        _state.value = s
        if (s.hasResult && type != LookupType.UNKNOWN) saveHistory(s)
    }

    /** Services an online lookup would contact, for the disclosure shown before tapping. */
    fun onlineServices(type: LookupType = _state.value.type): List<String> = when (type) {
        LookupType.PHONE -> emptyList()
        LookupType.IP -> listOf("rdap.org (public IP registration)", "Cloudflare DNS-over-HTTPS (reverse DNS)")
        LookupType.DOMAIN -> listOf("Cloudflare DNS-over-HTTPS (A, AAAA, MX, TXT, NS)", "rdap.org (domain registration)")
        LookupType.EMAIL -> listOf("Cloudflare DNS-over-HTTPS (MX, SPF, DMARC of the email's domain)")
        LookupType.ADDRESS -> listOf("OpenStreetMap Nominatim (address search)")
        LookupType.UNKNOWN -> emptyList()
    }

    fun runOnline() {
        val s = _state.value
        if (s.onlineRunning || !s.hasResult) return
        if (onlineServices(s.type).isEmpty()) return
        _state.update { it.copy(onlineRunning = true, onlineNote = null) }
        job = scope.launch {
            val result = runCatching {
                when (s.type) {
                    LookupType.IP -> ipOnline(s)
                    LookupType.DOMAIN -> domainOnline(s)
                    LookupType.EMAIL -> emailOnline(s)
                    LookupType.ADDRESS -> addressOnline(s)
                    else -> s
                }
            }
            val done = result.getOrElse { s.copy(onlineNote = it.message ?: "Online lookup failed") }
            _state.value = done.copy(onlineRunning = false, onlineDone = true)
            if (done.type != LookupType.UNKNOWN) saveHistory(done)
        }
    }

    fun cancel() {
        job?.cancel()
        _state.update { it.copy(onlineRunning = false) }
    }

    private suspend fun ipOnline(s: LookupState): LookupState = coroutineScope {
        val cls = s.ip ?: return@coroutineScope s.copy(onlineNote = "Not a valid IP address")
        if (!cls.isPublic) return@coroutineScope s.copy(onlineNote = "Private or special address: no public registration lookup was sent.")
        val rdapJob = async { net.get(Rdap.ipUrl(cls.ip), 512 * 1024, mapOf("Accept" to "application/rdap+json, application/json")) }
        val ptrJob = async { cls.reverseDnsName?.let { net.dns(it, "PTR") } }
        val r = rdapJob.await()
        val rdap = if (r.status == 200) runCatching { IpLookup.parseRdap(r.text()) }.getOrNull() else null
        val ptr = ptrJob.await()?.getOrNull()?.records?.filter { it.type == "PTR" }?.map { it.data.trimEnd('.') }.orEmpty()
        val note = when {
            rdap != null -> null
            r.status == 404 -> "No RDAP registration found (404)"
            else -> r.error ?: "RDAP lookup failed"
        }
        s.copy(ipRdap = rdap, ipReverseDns = ptr, onlineNote = note)
    }

    private suspend fun domainOnline(s: LookupState): LookupState = coroutineScope {
        val base = s.domain ?: return@coroutineScope s
        val host = base.domain
        val reg = com.victorious.browser.antiphish.DomainAnalyzer.registrableDomain(host)
        val jobs = DomainLookup.DNS_TYPES.associateWith { t -> async { net.dns(if (t == "A" || t == "AAAA" || t == "CNAME") host else reg, t) } }
        val rdapJob = async { net.rdap(Rdap.domainUrl(reg)) }
        var info = DomainLookup.withDns(base, jobs.mapValues { it.value.await() })
        rdapJob.await().fold(
            { info = DomainLookup.withRdap(info, it) },
            { info = info.copy(rdapError = it.message ?: "RDAP lookup failed") },
        )
        s.copy(domain = info)
    }

    private suspend fun emailOnline(s: LookupState): LookupState = coroutineScope {
        val e = s.email ?: return@coroutineScope s
        if (e.domain.isBlank()) return@coroutineScope s.copy(onlineNote = "No domain to check")
        val mx = async { net.dns(e.domain, "MX") }
        val txt = async { net.dns(e.domain, "TXT") }
        val dm = async { net.dns("_dmarc." + e.domain, "TXT") }
        fun txts(r: Result<Doh.Answer>) = r.getOrNull()?.records?.filter { it.type == "TXT" }?.map { it.data }
        val mxR = mx.await(); val txtR = txt.await(); val dmR = dm.await()
        val mxList = mxR.getOrNull()?.records?.filter { it.type == "MX" }?.map { it.data }
        val err = if (mxR.isFailure && txtR.isFailure) mxR.exceptionOrNull()?.message ?: "DNS lookup failed" else null
        s.copy(email = EmailLookup.withDns(e, mxList ?: if (mxR.isSuccess) emptyList() else null, txts(txtR), txts(dmR), err))
    }

    private suspend fun addressOnline(s: LookupState): LookupState {
        // Nominatim asks for at most one request per second; one tap sends one request.
        val r = net.get(
            AddressLookup.nominatimUrl(s.value),
            256 * 1024,
            mapOf("User-Agent" to AddressLookup.USER_AGENT, "Accept" to "application/json", "Accept-Language" to "en"),
        )
        if (r.status != 200) return s.copy(places = null, onlineNote = r.error ?: "Address search failed")
        return AddressLookup.parseNominatim(r.text()).fold(
            { s.copy(places = it, onlineNote = if (it.isEmpty()) "No matches found" else null) },
            { s.copy(places = null, onlineNote = "Could not read the address search response") },
        )
    }

    private fun saveHistory(s: LookupState) {
        if (s.privateMode) return
        val summary = when (s.type) {
            LookupType.PHONE -> s.phone?.let { listOfNotNull(it.countryName, it.location, it.lineType).joinToString(" · ") } ?: (s.phoneError ?: "")
            LookupType.IP -> listOfNotNull(s.ip?.scope, s.ipRdap?.name).joinToString(" · ")
            LookupType.EMAIL -> s.email?.let { (if (it.validSyntax) "Valid syntax" else "Invalid syntax") + (if (it.disposable) " · disposable" else "") } ?: ""
            LookupType.DOMAIN -> s.domain?.let { listOfNotNull(it.registrar, it.a.firstOrNull()).joinToString(" · ") } ?: ""
            LookupType.ADDRESS -> s.places?.firstOrNull()?.displayName ?: s.address?.kind ?: ""
            LookupType.UNKNOWN -> ""
        }
        history.add(LookupHistoryEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), s.type, s.value.take(300), summary.take(300)))
    }
}
