package com.victorious.browser.backup

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.victorious.browser.browser.DeviceLockAvailability
import com.victorious.browser.browser.PrivateTabLockManager
import com.victorious.browser.ui.components.NeonButton
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BackupBg = Color(0xFF0B0F1A)

/**
 * Requires the device fingerprint / screen lock (same gate as the password vault) before saved
 * passwords leave the device in a backup. Unlike viewing a password, export is refused when no
 * device lock is set up, so a lost unlocked phone cannot be used to copy the vault into a file.
 */
private fun requireDeviceAuthForPasswordExport(
    context: Context,
    onAuthorized: () -> Unit,
    onError: (String) -> Unit,
) {
    val activity = context as? FragmentActivity
    val availability = PrivateTabLockManager.checkAvailability(context)
    if (activity == null || availability != DeviceLockAvailability.AVAILABLE) {
        onError("Set up a screen lock or fingerprint on this phone before backing up saved passwords.")
        return
    }
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onAuthorized()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(errString.toString().ifBlank { "Authentication cancelled." })
            }
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Verify to back up passwords")
        .setSubtitle("Use your fingerprint or device screen lock")
        .setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        )
        .build()
    runCatching { prompt.authenticate(info) }.onFailure {
        onError("Device lock prompt unavailable. Passwords were not backed up.")
    }
}

private fun readBounded(context: Context, uri: Uri): ByteArray? =
    context.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > BackupCrypto.MAX_FILE_BYTES) throw BackupException(BackupError.TOO_LARGE)
            out.write(buf, 0, n)
        }
        out.toByteArray()
    }

