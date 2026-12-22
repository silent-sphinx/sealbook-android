package com.sealbook.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.PhraseCheck
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

/**
 * Shows the replacement recovery phrase and asks for three of its words back,
 * before the rotation that installs it is sent.
 *
 * Dismissing it by any route abandons the rotation: the account is left exactly
 * as it was and the phrase shown here is never used.
 */
@Composable
fun PhraseConfirmDialog(phrase: String, onConfirmed: () -> Unit, onAbandon: () -> Unit) {
    val words = remember(phrase) { phrase.trim().split(Regex("\\s+")) }
    val positions = remember(phrase) { PhraseCheck.positions(words.size) }
    var checking by remember(phrase) { mutableStateOf(false) }
    var typed by remember(phrase) { mutableStateOf(positions.map { "" }) }
    var wrong by remember(phrase) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onAbandon,
        properties = SecretDialogProperties,
        shape = Radius.Lg,
        title = { Text("Your new recovery words", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!checking) {
                    Text(
                        "These replace your old recovery words. Write them down now: they are " +
                            "not shown again, and nothing is changed until you have confirmed them.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    words.chunked(3).forEachIndexed { row, chunk ->
                        Text(
                            chunk.mapIndexed { i, word -> "${row * 3 + i + 1}. $word" }.joinToString("   "),
                            color = TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    Text(
                        "Type these words from the list you just saved. Nothing has been changed " +
                            "yet; if you cancel now the old words keep working.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    positions.forEachIndexed { i, position ->
                        OutlinedTextField(
                            value = typed[i],
                            onValueChange = { value ->
                                wrong = false
                                typed = typed.toMutableList().also { it[i] = value }
                            },
                            label = { Text("Word ${position + 1}") },
                            keyboardOptions = SecretKeyboardOptions,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = sealbookFieldColors(),
                        )
                    }
                    if (wrong) {
                        Text(
                            "Those words do not match. Check the list and try again.",
                            color = Danger,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (!checking) {
                TextButton(onClick = { checking = true }) {
                    Text("I have written them down", color = Accent)
                }
            } else {
                TextButton(
                    onClick = {
                        if (PhraseCheck.matches(words, positions, typed)) onConfirmed() else wrong = true
                    },
                    enabled = typed.all { it.isNotBlank() },
                ) { Text("Confirm and continue", color = Accent) }
            }
        },
        dismissButton = { TextButton(onClick = onAbandon) { Text("Cancel", color = TextMuted) } },
    )
}
