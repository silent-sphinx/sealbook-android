package com.sealbook.app.ui.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.TagRules
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.model.Note
import com.sealbook.app.ui.components.SbChip
import com.sealbook.app.ui.components.sealbookFieldColors
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary

internal fun tagLine(tags: List<String>): String = tags.joinToString(" ") { "#$it" }

/** The open note's tags, below its title. [onEdit] is null for a note that can't be changed here. */
@Composable
internal fun NoteTagRow(tags: List<String>, onEdit: (() -> Unit)?) {
    if (tags.isEmpty() && onEdit == null) return
    Text(
        text = if (tags.isEmpty()) "Add tags" else tagLine(tags),
        color = if (tags.isEmpty()) Faint else TextMuted,
        fontSize = FontSize.Small,
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Md)
            .then(
                if (onEdit == null) {
                    Modifier
                } else {
                    Modifier.clickable(onClickLabel = "Edit tags", role = Role.Button, onClick = onEdit)
                },
            )
            .heightIn(min = 48.dp)
            .wrapContentHeight(),
    )
}

/**
 * Edits a note's tags. A dialog rather than a field in the page, since the
 * editor saves as it is typed in and would store a half-typed tag.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteTagsDialog(
    tags: List<String>,
    notes: List<Note>,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    // Kept as a list rather than as the field's text, where a tag that holds a
    // comma would come back as two.
    var chosen by remember { mutableStateOf(tags) }
    var added by remember { mutableStateOf("") }
    val offered = remember(notes) {
        val known = TagRules.byUse(notes.map { it.tags })
        tags + known.filterNot { TagRules.has(tags, it) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = { Text("Tags", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column {
                OutlinedTextField(
                    value = added,
                    onValueChange = { added = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("New tags, comma separated", color = TextMuted, fontSize = FontSize.Body) },
                    singleLine = true,
                    colors = sealbookFieldColors(),
                    shape = Radius.Md,
                )
                if (offered.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        offered.forEach { tag ->
                            val on = TagRules.has(chosen, tag)
                            SbChip(
                                text = "#$tag",
                                selected = on,
                                onClick = {
                                    chosen = if (on) chosen.filterNot { it.equals(tag, ignoreCase = true) } else chosen + tag
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(chosen + BookmarkSerialization.parseTagInput(added)) }) { Text("Save", color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}