/** Dark-neon Backup & restore sheet (⋮ → Backup & restore). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { BackupRepository(context) }

    var exportMode by remember { mutableStateOf(true) }
    val selected = remember {
        mutableStateMapOf<BackupSection, Boolean>().apply {
            BackupSection.entries.forEach { put(it, it.defaultSelected) }
        }
    }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }

    // Import state
    var importBytes by remember { mutableStateOf<ByteArray?>(null) }
    var importPass by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<BackupPayload?>(null) }
    val importChoice = remember { mutableStateMapOf<BackupSection, Boolean>() }
    val importModes = remember { mutableStateMapOf<BackupSection, RestoreMode>() }

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val bytes = pendingExport
        pendingExport = null
        if (uri == null || bytes == null) {
            status = "Backup cancelled."
            return@rememberLauncherForActivityResult
        }
        status = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes); it.flush() }
                ?: return@runCatching "Could not write to the chosen location."
            "Backup saved. Keep the passphrase safe — without it the backup cannot be opened."
        }.getOrElse { "Backup failed: could not save the file." }
        pass = ""; pass2 = ""
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        preview = null
        status = runCatching {
            val bytes = readBounded(context, uri) ?: return@runCatching "Could not read the chosen file."
            BackupCrypto.parseEnvelope(bytes) // header checks: not a backup / newer / corrupt
            importBytes = bytes
            "Backup file opened. Enter its passphrase to see what is inside."
        }.getOrElse { e -> (e as? BackupException)?.error?.message ?: "Could not read the chosen file." }
    }

    fun doExport() {
        val chosen = BackupSection.entries.filter { selected[it] == true }.toSet()
        if (chosen.isEmpty()) { status = "Pick at least one thing to back up."; return }
        BackupCrypto.passphraseProblem(pass, pass2)?.let { status = it; return }
        val passChars = pass.toCharArray()
        busy = true
        status = "Encrypting backup…"
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching { BackupCrypto.encrypt(BackupPayloadCodec.encode(repo.collect(chosen)), passChars) }
            }
            passChars.fill('\u0000')
            busy = false
            result.onSuccess {
                pendingExport = it
                val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                createLauncher.launch("victorious-backup-$stamp.vbbackup")
            }.onFailure { status = "Backup failed: could not encrypt." }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = BackupBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
        ) {
            Text("Backup & restore", style = MaterialTheme.typography.titleMedium, color = NeonMagenta)
            Spacer(Modifier.height(8.dp))
            Row {
                TextButton(onClick = { exportMode = true; status = null }) {
                    Text("Back up", color = if (exportMode) NeonCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (exportMode) FontWeight.Bold else FontWeight.Normal)
                }
                TextButton(onClick = { exportMode = false; status = null }) {
                    Text("Restore", color = if (!exportMode) NeonCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (!exportMode) FontWeight.Bold else FontWeight.Normal)
                }
            }
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            if (exportMode) {
                Text(
                    "Saves your chosen data to one file, locked with a passphrase. Browsing history is only " +
                        "included if you tick it. Cookies, proxy records, the proxy certificate key, and fleet " +
                        "pairing details are never included.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                BackupSection.entries.forEach { sec ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Checkbox(
                            checked = selected[sec] == true,
                            onCheckedChange = { selected[sec] = it },
                            colors = CheckboxDefaults.colors(checkedColor = NeonCyan),
                        )
                        Text(
                            if (sec == BackupSection.PASSWORDS) sec.label + " (asks for your screen lock)" else sec.label,
                            color = if (sec == BackupSection.PASSWORDS) NeonMagenta else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it },
                    label = { Text("Passphrase (at least ${BackupCrypto.MIN_PASSPHRASE_LENGTH} characters)") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pass2, onValueChange = { pass2 = it },
                    label = { Text("Type the passphrase again") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                NeonButton(
                    text = if (busy) "Working…" else "Create backup file",
                    onClick = {
                        if (busy) return@NeonButton
                        if (selected[BackupSection.PASSWORDS] == true) {
                            BackupCrypto.passphraseProblem(pass, pass2)?.let { status = it; return@NeonButton }
                            requireDeviceAuthForPasswordExport(context, { doExport() }, { status = it })
                        } else {
                            doExport()
                        }
                    },
                )
            } else {
                Text(
                    "Opens a .vbbackup file. You will see what is inside before anything changes.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                NeonButton(text = "Choose backup file", onClick = { openLauncher.launch(arrayOf("*/*")) })
                if (importBytes != null && preview == null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = importPass, onValueChange = { importPass = it },
                        label = { Text("Backup passphrase") },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    NeonButton(text = if (busy) "Working…" else "Unlock and preview", onClick = {
                        if (busy) return@NeonButton
                        val bytes = importBytes ?: return@NeonButton
                        val chars = importPass.toCharArray()
                        busy = true
                        scope.launch {
                            val r = withContext(Dispatchers.Default) {
                                runCatching { BackupPayloadCodec.decode(BackupCrypto.decrypt(bytes, chars)) }
                            }
                            chars.fill('\u0000')
                            busy = false
                            r.onSuccess { p ->
                                preview = p
                                importChoice.clear(); importModes.clear()
                                p.presentSections().forEach { importChoice[it] = true; importModes[it] = RestoreMode.MERGE }
                                status = if (p.presentSections().isEmpty()) "This backup has nothing this app can restore." else null
                            }.onFailure { e ->
                                status = (e as? BackupException)?.error?.message ?: "The backup file could not be opened."
                            }
                        }
                    })
                }
                preview?.let { p ->
                    Spacer(Modifier.height(8.dp))
                    Text("What's in this backup", color = NeonCyan, fontWeight = FontWeight.Bold)
                    if (p.createdAt > 0) {
                        Text(
                            "Made on " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(p.createdAt)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    BackupSection.entries.filter { it in p.presentSections() }.forEach { sec ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = importChoice[sec] == true,
                                    onCheckedChange = { importChoice[sec] = it },
                                    colors = CheckboxDefaults.colors(checkedColor = NeonCyan),
                                )
                                Text("${sec.label}: ${p.count(sec)}")
                            }
                            if (importChoice[sec] == true) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 24.dp)) {
                                    RadioButton(
                                        selected = importModes[sec] != RestoreMode.REPLACE,
                                        onClick = { importModes[sec] = RestoreMode.MERGE },
                                        colors = RadioButtonDefaults.colors(selectedColor = NeonCyan),
                                    )
                                    Text("Merge (keep mine, add new)", style = MaterialTheme.typography.bodySmall)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 24.dp)) {
                                    RadioButton(
                                        selected = importModes[sec] == RestoreMode.REPLACE,
                                        onClick = { importModes[sec] = RestoreMode.REPLACE },
                                        colors = RadioButtonDefaults.colors(selectedColor = NeonMagenta),
                                    )
                                    Text(
                                        if (sec == BackupSection.SETTINGS) "Replace (use backup settings)" else "Replace (remove mine first)",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                    if (p.unknownSections.isNotEmpty()) {
                        Text(
                            "Skipped parts this version does not know: " + p.unknownSections.joinToString(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonButton(text = "Restore selected", onClick = {
                            val modes = p.presentSections().filter { importChoice[it] == true }
                                .associateWith { importModes[it] ?: RestoreMode.MERGE }
                            if (modes.isEmpty()) { status = "Pick at least one thing to restore."; return@NeonButton }
                            status = runCatching {
                                val res = repo.restore(p, modes)
                                preview = null; importBytes = null; importPass = ""
                                "Restored: " + res.joinToString { rr ->
                                    rr.section.label + " (" + rr.added + " added" +
                                        (if (rr.skipped > 0) ", " + rr.skipped + " already there" else "") + ")"
                                } + ". Some screens may need reopening to show changes."
                            }.getOrElse { "Restore failed. Your previous data was put back." }
                        })
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = { preview = null; importBytes = null; importPass = ""; status = null }) {
                            Text("Cancel", color = NeonMagenta)
                        }
                    }
                }
            }
            status?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = NeonCyan, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
