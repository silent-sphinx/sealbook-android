package com.sealbook.app.ui.notes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.SbButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.ArchiveRules
import com.sealbook.app.data.ArchiveState
import com.sealbook.app.data.note.NotebookTree
import com.sealbook.app.data.task.TaskTree
import com.sealbook.app.ui.tasks.MoveOption
import com.sealbook.app.data.model.*
import com.sealbook.app.data.note.NoteExport
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NoteTree
import com.sealbook.app.ui.components.CollectionRow
import com.sealbook.app.ui.components.CollectionSheet
import com.sealbook.app.ui.components.CollectionView
import com.sealbook.app.ui.theme.*
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.PickSlot

/** The notebook list, on the shared [CollectionSheet], and the notebook picker. */
@Composable
fun NotebookSheet(
    notebooks: List<Notebook>,
    notes: List<Note>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    onCreate: (String, String?) -> Unit,
    onRename: (String, String) -> Unit,
    onColor: (String, String?) -> Unit,
    onMove: (String, String?) -> Unit,
    onArchive: (String, Boolean) -> Unit,
    onHideFromAll: (String, Boolean) -> Unit,
    onDelete: (String, String?) -> Unit,
) {
    val counts = remember(notes) {
        notes.groupingBy { NoteSerialization.resolveNotebookId(it.notebookId) }.eachCount()
    }
    val states = remember(notebooks) {
        ArchiveRules.states(notebooks, { it.id }, { it.parentId }, { it.archived })
    }
    val rows = remember(notebooks, counts) {
        TaskTree.flatten(NotebookTree.build(notebooks)).map { node ->
            val notebook = node.item
            val count = counts[notebook.id] ?: 0
            CollectionRow(
                id = notebook.id,
                name = notebook.name,
                tone = Color(NoteSerialization.notebookTone(notebooks, notebook)),
                caption = "$count note${if (count == 1) "" else "s"}",
                depth = node.depth,
                topLevel = notebook.parentId == null,
                protected = notebook.id == DEFAULT_NOTEBOOK_ID,
                count = count,
                archive = states[notebook.id] ?: ArchiveState.LIVE,
                hiddenFromAll = notebook.hideFromAll,
                canToggleHidden = NotebookTree.canToggleHidden(notebooks, notebook),
            )
        }
    }
    CollectionSheet(
        title = "Notebooks",
        kind = "notebook",
        subKind = "notebook",
        rows = rows,
        onDismiss = onDismiss,
        onCreate = onCreate,
        onRename = onRename,
        onColor = onColor,
        onArchive = onArchive,
        onHideFromAll = onHideFromAll,
        hideFromAllLabel = "overview",
        currentColor = { id -> notebooks.firstOrNull { it.id == id }?.color },
        selectedId = selectedId,
        onSelect = onSelect,
        views = listOf(
            CollectionView(
                ALL_NOTEBOOKS,
                "All notes",
                notes.count { note -> notebooks.none { (it.archived || it.hideFromAll) && it.id == NoteSerialization.resolveNotebookId(note.notebookId) } },
            ),
        ),
        moveDialog = { id, close ->
            notebooks.firstOrNull { it.id == id }?.let { MoveNotebookDialog(it, notebooks, onMove, close) }
        },
        deleteDialog = { id, close ->
            notebooks.firstOrNull { it.id == id }?.let { notebook ->
                val going = NotebookTree.subtree(notebooks, notebook.id).toSet()
                DeleteNotebookDialog(
                    notebook = notebook,
                    noteCount = going.sumOf { counts[it] ?: 0 },
                    subNotebookCount = going.size - 1,
                    others = notebooks.filter { it.id !in going && !it.archived },
                    onConfirm = { destination ->
                        onDelete(notebook.id, destination)
                        close()
                    },
                    onDismiss = close,
                )
            }
        },
    )
}

