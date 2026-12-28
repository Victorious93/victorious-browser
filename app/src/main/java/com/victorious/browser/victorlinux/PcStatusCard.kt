package com.victorious.browser.victorlinux

import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.StatusDanger
import com.victorious.browser.ui.theme.StatusOk
import com.victorious.browser.ui.theme.StatusWarn
import kotlinx.coroutines.launch

/**
 * The last Check PC result, without anything secret: headline, tone, one line and when. Prefs
 * "victorlinux_status", read by the home-screen widget.
 */
object PcStatusCache {
    private const val PREFS = "victorlinux_status"

    data class Entry(val headline: String, val tone: PcStatus.Tone, val detail: String, val atMs: Long, val label: String)

    fun write(context: Context, pc: SavedPc, state: PcState) {
        val (headline, tone) = PcStatus.headline(state)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("headline", headline)
            .putString("tone", tone.name)
            .putString("detail", PcStatus.detail(state))
            .putString("label", pc.label)
            .putLong("at", System.currentTimeMillis())
            .apply()
    }

    fun read(context: Context): Entry? {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val headline = p.getString("headline", null) ?: return null
        val tone = runCatching { PcStatus.Tone.valueOf(p.getString("tone", "WARN")!!) }.getOrDefault(PcStatus.Tone.WARN)
        return Entry(headline, tone, p.getString("detail", "").orEmpty(), p.getLong("at", 0L), p.getString("label", "").orEmpty())
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** Set by the widget; the screen calls it after each check so the widget updates. */
    @Volatile var onChanged: ((Context) -> Unit)? = null
}

fun PcStatus.Tone.color(): Color =
    when (this) {
        PcStatus.Tone.OK -> StatusOk
        PcStatus.Tone.WARN -> StatusWarn
        PcStatus.Tone.DANGER -> StatusDanger
    }

/** Saved PC: Check PC, the result in plain words, and Edit / Remove. */
@Composable
fun PcStatusCard(
    pc: SavedPc,
    keyBox: PcKeyBox,
    onPcChanged: (SavedPc) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<PcState?>(null) }
    var checking by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    fun record(next: PcState) {
        state = next
        PcStatusCache.write(context, pc, next)
        PcStatusCache.onChanged?.invoke(context)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, NeonCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(pc.label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(pc.origin.base + if (pc.tunnel) " · tunnel" else "", color = NeonCyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        if (pc.origin.isPlain) Text("No TLS: key and replies are not encrypted.", color = StatusDanger, fontSize = 12.sp)
        pc.pin?.let { Text("Pinned certificate ${PcFingerprint.pretty(it).take(23)}…", color = Color(0xFF9AA3B5), fontSize = 11.sp, fontFamily = FontFamily.Monospace) }

        val s = state
        if (s != null) {
            val (headline, tone) = PcStatus.headline(s)
            Text(headline, color = tone.color(), fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Text(PcStatus.detail(s), color = Color.White, fontSize = 13.sp)
            ReportFacts(s)
            when (s) {
                is PcState.ModelChanged ->
                    OutlinedButton(onClick = {
                        val next = PcStatus.acceptModel(pc, s)
                        onPcChanged(next)
                        record(PcState.Connected(s.report, firstCheck = false))
                    }) { Text("Use this model") }
                is PcState.DifferentPc ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val next = PcStatus.acceptNewPc(pc, s)
                            onPcChanged(next)
                            record(PcState.Connected(s.report, firstCheck = true))
                        }) { Text("This is a new PC") }
                        TextButton(onClick = onEdit) { Text("Wrong address", color = NeonCyan) }
                    }
                is PcState.CertificateProblem, PcState.BadKey -> TextButton(onClick = onEdit) { Text("Edit PC", color = NeonCyan) }
                else -> {}
            }
        } else {
            Text("Not checked yet.", color = Color(0xFF9AA3B5), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            Button(enabled = !checking, onClick = {
                val key = keyBox.get()
                if (key == null) {
                    record(PcState.BadKey)
                    return@Button
                }
                checking = true
                scope.launch {
                    val reply = PcHttp.get(pc, "/victor/companion", key)
                    val next = PcStatus.classify(pc, reply)
                    val updated = PcStatus.afterCheck(pc, next)
                    if (updated != pc) onPcChanged(updated)
                    record(next)
                    checking = false
                }
            }) { Text(if (checking) "Checking…" else "Check PC") }
            OutlinedButton(onClick = onEdit) { Text("Edit") }
            TextButton(onClick = { confirmRemove = true }) { Text("Remove", color = StatusDanger) }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove this PC?") },
            text = { Text("This deletes the saved key, the pinned certificate and the pinned PC id from this phone. Nothing changes on the PC.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    PcStatusCache.clear(context)
                    PcStatusCache.onChanged?.invoke(context)
                    onRemove()
                }) { Text("Remove", color = StatusDanger) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun ReportFacts(state: PcState) {
    val r =
        when (state) {
            is PcState.Connected -> state.report
            is PcState.ModelChanged -> state.report
            is PcState.DifferentPc -> state.report
            else -> null
        } ?: return
    val muted = Color(0xFF9AA3B5)
    val lines =
        buildList {
            if (r.gpus.isNotEmpty()) add("GPU: ${r.gpus.joinToString(", ")}")
            r.backend?.let { add("Backend: $it") }
            if (r.running) {
                r.context?.let { add("Context: $it") }
                r.gpuLayers?.let { add("GPU layers: $it") }
                r.generationCheck?.let { add("Generation check: $it") }
            }
            add(if (r.tls) "TLS on" else "TLS off")
            if (r.topModels.isNotEmpty()) {
                add("Models: " + r.topModels.joinToString(", ") { (n, fit) -> if (fit != null) "$n ($fit)" else n })
            }
        }
    lines.forEach { Text(it, color = muted, fontSize = 12.sp) }
}
