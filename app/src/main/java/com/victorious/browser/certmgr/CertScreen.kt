package com.victorious.browser.certmgr

import com.victorious.browser.ui.components.NeonToolHeader
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Certs screen: export the local inspection CA, show its SHA-256 fingerprint,
 * launch the guided (manual) OS install flow, and optionally regenerate the root.
 */
@Composable
fun CertScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var fingerprint by remember { mutableStateOf("…") }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmRegen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun refreshFingerprint() {
        scope.launch {
            fingerprint = withContext(Dispatchers.IO) {
                runCatching { CaExportManager.fingerprint(context) }.getOrDefault("(unavailable)")
            }
        }
    }
    remember { refreshFingerprint(); true }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        NeonToolHeader(title = "Inspection CA", onBack = onBack)
        Text(
            "Export and (manually) install the local inspection root used by the " +
                "intercepting proxy. This browser already trusts it for its OWN WebView " +
                "via network_security_config. Other apps will NOT trust a user-installed " +
                "CA on modern Android — installing it is an OS step only you can complete.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(12.dp)) {
                Text("CA SHA-256 fingerprint", style = MaterialTheme.typography.titleSmall, color = NeonCyan)
                Text(
                    fingerprint,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Generated on this device for this install only. This browser trusts it " +
                        "only while the inspection proxy is running.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    status = "Exporting…"
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            runCatching { CaExportManager.exportBoth(context) }
                        }
                        busy = false
                        status = res.fold(
                            onSuccess = { "Exported PEM → ${it.pemLocation ?: "failed"}; CRT → ${it.derLocation ?: "failed"}" },
                            onFailure = { "Export failed: ${it.message}" },
                        )
                    }
                },
            ) { Text("Export CA") }
            OutlinedButton(onClick = {
                val intent = CaInstallHelper.installIntent(context)
                val ok = intent != null && runCatching { context.startActivity(intent); true }.getOrDefault(false)
                if (!ok) {
                    runCatching { context.startActivity(CaInstallHelper.securitySettingsIntent()) }
                    status = "Opened Security settings — install the exported CA manually."
                } else {
                    status = "Opened OS certificate installer — confirm the install."
                }
            }) { Text("Install CA") }
            OutlinedButton(onClick = {
                runCatching { context.startActivity(CaInstallHelper.securitySettingsIntent()) }
            }) { Text("Security settings") }
        }

        Spacer(Modifier.height(12.dp))
        Text("Guided install steps", style = MaterialTheme.typography.titleSmall, color = NeonCyan)
        CaInstallHelper.steps.forEach { step ->
            Text("• $step", style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(12.dp))
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(12.dp)) {
                Text("Regenerate root", style = MaterialTheme.typography.titleSmall, color = NeonMagenta)
                Text(
                    "Generates a brand-new root for this install. It takes effect on the next " +
                        "proxy start, and this browser keeps intercepting with it. WARNING: any " +
                        "copy you exported or installed elsewhere stops working and must be " +
                        "exported again.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy, onClick = { confirmRegen = true }) {
                        Text("Regenerate…")
                    }
                }
            }
        }

        status?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = NeonMagenta)
        }
        Spacer(Modifier.height(12.dp))
    }

    if (confirmRegen) {
        AlertDialog(
            onDismissRequest = { confirmRegen = false },
            title = { Text("Regenerate inspection root?") },
            text = {
                Text(
                    "This creates a new root key + cert for this install. Any previously " +
                        "exported or installed copy will stop working and must be exported " +
                        "again. Restart the proxy to use it. Continue?",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRegen = false
                    busy = true
                    status = "Regenerating…"
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            runCatching { LocalCaProvider.persistRegenerated(context) }
                        }
                        busy = false
                        status = res.fold(
                            onSuccess = { "Regenerated. Restart the proxy; re-export any copies." },
                            onFailure = { "Regenerate failed: ${it.message}" },
                        )
                        refreshFingerprint()
                    }
                }) { Text("Regenerate", color = NeonMagenta) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRegen = false }) { Text("Cancel") }
            },
        )
    }
}
