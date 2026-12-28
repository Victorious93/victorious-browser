package com.victorious.browser.browser.privacy

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta

/** "My rules" editor: the user's own Adblock Plus-syntax rules, with live validation. */
@Composable
fun MyRulesEditor(onHideElement: (() -> Unit)?, canHideElement: Boolean) {
    val ctx = LocalContext.current
    val store = remember { MyRulesStore.get(ctx) }
    val saved by store.text.collectAsState()
    var draft by remember { mutableStateOf(saved) }
    var loadedFrom by remember { mutableStateOf(saved) }
    if (saved != loadedFrom && draft == loadedFrom) {
        // Rules changed elsewhere (for example the element picker or a backup restore).
        draft = saved
        loadedFrom = saved
    }
    var message by remember { mutableStateOf<String?>(null) }
    val validation = remember(draft) { MyRulesLogic.validate(draft) }

    Text("My rules", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = NeonCyan)
    Text(
        "Your own filter rules, one per line: block rules (||ads.example^), exceptions (@@||example.com^), and hide rules (example.com##.banner). Lines starting with ! are comments. They work whenever ad blocking is on, even with no downloaded list.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(
        value = draft,
        onValueChange = { draft = it; message = null },
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 280.dp),
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        placeholder = { Text("||ads.example^\nexample.com##.sponsored") },
    )
    Text(
        validation.summary(),
        style = MaterialTheme.typography.bodySmall,
        color = if (validation.invalidCount > 0 || validation.overCap) NeonMagenta else NeonCyan,
    )
    validation.invalidLines.take(5).forEach { l ->
        Text(
            "Line " + l.lineNumber + ": " + (l.reason ?: "invalid") + " — " + l.text.trim().take(60),
            style = MaterialTheme.typography.bodySmall,
            color = NeonMagenta,
        )
    }
    androidx.compose.foundation.layout.Row {
        TextButton(
            enabled = draft != saved && !validation.overCap,
            onClick = {
                val err = store.save(draft, ctx)
                message = err ?: if (validation.invalidCount > 0) {
                    "Saved. " + validation.invalidCount + " invalid line(s) are kept but not applied."
                } else {
                    "Saved. Rules applied."
                }
                if (err == null) loadedFrom = store.current()
            },
        ) { Text("Save my rules", color = NeonCyan) }
        TextButton(enabled = draft != saved, onClick = { draft = saved; message = null }) { Text("Undo edits", color = NeonMagenta) }
        if (onHideElement != null) {
            TextButton(enabled = canHideElement, onClick = onHideElement) { Text("Hide an element", color = NeonCyan) }
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = NeonCyan) }
}
