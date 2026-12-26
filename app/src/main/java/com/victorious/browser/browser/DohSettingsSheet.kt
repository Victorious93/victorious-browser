package com.victorious.browser.browser

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.victorious.browser.ui.theme.CharcoalElevated
import com.victorious.browser.ui.theme.CharcoalLine
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import com.victorious.browser.ui.theme.OnDark
import com.victorious.browser.ui.theme.OnDarkMuted
import com.victorious.browser.ui.theme.StatusDanger
import com.victorious.browser.ui.theme.StatusOk
import com.victorious.browser.ui.theme.StatusWarn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DohBg = Color(0xFF0B0F1A)

/**
 * Dark-neon Encrypted DNS (DNS-over-HTTPS / DoH) settings dialog.
 *
 * Honestly explains Android's split DNS model:
 * - When the local proxy is ON, proxied WebView traffic uses this RFC 8484 DoH
 *   resolver (bypassing local/LAN/mesh hosts so fleet panels keep working).
 * - When the local proxy is OFF, Android WebView uses system DNS / Android Private DNS,
 *   which can be opened directly from this sheet.
 */
@Composable
fun DohSettingsDialog(
    currentProvider: DohProvider,
    currentCustomUrl: String,
    proxyRunning: Boolean,
    onSelectProvider: (DohProvider) -> Unit,
    onSaveCustomUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var customUrlInput by remember(currentCustomUrl) { mutableStateOf(currentCustomUrl) }
    var customUrlError by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<DohLogic.TestResult?>(null) }

    val activeEndpoint = DohLogic.activeEndpoint(currentProvider, currentCustomUrl)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            color = DohBg,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Encrypted DNS (DoH)",
                        color = NeonCyan,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = OnDarkMuted)
                    }
                }

                // Honest status banner
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (proxyRunning && activeEndpoint != null) StatusOk.copy(alpha = 0.6f) else StatusWarn.copy(alpha = 0.5f),
                            RoundedCornerShape(10.dp),
                        )
                        .background(CharcoalElevated, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                ) {
                    val statusHeadline = when {
                        activeEndpoint == null -> "System DNS active"
                        proxyRunning -> "DoH active on local proxy (${currentProvider.label})"
                        else -> "DoH configured (${currentProvider.label}) — local proxy is off"
                    }
                    Text(
                        text = statusHeadline,
                        color = if (proxyRunning && activeEndpoint != null) StatusOk else StatusWarn,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "When the built-in local proxy is ON, WebView traffic resolves public hostnames over encrypted DNS-over-HTTPS (local, LAN, and mesh hosts always bypass DoH so fleet panels keep working). When the proxy is OFF, Android WebView follows Android's system Private DNS.",
                        color = OnDarkMuted,
                        fontSize = 12.sp,
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Provider list
                DohProvider.entries.forEach { provider ->
                    val selected = provider == currentProvider
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectProvider(provider)
                                DohHostResolver.sharedCache.clear()
                                testResult = null
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                onSelectProvider(provider)
                                DohHostResolver.sharedCache.clear()
                                testResult = null
                            },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = NeonCyan,
                                unselectedColor = OnDarkMuted,
                            ),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = provider.label,
                                color = if (selected) NeonCyan else OnDark,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = provider.description,
                                color = OnDarkMuted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }

                if (currentProvider == DohProvider.CUSTOM) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customUrlInput,
                        onValueChange = {
                            customUrlInput = it
                            customUrlError = null
                        },
                        label = { Text("Custom HTTPS DoH URL") },
                        placeholder = { Text("https://dns.example.com/dns-query") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (customUrlError != null) {
                        Text(customUrlError.orEmpty(), color = StatusDanger, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            val validated = DohLogic.validateCustomDohUrl(customUrlInput)
                            if (validated == null) {
                                customUrlError = "Must be a valid https:// URL (plain http:// is not allowed for DoH)."
                            } else {
                                customUrlError = null
                                onSaveCustomUrl(validated)
                                DohHostResolver.sharedCache.clear()
                                testResult = null
                            }
                        },
                    ) {
                        Text("Save custom endpoint", color = NeonCyan)
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = CharcoalLine)
                Spacer(Modifier.height(12.dp))

                // Live self-test + Android Private DNS shortcut
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        enabled = !testing && activeEndpoint != null,
                        onClick = {
                            val ep = activeEndpoint ?: return@Button
                            testing = true
                            testResult = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    DohLogic.testEndpoint(ep, "example.com")
                                }
                                testResult = res
                                testing = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DohBg),
                    ) {
                        Text("Test DoH")
                    }

                    OutlinedButton(
                        onClick = {
                            val wireless = Intent(Settings.ACTION_WIRELESS_SETTINGS)
                            val fallback = Intent(Settings.ACTION_SETTINGS)
                            runCatching { context.startActivity(wireless) }
                                .recoverCatching { context.startActivity(fallback) }
                                .onFailure {
                                    Toast.makeText(context, "Could not open Android Network settings", Toast.LENGTH_SHORT).show()
                                }
                        },
                    ) {
                        Text("Android Private DNS", color = NeonMagenta)
                    }
                }

                if (testing) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = NeonCyan, modifier = Modifier.height(18.dp))
                        Text("Resolving example.com over HTTPS…", color = OnDarkMuted, fontSize = 12.sp)
                    }
                }

                testResult?.let { res ->
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (res.success) StatusOk.copy(alpha = 0.6f) else StatusDanger.copy(alpha = 0.6f),
                                RoundedCornerShape(10.dp),
                            )
                            .background(CharcoalElevated, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                    ) {
                        if (res.success) {
                            Text(
                                text = "DoH OK · ${res.latencyMs} ms",
                                color = StatusOk,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${res.host} → ${res.addresses.joinToString(", ")}",
                                color = OnDark,
                                fontSize = 12.sp,
                            )
                        } else {
                            Text(
                                text = "DoH test failed (${res.latencyMs} ms)",
                                color = StatusDanger,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = res.error ?: "Unknown error",
                                color = OnDarkMuted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
