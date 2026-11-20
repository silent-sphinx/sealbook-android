package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Panel
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/** How loudly a [Banner] or [ConfirmDialog] speaks. Danger is never conveyed by colour alone. */
enum class Tone { Neutral, Danger }

/** A dismissible strip under the top bar. The icon carries the tone as well as the colour. */
@Composable
fun Banner(text: String, tone: Tone, icon: ImageVector, onDismiss: () -> Unit) {
    val tint: Color = if (tone == Tone.Danger) Danger else Accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(Radius.Md)
            .background(Surface)
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(IconSize.Sm))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            color = if (tone == Tone.Danger) Danger else TextPrimary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(IconSize.Sm))
        }
    }
}

@Composable
fun MessageBanners(errorMessage: String?, successMessage: String?, onDismiss: () -> Unit) {
    if (errorMessage != null) {
        Banner(text = errorMessage, tone = Tone.Danger, icon = Icons.Default.ErrorOutline, onDismiss = onDismiss)
    }
    if (successMessage != null) {
        Banner(text = successMessage, tone = Tone.Neutral, icon = Icons.Default.CheckCircle, onDismiss = onDismiss)
    }
}

/** [tone] has no default so each caller states whether the action is destructive. */
@Composable
fun ConfirmDialog(
    heading: String,
    body: String,
    confirmLabel: String,
    tone: Tone,
    dismissLabel: String = "Cancel",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(heading, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = FontSize.Title) },
        text = { Text(body, color = TextMuted, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            SbButton(
                text = confirmLabel,
                onClick = onConfirm,
                tone = if (tone == Tone.Danger) ButtonTone.Danger else ButtonTone.Primary,
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissLabel, color = TextMuted)
            }
        },
    )
}
