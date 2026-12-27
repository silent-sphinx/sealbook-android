package com.sealbook.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/**
 * Asks for the account password once an action needs it. The caller keeps this up
 * while [busy], and after a refusal so that [error] can be answered with another try.
 */
@Composable
fun PasswordPrompt(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: (password: String) -> Unit,
    onDismiss: () -> Unit,
    busyLabel: String = confirmLabel,
    busy: Boolean = false,
    error: String? = null,
) {
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = SecretDialogProperties,
        shape = Radius.Lg,
        title = { Text(title, color = TextPrimary) },
        text = {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, color = TextMuted, style = MaterialTheme.typography.bodySmall)
                AccountPasswordField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Current password",
                    enabled = !busy,
                    modifier = Modifier.focusRequester(focus),
                )
                error?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password) }, enabled = password.isNotEmpty() && !busy) {
                Text(if (busy) busyLabel else confirmLabel, color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel", color = TextMuted) }
        },
    )
}
