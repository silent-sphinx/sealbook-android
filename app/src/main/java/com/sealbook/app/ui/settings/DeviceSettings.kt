package com.sealbook.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.SbButton
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.devices.DeviceLabels
import com.sealbook.app.data.model.Session
import com.sealbook.app.sync.SealbookContactSources
import com.sealbook.app.ui.components.PhraseConfirmDialog
import com.sealbook.app.ui.components.sealbookFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsUiState
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uniffi.sealbook_core.CoreDeviceEntry
import uniffi.sealbook_core.CoreDeviceKind

/** Every device on the account's roster by name, with a rename for each and a revoke for each but this. */
@Composable
fun DevicesSection(
    session: Session,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    var revoking by remember { mutableStateOf<List<CoreDeviceEntry>>(emptyList()) }
    var renaming by remember { mutableStateOf<CoreDeviceEntry?>(null) }

    LaunchedEffect(Unit) { viewModel.loadDevices() }

    VaultSettingsCard(
        title = "Devices",
        subtitle = "Each device names itself and reports what it is. Revoking a device rotates " +
            "the vault key and re-encrypts your data, so the removed device keeps nothing it can still read.",
    ) {
        val devices = uiState.devices
        when {
            devices == null && uiState.devicesError == null ->
                Text("Loading devices...", color = TextMuted, fontSize = FontSize.Caption)
            devices != null && devices.isEmpty() ->
                Text("No devices found.", color = TextMuted, fontSize = FontSize.Caption)
            devices != null -> devices.forEach { device ->
                DeviceRow(
                    device = device,
                    enabled = uiState.rotatingFor == null && uiState.renamingDevice == null,
                    onRename = { renaming = device },
                    onRevoke = {
                        viewModel.clearRotationMessages()
                        revoking = listOf(device)
                    },
                )
            }
        }
        val others = uiState.devices.orEmpty().filter { !it.isCurrent }
        if (others.size > 1) {
            SbButton(
                text = "Revoke all other devices",
                onClick = {
                    viewModel.clearRotationMessages()
                    revoking = others
                },
                enabled = uiState.rotatingFor == null,
                tone = ButtonTone.Secondary,
            )
        }
        uiState.devicesError?.let {
            VaultSettingsNotice(message = it, tone = Danger, onDismiss = viewModel::loadDevices)
        }
    }

    renaming?.let { device ->
        RenameDeviceDialog(
            device = device,
            busy = uiState.renamingDevice == device.deviceId,
            onSave = { name -> viewModel.renameDevice(device.deviceId, name) { renaming = null } },
            onDismiss = { renaming = null },
        )
    }

    uiState.phraseToConfirm?.let { phrase ->
        PhraseConfirmDialog(
            phrase = phrase,
            onConfirmed = viewModel::phraseConfirmed,
            onAbandon = viewModel::phraseAbandoned,
        )
    }

    if (revoking.isNotEmpty()) {
        RotationDialog(
            title = if (revoking.size == 1) "Revoke this device?" else "Revoke these ${revoking.size} devices?",
            body = listOf(
                "This device loses access immediately. Your vault key is rotated and every " +
                    "item re-encrypted, so any copy it kept cannot be read.",
                "It also replaces your recovery phrase: the current one stops working and the " +
                    "new one is shown once, straight after.",
            ),
            detail = revoking.joinToString("\n") { "${it.name} (${it.detail})" },
            confirmLabel = if (revoking.size == 1) "Revoke device" else "Revoke devices",
            busyLabel = "Revoking...",
            uiState = uiState,
            onConfirm = { password -> viewModel.revokeDevices(revoking.map { it.deviceId }, password) },
            onDismiss = { revoking = emptyList() },
        )
    }
}

private fun iconFor(kind: CoreDeviceKind): ImageVector = when (kind) {
    CoreDeviceKind.WEB -> Icons.Default.Language
    CoreDeviceKind.FIREFOX -> Icons.Default.Extension
    CoreDeviceKind.ANDROID -> Icons.Default.PhoneAndroid
    CoreDeviceKind.CLI -> Icons.Default.Terminal
    CoreDeviceKind.DESKTOP -> Icons.Default.Computer
    CoreDeviceKind.UNKNOWN -> Icons.Default.Devices
}

@Composable
private fun DeviceRow(device: CoreDeviceEntry, enabled: Boolean, onRename: () -> Unit, onRevoke: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .border(1.dp, DividerStrong, Radius.Md),
            contentAlignment = Alignment.Center,
        ) {
            Icon(iconFor(device.kind), contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                device.name,
                color = TextPrimary,
                fontSize = FontSize.Body,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildAnnotatedString {
                    if (device.isCurrent) {
                        withStyle(SpanStyle(color = Accent)) { append("This device") }
                        if (device.detail.isNotEmpty()) append(" · ")
                    }
                    append(device.detail)
                },
                color = TextMuted,
                fontSize = FontSize.Caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onRename, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text("Rename", color = TextPrimary, fontSize = FontSize.Caption)
        }
        if (!device.isCurrent) {
            SbButton(
                text = "Revoke",
                onClick = onRevoke,
                enabled = enabled,
                tone = ButtonTone.Secondary,
                compact = true,
            )
        }
    }
}

