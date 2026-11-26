package com.sealbook.app.ui.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.api.CertificateChange
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.TextMuted

/**
 * Asks before a server the user vouched for is trusted with a different
 * certificate. Shown with nothing sent yet, so declining costs nothing.
 */
@Composable
fun CertificateChangeDialog(
    change: CertificateChange,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    val explanation = when (change.kind) {
        CertificateChange.Kind.CHOSEN_NOW_PUBLIC ->
            "${change.server} now presents a certificate from a public authority instead of the one " +
                "you chose for it. That is expected if the server was moved behind a reverse proxy or " +
                "given a public certificate. If nobody changed it, do not continue."
        CertificateChange.Kind.PINNED_NOW_PUBLIC ->
            "${change.server} presents a different certificate from the one this device saw before. " +
                "The new one is from a public authority, which is usual after a renewal. If you " +
                "continue, this device trusts the public authorities for this server from now on."
        CertificateChange.Kind.PINNED_CHANGED ->
            "${change.server} is not presenting the certificate this device trusted before, and the " +
                "new one is not from a public authority. That is normal if you replaced it yourself. " +
                "If you did not, someone may be pretending to be your server."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (change.nowPublic) "This server's certificate has changed" else "Untrusted certificate change"
            )
        },
        text = {
            Column {
                Text(explanation)
                Spacer(modifier = Modifier.height(12.dp))
                Text("New fingerprint (SHA-256)", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                Text(change.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept) {
                Text(
                    "Trust the new certificate",
                    color = if (change.nowPublic) MaterialTheme.colorScheme.primary else Danger,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
