package com.victorious.browser.victorlinux

import org.json.JSONObject

/**
 * The parts of VictorLinux's `GET /victor/companion` report (schema 1) the status card shows.
 * Keys follow VictorLinux's companion.py; everything except schema and pc.id is optional.
 * Paths never reach the screen: a model name is cut to its file name.
 */
data class CompanionReport(
    val pcId: String,
    val hostName: String,
    val running: Boolean,
    val model: String?,
    val backend: String?,
    val context: Long?,
    val gpuLayers: Long?,
    val generationCheck: String?,
    val gpus: List<String>,
    val ramTotal: Long?,
    val tls: Boolean,
    val tlsFingerprint: String?,
    val topModels: List<Pair<String, String?>>,
) {
    companion object {
        /** Null when the body isn't a usable schema-1 report. */
        fun parse(body: String): CompanionReport? {
            val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
            if (o.optInt("schema", -1) != 1) return null
            val pc = o.optJSONObject("pc") ?: return null
            val id = pc.optString("id").trim()
            if (id.isEmpty() || id.equals("unknown", ignoreCase = true) || id.length > 64) return null
            val hw = o.optJSONObject("hardware")
            val rt = o.optJSONObject("runtime")
            val tr = o.optJSONObject("transport")
            val gpus = hw?.optJSONArray("gpus")
            val models = o.optJSONArray("models")
            return CompanionReport(
                pcId = id,
                hostName = pc.optString("name").take(80),
                running = rt?.optBoolean("running", false) ?: false,
                model = rt?.optStringOrNull("model")?.let(::fileName),
                backend = rt?.optStringOrNull("backend") ?: hw?.optStringOrNull("backend"),
                context = rt?.optLongOrNull("context"),
                gpuLayers = rt?.optLongOrNull("gpu_layers"),
                generationCheck = rt?.optJSONObject("generation_check")?.optStringOrNull("state"),
                gpus =
                    buildList {
                        if (gpus != null) {
                            for (i in 0 until minOf(gpus.length(), 4)) {
                                gpus.optJSONObject(i)?.optStringOrNull("name")?.let { add(it.take(60)) }
                            }
                        }
                    },
                ramTotal = hw?.optLongOrNull("ram_total"),
                tls = tr?.optBoolean("tls", false) ?: false,
                tlsFingerprint = PcFingerprint.normalize(tr?.optStringOrNull("tls_fingerprint_sha256")),
                topModels =
                    buildList {
                        if (models != null) {
                            for (i in 0 until minOf(models.length(), 5)) {
                                val m = models.optJSONObject(i) ?: continue
                                val n = m.optStringOrNull("name")?.let(::fileName) ?: continue
                                add(n to m.optStringOrNull("fit"))
                            }
                        }
                    },
            )
        }

        /** "/a/b/model.gguf" → "model.gguf", so a path never shows or gets stored. */
        fun fileName(text: String): String = text.substringAfterLast('/').substringAfterLast('\\').take(120)

        private fun JSONObject.optStringOrNull(k: String): String? =
            if (has(k) && !isNull(k)) optString(k).trim().takeIf { it.isNotEmpty() } else null

        private fun JSONObject.optLongOrNull(k: String): Long? =
            if (has(k) && !isNull(k)) (opt(k) as? Number)?.toLong() else null
    }
}

/** The states the status card can show, named as in VictorLinux's companion-api.md. */
sealed interface PcState {
    data class Connected(val report: CompanionReport, val firstCheck: Boolean) : PcState

    data object Offline : PcState

    data object TunnelDown : PcState

    data object BadKey : PcState

    data class CertificateProblem(val presented: String?, val wrongHost: Boolean) : PcState

    data class DifferentPc(val report: CompanionReport) : PcState

    data class ModelChanged(val report: CompanionReport, val before: String?) : PcState

    data class Unsupported(val detail: String) : PcState
}

