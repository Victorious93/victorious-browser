package com.victorious.browser.browser

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.victorious.browser.ui.theme.NeonCyan
import com.victorious.browser.ui.theme.NeonMagenta

private val VaultDarkBg = Color(0xFF0B0F1A)
private val VaultCardBg = Color(0xFF13192B)

private const val VAULT_AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

/**
 * Optionally gates password reveal/copy behind the device fingerprint or screen lock when
 * available. Never crashes on devices without biometrics or screen lock enrolled.
 */
private fun authenticateVaultAction(
    context: Context,
    alreadyUnlocked: Boolean,
    onAuthorized: (unlockedByDeviceLock: Boolean, notice: String?) -> Unit,
    onError: (String) -> Unit,
) {
    if (alreadyUnlocked) {
        onAuthorized(true, null)
        return
    }
    val availability = PrivateTabLockManager.checkAvailability(context)
    val activity = context as? FragmentActivity
    if (availability != DeviceLockAvailability.AVAILABLE || activity == null) {
        onAuthorized(false, "No device lock set — showing password directly.")
        return
    }
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onAuthorized(true, null)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(errString.toString().ifBlank { "Authentication cancelled." })
            }

            override fun onAuthenticationFailed() {
                onError("Authentication not recognized. Try again.")
            }
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Verify to view password")
        .setSubtitle("Use your fingerprint or device screen lock")
        .setAllowedAuthenticators(VAULT_AUTHENTICATORS)
        .build()
    runCatching { prompt.authenticate(info) }.onFailure {
        onAuthorized(false, "Device lock prompt unavailable — showing password directly.")
    }
}

private fun copyPasswordToClipboard(context: Context, password: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText("Password", password)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)
    Toast.makeText(context, "Password copied", Toast.LENGTH_SHORT).show()
}

/**
 * Dark-neon Passwords Sheet (⋮ → Passwords): searchable encrypted vault with masked passwords,
 * reveal/copy, add/edit/delete, "Offer to save passwords" toggle, and "Never save" management.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordsSheet(
    credentials: List<SavedCredential>,
    neverSaveOrigins: Set<String>,
    savePasswordsEnabled: Boolean,
    onToggleSaveEnabled: (Boolean) -> Unit,
    onSaveCredential: (originOrUrl: String, username: String, password: String, existingId: String?) -> Result<SavedCredential>,
    onDeleteCredential: (String) -> Unit,
    onRemoveNeverSave: (String) -> Unit,
    onClearNeverSave: () -> Unit,
    onDismiss: () -> Unit,
    highlightId: String? = null,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var revealedIds by remember { mutableStateOf(setOf<String>()) }
    var sessionUnlocked by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<SavedCredential?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showNeverSaveSection by remember { mutableStateOf(false) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = VaultDarkBg,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Passwords", style = MaterialTheme.typography.titleMedium, color = NeonMagenta)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { editing = null; showAddDialog = true }) {
                    Text("+ Add login", color = NeonCyan)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsHighlight(SettingsHighlight.PASSWORDS_SAVE, highlightId)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Offer to save passwords", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Encrypted on this device. Normal tabs & HTTPS/local sites only.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = savePasswordsEnabled, onCheckedChange = onToggleSaveEnabled)
            }

            if (!statusNotice.isNullOrBlank()) {
                Text(
                    statusNotice!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search saved logins") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))

            val filtered = credentials.filter {
                query.isBlank() ||
                    it.host.contains(query, ignoreCase = true) ||
                    it.origin.contains(query, ignoreCase = true) ||
                    it.username.contains(query, ignoreCase = true)
            }

            if (filtered.isEmpty()) {
                Text(
                    if (credentials.isEmpty()) "No saved logins yet. Sign in on an HTTPS or local site in a normal tab, or tap + Add login."
                    else "No matching logins.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered, key = { it.id }) { cred ->
                        val revealed = cred.id in revealedIds
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(VaultCardBg, RoundedCornerShape(10.dp))
                                .border(1.dp, NeonCyan.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                                .padding(12.dp),
                        ) {
                            Text(
                                cred.host.ifBlank { cred.origin },
                                style = MaterialTheme.typography.titleSmall,
                                color = NeonCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                cred.origin,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                cred.username.ifBlank { "(no username)" },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (revealed) cred.password else "••••••••••••",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = if (revealed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = {
                                    if (revealed) {
                                        revealedIds = revealedIds - cred.id
                                    } else {
                                        authenticateVaultAction(
                                            context = context,
                                            alreadyUnlocked = sessionUnlocked,
                                            onAuthorized = { unlocked, notice ->
                                                if (unlocked) sessionUnlocked = true
                                                statusNotice = notice
                                                revealedIds = revealedIds + cred.id
                                            },
                                            onError = { err -> statusNotice = err },
                                        )
                                    }
                                }) { Text(if (revealed) "Hide" else "Reveal", color = NeonCyan) }
                                TextButton(onClick = {
                                    authenticateVaultAction(
                                        context = context,
                                        alreadyUnlocked = sessionUnlocked,
                                        onAuthorized = { unlocked, notice ->
                                            if (unlocked) sessionUnlocked = true
                                            statusNotice = notice
                                            copyPasswordToClipboard(context, cred.password)
                                        },
                                        onError = { err -> statusNotice = err },
                                    )
                                }) { Text("Copy", color = NeonCyan) }
                                TextButton(onClick = { editing = cred; showAddDialog = true }) {
                                    Text("Edit", color = MaterialTheme.colorScheme.onSurface)
                                }
                                TextButton(onClick = {
                                    revealedIds = revealedIds - cred.id
                                    onDeleteCredential(cred.id)
                                }) { Text("Delete", color = NeonMagenta) }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = NeonCyan.copy(alpha = 0.2f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showNeverSaveSection = !showNeverSaveSection }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Never save for these sites (${neverSaveOrigins.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = NeonMagenta,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (showNeverSaveSection) "Hide" else "Show",
                    style = MaterialTheme.typography.labelMedium,
                    color = NeonCyan,
                )
            }

            if (showNeverSaveSection) {
                if (neverSaveOrigins.isEmpty()) {
                    Text(
                        "No sites are blocked from save prompts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onClearNeverSave) {
                            Text("Clear all", color = NeonMagenta)
                        }
                    }
                    LazyColumn(Modifier.heightIn(max = 160.dp)) {
                        items(neverSaveOrigins.sorted(), key = { it }) { origin ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    origin,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { onRemoveNeverSave(origin) }) {
                                    Text("Remove", color = NeonCyan)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        CredentialEditorDialog(
            initial = editing,
            onDismiss = { showAddDialog = false; editing = null },
            onSave = { originInput, usernameInput, passwordInput ->
                val res = onSaveCredential(originInput, usernameInput, passwordInput, editing?.id)
                if (res.isSuccess) {
                    showAddDialog = false
                    editing = null
                    null
                } else {
                    res.exceptionOrNull()?.message ?: "Could not save login."
                }
            },
        )
    }
}

@Composable
private fun CredentialEditorDialog(
    initial: SavedCredential?,
    onDismiss: () -> Unit,
    onSave: (originOrUrl: String, username: String, password: String) -> String?,
) {
    var origin by remember(initial) { mutableStateOf(initial?.origin ?: "https://") }
    var username by remember(initial) { mutableStateOf(initial?.username ?: "") }
    var password by remember(initial) { mutableStateOf(initial?.password ?: "") }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VaultDarkBg,
        title = {
            Text(
                if (initial == null) "Add saved login" else "Edit saved login",
                color = NeonCyan,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = origin,
                    onValueChange = { origin = it; error = null },
                    label = { Text("Site origin (https://… or local http://…)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username or email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; error = null },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { showPassword = !showPassword }) {
                    Text(if (showPassword) "Hide password" else "Show password", color = NeonCyan)
                }
                if (!error.isNullOrBlank()) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = NeonMagenta)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { error = onSave(origin, username, password) }) {
                Text("Save", color = NeonCyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = NeonMagenta) }
        },
    )
}

/**
 * Compact dark-neon banner asking whether to save or update a submitted password.
 * Shown only on eligible normal (non-private) tabs.
 */