@Composable
private fun MoveNotebookDialog(
    notebook: Notebook,
    notebooks: List<Notebook>,
    onMove: (String, String?) -> Unit,
    close: () -> Unit,
) {
    val options = remember(notebooks, notebook.id) {
        TaskTree.flatten(NotebookTree.build(notebooks)).filter {
            it.item.id != notebook.parentId && NotebookTree.canMove(notebooks, notebook.id, it.item.id)
        }
    }
    AlertDialog(
        onDismissRequest = close,
        shape = Radius.Lg,
        title = { Text("Move ${notebook.name}", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (notebook.parentId != null) {
                    MoveOption("Top level", 0, null) {
                        onMove(notebook.id, null)
                        close()
                    }
                }
                options.forEach { node ->
                    MoveOption(node.item.name, node.depth, Color(NoteSerialization.notebookTone(notebooks, node.item))) {
                        onMove(notebook.id, node.item.id)
                        close()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = close) { Text("Cancel", color = TextMuted) } },
    )
}

@Composable
private fun DeleteNotebookDialog(
    notebook: Notebook,
    noteCount: Int,
    subNotebookCount: Int,
    others: List<Notebook>,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var destination by remember { mutableStateOf<String?>(others.firstOrNull()?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = { Text("Delete notebook", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column {
                Text(
                    text = (
                        if (noteCount == 0) {
                            "\"${notebook.name}\" is empty"
                        } else {
                            "\"${notebook.name}\" holds $noteCount note${if (noteCount == 1) "" else "s"}"
                        }
                        ) + if (subNotebookCount > 0) {
                        ", and the $subNotebookCount notebook${if (subNotebookCount == 1) "" else "s"} inside it go with it."
                    } else {
                        "."
                    },
                    color = TextMuted,
                    fontSize = FontSize.Body,
                )
                if (noteCount > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("What should happen to them?", color = TextPrimary, fontSize = FontSize.Body)
                    others.forEach { other ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = destination == other.id, role = Role.RadioButton) { destination = other.id }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = destination == other.id,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                            )
                            Text("Move to ${other.name}", color = TextPrimary, fontSize = FontSize.Body)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = destination == null, role = Role.RadioButton) { destination = null }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = destination == null,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Danger, unselectedColor = TextMuted),
                        )
                        Text("Move them to the trash with it", color = Danger, fontSize = FontSize.Body)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(if (noteCount == 0) null else destination) }) {
                Text("Delete", color = Danger)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

@Composable
fun DeleteNoteDialog(
    note: Note,
    descendants: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = { Text("Delete note", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Text(
                text = if (descendants > 0) {
                    "\"${note.title}\" and the $descendants note${if (descendants == 1) "" else "s"} " +
                        "under it move to the trash, where they can be restored for 30 days."
                } else {
                    "\"${note.title}\" moves to the trash, where it can be restored for 30 days."
                },
                color = TextMuted,
                fontSize = FontSize.Body,
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

/** Closing a note that is over the size limit loses what was typed since it was last saved. */
@Composable
fun DiscardLargeNoteDialog(onDiscard: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = { Text("Note too large to save", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Text(
                text = "This note is larger than the 8 MB limit for one note. Closing it now discards your unsaved changes.",
                color = TextMuted,
                fontSize = FontSize.Body,
            )
        },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Discard", color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep editing", color = TextMuted) } },
    )
}

/** Moves a note to another notebook, or under another note in this one. */
@Composable
fun MoveNoteDialog(
    note: Note,
    notes: List<Note>,
    notebooks: List<Notebook>,
    onMoveNotebook: (String) -> Unit,
    onReparent: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val candidates = remember(notes, note.id) {
        notes.filter {
            it.id != note.id &&
                NoteSerialization.resolveNotebookId(it.notebookId) ==
                NoteSerialization.resolveNotebookId(note.notebookId) &&
                NoteTree.canReparent(notes, note.id, it.id)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = { Text("Move \"${note.title}\"", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Notebook", color = TextMuted, fontSize = FontSize.Caption, fontWeight = FontWeight.SemiBold)
                notebooks.forEach { notebook ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = NoteSerialization.resolveNotebookId(note.notebookId) == notebook.id, role = Role.RadioButton) {
                                onMoveNotebook(notebook.id)
                                onDismiss()
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = NoteSerialization.resolveNotebookId(note.notebookId) == notebook.id,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(notebook.name, color = TextPrimary, fontSize = FontSize.Body)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Place under", color = TextMuted, fontSize = FontSize.Caption, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = note.parentId == null, role = Role.RadioButton) {
                            onReparent(null)
                            onDismiss()
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = note.parentId == null,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                    )
                    Text("Top level", color = TextPrimary, fontSize = FontSize.Body)
                }
                candidates.forEach { candidate ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = note.parentId == candidate.id, role = Role.RadioButton) {
                                onReparent(candidate.id)
                                onDismiss()
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = note.parentId == candidate.id,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(candidate.title, color = TextPrimary, fontSize = FontSize.Body, maxLines = 1)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) } },
    )
}

/**
 * Notes in and out as files.
 *
 * The export goes through the system file picker rather than a share sheet: a
 * whole-notebook backup is a file someone keeps, and the markdown bundle is the
 * format `sealbook-web` reads back.
 */
@Composable
fun NotesImportExportDialog(
    notebooks: List<Notebook>,
    selectedNotebookId: String,
    noteCount: Int,
    onDismiss: () -> Unit,
    onExport: (NoteExport.Format, String?) -> NoteExport.ExportData,
) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<NoteExport.ExportData?>(null) }
    var target by remember {
        mutableStateOf(selectedNotebookId.takeIf { it != ALL_NOTEBOOKS } ?: DEFAULT_NOTEBOOK_ID)
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val data = pending
        if (uri != null && data != null) {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(data.data.toByteArray(Charsets.UTF_8))
            }
        }
        pending = null
        onDismiss()
    }

    val picks = LocalFilePicks.current

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = { Text("Import and export notes", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Export $noteCount note${if (noteCount == 1) "" else "s"}.",
                    color = TextMuted,
                    fontSize = FontSize.Caption,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SbButton(
                        text = "Markdown",
                        onClick = {
                            val data = onExport(NoteExport.Format.MARKDOWN, null)
                            pending = data
                            saveLauncher.launch(data.filename)
                        },
                        tone = ButtonTone.Secondary,
                    )
                    SbButton(
                        text = "JSON backup",
                        onClick = {
                            val data = onExport(NoteExport.Format.JSON, null)
                            pending = data
                            saveLauncher.launch(data.filename)
                        },
                        tone = ButtonTone.Secondary,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(thickness = 1.dp, color = Divider)
                Spacer(modifier = Modifier.height(12.dp))

                Text("Import into", color = TextMuted, fontSize = FontSize.Caption, fontWeight = FontWeight.SemiBold)
                notebooks.forEach { notebook ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = target == notebook.id, role = Role.RadioButton) { target = notebook.id }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = target == notebook.id,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(notebook.name, color = TextPrimary, fontSize = FontSize.Body)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                SbButton(
                    text = "Choose a file",
                    onClick = {
                        picks.pick(PickSlot.NOTES_FILE, listOf(target)) {
                            document.launch(arrayOf("text/markdown", "text/plain", "application/json", "*/*"))
                        }
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) } },
    )
}
