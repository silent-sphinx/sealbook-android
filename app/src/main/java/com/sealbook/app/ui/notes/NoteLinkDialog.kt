package com.sealbook.app.ui.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.NoteLinks
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.ui.components.SearchField
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

private fun titleOf(note: Note) = note.title.ifBlank { "Untitled note" }

/**
 * Links to an address or to one of [notes], both from the one field.
 * [current] is the target of the link being changed, or null for a new one.
 * [onLink] gets the target, null to take the link off, and a name for it.
 */
@Composable
internal fun LinkDialog(
    current: String?,
    notes: List<Note>,
    notebooks: List<Notebook>,
    onLink: (href: String?, title: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val linkedNote = current?.let(Markdown::noteLinkId)
    var query by remember { mutableStateOf(if (linkedNote == null) current.orEmpty() else "") }
    val address = remember(query) { NoteLinks.address(query) }
    val found = remember(query, notes) { notes.filter { titleOf(it).contains(query.trim(), ignoreCase = true) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = { Text(if (current == null) "Add link" else "Change link", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column {
                linkedNote?.let { id ->
                    Text(
                        "Goes to ${notes.firstOrNull { it.id == id }?.let(::titleOf) ?: "a note that is no longer there"}",
                        color = TextMuted,
                        fontSize = FontSize.Small,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                SearchField(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "Address or note title",
                    modifier = Modifier.focusRequester(focus),
                    onSearch = { address?.let { onLink(it, it) } },
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(max = 280.dp)) {
                    address?.let { href ->
                        item { LinkRow("Link to $href", null) { onLink(href, href) } }
                    }
                    items(found, key = { it.id }) { note ->
                        LinkRow(titleOf(note), NoteSerialization.notebookNameById(notebooks, note.notebookId)) {
                            onLink(Markdown.NOTE_LINK_PREFIX + note.id, titleOf(note))
                        }
                    }
                    if (address == null && found.isEmpty()) {
                        item {
                            Text(
                                if (query.isBlank()) "No other notes yet. Type an address." else "No note or address matches.",
                                color = TextMuted,
                                fontSize = FontSize.Small,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
        dismissButton = if (current == null) {
            null
        } else {
            { TextButton(onClick = { onLink(null, "") }) { Text("Remove link", color = Danger) } }
        },
    )
}

@Composable
private fun LinkRow(label: String, detail: String?, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Md)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        Text(
            label,
            color = if (detail == null) Accent else TextPrimary,
            fontSize = FontSize.Body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        detail?.let { Text(it, color = TextMuted, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** The notes that link to the open one, below its text. */
@Composable
internal fun LinkedFrom(notes: List<Note>, onOpen: (Note) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 48.dp)) {
        Text("Linked from", color = TextMuted, fontSize = FontSize.Caption, fontWeight = FontWeight.SemiBold)
        notes.forEach { note ->
            Text(
                titleOf(note),
                color = Accent,
                fontSize = FontSize.Body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Radius.Md)
                    .clickable(role = Role.Button) { onOpen(note) }
                    .padding(vertical = 12.dp),
            )
        }
    }
}