@Composable
internal fun SavePasswordBanner(
    proposal: SavePromptProposal,
    onSave: () -> Unit,
    onNever: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(VaultDarkBg)
            .border(1.dp, NeonCyan.copy(alpha = 0.4f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = if (proposal.isUpdate) {
                "Update password for ${proposal.host}?"
            } else {
                "Save password for ${proposal.host}?"
            },
            style = MaterialTheme.typography.titleSmall,
            color = NeonCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (proposal.username.isNotBlank()) {
            Text(
                text = proposal.username,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onNever) { Text("Never", color = NeonMagenta) }
            TextButton(onClick = onDismiss) { Text("Not now", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            TextButton(onClick = onSave) {
                Text(if (proposal.isUpdate) "Update" else "Save", color = NeonCyan)
            }
        }
    }
}

/**
 * Subtle dark-neon user-triggered autofill bar shown only when one or more saved logins
 * match the active normal tab's exact origin. Never auto-fills without an explicit tap.
 */
@Composable
internal fun FillLoginChipBar(
    matches: List<SavedCredential>,
    onFillSingle: (SavedCredential) -> Unit,
    onOpenPicker: () -> Unit,
) {
    if (matches.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(VaultDarkBg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val label = if (matches.size == 1) {
            val u = matches.first().username
            if (u.isNotBlank()) "Fill login ($u)" else "Fill login"
        } else {
            "Fill login (${matches.size} saved)"
        }
        OutlinedButton(
            onClick = {
                if (matches.size == 1) onFillSingle(matches.first()) else onOpenPicker()
            },
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = VaultCardBg,
                contentColor = NeonCyan,
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f)),
        ) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            matches.first().host,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun FillLoginPickerDialog(
    matches: List<SavedCredential>,
    onSelect: (SavedCredential) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VaultDarkBg,
        title = { Text("Choose login to fill", color = NeonCyan) },
        text = {
            LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(matches, key = { it.id }) { cred ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(VaultCardBg, RoundedCornerShape(8.dp))
                            .border(1.dp, NeonCyan.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            .clickable { onSelect(cred) }
                            .padding(10.dp),
                    ) {
                        Text(
                            cred.username.ifBlank { "(no username)" },
                            style = MaterialTheme.typography.titleSmall,
                            color = NeonCyan,
                        )
                        Text(
                            "••••••••",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = NeonMagenta) }
        },
    )
}
