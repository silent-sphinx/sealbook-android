package com.sealbook.app.ui.contacts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.SbButton
import com.sealbook.app.ui.components.sealbookFieldColors
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.ui.theme.*

@Composable
fun CreateAddressBookDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
        containerColor = Panel,
        title = { Text("New address book", color = TextPrimary) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("Address book name", color = TextMuted, fontSize = FontSize.Body) },
                singleLine = true,
                shape = Radius.Md,
                modifier = Modifier.fillMaxWidth(),
                colors = sealbookFieldColors()
            )
        },
        confirmButton = {
            SbButton(text = "Create", onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank())
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}
