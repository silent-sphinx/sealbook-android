package com.sealbook.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.AccountPasswordField
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.PasswordPrompt
import com.sealbook.app.ui.components.SbButton
import com.sealbook.app.ui.components.SecretDialogProperties
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.components.sealbookFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory

/** What the app calls the person. Synced and optional, unlike the username they sign in with. */
@Composable
fun DisplayNameSection(
    session: Session,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val stored = settings.displayName.orEmpty()
    var name by rememberSaveable { mutableStateOf(stored) }

    VaultSettingsCard(
        title = "Your name",
        subtitle = "Optional. Sealbook greets you with it on every device. Leave it empty to " +
            "remove it.",
    ) {
        DisplayNameField(name, onValueChange = { name = it; viewModel.clearMessages() })
        SbButton(
            text = if (uiState.saving) "Saving..." else "Save name",
            onClick = { viewModel.setDisplayName(name) {} },
            enabled = name.trim() != stored && !uiState.saving,
        )
        uiState.errorMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Tone.Error, onDismiss = viewModel::clearMessages)
        }
    }
}

@Composable
fun DisplayNameField(value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text("Name") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Words,
            imeAction = ImeAction.Done,
        ),
        modifier = Modifier.fillMaxWidth(),
        colors = sealbookFieldColors(),
    )
}

/**
 * Renames the account. The server drops every session on a rename, so
 * [onRenamed] gets the state to save before signing in again.
 */
@Composable
fun UsernameSection(
    session: Session,
    onRenamed: (DeviceState) -> Unit,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    var newName by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.renamedDevice) {
        uiState.renamedDevice?.let(onRenamed)
    }

    VaultSettingsCard(
        title = "Username",
        subtitle = "The name you sign in with on every device. You will sign in again " +
            "on this device after changing it.",
    ) {
        OutlinedTextField(
            value = newName,
            onValueChange = { newName = it; viewModel.clearAccountErrors() },
            label = { Text("New username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = sealbookFieldColors(),
        )
        SbButton(
            text = "Change username...",
            onClick = { confirming = viewModel.canRenameTo(newName) },
            enabled = newName.isNotBlank(),
        )
        uiState.renameError?.takeUnless { confirming }?.let { message ->
            VaultSettingsNotice(message = message, tone = Tone.Error, onDismiss = viewModel::clearAccountErrors)
        }
    }

    if (confirming) {
        PasswordPrompt(
            title = "Change username?",
            text = "Enter your password to change your username to \"${newName.trim()}\".",
            confirmLabel = "Change username",
            busyLabel = "Changing...",
            busy = uiState.renaming,
            error = uiState.renameError,
            onConfirm = { viewModel.changeUsername(newName, it) },
            onDismiss = {
                confirming = false
                viewModel.clearAccountErrors()
            },
        )
    }
}

/**
 * Deletes the account from the server. Asks for the username and the
 * password, as the web client does, since nothing can bring the account back.
 */
@Composable
fun DeleteAccountSection(
    session: Session,
    onDeleted: () -> Unit,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val username = session.state.username
    var confirming by remember { mutableStateOf(false) }
    var typedName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LaunchedEffect(uiState.accountDeleted) {
        if (uiState.accountDeleted) onDeleted()
    }

    VaultSettingsCard(
        title = "Delete account",
        subtitle = "Deletes the account and everything in it from the server, on every device. This cannot be undone.",
    ) {
        SbButton(
            text = "Delete account...",
            onClick = {
                typedName = ""
                password = ""
                viewModel.clearAccountErrors()
                confirming = true
            },
            modifier = Modifier.fillMaxWidth(),
            tone = ButtonTone.DangerSecondary,
        )
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { if (!uiState.deleting) confirming = false },
            properties = SecretDialogProperties,
            shape = Radius.Lg,
            title = { Text("Delete account?", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This cannot be undone. Every contact, event, note, bookmark and task, " +
                            "and every paired device, is removed from the server. Your recovery " +
                            "words will not bring it back.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Type $username to confirm.",
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = typedName,
                        onValueChange = { typedName = it; viewModel.clearAccountErrors() },
                        placeholder = { Text(username, color = TextMuted, fontFamily = FontFamily.Monospace) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = sealbookFieldColors(),
                    )
                    AccountPasswordField(
                        value = password,
                        onValueChange = { password = it; viewModel.clearAccountErrors() },
                        label = "Current password",
                    )
                    uiState.deleteError?.let {
                        Text(it, color = Danger, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.deleteAccount(password) },
                    enabled = typedName.trim() == username && password.isNotEmpty() && !uiState.deleting,
                ) {
                    Text(if (uiState.deleting) "Deleting..." else "Delete account", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }, enabled = !uiState.deleting) {
                    Text("Cancel", color = TextMuted)
                }
            },
        )
    }
}
