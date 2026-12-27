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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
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
import com.sealbook.app.ui.theme.Info
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.Success
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.Warning

/**
 * What a message says about itself, which gives it its colour and its icon. The desktop's `Tones`
 * (`ui/components/tone.slint`) follows the same rule, so change both.
 */
enum class Tone(val icon: ImageVector) {
    /** Explains something and asks for nothing. */
    Info(Icons.Default.Info),

    /** Done. */
    Success(Icons.Default.CheckCircle),

    /** Has a consequence, was only partly done, or waits for the person. */
    Warning(Icons.Default.WarningAmber),

    /** Failed, was refused, or did not pass a security check. */
    Error(Icons.Default.ErrorOutline),
}

val Tone.color: Color
    @Composable @ReadOnlyComposable get() = when (this) {
        Tone.Info -> Info
        Tone.Success -> Success
        Tone.Warning -> Warning
        Tone.Error -> Danger
    }

/** A dismissible strip under the top bar. The icon carries the tone as well as the colour. */
@Composable
fun Banner(text: String, tone: Tone, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(Radius.Md)
            .background(tone.color.copy(alpha = 0.14f))
            .padding(start = 12.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tone.icon, contentDescription = null, tint = tone.color, modifier = Modifier.size(IconSize.Sm))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            color = TextPrimary,
            fontSize = FontSize.Small,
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
        Banner(text = errorMessage, tone = Tone.Error, onDismiss = onDismiss)
    }
    if (successMessage != null) {
        Banner(text = successMessage, tone = Tone.Success, onDismiss = onDismiss)
    }
}

/** A strip that says what was just done and offers to take it back. */
@Composable
fun UndoBanner(message: String, icon: ImageVector, onUndo: () -> Unit, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Accent.copy(alpha = 0.12f))
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = message, color = TextPrimary, fontSize = FontSize.Caption, modifier = Modifier.weight(1f))
        TextButton(onClick = onUndo) { Text("Undo", color = Accent, fontSize = FontSize.Caption) }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
    }
}

/** [tone] has no default so each caller states whether the action is destructive. */
@Composable
fun ConfirmDialog(
    heading: String,
    body: String,
    confirmLabel: String,
    tone: ButtonTone,
    dismissLabel: String = "Cancel",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(heading, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = FontSize.Title) },
        text = { Text(body, color = TextMuted, fontSize = FontSize.Small) },
        confirmButton = {
            SbButton(
                text = confirmLabel,
                onClick = onConfirm,
                tone = tone,
            )
        },
        dismissButton = {
            SbButton(text = dismissLabel, onClick = onDismiss, tone = ButtonTone.Secondary)
        },
    )
}