object PcStatus {
    /** Turns one Check PC reply into a state, given what was pinned before. Pure. */
    fun classify(pc: SavedPc, reply: PcReply): PcState =
        when (reply) {
            is PcReply.Unreachable -> if (pc.tunnel) PcState.TunnelDown else PcState.Offline
            is PcReply.BadCertificate -> PcState.CertificateProblem(reply.presented, reply.wrongHost)
            PcReply.NotSaved -> PcState.Unsupported("Refused: not the saved address")
            is PcReply.Http ->
                when (reply.code) {
                    401, 403 -> PcState.BadKey
                    200 -> {
                        val r = CompanionReport.parse(reply.body)
                        when {
                            r == null -> PcState.Unsupported("Not a schema 1 report")
                            !pc.origin.isPlain && r.tls && r.tlsFingerprint != null && r.tlsFingerprint != pc.pin ->
                                PcState.CertificateProblem(r.tlsFingerprint, wrongHost = false)
                            pc.pcId != null && r.pcId != pc.pcId -> PcState.DifferentPc(r)
                            pc.lastModel != null && r.running && r.model != pc.lastModel -> PcState.ModelChanged(r, pc.lastModel)
                            else -> PcState.Connected(r, firstCheck = pc.pcId == null)
                        }
                    }
                    else -> PcState.Unsupported("HTTP ${reply.code}")
                }
        }

    /** What to save after a check: pin the id on the first good check, and track the model. */
    fun afterCheck(pc: SavedPc, state: PcState): SavedPc =
        when (state) {
            is PcState.Connected ->
                pc.copy(pcId = pc.pcId ?: state.report.pcId, lastModel = if (state.report.running) state.report.model ?: pc.lastModel else pc.lastModel)
            else -> pc
        }

    /** The owner said "Use this model" after Model changed. */
    fun acceptModel(pc: SavedPc, state: PcState.ModelChanged): SavedPc = pc.copy(lastModel = state.report.model)

    /** The owner said "This is a new PC": pin the new id and model. */
    fun acceptNewPc(pc: SavedPc, state: PcState.DifferentPc): SavedPc =
        pc.copy(pcId = state.report.pcId, lastModel = state.report.model)

    /** Short headline and colour group for the card and the widget. */
    fun headline(state: PcState): Pair<String, Tone> =
        when (state) {
            is PcState.Connected -> "Connected" to Tone.OK
            PcState.Offline -> "Offline" to Tone.WARN
            PcState.TunnelDown -> "Tunnel down" to Tone.WARN
            PcState.BadKey -> "Bad key" to Tone.DANGER
            is PcState.CertificateProblem -> "Wrong host or certificate problem" to Tone.DANGER
            is PcState.DifferentPc -> "A different PC answered" to Tone.DANGER
            is PcState.ModelChanged -> "Model changed" to Tone.WARN
            is PcState.Unsupported -> "Unsupported report" to Tone.WARN
        }

    fun detail(state: PcState): String =
        when (state) {
            is PcState.Connected ->
                if (state.report.running) {
                    "${state.report.hostName.ifBlank { "PC" }} is running ${state.report.model ?: "a model"}."
                } else {
                    "${state.report.hostName.ifBlank { "PC" }} is up. No model running."
                }
            PcState.Offline -> "Can't reach the PC at the saved address. Check it's on and Remote access is enabled."
            PcState.TunnelDown -> "The tunnel on this phone isn't reaching the PC. Start adb reverse, the SSH forward or the mesh again."
            PcState.BadKey -> "The PC rejected this key. It may have been rotated or revoked. Paste a new one from Remote access."
            is PcState.CertificateProblem ->
                if (state.wrongHost) {
                    "The certificate matches the pin but isn't for this address. Check the address, or run victor-tls-cert with this address on the PC."
                } else {
                    "The certificate doesn't match the one you pinned. If you replaced it on purpose, compare the new fingerprint and edit the PC."
                }
            is PcState.DifferentPc -> "This isn't the PC you paired. Its id changed, so it's another PC or its storage was set up again."
            is PcState.ModelChanged -> "Was ${state.before ?: "unknown"}, now ${state.report.model ?: "unknown"}."
            is PcState.Unsupported -> "This PC's reply isn't a format this app can read (${state.detail}). Update VictorLinux or this app."
        }

    enum class Tone { OK, WARN, DANGER }
}
