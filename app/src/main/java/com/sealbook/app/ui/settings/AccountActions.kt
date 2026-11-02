package com.sealbook.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory

/**
 * Renames the account. The server drops every session on a rename, so
 * [onRenamed] gets the state to save before signing in again.
 */
@Composable
fun AccountNameSection(
    session: Session,
    onRenamed: (DeviceState) -> Unit,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    var newName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LaunchedEffect(uiState.renamedDevice) {
        uiState.renamedDevice?.let(onRenamed)
    }

    VaultSettingsCard(
        title = "Account name",
        subtitle = "The name you sign in with on every device. You will sign in again " +
            "on this device after changing it.",
    ) {
        OutlinedTextField(
            value = newName,
            onValueChange = { newName = it; viewModel.clearAccountErrors() },
            label = { Text("New account name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = formTextFieldColors(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; viewModel.clearAccountErrors() },
            label = { Text("Current password") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = formTextFieldColors(),
        )
        Button(
            onClick = { viewModel.changeUsername(newName, password) },
            enabled = newName.isNotBlank() && password.isNotEmpty() && !uiState.renaming,
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
            shape = RoundedCornerShape(10.dp),
        ) {
            Text(if (uiState.renaming) "Changing..." else "Change account name", fontSize = 13.sp)
        }
        uiState.renameError?.let { message ->
            VaultSettingsNotice(message = message, tone = Danger, onDismiss = viewModel::clearAccountErrors)
        }
    }
}

/**
 * Deletes the account from the server. Asks for the account name and the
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

    OutlinedButton(
        onClick = {
            typedName = ""
            password = ""
            viewModel.clearAccountErrors()
            confirming = true
        },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Danger),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
    ) {
        Text("Delete account...")
    }
    Text(
        "Deletes the account and everything in it from the server, on every device.",
        color = TextMuted,
        style = MaterialTheme.typography.bodySmall,
    )

    if (confirming) {
        AlertDialog(
            onDismissRequest = { if (!uiState.deleting) confirming = false },
            containerColor = Panel,
            shape = RoundedCornerShape(14.dp),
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
                        color = Danger,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = typedName,
                        onValueChange = { typedName = it; viewModel.clearAccountErrors() },
                        placeholder = { Text(username, color = TextMuted, fontFamily = FontFamily.Monospace) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = formTextFieldColors(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; viewModel.clearAccountErrors() },
                        label = { Text("Current password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = formTextFieldColors(),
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
