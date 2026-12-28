package com.victorious.browser.filescan

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.victorious.browser.browser.DownloadLogic
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.urltools.VirusTotalSettings

/** Dark neon sheet background (#0B0F1A), even if a light theme is chosen. */
val ScanSheetBackground = Color(0xFF0B0F1A)
private val ScanText = Color(0xFFE7E9EE)
private val ScanMuted = Color(0xFF9AA0AB)
private val Ok = Color(0xFF28E07B)
private val Warn = Color(0xFFFFB020)
private val Danger = Color(0xFFFF4D6A)

fun verdictColor(v: Verdict): Color = when (v) {
    Verdict.CLEAN -> Ok
    Verdict.UNKNOWN -> ScanMuted
    Verdict.SUSPICIOUS -> Warn
    Verdict.KNOWN_MALWARE -> Danger
}

private fun severityColor(s: Severity): Color = when (s) {
    Severity.INFO -> ScanText
    Severity.WARN -> Warn
    Severity.DANGER -> Danger
}

/** Result sheet: verdict, reasons with sources, SHA-256 with copy, APK details, Keep / Delete / Share hash. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanResultSheet(
    scan: StoredScan?,
    scanning: Boolean,
    error: String?,
    canDelete: Boolean,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
    onRescanOnline: (() -> Unit)?,
) {
    val context = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var confirmDelete by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onKeep, sheetState = state, containerColor = ScanSheetBackground) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)
                .heightIn(max = 640.dp).verticalScroll(rememberScrollState()),
        ) {
            Text("File scan", color = NeonCyan, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            if (scanning) {
                Text("Scanning…", color = ScanText)
            }
            if (error != null) {
                Text(error, color = Danger)
            }
            if (scan != null) {
                Text(scan.fileName, color = ScanText, style = MaterialTheme.typography.titleSmall)
                Text(DownloadLogic.formatBytes(scan.sizeBytes), color = ScanMuted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    scan.verdict.label.uppercase(),
                    color = verdictColor(scan.verdict),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(scan.summary, color = ScanText, style = MaterialTheme.typography.bodyMedium)
                if (scan.deleted) Text("This file was deleted.", color = NeonMagenta, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Text("SHA-256 fingerprint", color = NeonCyan, style = MaterialTheme.typography.labelLarge)
                Text(scan.sha256, color = ScanText, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("SHA-256", scan.sha256))
                    Toast.makeText(context, "SHA-256 copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy SHA-256", color = NeonCyan) }
                HorizontalDivider()
                Text("Findings", color = NeonCyan, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                scan.findings.forEach { f ->
                    Column(Modifier.padding(vertical = 3.dp)) {
                        Text(f.text, color = severityColor(f.severity), style = MaterialTheme.typography.bodySmall)
                        Text("Source: " + f.source, color = ScanMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }
                scan.apk?.let { apk ->
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Text("App (APK) details", color = NeonCyan, style = MaterialTheme.typography.labelLarge)
                    Text("Package: " + (apk.packageName ?: "unknown"), color = ScanText, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Version: " + (apk.versionName ?: "unknown") + (apk.versionCode?.let { " ($it)" } ?: ""),
                        color = ScanText, style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Permissions: ${apk.permissions.size} (${apk.dangerousCount} sensitive)",
                        color = ScanText, style = MaterialTheme.typography.bodySmall,
                    )
                    apk.permissions.forEach { p ->
                        Text(
                            (if (p.dangerous) "⚠ " else "• ") + p.name.substringAfterLast('.'),
                            color = if (p.dangerous) NeonMagenta else ScanMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Text("Signer certificate SHA-256:", color = ScanText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    if (apk.signerSha256.isEmpty()) {
                        Text("none read", color = ScanMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    apk.signerSha256.forEach {
                        Text(it, color = ScanMuted, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onKeep) { Text("Keep", color = NeonCyan) }
                    if (canDelete && !scan.deleted) {
                        TextButton(onClick = { confirmDelete = true }) { Text("Delete file", color = NeonMagenta) }
                    }
                    TextButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "SHA-256 of ${scan.fileName}: ${scan.sha256}")
                        }
                        runCatching { context.startActivity(Intent.createChooser(send, "Share hash")) }
                    }) { Text("Share hash", color = NeonCyan) }
                }
                if (onRescanOnline != null) {
                    TextButton(onClick = onRescanOnline, enabled = !scanning) { Text("Scan again (with online checks if turned on)", color = NeonCyan) }
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = ScanSheetBackground,
            title = { Text("Delete this file?", color = ScanText) },
            text = { Text("The file is removed from the phone. This can't be undone.", color = ScanText) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = NeonMagenta) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = NeonCyan) } },
        )
    }
}

/** Scan settings shown at the top of the Downloads sheet. */
@Composable
fun DownloadScanSettingsSection(onScanFile: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { DownloadScanSettings.get(context) }
    val auto by settings.autoScan.collectAsState()
    val online by settings.onlineLookups.collectAsState()
    val vt = remember { VirusTotalSettings.get(context) }
    val vtKey by vt.apiKey.collectAsState()
    var abuseKeySaved by remember { mutableStateOf(settings.abuseChKey().isNotBlank()) }
    var abuseInput by remember { mutableStateOf("") }
    var showKeys by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Download safety", color = NeonCyan, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onScanFile) { Text("Scan a file…", color = NeonCyan) }
        }
        ScanToggle(
            "Scan downloads automatically",
            "Checks each finished download on this phone (file type, disguised names, risky content). Nothing is sent anywhere.",
            auto,
        ) { settings.setAutoScan(it) }
        ScanToggle(
            "Online fingerprint checks",
            "Off by default. When on, only the file's SHA-256 fingerprint (not the file) is sent to MalwareBazaar and, if you saved your own key, VirusTotal. Never done automatically for private-tab downloads.",
            online,
        ) { settings.setOnlineLookups(it) }
        TextButton(onClick = { showKeys = !showKeys }) {
            Text(if (showKeys) "Hide keys" else "Keys for online checks…", color = NeonCyan)
        }
        if (showKeys) {
            Text(
                "MalwareBazaar (abuse.ch) needs a free Auth-Key from auth.abuse.ch. It is the same key Check link uses for URLhaus, stored encrypted. " +
                    if (abuseKeySaved) "A key is saved." else "No key saved.",
                color = ScanMuted, style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = abuseInput,
                    onValueChange = { abuseInput = it },
                    label = { Text("abuse.ch Auth-Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                TextButton(onClick = {
                    settings.setAbuseChKey(abuseInput)
                    abuseInput = ""
                    abuseKeySaved = settings.abuseChKey().isNotBlank()
                }, enabled = abuseInput.isNotBlank()) { Text("Save", color = NeonCyan) }
                if (abuseKeySaved) {
                    TextButton(onClick = {
                        settings.setAbuseChKey("")
                        abuseKeySaved = false
                    }) { Text("Remove", color = NeonMagenta) }
                }
            }
            Text(
                if (vtKey.isNotBlank()) "VirusTotal: your key from Check link is saved." else "VirusTotal: no key saved. Add your own key in Check link to use it.",
                color = ScanMuted, style = MaterialTheme.typography.bodySmall,
            )
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
}

@Composable
private fun ScanToggle(label: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = ScanText, style = MaterialTheme.typography.bodyMedium)
            Text(sub, color = ScanMuted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = NeonCyan, checkedTrackColor = NeonMagenta.copy(alpha = 0.5f)),
        )
    }
}
