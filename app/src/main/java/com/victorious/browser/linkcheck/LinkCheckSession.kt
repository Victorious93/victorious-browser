package com.victorious.browser.linkcheck

import android.content.Context
import com.victorious.browser.antiphish.AntiPhishSettings
import com.victorious.browser.antiphish.DomainAnalyzer
import com.victorious.browser.osint.research.SecretBox
import com.victorious.browser.urltools.UrlHausSettings
import com.victorious.browser.urltools.VirusTotalSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/** Everything known about the link being checked. */
data class CheckState(
    val input: String = "",
    val parsed: LinkInput.Parsed? = null,
    val structure: List<Finding> = emptyList(),
    val running: Boolean = false,
    val step: String? = null,
    val onlineDone: Boolean = false,
    val trace: TraceResult? = null,
    val finalStructure: List<Finding> = emptyList(),
    val cert: CertInspector.Report? = null,
    val domain: DomainFacts.Summary? = null,
    val nxdomain: Boolean = false,
    val reputation: List<Reputation.Result> = emptyList(),
    val headers: HeaderAnalysis.Report? = null,
    val verdict: Verdict? = null,
    val historyId: String = "",
    val privateMode: Boolean = false,
) {
    /** The address the link really ends at, when known (never a private address the trace refused). */
    val finalUrl: String?
        get() = trace?.takeIf { it.stopReason?.contains("private", true) != true }?.finalUrl
}

/** Combines every finding into one verdict. Pure. */
object LinkCheckVerdict {
    fun compute(s: CheckState): Verdict? {
        if (s.parsed == null) return null
        val all = buildList {
            addAll(s.structure)
            addAll(s.finalStructure)
            s.trace?.let { t -> addAll(RedirectFindings.of(s.parsed, t)) }
            s.cert?.let { addAll(CertInspector.findings(it)) }
            s.domain?.let { addAll(DomainFacts.findings(it, s.nxdomain)) }
            addAll(Reputation.findings(s.reputation))
            s.headers?.let { addAll(HeaderAnalysis.findings(it, s.parsed.isHttps)) }
        }
        return VerdictScorer.score(all, offlineOnly = !s.onlineDone)
    }

    /** Offline checks on where a redirect chain ended, labelled so they read clearly. */
    fun finalStructure(start: LinkInput.Parsed, finalUrl: String?, knownGood: Collection<String>): List<Finding> {
        val f = finalUrl?.let { LinkInput.parse(it) } ?: return emptyList()
        if (f.host == start.host) return emptyList()
        return UrlStructure.analyze(f, knownGood)
            .filter { it.code != "shortener" && it.code != "long" }
            .map { it.copy(code = "final_" + it.code, title = "Final page: " + it.title.replaceFirstChar { c -> c.lowercase() }) }
    }
}

/**
 * Runs one check: offline checks right away, online lookups only when asked.
 * Saves each finished check to the on-device history (not in private mode).
 */
