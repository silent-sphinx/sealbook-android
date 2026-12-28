package com.sealbook.app.ui.notes

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.sealbook.app.data.model.Note
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Elevated
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.TextPrimary

/** What can be done to a note from a list, without opening it. */
class NoteActions(
    val onDuplicate: (Note) -> Unit,
    val onMove: (Note) -> Unit,
    val onDelete: (Note) -> Unit,
)

@Composable
internal fun NoteActionsMenu(note: Note, actions: NoteActions, expanded: Boolean, onDismiss: () -> Unit) {
    @Composable
    fun item(label: String, tone: Color = TextPrimary, action: (Note) -> Unit) = DropdownMenuItem(
        text = { Text(label, color = tone, fontSize = FontSize.Body) },
        onClick = {
            onDismiss()
            action(note)
        },
    )
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = Elevated) {
        item("Duplicate", action = actions.onDuplicate)
        item("Move", action = actions.onMove)
        item("Delete", Danger, actions.onDelete)
    }
}
