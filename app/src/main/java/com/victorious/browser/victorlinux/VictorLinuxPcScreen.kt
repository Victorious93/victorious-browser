package com.victorious.browser.victorlinux

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.ui.theme.StatusDanger
import com.victorious.browser.ui.theme.StatusWarn
import kotlinx.coroutines.launch

private val Background = Color(0xFF0B0F1A)
private val Muted = Color(0xFF9AA3B5)

/**
 * Tools → VictorLinux PC. With no PC saved it shows only the Add PC form. Nothing is sent to any
 * address until the owner saves it, and nothing is discovered on the network.
 */
@Composable
fun VictorLinuxPcScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember { PcStore(context) }
    val keys = remember { PcKeyBox(context) }
    var saved by remember { mutableStateOf(store.load()?.takeIf { keys.has() }) }
    var editing by remember { mutableStateOf(saved == null) }

    Column(
        modifier
            .fillMaxSize()
            .background(Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Back", color = NeonCyan) }
            Text("VictorLinux PC", color = NeonMagenta, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        val pc = saved
        if (editing || pc == null) {
            AddPcForm(
                existing = pc,
                onSaved = { next, key ->
                    keys.put(key)
                    store.save(next)
                    saved = next
                    editing = false
                    VictorLinuxPcWidget.updateAll(context)
                },
                onCancel = if (pc != null) ({ editing = false }) else null,
            )
        } else {
            PcStatusCard(
                pc = pc,
                keyBox = keys,
                onPcChanged = { next ->
                    store.save(next)
                    saved = next
                },
                onEdit = { editing = true },
                onRemove = {
                    keys.clear()
                    store.clear()
                    saved = null
                    editing = true
                    VictorLinuxPcWidget.updateAll(context)
                },
            )
        }
    }
}

@Composable
private fun AddPcForm(
    existing: SavedPc?,
    onSaved: (SavedPc, String) -> Unit,
    onCancel: (() -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var address by remember { mutableStateOf(existing?.origin?.base.orEmpty()) }
    var tunnel by remember { mutableStateOf(existing?.tunnel ?: false) }
    var plain by remember { mutableStateOf(existing?.origin?.isPlain ?: false) }
    var key by remember { mutableStateOf("") }
    var pinText by remember { mutableStateOf(existing?.pin?.let { PcFingerprint.pretty(it) }.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var fetching by remember { mutableStateOf(false) }
    var offered by remember { mutableStateOf<String?>(null) }

    val parsed = PcAddress.parse(address, allowPlain = plain)
    val ok = parsed as? PcAddress.Parsed.Ok

    Text(
        "Pair this phone with your VictorLinux PC's inference gateway. On the PC, open Control Center → Remote access, turn it on and create a key.",
        color = Muted,
        fontSize = 13.sp,
    )
    OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(
        address,
        { address = it; error = null },
        label = { Text("PC address, like 192.168.1.50 or https://pc.mesh:8080") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    when {
        address.isBlank() -> {}
        parsed is PcAddress.Parsed.Error -> Text(parsed.message, color = StatusWarn, fontSize = 12.sp)
        ok != null -> Text("Saves as ${ok.origin.base}", color = NeonCyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
    if (ok?.loopback == true && !tunnel) {
        Text(
            "127.0.0.1 and localhost on a phone are the phone, not the PC. Use the PC's network or mesh address, or tick the tunnel box if you run adb reverse or an SSH forward.",
            color = StatusWarn,
            fontSize = 12.sp,
        )
    }
    CheckRow(tunnel, { tunnel = it }, "This is a tunnel on this phone (adb reverse or SSH forward)")
    CheckRow(plain, { plain = it; pinText = if (it) "" else pinText }, "Trusted private link with no TLS (plain http)")
    if (plain) {
        Text(
            "Without TLS your key and replies travel unencrypted. Only use this on a link you trust, like a mesh or VPN. Turning on TLS on the PC (victor-tls-cert) is safer.",
            color = StatusDanger,
            fontSize = 12.sp,
        )
    }
    OutlinedTextField(
        key,
        { key = it },
        label = { Text(if (existing != null) "Key (leave empty to keep the saved one)" else "Key from Remote access") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    if (!plain) {
        OutlinedTextField(
            pinText,
            { pinText = it; error = null },
            label = { Text("Certificate SHA-256 fingerprint") },
            supportingText = { Text("Paste it from victor-tls-cert on the PC, or get it below and compare.") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            enabled = ok != null && !fetching,
            onClick = {
                val origin = ok?.origin ?: return@OutlinedButton
                fetching = true
                error = null
                scope.launch {
                    PcHttp.presentedFingerprint(origin)
                        .onSuccess { offered = it }
                        .onFailure { error = "Couldn't reach the PC to read its certificate. Check the address and that Remote access is on." }
                    fetching = false
                }
            },
        ) { Text(if (fetching) "Reading certificate…" else "Get fingerprint from the PC") }
    }
    error?.let { Text(it, color = StatusDanger, fontSize = 13.sp) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            val origin = ok?.origin
            val pin = PcFingerprint.normalize(pinText)
            val keepKey = existing != null && key.isBlank() && existing.origin == origin
            error =
                when {
                    origin == null -> (parsed as? PcAddress.Parsed.Error)?.message ?: "Enter the PC's address."
                    ok.loopback && !tunnel -> "Tick the tunnel box, or use the PC's own address."
                    key.isBlank() && !keepKey -> "Paste the key from the PC's Remote access."
                    !plain && pin == null -> "Paste the certificate fingerprint, or get it from the PC and compare."
                    else -> null
                }
            if (error != null || origin == null) return@Button
            // A new address, certificate or link type is a new pairing: the pinned PC id and model reset.
            val samePairing = existing != null && existing.origin == origin && existing.pin == pin
            val next =
                SavedPc(
                    origin = origin,
                    name = name,
                    tunnel = tunnel,
                    pin = if (plain) null else pin,
                    pcId = if (samePairing) existing?.pcId else null,
                    lastModel = if (samePairing) existing?.lastModel else null,
                )
            onSaved(next, key)
        }) { Text("Save PC") }
        onCancel?.let { cancel -> TextButton(onClick = cancel) { Text("Cancel", color = Muted) } }
    }

    offered?.let { fp ->
        AlertDialog(
            onDismissRequest = { offered = null },
            title = { Text("Compare this fingerprint") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("The PC at this address showed this certificate. On the PC, run victor-tls-cert and check that every pair matches before you trust it.")
                    Text(PcFingerprint.pretty(fp), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = NeonCyan)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pinText = PcFingerprint.pretty(fp)
                    offered = null
                }) { Text("They match") }
            },
            dismissButton = { TextButton(onClick = { offered = null }) { Text("They don't match") } },
        )
    }
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, color = Color.White, fontSize = 14.sp)
    }
}
