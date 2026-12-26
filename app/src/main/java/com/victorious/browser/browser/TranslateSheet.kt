package com.victorious.browser.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.victorious.browser.ui.theme.StatusWarn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TranslateBg = Color(0xFF0B0F1A)

/**
 * Privacy-first Page Translation dialog.
 *
 * - Public http(s) pages can be opened in Google Translate Web (current or new tab)
 *   with an explicit 1-line privacy notice.
 * - Local, private LAN, and mesh pages are blocked from external URL translation;
 *   users can still copy visible page text or translate via their own self-hosted
 *   LibreTranslate endpoint (off/empty by default).
 */
@Composable
fun TranslatePageDialog(
    currentUrl: String,
    targetLangCode: String,
    customLibreTranslateUrl: String,
    onSelectTargetLang: (String) -> Unit,
    onSaveCustomLibreTranslateUrl: (String) -> Unit,
    onOpenTranslateUrl: (url: String, newTab: Boolean) -> Unit,
    onExtractPageText: (callback: (String) -> Unit) -> Unit,
    onCopyText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val exposure = remember(currentUrl) { PageTranslateLogic.classifyUrl(currentUrl) }
    val selectedLang = remember(targetLangCode) { PageTranslateLogic.findLanguage(targetLangCode) }

    var customUrlInput by remember(customLibreTranslateUrl) { mutableStateOf(customLibreTranslateUrl) }
    var customUrlError by remember { mutableStateOf<String?>(null) }
    var showSelfHostedConfig by remember { mutableStateOf(customLibreTranslateUrl.isNotBlank()) }

    var translatingText by remember { mutableStateOf(false) }
    var translatedOutput by remember { mutableStateOf<String?>(null) }
    var translateError by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            color = TranslateBg,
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
                        text = "Translate page",
                        color = NeonCyan,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = OnDarkMuted)
                    }
                }

                Text(
                    text = currentUrl.ifBlank { "(No page loaded)" },
                    color = OnDarkMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(12.dp))

                Text(
                    text = "Target language: ${selectedLang.name} (${selectedLang.nativeName})",
                    color = OnDark,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PageTranslateLogic.SUPPORTED_LANGUAGES.forEach { lang ->
                        val selected = lang.code.equals(selectedLang.code, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectTargetLang(lang.code) },
                            label = { Text(lang.name, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = CharcoalElevated,
                                labelColor = OnDark,
                                selectedContainerColor = NeonCyan.copy(alpha = 0.22f),
                                selectedLabelColor = NeonCyan,
                            ),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = CharcoalLine)
                Spacer(Modifier.height(14.dp))

                // External URL translation section (strictly guarded for public URLs only)
                when (exposure) {
                    PageTranslateLogic.UrlExposure.PUBLIC_WEB -> {
                        val googleUrl = PageTranslateLogic.buildGoogleTranslateUrl(currentUrl, selectedLang.code)
                        Text(
                            text = "Web translation (Google Translate)",
                            color = OnDark,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Sends this page's public URL to Google Translate.",
                            color = OnDarkMuted,
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (googleUrl != null) {
                                        onDismiss()
                                        onOpenTranslateUrl(googleUrl, false)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = TranslateBg),
                            ) {
                                Text("Translate here")
                            }
                            OutlinedButton(
                                onClick = {
                                    if (googleUrl != null) {
                                        onDismiss()
                                        onOpenTranslateUrl(googleUrl, true)
                                    }
                                },
                            ) {
                                Text("New tab", color = NeonMagenta)
                            }
                        }
                    }

                    PageTranslateLogic.UrlExposure.LOCAL_OR_MESH,
                    PageTranslateLogic.UrlExposure.NON_HTTP,
                    -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, StatusWarn.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                .background(CharcoalElevated, RoundedCornerShape(10.dp))
                                .padding(12.dp),
                        ) {
                            Text(
                                text = "External URL translation blocked",
                                color = StatusWarn,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "This is a local, private, or mesh page — external URL translation is blocked to protect your network. You can copy the page text or use your own self-hosted LibreTranslate server below.",
                                color = OnDarkMuted,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    PageTranslateLogic.UrlExposure.INVALID -> {
                        Text(
                            text = "Open a web page first to translate it.",
                            color = OnDarkMuted,
                            fontSize = 13.sp,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = CharcoalLine)
                Spacer(Modifier.height(14.dp))

                // On-device text extraction + optional self-hosted LibreTranslate
                Text(
                    text = "Page text & self-hosted LibreTranslate",
                    color = OnDark,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Extracts visible text (up to 4,000 characters) on demand. Nothing leaves your phone unless you configure your own LibreTranslate server.",
                    color = OnDarkMuted,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onExtractPageText { extracted ->
                                if (extracted.isBlank()) {
                                    translateError = "No visible text found on this page."
                                } else {
                                    translateError = null
                                    onCopyText(extracted)
                                }
                            }
                        },
                    ) {
                        Text("Copy page text", color = NeonCyan)
                    }

                    TextButton(onClick = { showSelfHostedConfig = !showSelfHostedConfig }) {
                        Text(
                            text = if (showSelfHostedConfig) "Hide server" else "Self-hosted server",
                            color = NeonMagenta,
                        )
                    }
                }

                if (showSelfHostedConfig) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customUrlInput,
                        onValueChange = {
                            customUrlInput = it
                            customUrlError = null
                        },
                        label = { Text("LibreTranslate URL (e.g. http://100.x.x.x:5000)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (customUrlError != null) {
                        Text(customUrlError.orEmpty(), color = StatusDanger, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val validated = PageTranslateLogic.validateCustomLibreTranslateUrl(customUrlInput)
                                if (validated == null) {
                                    customUrlError = "Enter a valid http:// or https:// server URL (or leave blank to clear)."
                                } else {
                                    customUrlError = null
                                    onSaveCustomLibreTranslateUrl(validated)
                                }
                            },
                        ) {
                            Text("Save server", color = NeonCyan)
                        }

                        if (customLibreTranslateUrl.isNotBlank()) {
                            Button(
                                enabled = !translatingText,
                                onClick = {
                                    translatingText = true
                                    translateError = null
                                    translatedOutput = null
                                    onExtractPageText { extracted ->
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) {
                                                PageTranslateLogic.translateViaLibreTranslate(
                                                    endpointBaseUrl = customLibreTranslateUrl,
                                                    text = extracted,
                                                    targetLang = selectedLang.code,
                                                )
                                            }
                                            translatingText = false
                                            res.onSuccess { translatedOutput = it }
                                                .onFailure { translateError = it.message ?: "Translation failed." }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonMagenta, contentColor = TranslateBg),
                            ) {
                                Text("Translate text")
                            }
                        }
                    }
                }

                if (translatingText) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = NeonCyan, modifier = Modifier.height(18.dp))
                        Text("Translating via self-hosted server…", color = OnDarkMuted, fontSize = 12.sp)
                    }
                }

                if (translateError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(translateError.orEmpty(), color = StatusDanger, fontSize = 12.sp)
                }

                if (translatedOutput != null) {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, NeonCyan.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .background(CharcoalElevated, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Translated text", color = NeonCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { onCopyText(translatedOutput.orEmpty()) }) {
                                Text("Copy", color = NeonMagenta, fontSize = 12.sp)
                            }
                        }
                        Text(
                            text = translatedOutput.orEmpty(),
                            color = OnDark,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        }
    }
}
