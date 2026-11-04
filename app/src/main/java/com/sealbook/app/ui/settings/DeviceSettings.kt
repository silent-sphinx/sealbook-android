package com.sealbook.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.Session
import com.sealbook.app.sync.SealbookContactSources
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsUiState
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Every device on the account's roster, with a revoke for each one but this. */
@Composable
fun DevicesSection(
    session: Session,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    var revoking by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { viewModel.loadDevices() }

    VaultSettingsCard(
        title = "Devices",
        subtitle = "Revoking a device rotates the vault key and re-encrypts your data, so the " +
            "removed device keeps nothing it can still read.",
    ) {
        val devices = uiState.devices
        when {
            devices == null && uiState.devicesError == null ->
                Text("Loading devices...", color = TextMuted, fontSize = 12.sp)
            devices != null && devices.isEmpty() ->
                Text("No devices found.", color = TextMuted, fontSize = 12.sp)
            devices != null -> devices.forEach { id ->
                DeviceRow(
                    deviceId = id,
                    isCurrent = id == session.state.deviceId,
                    enabled = uiState.rotatingFor == null,
                    onRevoke = {
                        viewModel.clearRotationMessages()
                        revoking = id
                    },
                )
            }
        }
        uiState.devicesError?.let {
            VaultSettingsNotice(message = it, tone = Danger, onDismiss = viewModel::loadDevices)
        }
    }

    revoking?.let { id ->
        RotationDialog(
            title = "Revoke this device?",
            body = listOf(
                "This device loses access immediately. Your vault key is rotated and every " +
                    "item re-encrypted, so any copy it kept cannot be read.",
                "It also replaces your recovery phrase: the current one stops working and the " +
                    "new one is shown once, straight after.",
            ),
            detail = id,
            confirmLabel = "Revoke device",
            busyLabel = "Revoking...",
            uiState = uiState,
            onConfirm = { password -> viewModel.revokeDevice(id, password) },
            onDismiss = { revoking = null },
        )
    }
}

@Composable
private fun DeviceRow(deviceId: String, isCurrent: Boolean, enabled: Boolean, onRevoke: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .border(1.dp, Line, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Devices, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                deviceId,
                color = TextPrimary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (isCurrent) "This device" else "Signed in",
                color = if (isCurrent) Accent else TextMuted,
                fontSize = 11.sp,
            )
        }
        if (!isCurrent) {
            OutlinedButton(
                onClick = onRevoke,
                enabled = enabled,
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp),
            ) {
                Text("Revoke", color = TextPrimary, fontSize = 12.sp)
            }
        }
    }
}

/**
 * Replaces the recovery phrase, which rotates the vault key, and shows the
 * phrase any rotation on this page issued.
 */
@Composable
fun RecoveryPhraseSection(
    session: Session,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.newPhrase) {
        if (uiState.newPhrase != null) {
            withContext(Dispatchers.IO) { SealbookContactSources.refreshSession(context, session) }
        }
    }

    VaultSettingsCard(
        title = "Recovery phrase",
        subtitle = "Generating a new phrase mints a new vault key and re-encrypts everything " +
            "under it, so anyone who has seen the old words can no longer read your vault.",
    ) {
        VaultSettingsNotice(
            message = "Your previously saved words stop working as soon as the new ones are " +
                "made. Have somewhere ready to write them down.",
            tone = Accent,
            onDismiss = {},
        )
        uiState.rotationNotice?.let {
            VaultSettingsNotice(message = it, tone = Accent, onDismiss = viewModel::clearRotationMessages)
        }
        uiState.newPhrase?.let { NewPhraseCard(it) }
        OutlinedButton(
            onClick = {
                viewModel.clearRotationMessages()
                confirming = true
            },
            enabled = uiState.rotatingFor == null,
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Line),
        ) {
            Text(
                if (uiState.rotatingFor == "") "Generating..." else "Generate new phrase...",
                color = TextPrimary,
                fontSize = 13.sp,
            )
        }
    }

    if (confirming) {
        RotationDialog(
            title = "Generate a new recovery phrase?",
            body = listOf(
                "This mints a new vault key, re-encrypts everything under it, and wraps it for " +
                    "your new recovery words. Replacing the words alone would not be enough: " +
                    "anyone who has ever seen your old words could still decrypt, because the " +
                    "key they unlock would not have changed.",
                "Your previously saved words stop working immediately. Write the new ones down.",
            ),
            detail = null,
            confirmLabel = "Generate new phrase",
            busyLabel = "Rotating...",
            uiState = uiState,
            onConfirm = viewModel::rotatePhrase,
            onDismiss = { confirming = false },
        )
    }
}

/** The dialog both rotations confirm through: a password, then progress while it runs. */
@Composable
private fun RotationDialog(
    title: String,
    body: List<String>,
    detail: String?,
    confirmLabel: String,
    busyLabel: String,
    uiState: AccountSettingsUiState,
    onConfirm: (password: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    val busy = uiState.rotatingFor != null

    var started by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) started = true else if (started && uiState.rotationError == null) onDismiss()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text(title, color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                body.forEach { Text(it, color = TextMuted, style = MaterialTheme.typography.bodySmall) }
                detail?.let {
                    Text(it, color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Current password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = formTextFieldColors(),
                )
                uiState.rotationProgress?.takeIf { busy && it.second > 0 }?.let { (done, total) ->
                    Text("Re-encrypting $done of $total...", color = TextMuted, fontSize = 12.sp)
                }
                uiState.rotationError?.let {
                    Text(it, color = Danger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password) }, enabled = password.isNotEmpty() && !busy) {
                Text(if (busy) busyLabel else confirmLabel, color = Danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel", color = TextMuted) }
        },
    )
}

@Composable
private fun NewPhraseCard(phrase: String) {
    val context = LocalContext.current
    val words = remember(phrase) { phrase.trim().split(Regex("\\s+")) }
    var copied by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        context.contentResolver.openOutputStream(uri)?.use {
            it.write(recoveryWordsFile(words).toByteArray(Charsets.UTF_8))
        }
    }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2500)
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.clearPrimaryClip()
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Accent.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "NEW RECOVERY PHRASE",
            color = Accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.5.sp,
        )
        Text("Save it now. The previous phrase no longer works.", color = TextMuted, fontSize = 11.sp)
        words.chunked(2).forEachIndexed { row, pair ->
            Row(modifier = Modifier.fillMaxWidth()) {
                pair.forEachIndexed { column, word ->
                    Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${row * 2 + column + 1}",
                            color = TextMuted,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(22.dp),
                        )
                        Text(word, color = TextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
                    }
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Recovery words", words.joinToString(" "))
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                    clipboard.setPrimaryClip(clip)
                    copied = true
                },
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
            ) {
                Icon(
                    if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (copied) "Copied" else "Copy all", color = TextPrimary, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = { save.launch("sealbook-new-recovery-words.txt") },
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
            ) {
                Text("Save .txt", color = TextPrimary, fontSize = 12.sp)
            }
        }
    }
}

/** The same text file the web client downloads. */
internal fun recoveryWordsFile(words: List<String>): String = buildList {
    add("Sealbook Recovery Words")
    add("========================")
    add("")
    words.forEachIndexed { index, word -> add("${(index + 1).toString().padStart(2)}. $word") }
    add("")
    add("Raw phrase:")
    add(words.joinToString(" "))
    add("")
    add("Keep this file safe and secret.")
    add("")
}.joinToString("\n")