@Composable
private fun RenameDeviceDialog(
    device: CoreDeviceEntry,
    busy: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // An unreported device starts empty, so saving keeps its generated name.
    var name by remember { mutableStateOf(if (device.label != null) device.name else "") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = Radius.Lg,
        title = { Text("Rename device", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(device.detail, color = TextMuted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(DeviceLabels.MAX_NAME_CHARS) },
                    label = { Text("Device name") },
                    placeholder = { Text("Leave empty for a generated name") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = sealbookFieldColors(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = !busy) {
                Text(if (busy) "Saving..." else "Save", color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel", color = TextMuted) }
        },
    )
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
    // Revoking every other device is the default, because the rotation an account
    // owes is the one moment doing so costs nothing extra.
    var revokeOthers by remember { mutableStateOf(true) }
    val owed = session.rotationPending

    LaunchedEffect(owed) { if (owed) viewModel.loadDevices() }

    uiState.phraseToConfirm?.let { phrase ->
        PhraseConfirmDialog(
            phrase = phrase,
            onConfirmed = viewModel::phraseConfirmed,
            onAbandon = viewModel::phraseAbandoned,
        )
    }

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
        // Cleared by the rotation itself; the session field is not observable, so
        // the new phrase stands in for it on this page.
        if (uiState.newPhrase == null) {
            session.rotationOwedMessage()?.let {
                VaultSettingsNotice(message = it, tone = Danger, onDismiss = {})
            }
        }
        uiState.rotationNotice?.let {
            VaultSettingsNotice(message = it, tone = Accent, onDismiss = viewModel::clearRotationMessages)
        }
        uiState.newPhrase?.let { NewPhraseCard(it) }
        SbButton(
            text = if (uiState.rotatingFor == "") "Generating..." else "Generate new phrase...",
            onClick = {
                viewModel.clearRotationMessages()
                confirming = true
            },
            enabled = uiState.rotatingFor == null,
            tone = ButtonTone.Secondary,
        )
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
            extra = if (owed) {
                {
                    val others = uiState.devices.orEmpty().filter { !it.isCurrent }
                    if (others.isNotEmpty()) {
                        Text("Other devices on this account", color = TextPrimary, fontSize = 13.sp)
                        others.forEach {
                            Text("${it.name} (${it.detail})", color = TextMuted, fontSize = FontSize.Caption)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = revokeOthers, onCheckedChange = { revokeOthers = it })
                            Text("Revoke all other devices", color = TextPrimary, fontSize = FontSize.Caption)
                        }
                    }
                }
            } else {
                null
            },
            onConfirm = { password ->
                if (owed) viewModel.rotateOwed(password, revokeOthers) else viewModel.rotatePhrase(password)
            },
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
    extra: (@Composable () -> Unit)? = null,
) {
    var password by remember { mutableStateOf("") }
    val busy = uiState.rotatingFor != null

    var started by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) started = true else if (started && uiState.rotationError == null) onDismiss()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = Radius.Lg,
        title = { Text(title, color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                body.forEach { Text(it, color = TextMuted, style = MaterialTheme.typography.bodySmall) }
                detail?.lines()?.forEachIndexed { index, line ->
                    Text(
                        line,
                        color = if (index == 0) TextPrimary else TextMuted,
                        fontSize = if (index == 0) 13.sp else 11.sp,
                        fontFamily = if (index == 2) FontFamily.Monospace else null,
                        fontWeight = if (index == 0) FontWeight.Medium else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                extra?.invoke()
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Current password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = sealbookFieldColors(),
                )
                uiState.rotationProgress?.takeIf { busy && it.second > 0 }?.let { (done, total) ->
                    Text("Re-encrypting $done of $total...", color = TextMuted, fontSize = FontSize.Caption)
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                // clearPrimaryClip arrived in API 28; overwriting is the only way to drop the phrase before that.
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Accent.copy(alpha = 0.3f), Radius.Lg)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "NEW RECOVERY PHRASE",
            color = Accent,
            fontSize = FontSize.Caption,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.5.sp,
        )
        Text("Save it now. The previous phrase no longer works.", color = TextMuted, fontSize = FontSize.Caption)
        words.chunked(2).forEachIndexed { row, pair ->
            Row(modifier = Modifier.fillMaxWidth()) {
                pair.forEachIndexed { column, word ->
                    Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${row * 2 + column + 1}",
                            color = TextMuted,
                            fontSize = FontSize.Caption,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(22.dp),
                        )
                        Text(word, color = TextPrimary, fontSize = FontSize.Caption, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
                    }
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SbButton(
                text = if (copied) "Copied" else "Copy all",
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Recovery words", words.joinToString(" "))
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                    clipboard.setPrimaryClip(clip)
                    copied = true
                },
                icon = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                tone = ButtonTone.Secondary,
            )
            SbButton(
                text = "Save .txt",
                onClick = { save.launch("sealbook-new-recovery-words.txt") },
                tone = ButtonTone.Secondary,
            )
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
