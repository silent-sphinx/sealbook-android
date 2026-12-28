package com.sealbook.app.ui.notes

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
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
internal fun NoteActionsMenu(note: Note, actions: NoteActions, expanded: Boolean, onDismiss: () -> Unit, start: Dp = 0.dp) {
    @Composable
    fun item(label: String, tone: Color = TextPrimary, action: (Note) -> Unit) = DropdownMenuItem(
        text = { Text(label, color = tone, fontSize = FontSize.Body) },
        onClick = {
            onDismiss()
            action(note)
        },
    )
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = Elevated, offset = DpOffset(start, 0.dp)) {
        item("Duplicate", action = actions.onDuplicate)
        item("Move", action = actions.onMove)
        item("Delete", Danger, actions.onDelete)
    }
}
