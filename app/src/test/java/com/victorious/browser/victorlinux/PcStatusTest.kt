package com.victorious.browser.victorlinux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcStatusTest {
    private val pin = "a".repeat(64)
    private val pc = SavedPc(PcOrigin("https", "192.168.1.50", 8080), "Desk", tunnel = false, pin = pin)

    private fun report(id: String = "11111111-2222-3333-4444-555555555555", model: String? = "/secret/place/model.gguf", running: Boolean = true, fp: String? = pin) =
        """{"schema":1,"pc":{"id":"$id","name":"desk"},"generated_at":"t",
           "hardware":{"ram_total":34359738368,"gpus":[{"vendor":"amd","name":"RX 6800 XT","vram_total":17179869184}],"backend":"vulkan"},
           "runtime":{"running":$running,"model":${model?.let { "\"$it\"" } ?: "null"},"context":8192,"gpu_layers":99,"generation_check":{"state":"verified"}},
           "models":[{"name":"model.gguf","fit":"fits","ctx":8192}],
           "transport":{"tls":true,"tls_fingerprint_sha256":${fp?.let { "\"$it\"" } ?: "null"}},
           "privacy":"x"}"""

    @Test
    fun parsesSchemaOneAndDropsPaths() {
        val r = CompanionReport.parse(report())!!
        assertEquals("model.gguf", r.model)
        assertEquals(listOf("RX 6800 XT"), r.gpus)
        assertEquals("verified", r.generationCheck)
        assertEquals(8192L, r.context)
        assertEquals(pin, r.tlsFingerprint)
    }

    @Test
    fun rejectsReportsItCantUse() {
        assertNull(CompanionReport.parse("not json"))
        assertNull(CompanionReport.parse("""{"schema":2,"pc":{"id":"x"}}"""))
        assertNull(CompanionReport.parse("""{"schema":1}"""))
        assertNull(CompanionReport.parse(report(id = "unknown")))
    }

    @Test
    fun mapsEveryNamedState() {
        val ok = PcStatus.classify(pc, PcReply.Http(200, report()))
        assertTrue(ok is PcState.Connected && ok.firstCheck)
        assertEquals(PcState.Offline, PcStatus.classify(pc, PcReply.Unreachable("ConnectException")))
        assertEquals(PcState.TunnelDown, PcStatus.classify(pc.copy(tunnel = true), PcReply.Unreachable("x")))
        assertEquals(PcState.BadKey, PcStatus.classify(pc, PcReply.Http(401, "")))
        assertEquals(PcState.BadKey, PcStatus.classify(pc, PcReply.Http(403, "")))
        assertTrue(PcStatus.classify(pc, PcReply.BadCertificate("b".repeat(64), false)) is PcState.CertificateProblem)
        assertTrue(PcStatus.classify(pc, PcReply.Http(200, "{}")) is PcState.Unsupported)
        assertTrue(PcStatus.classify(pc, PcReply.Http(500, "")) is PcState.Unsupported)
        val pinned = PcStatus.afterCheck(pc, ok)
        assertEquals("11111111-2222-3333-4444-555555555555", pinned.pcId)
        assertEquals("model.gguf", pinned.lastModel)
        assertTrue(PcStatus.classify(pinned, PcReply.Http(200, report(id = "m-" + "f".repeat(32)))) is PcState.DifferentPc)
        val changed = PcStatus.classify(pinned, PcReply.Http(200, report(model = "other.gguf")))
        assertTrue(changed is PcState.ModelChanged)
        assertEquals("other.gguf", PcStatus.acceptModel(pinned, changed as PcState.ModelChanged).lastModel)
        // No model running is still Connected.
        assertTrue(PcStatus.classify(pinned, PcReply.Http(200, report(model = null, running = false))) is PcState.Connected)
        // The report's own fingerprint must agree with the pin.
        assertTrue(PcStatus.classify(pinned, PcReply.Http(200, report(fp = "c".repeat(64)))) is PcState.CertificateProblem)
    }

    @Test
    fun firstCheckDoesNotPinFromAFailure() {
        assertEquals(pc, PcStatus.afterCheck(pc, PcState.Offline))
        assertEquals(pc, PcStatus.afterCheck(pc, PcState.Unsupported("x")))
    }
}