class LinkCheckSession(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val net = LinkCheckNet(app)
    private val history = LinkCheckHistoryStore.get(app)
    private val settings = LinkCheckSettings.get(app)
    private val _state = MutableStateFlow(CheckState())
    val state: StateFlow<CheckState> = _state.asStateFlow()
    private var job: Job? = null

    val viaProxy: Boolean get() = net.viaProxy

    private fun knownGood(): Collection<String> =
        runCatching { AntiPhishSettings.get(app).knownGood.value }.getOrNull()?.ifEmpty { null }
            ?: com.victorious.browser.antiphish.KnownGoodBrands.DEFAULT_DOMAINS

    fun keys(): LinkCheckPlan.Keys {
        val box = SecretBox(app)
        return LinkCheckPlan.Keys(
            phishTank = settings.phishTank.value,
            urlHaus = UrlHausSettings.get(app).authKey.value.isNotBlank(),
            safeBrowsing = box.has(SecretBox.SAFE_BROWSING),
            virusTotal = VirusTotalSettings.get(app).apiKey.value.isNotBlank(),
        )
    }

    /** Offline checks only. Starts online checks too when the user turned that on. */
    fun check(input: String, privateMode: Boolean = _state.value.privateMode) {
        job?.cancel()
        val parsed = LinkInput.parse(LinkInput.extract(input) ?: input)
        val base = CheckState(
            input = input,
            parsed = parsed,
            structure = parsed?.let { UrlStructure.analyze(it, knownGood()) }.orEmpty(),
            historyId = UUID.randomUUID().toString(),
            privateMode = privateMode,
        )
        _state.value = base.copy(verdict = LinkCheckVerdict.compute(base))
        save()
        if (parsed != null && parsed.isHttp && settings.autoOnline.value) runOnline()
    }

    fun runOnline() {
        val s0 = _state.value
        val p = s0.parsed ?: return
        if (!p.isHttp || p.host.isEmpty() || s0.running) return
        val keys = keys()
        job = scope.launch {
            fun set(f: (CheckState) -> CheckState) = _state.update { s -> f(s).let { n -> n.copy(verdict = LinkCheckVerdict.compute(n)) } }
            set { it.copy(running = true, step = "Following redirects…") }
            val start = p.withoutUserInfo
            val trace = net.trace(start)
            val final = trace.finalUrl?.takeIf { trace.stopReason?.contains("private", true) != true }
            val finalParsed = final?.let { LinkInput.parse(it) } ?: p
            val html = if (RedirectTracer.isHtml(trace.header("Content-Type")) && trace.finalBody.isNotEmpty()) String(trace.finalBody, Charsets.UTF_8) else null
            set {
                it.copy(
                    trace = trace,
                    finalStructure = LinkCheckVerdict.finalStructure(p, final, knownGood()),
                    headers = if (trace.finalStatus != null) HeaderAnalysis.analyze(trace.finalHeaders, finalParsed.isHttps, html) else null,
                    step = "Looking up the site…",
                )
            }
            val host = finalParsed.host
            val certJob = async {
                if (finalParsed.isHttps && !UrlStructure.isPrivateAddress(host)) net.certificate(host, finalParsed.port ?: 443) else null
            }
            val domainJob = async { if (!UrlStructure.isPrivateAddress(host)) net.domain(host) else null }
            val target = final ?: start
            val repJobs = buildList {
                if (keys.phishTank) add(async { net.phishTank(target) })
                if (keys.urlHaus) add(async { net.urlHaus(target, UrlHausSettings.get(app).authKey.value) })
                if (keys.safeBrowsing) add(async {
                    val k = SecretBox(app).get(SecretBox.SAFE_BROWSING)
                    if (k.isNullOrBlank()) Reputation.Result("Google Safe Browsing", Reputation.Status.UNKNOWN, "Key unreadable, enter it again")
                    else net.safeBrowsing(target, k)
                })
                if (keys.virusTotal) add(async { net.virusTotal(target, VirusTotalSettings.get(app).apiKey.value) })
            }
            val cert = certJob.await()
            set { it.copy(cert = cert) }
            val dom = domainJob.await()
            set { it.copy(domain = dom?.first, nxdomain = dom?.second == true) }
            val reps = repJobs.map { it.await() }
            set { it.copy(reputation = reps, running = false, step = null, onlineDone = true) }
            save()
        }
    }

    fun cancel() {
        job?.cancel()
        _state.update { it.copy(running = false, step = null) }
    }

    private fun save() {
        val s = _state.value
        val p = s.parsed ?: return
        val v = s.verdict ?: return
        if (s.privateMode) return
        history.add(
            HistoryEntry(
                id = s.historyId,
                timeMs = System.currentTimeMillis(),
                url = p.original.take(2048),
                finalUrl = s.finalUrl?.take(2048),
                level = v.level,
                score = v.score,
                reasons = v.reasons.take(8).map { it.title },
                offlineOnly = v.offlineOnly,
            ),
        )
    }

    companion object {
        /** Registrable domain for display, or the host for IPs. */
        fun siteOf(host: String): String = if (DomainAnalyzer.isIpLiteral(host)) host else DomainAnalyzer.registrableDomain(host)
    }
}
