package com.sealbook.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NotebookTree
import com.sealbook.app.data.task.TaskTree
import com.sealbook.app.ui.components.outset
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.AccentGlow
import com.sealbook.app.ui.theme.Control
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.toneOnSurface

/** Moves the open note to another notebook. */
@Composable
internal fun NotebookPickerDialog(
    notebooks: List<Notebook>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = { Text("Move to notebook", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                NotebookOptions(notebooks, selectedId, onSelect)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) }
        },
    )
}

/** The notebooks to choose from in a dialog, each nested one under the one it is in. */
@Composable
internal fun NotebookOptions(notebooks: List<Notebook>, selectedId: String, onSelect: (String) -> Unit) {
    val nodes = remember(notebooks) { TaskTree.flatten(NotebookTree.build(notebooks)) }
    nodes.forEach { node ->
        DialogOption(
            label = node.item.name,
            selected = node.item.id == selectedId,
            onClick = { onSelect(node.item.id) },
            depth = node.depth,
            tone = Color(NoteSerialization.notebookTone(notebooks, node.item)),
        )
    }
}

/**
 * One of a dialog's choices, with a tick when it is the current one, and a book
 * icon in [tone] when it is a notebook. What it holds lines up with the dialog's
 * title, and its highlight reaches out past that.
 */
@Composable
internal fun DialogOption(label: String, selected: Boolean, onClick: () -> Unit, depth: Int = 0, tone: Color? = null) {
    Row(
        modifier = Modifier
            .outset(start = Space.Md, end = Space.Md)
            .fillMaxWidth()
            .clip(Radius.Md)
            .background(if (selected) AccentGlow else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = Control.TouchTarget)
            .padding(start = Space.Md + Space.Xl * depth, end = Space.Md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.Md),
    ) {
        if (tone != null) {
            Icon(
                Icons.Default.Book,
                contentDescription = null,
                tint = toneOnSurface(tone, SealbookTheme.colors.isDark),
                modifier = Modifier.size(IconSize.Md),
            )
        }
        Text(
            text = label,
            color = TextPrimary,
            fontSize = FontSize.Body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = Accent, modifier = Modifier.size(IconSize.Sm))
    }
}
